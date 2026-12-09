package com.example.camguard

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.TextView

/** Private destination for explicitly tapped notification actions. */
class CameraActionActivity : Activity() {
    private var handled = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = "CamGuard · 카메라 액세스 요청"; textSize = 20f })
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || handled) return
        handled = true
        val action = intent.action
        val valid = action == CameraStatusManager.ACTION_LOCK || action == CameraStatusManager.ACTION_UNLOCK
        // This activity is not exported. Only the app's notification PendingIntent
        // starts it; regular app intents cannot initiate a camera change.
        if (valid && CameraPrivacyAccessibilityService.request(this, action == CameraStatusManager.ACTION_UNLOCK)) {
            finish()
        } else {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }
}
