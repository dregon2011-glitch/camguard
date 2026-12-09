package com.example.camguard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * 카메라 상태 관리 및 보안구역 진입·이탈 안내.
 *
 * GPS 보안구역 상태(inside)와 카메라 차단 상태를 따로 관리한다.
 * 카메라 차단은 시스템이 검증해 줄 때만 VERIFIED가 되고,
 * 사용자가 "껐어요"라고 확인한 경우는 USER_CONFIRMED(시스템 검증 불가)로 구분한다.
 */
object CameraStatusManager {

    /** 지금 쓰는 카메라 제어 방식. Knox 승인 후 KnoxCameraProvider로 교체 가능 */
    val provider: CameraControlProvider = SensorPrivacyProvider

    enum class Tone { GREEN, ORANGE, RED, BLUE, GRAY }

    enum class State(val label: String, val tone: Tone) {
        OUTSIDE("보안구역 외부", Tone.GREEN),
        NEED_BLOCK("카메라 차단 필요", Tone.ORANGE),
        OVERDUE("카메라 차단 미조치", Tone.RED),
        IN_PROGRESS("카메라 차단 설정 진행 중", Tone.ORANGE),
        VERIFIED("카메라 차단 확인", Tone.BLUE),
        USER_CONFIRMED("사용자 차단 확인 · 시스템 검증 불가", Tone.BLUE),
        UI_OBSERVED("카메라 액세스 꺼짐 · 마지막 화면 확인", Tone.BLUE),
        UNKNOWN("카메라 상태 확인 불가", Tone.GRAY),
        UNSUPPORTED("카메라 제한 기능 미지원", Tone.GRAY),
        NEED_UNBLOCK("카메라 해제 필요", Tone.GREEN),
        NO_LOCATION("위치 또는 권한 확인 불가", Tone.GRAY)
    }

    /** 진입 후 이 시간이 지나도록 차단 확인이 없으면 미조치(적색) */
    const val OVERDUE_MS = 2 * 60_000L

    const val ACTION_LOCK = "com.example.camguard.LOCK"
    const val ACTION_UNLOCK = "com.example.camguard.UNLOCK"
    private const val CHANNEL = "zone_alert"
    private const val NOTI_ID = 10

    // ---------- 상태 계산 ----------

    fun state(ctx: Context, hasLocation: Boolean = true): State {
        val p = Geo.prefs(ctx)
        val inside = p.getInt("inside", -1)
        if (!hasLocation || !p.getBoolean("running", false) || inside == -1) {
            // 감시가 꺼져 있어도 CamGuard 요청으로 끈 카메라가 있으면 해제 안내는 유지
            return if (p.getBoolean("blockedByCamGuard", false)) State.NEED_UNBLOCK else State.NO_LOCATION
        }
        val pending = p.getString("pending", "")
        if (inside == 1) {
            if (!provider.isSupported(ctx)) return State.UNSUPPORTED
            if (provider.canVerify && provider.isBlocked(ctx) == true) return State.VERIFIED
            if (pending == "block") return State.IN_PROGRESS
            return when (p.getString("camConfirm", "")) {
                "blocked" -> State.USER_CONFIRMED
                "ui_off" -> State.UI_OBSERVED
                "unsure" -> State.UNKNOWN
                else -> if (System.currentTimeMillis() - p.getLong("entryTime", 0L) > OVERDUE_MS) State.OVERDUE
                else State.NEED_BLOCK
            }
        }
        return if (p.getBoolean("blockedByCamGuard", false) || pending == "unblock") State.NEED_UNBLOCK
        else State.OUTSIDE
    }

    // ---------- 감시 서비스에서 호출 ----------

    /** 보안구역 진입·이탈 (Judge 판정이 바뀌었을 때) */
    fun onZoneChanged(ctx: Context, inside: Boolean) {
        val p = Geo.prefs(ctx)
        if (inside) {
            p.edit().putLong("entryTime", System.currentTimeMillis())
                .putString("camConfirm", "").putString("pending", "")
                .putBoolean("overdueNotified", false).apply()
            Geo.addLog(ctx, "🛡 보안구역 진입")
            if (provider.isSupported(ctx)) {
                notify(ctx, "보안구역 진입 안내",
                    "보안구역에 진입하였습니다.\n보안 규정에 따라 카메라 접근을 차단해 주십시오.",
                    "카메라 잠그기", ACTION_LOCK)
            } else {
                notify(ctx, "보안구역 진입 안내",
                    "보안구역에 진입하였습니다.\n이 기기는 시스템 카메라 액세스 제한을 지원하지 않습니다. 보안 규정에 따라 조치해 주십시오.",
                    null, null)
            }
        } else {
            p.edit().putString("camConfirm", "").putString("pending", "").apply()
            Geo.addLog(ctx, "🛡 보안구역 이탈")
            // CamGuard 안내로 끈 경우에만 해제 안내 (사용자가 원래 꺼 둔 설정은 건드리지 않음)
            if (p.getBoolean("blockedByCamGuard", false)) {
                notify(ctx, "보안구역 이탈 안내",
                    "보안구역에서 이탈하였습니다.\n카메라 접근 제한을 해제할 수 있습니다.",
                    "카메라 잠금 해제", ACTION_UNLOCK)
            } else {
                cancel(ctx)
            }
        }
    }

    /** 진입 후 일정 시간 미조치 알림 (감시 서비스 watchdog에서 호출) */
    fun checkOverdue(ctx: Context) {
        val p = Geo.prefs(ctx)
        if (state(ctx) == State.OVERDUE && !p.getBoolean("overdueNotified", false)) {
            p.edit().putBoolean("overdueNotified", true).apply()
            Geo.addLog(ctx, "⚠ 카메라 차단 미조치")
            notify(ctx, "카메라 차단 미조치",
                "보안구역 진입 후 카메라 접근 차단이 확인되지 않았습니다.\n지금 카메라 접근을 차단해 주십시오.",
                "카메라 잠그기", ACTION_LOCK)
        }
    }

    // ---------- 화면에서 호출 (사용자 조작) ----------

    fun startBlock(ctx: Context) = Geo.prefs(ctx).edit().putString("pending", "block").apply()
    fun startUnblock(ctx: Context) = Geo.prefs(ctx).edit().putString("pending", "unblock").apply()

    fun uiObserved(ctx: Context, on: Boolean, changedFromOn: Boolean) {
        val p = Geo.prefs(ctx)
        val e = p.edit().putString("pending", "")
        if (on) {
            e.putBoolean("autoBlocked", false).putBoolean("blockedByCamGuard", false)
                .putString("camConfirm", "")
        } else {
            e.putString("camConfirm", "ui_off")
            if (changedFromOn) e.putBoolean("autoBlocked", true).putBoolean("blockedByCamGuard", true)
        }
        e.apply()
        Geo.addLog(ctx, if (on) "카메라 액세스 켜짐 (화면 확인)" else "카메라 액세스 꺼짐 (화면 확인)")
        cancel(ctx)
    }

    fun userConfirmedBlocked(ctx: Context) {
        Geo.prefs(ctx).edit().putString("camConfirm", "blocked").putString("pending", "")
            .putBoolean("blockedByCamGuard", true).apply()
        Geo.addLog(ctx, "🔒 카메라 차단 (사용자 확인)")
        cancel(ctx)
    }

    fun userNotYet(ctx: Context) = Geo.prefs(ctx).edit().putString("pending", "").apply()

    fun userUnsure(ctx: Context) {
        Geo.prefs(ctx).edit().putString("camConfirm", "unsure").putString("pending", "").apply()
        Geo.addLog(ctx, "❔ 카메라 상태 확인 불가 (사용자 응답)")
    }

    fun userConfirmedUnblocked(ctx: Context) {
        Geo.prefs(ctx).edit().putBoolean("blockedByCamGuard", false).putBoolean("autoBlocked", false).putString("pending", "").apply()
        Geo.addLog(ctx, "🔓 카메라 해제 (사용자 확인)")
        cancel(ctx)
    }

    /** 사용자가 "다시 켜지 않음"을 고른 경우: CamGuard가 해제를 더 안내하지 않는다 */
    fun userKeepsBlocked(ctx: Context) {
        Geo.prefs(ctx).edit().putBoolean("blockedByCamGuard", false).putString("pending", "").apply()
        cancel(ctx)
    }

    // ---------- 알림 ----------

    private fun notify(ctx: Context, title: String, text: String, actionLabel: String?, action: String?) {
        val nm = ctx.getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "보안구역 진입·이탈 안내", NotificationManager.IMPORTANCE_HIGH)
        )
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(text.lines().first())
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open(ctx, action ?: "", 20))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
        if (actionLabel != null && action != null) {
            b.addAction(Notification.Action.Builder(null, actionLabel, open(ctx, action, 21)).build())
        }
        nm.notify(NOTI_ID, b.build())
    }

    fun cancel(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)!!.cancel(NOTI_ID)

    private fun open(ctx: Context, action: String, req: Int): PendingIntent = PendingIntent.getActivity(
        ctx, req,
        Intent(ctx, if (action == ACTION_LOCK || action == ACTION_UNLOCK) CameraActionActivity::class.java else MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}
