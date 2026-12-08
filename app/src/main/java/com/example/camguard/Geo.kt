package com.example.camguard

import android.content.Context
import org.osmdroid.util.GeoPoint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** 부대 구역(다각형) 저장/판정, MGRS 변환, 앱 공용 상태 저장소 */
object Geo {

    // 기본 구역: 원주 통일아파트 부근 사각형 (가로·세로 약 230m)
    val defaultArea = listOf(
        GeoPoint(37.33518, 127.95614), GeoPoint(37.33518, 127.95875),
        GeoPoint(37.33311, 127.95875), GeoPoint(37.33311, 127.95614)
    )

    fun prefs(ctx: Context) = ctx.getSharedPreferences("camguard", Context.MODE_PRIVATE)

    // ---------- 구역 저장 ----------

    fun loadArea(ctx: Context): List<GeoPoint> {
        val raw = prefs(ctx).getString("poly", null) ?: return defaultArea
        val pts = raw.split(";").mapNotNull { pair ->
            val (a, b) = pair.split(",").takeIf { it.size == 2 } ?: return@mapNotNull null
            val lat = a.toDoubleOrNull() ?: return@mapNotNull null
            val lng = b.toDoubleOrNull() ?: return@mapNotNull null
            GeoPoint(lat, lng)
        }
        return if (pts.size >= 3) pts else defaultArea
    }

    fun saveArea(ctx: Context, pts: List<GeoPoint>) {
        prefs(ctx).edit().putString("poly", pts.joinToString(";") { "${it.latitude},${it.longitude}" }).apply()
    }

    fun isCustom(ctx: Context) = prefs(ctx).contains("poly")

    // ---------- 판정 ----------

    /** 점이 다각형 안에 있는지 (ray casting) */
    fun contains(poly: List<GeoPoint>, p: GeoPoint): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[j]
            if ((a.latitude > p.latitude) != (b.latitude > p.latitude) &&
                p.longitude < (b.longitude - a.longitude) * (p.latitude - a.latitude) / (b.latitude - a.latitude) + a.longitude
            ) inside = !inside
            j = i
        }
        return inside
    }

    /** 점에서 다각형 테두리까지의 최단 거리(m). 좁은 범위라 평면 근사로 계산 */
    fun distanceToEdgeM(poly: List<GeoPoint>, p: GeoPoint): Double {
        val mPerLat = 111_320.0
        val mPerLng = 111_320.0 * cos(Math.toRadians(p.latitude))
        fun xy(g: GeoPoint) = Pair((g.longitude - p.longitude) * mPerLng, (g.latitude - p.latitude) * mPerLat)
        var best = Double.MAX_VALUE
        for (i in poly.indices) {
            val (ax, ay) = xy(poly[i])
            val (bx, by) = xy(poly[(i + 1) % poly.size])
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val cx = ax + t * dx
            val cy = ay + t * dy
            best = minOf(best, sqrt(cx * cx + cy * cy))
        }
        return best
    }

    /** 입력 순서와 상관없이 중심 기준 각도순으로 정렬해 테두리가 꼬이지 않게 한다 (MGRS 입력용) */
    fun sortAround(pts: List<GeoPoint>): List<GeoPoint> {
        val cLat = pts.map { it.latitude }.average()
        val cLng = pts.map { it.longitude }.average()
        return pts.sortedBy { atan2(it.latitude - cLat, it.longitude - cLng) }
    }

    // ---------- 운용 기록 ----------

    fun addLog(ctx: Context, msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())
        val old = prefs(ctx).getString("log", "")!!.lines().filter { it.isNotBlank() }
        val next = (listOf("$time  $msg") + old).take(5)
        prefs(ctx).edit().putString("log", next.joinToString("\n")).apply()
    }

    // ---------- MGRS → 위경도 ----------

    private const val ROWS = "ABCDEFGHJKLMNPQRSTUV"
    private val COLS = mapOf(1 to "ABCDEFGH", 2 to "JKLMNPQR", 0 to "STUVWXYZ")
    private val MIN_NORTHING = mapOf(
        'C' to 1100000, 'D' to 2000000, 'E' to 2800000, 'F' to 3700000, 'G' to 4600000,
        'H' to 5500000, 'J' to 6400000, 'K' to 7300000, 'L' to 8200000, 'M' to 9100000,
        'N' to 0, 'P' to 800000, 'Q' to 1700000, 'R' to 2600000, 'S' to 3500000,
        'T' to 4400000, 'U' to 5300000, 'V' to 6200000, 'W' to 7000000, 'X' to 7900000
    )
    private val MGRS_RE = Regex("(\\d{1,2})([C-HJ-NP-X])([A-HJ-NP-Z])([A-HJ-NP-V])(\\d*)")

    /** "52S CG 20174 29641" 같은 MGRS 문자열을 위경도로. 형식이 틀리면 null */
    fun parseMgrs(input: String): GeoPoint? {
        val t = input.replace(Regex("\\s"), "").uppercase()
        val m = MGRS_RE.matchEntire(t) ?: return null
        val zone = m.groupValues[1].toInt()
        val band = m.groupValues[2][0]
        val col = m.groupValues[3][0]
        val row = m.groupValues[4][0]
        val digits = m.groupValues[5]
        if (zone !in 1..60 || digits.length % 2 != 0 || digits.length > 10) return null

        val cols = COLS.getValue(zone % 3)
        if (col !in cols) return null
        val easting100k = (cols.indexOf(col) + 1) * 100000.0
        val offset = if (zone % 2 == 1) 0 else 5
        var northing100k = (((ROWS.indexOf(row) - offset) % 20 + 20) % 20) * 100000.0
        while (northing100k < MIN_NORTHING.getValue(band)) northing100k += 2000000.0

        val half = digits.length / 2
        val scale = if (half > 0) 10.0.pow(5 - half) else 0.0
        val e = easting100k + (if (half > 0) digits.substring(0, half).toInt() * scale else 0.0)
        val n = northing100k + (if (half > 0) digits.substring(half).toInt() * scale else 0.0)
        return utmToLatLng(zone, band >= 'N', e, n)
    }

    private fun utmToLatLng(zone: Int, north: Boolean, easting: Double, northing: Double): GeoPoint {
        val a = 6378137.0
        val ecc = 0.00669438
        val k0 = 0.9996
        val e1 = (1 - sqrt(1 - ecc)) / (1 + sqrt(1 - ecc))
        val x = easting - 500000.0
        val y = if (north) northing else northing - 10000000.0
        val lon0 = (zone - 1) * 6 - 180 + 3
        val ep = ecc / (1 - ecc)

        val mu = y / k0 / (a * (1 - ecc / 4 - 3 * ecc * ecc / 64 - 5 * ecc.pow(3) / 256))
        val p1 = mu + (3 * e1 / 2 - 27 * e1.pow(3) / 32) * sin(2 * mu) +
            (21 * e1 * e1 / 16 - 55 * e1.pow(4) / 32) * sin(4 * mu) +
            (151 * e1.pow(3) / 96) * sin(6 * mu)
        val n1 = a / sqrt(1 - ecc * sin(p1) * sin(p1))
        val t1 = tan(p1) * tan(p1)
        val c1 = ep * cos(p1) * cos(p1)
        val r1 = a * (1 - ecc) / (1 - ecc * sin(p1) * sin(p1)).pow(1.5)
        val d = x / (n1 * k0)

        val lat = p1 - (n1 * tan(p1) / r1) * (d * d / 2 -
            (5 + 3 * t1 + 10 * c1 - 4 * c1 * c1 - 9 * ep) * d.pow(4) / 24 +
            (61 + 90 * t1 + 298 * c1 + 45 * t1 * t1 - 252 * ep - 3 * c1 * c1) * d.pow(6) / 720)
        val lon = (d - (1 + 2 * t1 + c1) * d.pow(3) / 6 +
            (5 - 2 * c1 + 28 * t1 - 3 * c1 * c1 + 8 * ep + 24 * t1 * t1) * d.pow(5) / 120) / cos(p1)
        return GeoPoint(Math.toDegrees(lat), lon0 + Math.toDegrees(lon))
    }
}
