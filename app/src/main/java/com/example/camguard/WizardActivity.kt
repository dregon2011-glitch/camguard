package com.example.camguard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * 최초 실행 설정 마법사 (홈에서 다시 열 수 있음).
 * 1 기기 확인 → 2 권한 → 3 카메라 잠금 방법 안내 → 4 감시 시작
 */
class WizardActivity : Activity() {

    private val ui by lazy { Ui(this) }
    private val prefs by lazy { Geo.prefs(this) }

    private lateinit var deviceText: TextView
    private lateinit var permText: TextView
    private lateinit var camText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.bg
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(20), ui.dp(16), ui.dp(24))
        }
        col.addView(ui.text("CamGuard 설정", 24f, bold = true))
        col.addView(ui.text("처음 한 번만 하면 됩니다", 13f, Ui.textSub).apply {
            setPadding(0, ui.dp(2), 0, ui.dp(14))
        })

        // 1. 기기 확인
        deviceText = ui.text("", 14f)
        col.addView(ui.card("1  기기 확인", deviceText), ui.spaced())

        // 2. 권한
        permText = ui.text("", 14f).apply { setPadding(0, 0, 0, ui.dp(10)) }
        col.addView(ui.card("2  권한",
            permText,
            ui.pill("위치 · 알림 권한 허용", Ui.blue, Color.WHITE) { askBasic() },
            gap(),
            ui.pill("위치 '항상 허용' (재부팅 후 자동 재개용, 선택)", Ui.slate, Ui.textMain) { askBackground() }
        ), ui.spaced())

        // 3. 카메라 잠금 방법
        camText = ui.text("", 14f).apply { setPadding(0, 0, 0, ui.dp(10)) }
        col.addView(ui.card("3  카메라 잠금 · 해제 방법",
            camText,
            ui.pill("개인정보 보호 설정 열어 보기", Ui.slate, Ui.textMain) {
                if (!CameraStatusManager.provider.requestBlock(this)) toast("설정 화면을 열 수 없습니다")
            }
        ), ui.spaced())

        // 4. 완료
        col.addView(ui.card("4  감시 시작",
            ui.text("보안구역에 들어가면 '카메라 잠그기' 안내 알림이, 나오면 '카메라 잠금 해제' 안내 알림이 뜹니다. 구역은 홈에서 지도나 MGRS로 바꿀 수 있습니다.", 14f).apply {
                setPadding(0, 0, 0, ui.dp(10))
            },
            ui.pill("✔  설정 완료 · 감시 시작", Ui.blue, Color.WHITE) { finishSetup() }
        ))

        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.bg); addView(col) })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        refresh()
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun refresh() {
        val gps = getSystemService(android.location.LocationManager::class.java)!!
            .isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)
        deviceText.text = buildString {
            append("${Build.MANUFACTURER} ${Build.MODEL}\n")
            append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · 지원됨\n")
            append(mark(gps)).append(" 기기 위치(GPS) 켜짐")
        }
        permText.text = buildString {
            append(mark(granted(Manifest.permission.ACCESS_FINE_LOCATION))).append(" 위치 (필수)\n")
            append(mark(Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS))).append(" 알림 (감시 표시용)\n")
            append(mark(granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))).append(" 위치 항상 허용 (선택)")
        }
        val cam = CameraStatusManager.provider
        camText.text = buildString {
            append(mark(cam.isSupported(this@WizardActivity)))
            append(if (cam.isSupported(this@WizardActivity)) " 이 기기는 시스템 '카메라 액세스' 제한을 지원합니다\n\n"
            else " 이 기기는 시스템 '카메라 액세스' 제한을 지원하지 않습니다 (Android 12 이상 필요). 진입·이탈 안내만 동작합니다.\n\n")
            append("안드로이드 보안 정책상 앱이 카메라를 직접 끌 수 없어, 안내 알림의 버튼을 누르면 설정으로 연결해 드립니다. 직접 끈 뒤 돌아와 '껐어요'를 눌러 주세요.\n\n")
            append(cam.guide)
            append("\n\n※ 앱은 카메라가 실제로 꺼졌는지 시스템에서 확인할 수 없어 '사용자 확인'으로 표시합니다.")
        }
    }

    private fun mark(ok: Boolean) = if (ok) "✓" else "✗"

    private fun askBasic() {
        val need = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        requestPermissions(need.toTypedArray(), 1)
    }

    private fun askBackground() {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            toast("먼저 위치 권한을 허용하세요")
            return
        }
        requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
    }

    private fun finishSetup() {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) { toast("위치 권한이 필요합니다"); return }
        prefs.edit().putBoolean("wizardDone", true).putBoolean("wantGuard", true).apply()
        GuardService.start(this)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    private fun gap() = android.view.View(this).apply { layoutParams = LinearLayout.LayoutParams(1, ui.dp(8)) }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
