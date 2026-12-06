package com.example.camguard

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.XYZTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 시뮬레이션 앱 (실제 카메라는 막지 않음)
 * - 기본: 실제 GPS 위치가 부대 사각형 안이면 "자동 잠금", 밖이면 "자동 해제" 표시
 * - 구역 그리기: 지도에서 손가락으로 대각선을 끌어 사각형 지정
 * - 시범 운용(부가 기능): 가상 인원이 사각형 안팎을 자동으로 오가며 잠금/해제를 시연
 */
class MainActivity : Activity() {

    /** 부대 구역 (북/남 위도, 동/서 경도) */
    data class Area(val n: Double, val s: Double, val e: Double, val w: Double) {
        fun contains(p: GeoPoint) = p.latitude in s..n && p.longitude in w..e
        val center get() = GeoPoint((n + s) / 2, (e + w) / 2)
    }

    // 기본 구역: 원주 통일아파트 부근 (가로·세로 약 230m)
    private val defaultArea = Area(37.33518, 37.33311, 127.95875, 127.95614)

    // 색상
    private val bg = Color.parseColor("#0F172A")
    private val cardBg = Color.parseColor("#1E293B")
    private val textMain = Color.parseColor("#F1F5F9")
    private val textSub = Color.parseColor("#94A3B8")
    private val green = Color.parseColor("#22C55E")
    private val red = Color.parseColor("#EF4444")
    private val gray = Color.parseColor("#475569")
    private val blue = Color.parseColor("#3B82F6")
    private val amber = Color.parseColor("#F59E0B")

    private val prefs by lazy { getSharedPreferences("camguard", MODE_PRIVATE) }
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var area: Area
    private var drawing = false
    private var drawStart: GeoPoint? = null
    private var demo = false
    private var demoT = 0.0
    private var lastInside: Boolean? = null
    private val log = ArrayDeque<String>()

    private lateinit var map: MapView
    private lateinit var areaShape: Polygon
    private lateinit var person: Marker
    private lateinit var hero: LinearLayout
    private lateinit var heroIcon: TextView
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var logText: TextView
    private lateinit var drawButton: Button
    private lateinit var demoButton: Button

    private val gpsCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            if (demo) return
            val loc = result.lastLocation ?: return
            update(GeoPoint(loc.latitude, loc.longitude), "실제 위치")
        }
    }

    // 시범 운용: 가상 인원이 구역 중심을 가로지르며 좌우로 왕복 (전체 시간의 약 1/3은 구역 안)
    private val demoTick = object : Runnable {
        override fun run() {
            demoT += 0.03
            val c = area.center
            val halfLat = (area.n - area.s) / 2
            val halfLng = (area.e - area.w) / 2
            val p = GeoPoint(c.latitude + 0.5 * halfLat * sin(2 * demoT), c.longitude + 2 * halfLng * sin(demoT))
            update(p, "가상 인원")
            handler.postDelayed(this, 100)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = "CamGuard-demo/0.6"
        window.statusBarColor = bg
        area = loadArea()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(16), dp(20), dp(16), dp(16))
        }

        // 헤더
        root.addView(text("CamGuard", 24f, textMain, bold = true))
        root.addView(text("부대 출입 카메라 자동 통제 · 시범 앱", 13f, textSub).apply {
            setPadding(0, dp(2), 0, dp(12))
        })

        // 상태 카드 (가로형)
        heroIcon = text("", 40f, Color.WHITE)
        heroTitle = text("", 22f, Color.WHITE, bold = true)
        heroSub = text("", 13f, Color.parseColor("#F8FAFC"))
        hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            addView(heroIcon, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(heroTitle)
                addView(heroSub)
            })
        }
        root.addView(hero, spaced())

        // 지도
        map = MapView(this).apply {
            // OSM 공식 서버는 앱 요청을 막으므로 CARTO 지도(OSM 데이터, 키 불필요)를 사용
            setTileSource(XYZTileSource(
                "CartoDark", 0, 20, 256, ".png",
                arrayOf("a", "b", "c", "d").map { "https://$it.basemaps.cartocdn.com/dark_all/" }.toTypedArray()
            ))
            setMultiTouchControls(true)
            controller.setZoom(17.5)
            controller.setCenter(area.center)
        }
        areaShape = Polygon().apply {
            fillPaint.color = Color.argb(60, 239, 68, 68)
            outlinePaint.color = red
            outlinePaint.strokeWidth = dp(3).toFloat()
        }
        person = Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = dot(blue)
            setOnMarkerClickListener { _, _ -> true }
        }
        map.overlays.add(areaShape)
        map.overlays.add(person)
        map.overlays.add(drawOverlay)
        drawArea()
        val mapFrame = LinearLayout(this).apply {
            background = round(cardBg, 16)
            clipToOutline = true
            addView(map, LinearLayout.LayoutParams(-1, -1))
        }
        root.addView(mapFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(text("© OpenStreetMap contributors © CARTO", 10f, textSub).apply {
            gravity = Gravity.END; setPadding(0, dp(3), dp(4), dp(9))
        }, LinearLayout.LayoutParams(-1, -2))

        // 버튼
        drawButton = pill("구역 그리기", Color.parseColor("#334155"), textMain) { toggleDrawing() }
        demoButton = pill("시범 운용 시작", blue, Color.WHITE) { toggleDemo() }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(drawButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(8) })
            addView(demoButton, LinearLayout.LayoutParams(0, dp(52), 1f))
        }, spaced())

        // 운용 기록
        logText = text("기록 없음", 12f, textSub)
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = round(cardBg, 14)
            addView(text("운용 기록", 12f, textSub, bold = true).apply { setPadding(0, 0, 0, dp(4)) })
            addView(logText)
        })

        setContentView(root)
        showStatus(null, "현재 위치 확인 중…")

        if (!hasLocation()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        startGps()
        if (demo) handler.post(demoTick)
    }

    override fun onPause() {
        super.onPause()
        map.onPause()
        fused.removeLocationUpdates(gpsCallback)
        handler.removeCallbacks(demoTick)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        startGps()
    }

    // ---------- 위치 / 판정 ----------

    private fun hasLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun startGps() {
        if (!hasLocation()) {
            if (!demo) showStatus(null, "위치 권한이 필요합니다 (시범 운용은 사용 가능)")
            return
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L).build()
        fused.requestLocationUpdates(request, gpsCallback, Looper.getMainLooper())
    }

    private fun update(p: GeoPoint, who: String) {
        person.position = p
        map.invalidate()
        val inside = area.contains(p)
        showStatus(inside, who)
        if (lastInside != null && lastInside != inside) {
            addLog("${if (inside) "🔒 자동 잠금" else "🔓 자동 해제"} · $who")
        }
        lastInside = inside
    }

    private fun showStatus(inside: Boolean?, who: String) {
        when (inside) {
            true -> {
                hero.background = round(red, 18)
                heroIcon.text = "🔒"
                heroTitle.text = "자동 잠금"
                heroSub.text = "부대 구역 안 · 카메라 차단됨 ($who)"
            }
            false -> {
                hero.background = round(green, 18)
                heroIcon.text = "🔓"
                heroTitle.text = "자동 해제"
                heroSub.text = "부대 구역 밖 · 카메라 사용 가능 ($who)"
            }
            null -> {
                hero.background = round(gray, 18)
                heroIcon.text = "📡"
                heroTitle.text = "위치 확인 중"
                heroSub.text = who
            }
        }
    }

    private fun addLog(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())
        log.addFirst("$time  $msg")
        while (log.size > 4) log.removeLast()
        logText.text = log.joinToString("\n")
    }

    // ---------- 시범 운용 ----------

    private fun toggleDemo() {
        demo = !demo
        lastInside = null
        if (demo) {
            demoT = 0.0
            person.icon = dot(amber)
            map.controller.animateTo(area.center)
            addLog("▶ 시범 운용 시작")
            handler.post(demoTick)
        } else {
            handler.removeCallbacks(demoTick)
            person.icon = dot(blue)
            addLog("■ 시범 운용 종료 · 실제 GPS로 복귀")
            showStatus(null, "현재 위치 확인 중…")
        }
        demoButton.text = if (demo) "시범 운용 중지" else "시범 운용 시작"
        demoButton.background = round(if (demo) amber else blue, 14)
    }

    // ---------- 구역 그리기 ----------

    private fun toggleDrawing() {
        drawing = !drawing
        drawButton.text = if (drawing) "그리기 취소" else "구역 그리기"
        if (drawing) toast("지도 위에서 손가락으로 대각선을 끌어 사각형을 그리세요")
    }

    // 그리기 모드일 때만 터치를 가로채서 지도 이동 대신 사각형을 그린다
    private val drawOverlay = object : Overlay() {
        override fun onTouchEvent(e: MotionEvent, mapView: MapView): Boolean {
            if (!drawing) return false
            val p = mapView.projection.fromPixels(e.x.toInt(), e.y.toInt()) as GeoPoint
            when (e.action) {
                MotionEvent.ACTION_DOWN -> drawStart = p
                MotionEvent.ACTION_MOVE -> drawStart?.let { setArea(it, p) }
                MotionEvent.ACTION_UP -> drawStart?.let {
                    setArea(it, p)
                    saveArea()
                    drawing = false
                    drawButton.text = "구역 그리기"
                    lastInside = null
                    addLog("✏ 부대 구역 변경")
                }
            }
            return true
        }
    }

    private fun setArea(a: GeoPoint, b: GeoPoint) {
        area = Area(
            max(a.latitude, b.latitude), min(a.latitude, b.latitude),
            max(a.longitude, b.longitude), min(a.longitude, b.longitude)
        )
        drawArea()
    }

    private fun drawArea() {
        areaShape.setPoints(listOf(
            GeoPoint(area.n, area.w), GeoPoint(area.n, area.e),
            GeoPoint(area.s, area.e), GeoPoint(area.s, area.w), GeoPoint(area.n, area.w)
        ))
        map.invalidate()
    }

    private fun saveArea() = prefs.edit()
        .putString("n", area.n.toString()).putString("s", area.s.toString())
        .putString("e", area.e.toString()).putString("w", area.w.toString())
        .apply()

    private fun loadArea(): Area {
        val n = prefs.getString("n", null)?.toDoubleOrNull() ?: return defaultArea
        return Area(
            n,
            prefs.getString("s", null)?.toDouble() ?: defaultArea.s,
            prefs.getString("e", null)?.toDouble() ?: defaultArea.e,
            prefs.getString("w", null)?.toDouble() ?: defaultArea.w
        )
    }

    // ---------- 화면 부품 ----------

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun dot(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(dp(3), Color.WHITE)
        setSize(dp(22), dp(22))
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun pill(label: String, fill: Int, fg: Int, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(fg)
        typeface = Typeface.DEFAULT_BOLD
        background = round(fill, 14)
        stateListAnimator = null
        setOnClickListener { onClick() }
    }

    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
}
