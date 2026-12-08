package com.example.camguard

/**
 * 경계 부근에서 잠금·해제가 반복되지 않게 하는 판정기 (히스테리시스 + 연속 판정).
 *
 * - 잠금: 구역 안 판정이 [lockAfter]번 연속이면 잠근다. (보안 우선이라 빨리 잠금)
 * - 해제: "확실히 밖"(경계에서 [marginM] + GPS 오차의 절반보다 멀리) 판정이 [unlockAfter]번 연속이면 푼다.
 * - 경계 바로 바깥의 애매한 위치는 현재 상태를 유지한다.
 * - 오차가 [maxAccuracyM]보다 큰 위치는 판정에 쓰지 않는다.
 */
class Judge(
    var locked: Boolean?,
    private val lockAfter: Int = 2,
    private val unlockAfter: Int = 3,
    private val marginM: Double = 10.0,
    private val maxAccuracyM: Float = 100f
) {
    private var inCount = 0
    private var outCount = 0

    /** @return 판정에 쓰였으면 true, 오차가 커서 버렸으면 false */
    fun feed(inside: Boolean, distanceToEdgeM: Double, accuracyM: Float): Boolean {
        if (accuracyM > maxAccuracyM) return false
        val clearlyOutside = !inside && distanceToEdgeM > marginM + accuracyM / 2
        when {
            inside -> { inCount++; outCount = 0 }
            clearlyOutside -> { outCount++; inCount = 0 }
            else -> { inCount = 0; outCount = 0 }
        }
        if (locked != true && inCount >= lockAfter) locked = true
        if (locked != false && outCount >= unlockAfter) locked = false
        return true
    }
}
