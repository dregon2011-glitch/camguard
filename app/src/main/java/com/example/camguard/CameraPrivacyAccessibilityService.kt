package com.example.camguard

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.util.Locale

/**
 * Experimental, user-initiated UI assistance only. Never changes hidden settings,
 * clicks coordinates, handles permission dialogs, or acts on geofence events.
 * Reads only an identifiable Camera access tile in the visible system quick settings.
 */
class CameraPrivacyAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var targetOn: Boolean? = null
    private var clicked = false
    private var deadline = 0L
    private var priorOn = false

    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { }
    override fun onInterrupt() { if (targetOn != null) finishRequest(false, false) }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        targetOn = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun locked(): Boolean =
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false

    private fun begin(on: Boolean): Boolean {
        if (targetOn != null || locked()) return false
        targetOn = on
        clicked = false
        priorOn = false
        deadline = SystemClock.elapsedRealtime() + 4500L
        if (!performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) {
            targetOn = null
            return false
        }
        handler.postDelayed(poll, 450)
        return true
    }

    private val poll = object : Runnable {
        override fun run() {
            val desired = targetOn ?: return
            if (locked() || SystemClock.elapsedRealtime() >= deadline) {
                finishRequest(false, false)
                return
            }
            val root = rootInActiveWindow
            val tile = if (root?.packageName?.toString() == "com.android.systemui") findTile(root) else null
            if (tile != null) {
                val current = readOn(tile)
                if (current == desired) {
                    finishRequest(true, clicked && priorOn)
                    return
                }
                if (current != null && !clicked && tile.isEnabled && tile.isClickable && tile.isVisibleToUser) {
                    priorOn = current
                    // At most one click; require a readable state and a known exact target.
                    clicked = true
                    if (!tile.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        finishRequest(false, false)
                        return
                    }
                }
            }
            handler.postDelayed(this, 220)
        }
    }

    private fun findTile(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = java.util.ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (!queue.isEmpty() && visited++ < 400) {
            val n = queue.removeFirst()
            if (n.isVisibleToUser && isCameraLabel(n)) {
                var candidate: AccessibilityNodeInfo? = n
                // A child can contain the label; only accept its immediate, explicitly
                // state-bearing clickable parent, not a larger settings container.
                repeat(2) {
                    val c = candidate
                    if (c != null && c.isClickable && c.isVisibleToUser && readOn(c) != null) return c
                    candidate = c?.parent
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    private fun isCameraLabel(n: AccessibilityNodeInfo): Boolean {
        val labels = setOf("camera access", "카메라 액세스", "카메라 접근")
        return listOf(n.text, n.contentDescription).any { value ->
            val v = value?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
            labels.any { v == it || v.startsWith(it + ",") || v.startsWith(it + "\n") }
        }
    }

    private fun readOn(n: AccessibilityNodeInfo): Boolean? {
        val state = n.stateDescription?.toString()?.trim()?.lowercase(Locale.ROOT)
        val described = when (state) {
            "on", "켜짐", "허용", "허용됨", "allowed", "enabled" -> true
            "off", "꺼짐", "차단", "차단됨", "blocked", "disabled", "not allowed" -> false
            else -> null
        }
        val checked = if (n.isCheckable && n.className?.toString() == "android.widget.Switch") n.isChecked else null
        if (described != null && checked != null && described != checked) return null
        return described ?: checked
    }

    private fun finishRequest(ok: Boolean, changedFromOn: Boolean) {
        val desired = targetOn ?: return
        targetOn = null
        handler.removeCallbacks(poll)
        val prefs = Geo.prefs(this)
        if (ok) {
            CameraStatusManager.uiObserved(this, desired, changedFromOn)
            // Leave the system panel visible: the user can see the result and
            // use Back to return, without a second toggle or confirmation tap.
            Toast.makeText(this, if (desired) "카메라 액세스 켜짐 (화면 상태 확인)" else "카메라 액세스 꺼짐 (화면 상태 확인)", Toast.LENGTH_LONG).show()
        } else {
            prefs.edit().putString("pending", "").putString("camConfirm", "unsure").apply()
            Toast.makeText(this, "카메라 액세스 상태를 확인할 수 없습니다. 빠른 설정에서 직접 확인하세요.", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private var instance: CameraPrivacyAccessibilityService? = null
        fun ready(): Boolean = instance != null
        // Only call from a user-pressed in-app button or private notification action.
        fun request(ctx: Context, enableCamera: Boolean): Boolean {
            val p = Geo.prefs(ctx)
            if (enableCamera && (!p.getBoolean("autoBlocked", false) || p.getInt("inside", -1) != 0)) return false
            if (!enableCamera && (p.getInt("inside", -1) != 1 || !p.getBoolean("running", false))) return false
            return instance?.begin(enableCamera) == true
        }
    }
}
