package com.example.camguard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent

/** 부대 영역 진입 시 카메라 차단, 이탈 시 해제. */
class GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            Log.w("CamGuard", "geofence error ${event.errorCode}")
            return
        }
        val blocked = when (event.geofenceTransition) {
            Geofence.GEOFENCE_TRANSITION_ENTER -> true
            Geofence.GEOFENCE_TRANSITION_EXIT -> false
            else -> return
        }
        val ok = AdminReceiver.setCameraBlocked(context, blocked)
        val msg = when {
            !ok -> "Device Owner가 아니라 카메라를 제어할 수 없음"
            blocked -> "부대 진입: 카메라 차단"
            else -> "부대 이탈: 카메라 허용"
        }
        Log.i("CamGuard", msg)
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    }
}
