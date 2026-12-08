package com.example.camguard

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import org.osmdroid.util.GeoPoint

/**
 * 앱을 닫아도 동작하는 감시 서비스 (상단 알림 유지).
 * 5초마다 실제 GPS로 부대 구역 안/밖을 판정하고, 바뀌면 카메라를 잠그거나 푼다.
 * 결과는 SharedPreferences("inside", "lat", "lng", "log")에 남겨 화면이 읽어 간다.
 */
class GuardService : Service() {

    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val notifier by lazy { getSystemService(NotificationManager::class.java) }

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            handle(GeoPoint(loc.latitude, loc.longitude))
        }
    }

    override fun onBind(intent: Intent?) = null

    @SuppressLint("MissingPermission") // 권한은 화면에서 받은 뒤에만 서비스를 시작한다
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        notifier.createNotificationChannel(
            NotificationChannel(CHANNEL, "부대 출입 감시", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(1, notification("위치 확인 중…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000L).build()
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
        Geo.prefs(this).edit().putBoolean("running", true).apply()
        return START_STICKY
    }

    override fun onDestroy() {
        fused.removeLocationUpdates(callback)
        AdminReceiver.setCameraBlocked(this, false) // 감시를 끄면 카메라는 풀어 둔다
        Geo.prefs(this).edit().putBoolean("running", false).putInt("inside", -1).apply()
        Geo.addLog(this, "■ 감시 중지 · 카메라 허용")
        super.onDestroy()
    }

    private fun handle(p: GeoPoint) {
        val inside = Geo.contains(Geo.loadArea(this), p)
        val prefs = Geo.prefs(this)
        val prev = prefs.getInt("inside", -1)
        val now = if (inside) 1 else 0
        prefs.edit()
            .putString("lat", p.latitude.toString())
            .putString("lng", p.longitude.toString())
            .putInt("inside", now)
            .apply()
        if (prev == now) return

        val real = AdminReceiver.setCameraBlocked(this, inside)
        val mode = if (real) "실제" else "시뮬레이션"
        Geo.addLog(this, if (inside) "🔒 자동 잠금 · 실제 위치 ($mode)" else "🔓 자동 해제 · 실제 위치 ($mode)")
        notifier.notify(1, notification(if (inside) "🔒 부대 구역 안 · 카메라 잠금" else "🔓 부대 구역 밖 · 카메라 허용"))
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
    }
}
