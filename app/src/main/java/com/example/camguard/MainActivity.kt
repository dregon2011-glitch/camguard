package com.example.camguard

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.os.Bundle
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/**
 * 시뮬레이션 버전: 실제 카메라는 막지 않고, 현재 위치가 부대 영역 안이면
 * 화면에 "자동 잠금", 밖이면 "자동 해제"를 표시한다. 앱이 켜져 있는 동안 3초마다 위치를 확인한다.
 */
class MainActivity : Activity() {

    // "부대" = 강원도 원주시 단구동 통일아파트 (통일아파트 정류장 부근 좌표 기준)
    private val baseName = "원주 통일아파트"
    private val baseLat = 37.334146
    private val baseLng = 127.957447
    private val baseRadiusM = 150f

    // 색상
    private val bg = Color.parseColor("#0F172A")
    private val cardBg = Color.parseColor("#1E293B")
    private val textMain = Color.parseColor("#F1F5F9")
    private val textSub = Color.parseColor("#94A3B8")
    private val green = Color.parseColor("#22C55E")
    private val red = Color.parseColor("#EF4444")
    private val gray = Color.parseColor("#475569")
    private val blue = Color.parseColor("#3B82F6")

    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { show(it) }
        }
    }

    private lateinit var hero: LinearLayout
    private lateinit var heroIcon: TextView
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var distanceText: TextView
    private lateinit var detailText: TextView
    private lateinit var permButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(32))
        }

        // 헤더
        col.addView(text("CamGuard", 26f, textMain, bold = true))
        col.addView(text("부대 출입 카메라 자동 통제 · 시뮬레이션", 14f, textSub).apply {
            setPadding(0, dp(2), 0, dp(20))
        })

        // 상태 카드
        heroIcon = text("", 56f, textMain).apply { gravity = Gravity.CENTER }
        heroTitle = text("", 24f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER }
        heroSub = text("", 14f, Color.parseColor("#E2E8F0")).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
        }
        hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(28), dp(16), dp(24))
            addView(heroIcon)
            addView(heroTitle)
            addView(heroSub)
        }
        col.addView(hero, spaced())

        // 현재 위치 카드
        distanceText = text("-", 30f, textMain, bold = true)
        detailText = text("", 13f, textSub).apply { setPadding(0, dp(4), 0, dp(4)) }
        col.addView(card("기준점까지 거리", distanceText, detailText), spaced())

        // 부대 정보 카드
        col.addView(card(
            "부대 영역",
            text(baseName, 17f, textMain, bold = true),
            text("반경 ${baseRadiusM.toInt()}m 안에 들어오면 자동 잠금", 13f, textSub).apply {
                setPadding(0, dp(4), 0, dp(4))
            }
        ), spaced())

        // 위치 권한 버튼 (권한이 없을 때만 보임)
        permButton = pill("위치 권한 허용하기", blue, Color.WHITE) {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1
            )
        }
        col.addView(permButton, spaced())

        setContentView(ScrollView(this).apply { setBackgroundColor(bg); addView(col) })
        showWaiting()
    }

    override fun onResume() {
        super.onResume()
        startTracking()
    }

    override fun onPause() {
        super.onPause()
        fused.removeLocationUpdates(callback)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        startTracking()
    }

    @SuppressLint("MissingPermission")
    private fun startTracking() {
        val ok = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        permButton.visibility = if (ok) View.GONE else View.VISIBLE
        if (!ok) {
            showWaiting("위치 권한이 필요합니다")
            return
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L).build()
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
    }

    private fun show(loc: Location) {
        val d = FloatArray(1)
        Location.distanceBetween(loc.latitude, loc.longitude, baseLat, baseLng, d)
        val distance = d[0]
        val inside = distance <= baseRadiusM

        hero.background = round(if (inside) red else green, 20)
        heroIcon.text = if (inside) "🔒" else "🔓"
        heroTitle.text = if (inside) "자동 잠금" else "자동 해제"
        heroSub.text = if (inside) "부대 영역 안 · 카메라 차단됨" else "부대 영역 밖 · 카메라 사용 가능"

        distanceText.text = if (distance >= 1000) "%.1f km".format(distance / 1000) else "${distance.toInt()} m"
        detailText.text = "현재 위치 %.5f, %.5f\nGPS 오차 약 %dm".format(
            loc.latitude, loc.longitude, loc.accuracy.toInt()
        )
    }

    private fun showWaiting(msg: String = "현재 위치 확인 중…") {
        hero.background = round(gray, 20)
        heroIcon.text = "📡"
        heroTitle.text = "위치 확인 중"
        heroSub.text = msg
    }

    // ---------- 화면 부품 ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun card(title: String, vararg children: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(14))
        background = round(cardBg, 16)
        addView(text(title, 13f, textSub, bold = true).apply { setPadding(0, 0, 0, dp(6)) })
        children.forEach { addView(it) }
    }

    private fun pill(label: String, fill: Int, fg: Int, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(fg)
        typeface = Typeface.DEFAULT_BOLD
        background = round(fill, 14)
        stateListAnimator = null
        minHeight = dp(52)
        setOnClickListener { onClick() }
    }

    private fun spaced() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(14) }
}
