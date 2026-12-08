package com.example.camguard

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * 재부팅·앱 업데이트 후 감시 복구.
 * - "위치: 항상 허용"이 있으면 바로 감시를 재개한다.
 * - 없으면 안드로이드 정책상 백그라운드에서 위치 감시를 시작할 수 없으므로, 탭하면 재개되는 알림을 띄운다.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = Geo.prefs(ctx)
        prefs.edit().putBoolean("running", false).apply()
        if (!prefs.getBoolean("wantGuard", false)) return

        val background = ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (background) {
            Geo.addLog(ctx, "↻ 재시작 후 감시 자동 재개")
            GuardService.start(ctx)
        } else {
            remind(ctx, prefs.getInt("inside", -1) == 1)
        }
    }

    private fun remind(ctx: Context, locked: Boolean) {
        val nm = ctx.getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(NotificationChannel("resume", "감시 재개 안내", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(2, Notification.Builder(ctx, "resume")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("CamGuard 감시가 멈춰 있습니다")
            .setContentText(if (locked) "카메라 잠금 상태가 유지 중입니다. 탭해서 감시 재개 또는 비상 해제" else "탭해서 감시를 다시 시작하세요")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }
}
