package com.example.camguard

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import kotlin.math.sin

/**
 * 화면 담당. 실제 감시·차단은 GuardService가 하고, 이 화면은 그 결과를 보여준다.
 * - 홈: 잠금 상태, 감시/차단 상태, 구역 요약, 운용 기록
 * - 구역 설정: 지도에서 꼭짓점을 탭하거나 MGRS 좌표를 입력해 다각형 구역 지정
 * - 시범 운용: 지도 위 가상 인원이 구역을 오가며 잠금/해제를 시연 (실제 카메라는 건드리지 않음)
 */
class MainActivity : Activity() {

    private enum class Screen { HOME, SETUP, DEMO }

    // Esri 위성지도 (키 불필요). 타일 주소 순서가 z/y/x 라서 직접 만든다.
    private val esriImagery = object : OnlineTileSourceBase(
        "EsriImagery", 0, 19, 256, ".jpg",
        arrayOf("https://services.arcgisonline.com/arcgis/rest/services/World_Imagery/MapServer/tile/")
    ) {
        override fun getTileURLString(index: Long) = baseUrl +
            "${MapTileIndex.getZoom(index)}/${MapTileIndex.getY(index)}/${MapTileIndex.getX(index)}"
    }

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
    private val slate = Color.parseColor("#334155")

    private val prefs by lazy { Geo.prefs(this) }
    private val handler = Handler(Looper.getMainLooper())

    private var screen = Screen.HOME
    private var area: List<GeoPoint> = Geo.defaultArea
    private val draft = mutableListOf<GeoPoint>()
    private var picking = false
    private var demoT = 0.0
    private var demoInside: Boolean? = null

    private lateinit var map: MapView
    private lateinit var areaShape: Polygon
    private lateinit var person: Marker
    private val vertexMarkers = mutableListOf<Marker>()
    private lateinit var hero: LinearLayout
    private lateinit var heroIcon: TextView
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var homeScroll: ScrollView
    private lateinit var areaSummary: TextView
    private lateinit var guardSummary: TextView
    private lateinit var guardButton: Button
    private lateinit var errorText: TextView
    private lateinit var camButton: Button
    private var confirmDialogShown = false
    private lateinit var mapBox: LinearLayout
    private lateinit var mapHint: TextView
    private lateinit var setupButtons: LinearLayout
    private lateinit var pickButton: Button
    private lateinit var undoButton: Button
    private lateinit var doneButton: Button
    private lateinit var logText: TextView

    // 서비스가 상태를 바꾸면 화면도 바로 갱신
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    // 시범 운용: 가상 인원이 구역 중심을 가로지르며 좌우로 왕복
    private val demoTick = object : Runnable {
        override fun run() {
            demoT += 0.03
            val box = BoundingBox.fromGeoPoints(area)
            val p = GeoPoint(
                box.centerLatitude + 0.25 * box.latitudeSpan * sin(2 * demoT),
                box.centerLongitude + box.longitudeSpanWithDateLine * sin(demoT)
            )
            person.position = p
            map.invalidate()
            val inside = Geo.contains(area, p)
            if (demoInside != null && demoInside != inside) {
                Geo.addLog(this@MainActivity, if (inside) "🛡 보안구역 진입 · 가상 인원 (시연)" else "🛡 보안구역 이탈 · 가상 인원 (시연)")
            }
            demoInside = inside
            // 시연은 실제 카메라와 무관: 보안구역 상태와 안내만 보여준다
            if (inside) showTone(amber, "🛡", "보안구역 진입 (시연)", "실제 상황이면 '카메라 잠그기' 안내 알림이 뜹니다")
            else showTone(green, "🟢", "보안구역 외부 (시연)", "가상 인원 · 실제 카메라와 무관")
            handler.postDelayed(this, 100)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = "CamGuard/1.2"
        window.statusBarColor = bg
        area = Geo.loadArea(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(16), dp(20), dp(16), dp(16))
        }

        // 헤더
        root.addView(text("CamGuard", 24f, textMain, bold = true))
        root.addView(text("보안구역 카메라 접근 안내 · 사용자 동의형", 13f, textSub).apply {
            setPadding(0, dp(2), 0, dp(12))
        })

        // 상태 카드 (모든 화면)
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

        // ----- 홈 -----
        guardSummary = text("", 14f, textMain).apply { setPadding(0, 0, 0, dp(10)); setLineSpacing(0f, 1.25f) }
        errorText = text("", 13f, amber).apply { setPadding(0, 0, 0, dp(10)) }
        guardButton = pill("", slate, textMain) { toggleGuard() }
        areaSummary = text("", 14f, textMain).apply { setPadding(0, 0, 0, dp(10)) }
        camButton = pill("", blue, Color.WHITE) { onCamButton() }
        val homeBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(camButton, spaced())
            addView(card("보안구역 · 카메라 상태", guardSummary, errorText, guardButton), spaced())
            addView(card("부대 구역", areaSummary, pill("🗺  구역 설정 (지도 · MGRS)", slate, textMain) { go(Screen.SETUP) }), spaced())
            addView(pill("▶  시범 운용 시작", blue, Color.WHITE) { go(Screen.DEMO) }, spaced())
            addView(pill("⚙  설정 마법사 (권한 · 사용 안내)", slate, textMain) {
                startActivity(Intent(this@MainActivity, WizardActivity::class.java))
            }, spaced())
            addView(pill("🚨  비상 해제 (감시 중지 · 카메라 액세스 켜기)", Color.TRANSPARENT, red, stroke = red) { emergencyUnlock() }, spaced())
        }
        homeScroll = ScrollView(this).apply { addView(homeBox) }
        root.addView(homeScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // ----- 지도 (구역 설정 / 시범 운용) -----
        map = MapView(this).apply {
            setTileSource(esriImagery)
            setMultiTouchControls(true)
            controller.setZoom(17.5)
        }
        areaShape = Polygon().apply {
            fillPaint.color = Color.argb(70, 239, 68, 68)
            outlinePaint.color = red
            outlinePaint.strokeWidth = dp(3).toFloat()
        }
        person = Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = dot(blue, 22)
            setOnMarkerClickListener { _, _ -> true }
        }
        map.overlays.add(areaShape)
        map.overlays.add(person)
        map.overlays.add(tapOverlay)

        mapHint = text("", 13f, textSub).apply { setPadding(dp(2), 0, 0, dp(8)) }
        mapBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(mapHint)
            addView(LinearLayout(context).apply {
                background = round(cardBg, 16)
                clipToOutline = true
                addView(map, LinearLayout.LayoutParams(-1, -1))
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(text("Imagery: Esri, Vantor, Earthstar Geographics, GIS User Community", 9f, textSub).apply {
                gravity = Gravity.END; setPadding(0, dp(3), dp(4), dp(8))
            }, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(mapBox, LinearLayout.LayoutParams(-1, 0, 1f))

        pickButton = pill("", slate, textMain) { setPicking(!picking) }
        val mgrsButton = pill("🧭  MGRS 입력", slate, textMain) { askMgrs() }
        undoButton = pill("↩  되돌리기", slate, textMain) {
            if (draft.isNotEmpty()) draft.removeAt(draft.size - 1)
            drawDraft()
        }
        doneButton = pill("", blue, Color.WHITE) { onDone() }
        setupButtons = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row(pickButton, mgrsButton), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            addView(row(undoButton, doneButton))
        }
        root.addView(setupButtons, spaced())

        // 운용 기록 (모든 화면)
        logText = text("", 12f, textSub)
        root.addView(card("운용 기록", logText))

        setContentView(root)
        go(Screen.HOME)
        if (!prefs.getBoolean("wizardDone", false)) {
            startActivity(Intent(this, WizardActivity::class.java))
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** 알림의 "카메라 잠그기 / 카메라 잠금 해제" 버튼으로 들어온 경우 */
    private fun handleIntent(i: Intent?) {
        when (i?.action) {
            CameraStatusManager.ACTION_LOCK -> { if (screen != Screen.HOME) go(Screen.HOME) }
            CameraStatusManager.ACTION_UNLOCK -> { if (screen != Screen.HOME) go(Screen.HOME) }
        }
        setIntent(Intent()) // 화면 회전 등으로 다시 처리되지 않게
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        if (screen == Screen.DEMO) handler.post(demoTick)
        startGuardIfWanted()
        refresh()
        askResultIfPending()
    }

    override fun onPause() {
        super.onPause()
        map.onPause()
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        handler.removeCallbacks(demoTick)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (screen != Screen.HOME) go(Screen.HOME) else super.onBackPressed()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        startGuardIfWanted()
        refresh()
    }

    // ---------- 권한 / 감시 서비스 ----------

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun askPermissions() {
        val need = mutableListOf<String>()
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            need += Manifest.permission.ACCESS_FINE_LOCATION
            need += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            need += Manifest.permission.POST_NOTIFICATIONS
        }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    /** 사용자가 켜 둔 경우 감시 서비스를 (다시) 켠다. 이미 돌고 있으면 위치 요청만 갱신된다. */
    private fun startGuardIfWanted() {
        if (!prefs.getBoolean("wantGuard", false)) return
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) return
        if (!prefs.getBoolean("running", false)) Geo.addLog(this, "▶ 감시 시작")
        GuardService.start(this)
    }

    private fun toggleGuard() {
        if (prefs.getBoolean("running", false)) {
            GuardService.stop(this)
            return
        }
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            askPermissions()
            return
        }
        prefs.edit().putBoolean("wantGuard", true).apply()
        startGuardIfWanted()
    }

    // ---------- 카메라 잠금·해제 (사용자 동의형) ----------

    private val cam get() = CameraStatusManager.provider

    private fun onCamButton() {
        when (CameraStatusManager.state(this, granted(Manifest.permission.ACCESS_FINE_LOCATION))) {
            CameraStatusManager.State.NEED_UNBLOCK -> startUnlock()
            else -> startLock()
        }
    }

    /** 잠그기: 지원 확인 → 안내 → 시스템 설정 연결 → 복귀 시 결과 확인 */
    private fun startLock() {
        if (!cam.isSupported(this)) {
            AlertDialog.Builder(this).setTitle("카메라 제한 기능 미지원")
                .setMessage("이 기기(Android ${Build.VERSION.RELEASE})는 시스템 '카메라 액세스' 제한을 지원하지 않습니다.\n" +
                    "Android 12 이상에서 제공되는 기능이며 일부 기기는 지원하지 않습니다. 보안 규정에 따라 별도로 조치해 주십시오.")
                .setPositiveButton("확인", null).show()
            return
        }
        if (CameraPrivacyAccessibilityService.request(this, false)) return
        AlertDialog.Builder(this).setTitle("카메라 잠그기")
            .setMessage("안드로이드 보안 정책상 앱이 카메라를 직접 끌 수 없습니다. 아래 방법으로 '카메라 액세스'를 꺼 주세요.\n\n${cam.guide}\n\n끈 뒤 CamGuard로 돌아오면 확인합니다.")
            .setPositiveButton("설정 열기") { _, _ ->
                CameraStatusManager.startBlock(this)
                if (!cam.requestBlock(this)) toast("설정 화면을 열 수 없습니다. 빠른 설정을 이용하세요")
            }
            .setNeutralButton("1회 접근성 설정") { _, _ ->
                AlertDialog.Builder(this).setTitle("접근성 서비스 사용 안내")
                    .setMessage("사용자가 버튼을 직접 누를 때만 빠른 설정의 카메라 액세스를 조작합니다. 다른 화면이나 개인정보를 수집하지 않습니다. 서비스는 언제든 해제할 수 있습니다. 시스템이 제한하는 경우 수동 설정을 사용해야 합니다.")
                    .setPositiveButton("접근성 설정 열기") { _, _ -> startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    .setNegativeButton("취소", null).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun startUnlock() {
        if (CameraPrivacyAccessibilityService.request(this, true)) return
        AlertDialog.Builder(this).setTitle("카메라 잠금 해제")
            .setMessage("보안구역에서 이탈했습니다. CamGuard 안내로 끈 '카메라 액세스'를 다시 켤 수 있습니다.\n\n${cam.guide}")
            .setPositiveButton("설정 열기") { _, _ ->
                CameraStatusManager.startUnblock(this)
                if (!cam.requestUnblock(this)) toast("설정 화면을 열 수 없습니다. 빠른 설정을 이용하세요")
            }
            .setNeutralButton("빠른 설정에서 켬") { _, _ ->
                CameraStatusManager.startUnblock(this)
                askResultIfPending()
            }
            .setNegativeButton("계속 꺼 둠") { _, _ ->
                CameraStatusManager.userKeepsBlocked(this)
                refresh()
            }
            .show()
    }

    /** 설정에서 돌아왔을 때 사용자 확인 (시스템이 토글 상태를 알려주지 않으므로) */
    private fun askResultIfPending() {
        if (confirmDialogShown) return
        when (prefs.getString("pending", "")) {
            "block" -> {
                confirmDialogShown = true
                AlertDialog.Builder(this).setTitle("카메라 액세스를 껐나요?")
                    .setMessage("안드로이드는 앱에 이 설정 값을 알려주지 않습니다. 직접 확인한 결과를 골라 주세요.\n(확인 방법: 카메라 앱을 열었을 때 '카메라 액세스 차단' 안내가 뜨거나 화면이 검게 나오면 꺼진 것입니다)")
                    .setPositiveButton("껐어요") { _, _ -> CameraStatusManager.userConfirmedBlocked(this) }
                    .setNeutralButton("확인 못 함") { _, _ -> CameraStatusManager.userUnsure(this) }
                    .setNegativeButton("아직 안 껐어요") { _, _ -> CameraStatusManager.userNotYet(this) }
                    .setOnDismissListener { confirmDialogShown = false; refresh() }
                    .setCancelable(false)
                    .show()
            }
            "unblock" -> {
                confirmDialogShown = true
                AlertDialog.Builder(this).setTitle("카메라 액세스를 다시 켰나요?")
                    .setPositiveButton("켰어요") { _, _ -> CameraStatusManager.userConfirmedUnblocked(this) }
                    .setNegativeButton("아직이요") { _, _ -> CameraStatusManager.userNotYet(this) }
                    .setOnDismissListener { confirmDialogShown = false; refresh() }
                    .setCancelable(false)
                    .show()
            }
        }
    }

    /** 비상 해제: 감시를 멈추고(다시 안내하지 않게) 카메라 액세스를 켜도록 설정으로 연결 */
    private fun emergencyUnlock() {
        GuardService.stop(this)
        prefs.edit().putInt("inside", -1).putString("pending", "").putString("camConfirm", "").apply()
        CameraStatusManager.cancel(this)
        Geo.addLog(this, "🚨 비상 해제 · 감시 중지")
        AlertDialog.Builder(this).setTitle("비상 해제")
            .setMessage("감시를 멈췄습니다. 카메라를 쓰려면 '카메라 액세스'를 다시 켜 주세요.\n\n${cam.guide}\n\n감시를 다시 켜려면 '감시 켜기'를 누르세요.")
            .setPositiveButton("설정 열기") { _, _ ->
                CameraStatusManager.startUnblock(this)
                cam.requestUnblock(this)
            }
            .setNegativeButton("닫기", null).show()
        refresh()
    }

    // ---------- 화면 갱신 ----------

    private fun refresh() {
        val running = prefs.getBoolean("running", false)
        val inside = prefs.getInt("inside", -1)
        val hasLoc = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val st = CameraStatusManager.state(this, hasLoc)
        val zone = when {
            !hasLoc -> "위치 권한 없음"
            !running -> "감시 꺼짐"
            inside == 1 -> "내부"
            inside == 0 -> "외부"
            else -> "확인 중"
        }

        if (screen != Screen.DEMO) {
            val color = when (st.tone) {
                CameraStatusManager.Tone.GREEN -> green
                CameraStatusManager.Tone.ORANGE -> amber
                CameraStatusManager.Tone.RED -> red
                CameraStatusManager.Tone.BLUE -> blue
                CameraStatusManager.Tone.GRAY -> gray
            }
            val icon = when (st) {
                CameraStatusManager.State.OUTSIDE -> "🟢"
                CameraStatusManager.State.NEED_BLOCK, CameraStatusManager.State.IN_PROGRESS -> "📷"
                CameraStatusManager.State.OVERDUE -> "⚠"
                CameraStatusManager.State.VERIFIED, CameraStatusManager.State.USER_CONFIRMED, CameraStatusManager.State.UI_OBSERVED -> "🔒"
                CameraStatusManager.State.NEED_UNBLOCK -> "🔓"
                else -> "❔"
            }
            showTone(color, icon, st.label, "보안구역(GPS): $zone")
            val lat = prefs.getString("lat", null)?.toDoubleOrNull()
            val lng = prefs.getString("lng", null)?.toDoubleOrNull()
            if (lat != null && lng != null) {
                person.position = GeoPoint(lat, lng)
                map.invalidate()
            }
        }

        // 상황에 맞는 큰 버튼
        when (st) {
            CameraStatusManager.State.NEED_BLOCK, CameraStatusManager.State.OVERDUE,
            CameraStatusManager.State.IN_PROGRESS, CameraStatusManager.State.UNKNOWN -> {
                camButton.text = "🔒  카메라 잠그기"
                camButton.background = round(if (st == CameraStatusManager.State.OVERDUE) red else amber, 14)
                camButton.visibility = View.VISIBLE
            }
            CameraStatusManager.State.NEED_UNBLOCK -> {
                camButton.text = "🔓  카메라 잠금 해제"
                camButton.background = round(green, 14)
                camButton.visibility = View.VISIBLE
            }
            else -> camButton.visibility = View.GONE
        }

        val fixTime = prefs.getLong("fixTime", 0L)
        val gps = when (prefs.getString("gps", "")) {
            "ok" -> "수신 양호"
            "poor" -> "정확도 낮음 (판정 보류)"
            "lost" -> "신호 없음 (현재 상태 유지)"
            "waiting" -> "수신 대기 중"
            else -> "-"
        }
        guardSummary.text = buildString {
            append("보안구역(GPS): $zone")
            append("\n카메라: ${st.label}")
            append("\n제한 방식: ${cam.name}")
            append("\n기기 지원: ").append(if (cam.isSupported(this@MainActivity)) "지원 (Android 12+ 카메라 액세스)" else "미지원")
            append("\n차단 검증: ").append(if (cam.canVerify) "시스템 검증" else "불가 (공개 API 없음 · 사용자 확인)")
            append("\n백그라운드 감시: ").append(if (running) "켜짐 (앱을 닫아도 동작)" else "꺼짐")
            append("\nGPS: $gps")
            if (fixTime > 0) {
                append("\n마지막 갱신 ").append(SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(fixTime)))
                append(" · 오차 약 ${prefs.getFloat("acc", 0f).toInt()}m")
            }
        }
        val err = prefs.getString("lastError", null)
        errorText.text = when {
            err != null -> "⚠ $err\n→ 앱을 연 상태에서 '감시 켜기'를 누르고, 위치 권한을 확인하세요"
            !hasLoc -> "⚠ 위치 권한이 없습니다 → 설정 마법사"
            Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS) ->
                "⚠ 알림 권한이 없어 진입·이탈 안내가 표시되지 않습니다 → 설정 마법사"
            prefs.getString("gps", "") == "lost" -> "⚠ GPS 신호가 없습니다 → 실외로 이동하거나 기기 위치를 켜세요"
            else -> ""
        }
        errorText.visibility = if (errorText.text.isEmpty()) View.GONE else View.VISIBLE
        guardButton.text = if (running) "■  감시 끄기" else "▶  감시 켜기"

        areaSummary.text = (if (Geo.isCustom(this)) "직접 지정한 구역" else "기본 구역 (원주 통일아파트 부근)") +
            "\n꼭짓점 ${area.size}개"
        logText.text = prefs.getString("log", "").takeUnless { it.isNullOrBlank() } ?: "기록 없음"
    }

    private fun showTone(color: Int, icon: String, title: String, sub: String) {
        hero.background = round(color, 18)
        heroIcon.text = icon
        heroTitle.text = title
        heroSub.text = sub
    }

    // ---------- 화면 전환 ----------

    private fun go(next: Screen) {
        if (screen == Screen.DEMO && next != Screen.DEMO) {
            handler.removeCallbacks(demoTick)
            Geo.addLog(this, "■ 시범 운용 종료")
        }
        screen = next
        homeScroll.visibility = if (next == Screen.HOME) View.VISIBLE else View.GONE
        mapBox.visibility = if (next == Screen.HOME) View.GONE else View.VISIBLE
        setupButtons.visibility = if (next == Screen.HOME) View.GONE else View.VISIBLE
        pickButton.visibility = if (next == Screen.SETUP) View.VISIBLE else View.GONE
        undoButton.visibility = pickButton.visibility
        setupButtons.getChildAt(0).visibility = pickButton.visibility

        draft.clear()
        draft.addAll(area)
        drawDraft()
        zoomTo(area)

        when (next) {
            Screen.HOME -> person.icon = dot(blue, 22)
            Screen.SETUP -> {
                person.icon = dot(blue, 22)
                doneButton.text = "✔  저장"
                setPicking(false)
            }
            Screen.DEMO -> {
                person.icon = dot(amber, 22)
                doneButton.text = "■  시범 운용 종료"
                mapHint.text = "가상 인원(주황 점)이 구역을 자동으로 오갑니다 · 실제 카메라는 그대로"
                demoT = 0.0
                demoInside = null
                Geo.addLog(this, "▶ 시범 운용 시작")
                handler.post(demoTick)
            }
        }
        refresh()
    }

    private fun onDone() {
        if (screen == Screen.SETUP) {
            if (draft.size < 3) {
                toast("꼭짓점을 3개 이상 찍어야 합니다")
                return
            }
            area = draft.toList()
            Geo.saveArea(this, area)
            Geo.addLog(this, "✏ 부대 구역 변경 (꼭짓점 ${area.size}개)")
        }
        go(Screen.HOME)
    }

    // ---------- 구역 설정 ----------

    private fun setPicking(on: Boolean) {
        if (on && !picking) draft.clear() // 찍기 시작하면 새로 그림
        picking = on
        pickButton.text = if (on) "✋  찍기 끝" else "📍  꼭짓점 찍기"
        pickButton.background = round(if (on) amber else slate, 14)
        mapHint.text = if (on) "구역 테두리를 따라 지도를 차례로 탭하세요 (지도 이동도 가능)"
        else "'꼭짓점 찍기'로 직접 그리거나 'MGRS 입력'으로 좌표를 넣으세요"
        drawDraft()
    }

    // 찍기 모드일 때 지도를 탭하면 꼭짓점 추가 (끌기는 그대로 지도 이동)
    private val tapOverlay = object : Overlay() {
        override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
            if (!picking) return false
            draft += mapView.projection.fromPixels(e.x.toInt(), e.y.toInt()) as GeoPoint
            drawDraft()
            return true
        }
    }

    private fun drawDraft() {
        areaShape.setPoints(if (draft.size >= 3) draft + draft.first() else draft.toList())
        vertexMarkers.forEach { map.overlays.remove(it) }
        vertexMarkers.clear()
        if (screen == Screen.SETUP) {
            draft.forEach { pt ->
                vertexMarkers += Marker(map).apply {
                    position = pt
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = dot(Color.WHITE, 12)
                    setOnMarkerClickListener { _, _ -> true }
                }
            }
            map.overlays.addAll(map.overlays.indexOf(person), vertexMarkers)
        }
        map.invalidate()
    }

    private fun askMgrs() {
        val input = EditText(this).apply {
            hint = "52S CG 20174 29641\n52S CG 20206 29548\n52S CG 20144 29461"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            minLines = 4
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        AlertDialog.Builder(this)
            .setTitle("MGRS 좌표 입력")
            .setMessage("꼭짓점 좌표를 한 줄에 하나씩 3개 이상 입력하세요. 순서는 자동으로 맞춥니다.")
            .setView(input)
            .setPositiveButton("적용") { _, _ -> applyMgrs(input.text.toString()) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun applyMgrs(text: String) {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val pts = mutableListOf<GeoPoint>()
        lines.forEachIndexed { i, line ->
            val p = Geo.parseMgrs(line)
            if (p == null) {
                toast("${i + 1}번째 줄 형식이 틀렸습니다: $line")
                return
            }
            pts += p
        }
        if (pts.size < 3) {
            toast("좌표가 3개 이상 필요합니다")
            return
        }
        setPicking(false)
        draft.clear()
        draft.addAll(Geo.sortAround(pts))
        drawDraft()
        zoomTo(draft)
        toast("좌표 ${pts.size}개 적용 · '저장'을 눌러 확정하세요")
    }

    private fun zoomTo(pts: List<GeoPoint>) {
        if (pts.size < 2) return
        map.post { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts).increaseByScale(1.6f), false) }
    }

    // ---------- 화면 부품 ----------

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun dot(color: Int, sizeDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(dp(if (sizeDp > 14) 3 else 2), if (color == Color.WHITE) red else Color.WHITE)
        setSize(dp(sizeDp), dp(sizeDp))
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun card(title: String, vararg children: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = round(cardBg, 14)
        addView(text(title, 12f, textSub, bold = true).apply { setPadding(0, 0, 0, dp(6)) })
        children.forEach { addView(it) }
    }

    private fun row(a: View, b: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(a, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(8) })
        addView(b, LinearLayout.LayoutParams(0, dp(52), 1f))
    }

    private fun pill(label: String, fill: Int, fg: Int, stroke: Int? = null, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            setTextColor(fg)
            typeface = Typeface.DEFAULT_BOLD
            background = round(fill, 14, stroke)
            stateListAnimator = null
            minHeight = dp(52)
            setOnClickListener { onClick() }
        }

    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
}
