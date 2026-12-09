package com.example.camguard

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import org.osmdroid.util.GeoPoint

/**
 * 앱을 닫아도 동작하는 감시 서비스 (상단 알림 유지, 위치 정보는 기기 안에서만 처리).
 *
 * - 5초마다 GPS → Judge(히스테리시스)로 보안구역 진입/이탈 판정 → CameraStatusManager가 안내 알림
 *   (카메라 차단은 사용자가 시스템 설정에서 직접 한다. 앱은 차단 여부를 꾸며 표시하지 않는다)
 * - 60초 넘게 새 위치가 없으면 "GPS 손실"로 표시하고 현재 카메라 상태를 유지한다
 * - 사용자가 감시를 끄면(wantGuard=false) 보안구역 판정을 지우고 종료한다
 * - 시스템이 서비스를 정리한 경우에는 상태를 유지한 채 다시 시작된다 (START_STICKY)
 */
class GuardService : Service() {

    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val notifier by lazy { getSystemService(NotificationManager::class.java)!! }
    private val prefs by lazy { Geo.prefs(this) }
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var judge: Judge

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val ageMs = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000
            if (ageMs > 30_000) return // 오래된 위치는 버림
            handle(GeoPoint(loc.latitude, loc.longitude), if (loc.hasAccuracy()) loc.accuracy else 999f)
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            val last = prefs.getLong("fixTime", 0L)
            if (last > 0 && System.currentTimeMillis() - last > 60_000 && prefs.getString("gps", "") != "lost") {
                prefs.edit().putString("gps", "lost").apply()
                Geo.addLog(this@GuardService, "⚠ GPS 신호 없음 · 현재 상태 유지")
                notifier.notify(ID, notification("⚠ GPS 신호 없음 · 현재 카메라 상태 유지"))
            }
            CameraStatusManager.checkOverdue(this@GuardService)
            handler.postDelayed(this, 20_000)
        }
    }

    override fun onBind(intent: Intent?) = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        notifier.createNotificationChannel(
            NotificationChannel(CHANNEL, "부대 출입 감시", NotificationManager.IMPORTANCE_LOW)
        )
        try {
            startForeground(ID, notification(stateText()), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            // 백그라운드 시작 제한, 위치 권한 없음 등: 조용히 멈추고 이유를 남긴다
            prefs.edit().putBoolean("running", false)
                .putString("lastError", "감시를 시작할 수 없습니다: ${e.message}").apply()
            stopSelf()
            return START_NOT_STICKY
        }

        val saved = prefs.getInt("inside", -1)
        judge = Judge(if (saved == -1) null else saved == 1)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000L)
            .setMinUpdateIntervalMillis(3000L)
            .build()
        fused.removeLocationUpdates(callback)
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, 20_000)
        val e = prefs.edit().putBoolean("running", true).putString("gps", "waiting")
        if (prefs.getString("lastError", null)?.startsWith("감시를 시작") == true) e.remove("lastError")
        e.apply()
        return START_STICKY
    }

    override fun onDestroy() {
        fused.removeLocationUpdates(callback)
        handler.removeCallbacks(watchdog)
        val userStopped = !prefs.getBoolean("wantGuard", true)
        prefs.edit().putBoolean("running", false).apply()
        if (userStopped) {
            prefs.edit().putInt("inside", -1).apply()
            Geo.addLog(this, "■ 감시 중지")
        }
        super.onDestroy()
    }

    private fun handle(p: GeoPoint, accuracy: Float) {
        val area = Geo.loadArea(this)
        val inside = Geo.contains(area, p)
        val used = judge.feed(inside, Geo.distanceToEdgeM(area, p), accuracy)
        prefs.edit()
            .putString("lat", p.latitude.toString())
            .putString("lng", p.longitude.toString())
            .putFloat("acc", accuracy)
            .putLong("fixTime", System.currentTimeMillis())
            .putString("gps", if (used) "ok" else "poor")
            .apply()

        val now = judge.locked ?: return
        val prev = prefs.getInt("inside", -1)
        if (prev == (if (now) 1 else 0)) return

        prefs.edit().putInt("inside", if (now) 1 else 0).apply()
        CameraStatusManager.onZoneChanged(this, now)
        notifier.notify(ID, notification(stateText()))
    }

    private fun stateText() = when (prefs.getInt("inside", -1)) {
        1 -> "보안구역 내부 · 카메라 접근 차단 필요"
        0 -> "보안구역 외부"
        else -> "위치 확인 중…"
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("CamGuard 감시 중")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "guard"
        private const val ID = 1

        /** 감시 시작 (사용자가 켜 둔 경우). 실패하면 이유를 lastError에 남긴다. */
        fun start(ctx: Context) {
            try {
                ctx.startForegroundService(Intent(ctx, GuardService::class.java))
            } catch (e: Exception) {
                Geo.prefs(ctx).edit().putString("lastError", "감시를 시작할 수 없습니다: ${e.message}").apply()
            }
        }

        /** 감시 중지: 사용자가 끈 것으로 기록하고 종료 */
        fun stop(ctx: Context) {
            val prefs = Geo.prefs(ctx)
            prefs.edit().putBoolean("wantGuard", false).apply()
            if (!prefs.getBoolean("running", false)) {
                // 서비스가 이미 없으면 onDestroy가 오지 않으므로 여기서 직접 정리한다
                prefs.edit().putInt("inside", -1).apply()
                Geo.addLog(ctx, "■ 감시 중지")
            }
            ctx.stopService(Intent(ctx, GuardService::class.java))
        }
    }
}
