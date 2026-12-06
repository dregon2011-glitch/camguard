package com.example.camguard

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices

class MainActivity : Activity() {

    // "부대" = 강원도 원주시 단구동 통일아파트 (통일아파트 정류장 부근 좌표 기준)
    // 정확한 단지 중심이 아니라서 반경을 150m로 넉넉하게 잡음
    private val baseLat = 37.334146
    private val baseLng = 127.957447
    private val baseRadiusM = 150f

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { textSize = 18f; setPadding(0, 0, 0, 40) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(status)
            addView(button("1. 위치 권한 요청") { requestLocation() })
            addView(button("2. 부대 영역 등록") { registerGeofence() })
            addView(button("수동 차단 (테스트)") { manual(true) })
            addView(button("수동 해제 (테스트)") { manual(false) })
            addView(button("관리자 해제 (앱 삭제 전)") {
                AdminReceiver.releaseOwner(this@MainActivity)
                refresh()
            })
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun button(label: String, onClick: () -> Unit) =
        Button(this).apply { text = label; setOnClickListener { onClick() } }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun refresh() {
        status.text = """
            Device Owner: ${if (AdminReceiver.isDeviceOwner(this)) "O" else "X"}
            카메라: ${if (AdminReceiver.isCameraBlocked(this)) "차단" else "허용"}
            위치 권한: ${if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) "O" else "X"}
            백그라운드 위치: ${if (granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) "항상 허용" else "X"}
        """.trimIndent()
    }

    // 안드로이드 11+ 규칙: 정밀 위치를 먼저 받고, 그다음 "항상 허용"을 따로 요청해야 한다.
    private fun requestLocation() {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1
            )
        } else if (!granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        refresh()
    }

    @SuppressLint("MissingPermission")
    private fun registerGeofence() {
        if (!granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
            toast("먼저 위치 권한을 '항상 허용'으로 설정하세요")
            return
        }
        val fence = Geofence.Builder()
            .setRequestId("base")
            .setCircularRegion(baseLat, baseLng, baseRadiusM)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
            .build()
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER) // 이미 안에 있으면 바로 차단
            .addGeofence(fence)
            .build()
        // 지오펜스 PendingIntent는 MUTABLE이어야 한다 (시스템이 이벤트 정보를 채워 넣음)
        val pi = PendingIntent.getBroadcast(
            this, 0, Intent(this, GeofenceReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        LocationServices.getGeofencingClient(this).addGeofences(request, pi)
            .addOnSuccessListener { toast("부대 영역 등록 완료") }
            .addOnFailureListener { toast("등록 실패: ${it.message}") }
    }

    private fun manual(blocked: Boolean) {
        if (!AdminReceiver.setCameraBlocked(this, blocked)) toast("Device Owner 등록이 필요합니다")
        refresh()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
