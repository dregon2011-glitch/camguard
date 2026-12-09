package com.example.camguard

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.SensorPrivacyManager
import android.os.Build
import android.provider.Settings

/**
 * 카메라 제어 공통 인터페이스.
 * 지금은 SensorPrivacyProvider(사용자 동의 기반 시스템 설정 방식)만 있다.
 * 향후 Samsung Knox 승인을 받으면 KnoxCameraProvider를 추가하고 CameraStatusManager.provider만 바꾸면 된다.
 * (docs/KNOX_INTEGRATION.md 참고)
 */
interface CameraControlProvider {
    val name: String

    /** 이 기기에서 이 방식으로 카메라 제한이 가능한지 */
    fun isSupported(ctx: Context): Boolean

    /** 앱이 실제 차단 상태를 시스템에서 읽어 검증할 수 있는지 */
    val canVerify: Boolean

    /** 실제 차단 여부. 검증할 수 없으면 null */
    fun isBlocked(ctx: Context): Boolean?

    /** 잠그기 요청. 시스템 화면으로 보냈으면 true */
    fun requestBlock(activity: Activity): Boolean

    /** 해제 요청. 시스템 화면으로 보냈으면 true */
    fun requestUnblock(activity: Activity): Boolean

    /** 사용자에게 보여줄 조작 안내 */
    val guide: String
}

/**
 * Android 12+ 시스템 "카메라 액세스" 개인정보 보호 토글을 사용자가 직접 끄고 켜도록 안내하는 방식.
 * - 지원 여부: SensorPrivacyManager.supportsSensorToggle(CAMERA) (공개 API)
 * - 토글 상태 조회는 공개 API가 없어 canVerify = false, isBlocked = null
 * - 일반 앱은 토글을 직접 바꿀 수 없으므로 개인정보 보호 설정 화면으로 연결한다
 */
object SensorPrivacyProvider : CameraControlProvider {
    override val name = "시스템 카메라 액세스 (사용자 조작)"
    override val canVerify = false

    override fun isSupported(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        val spm = ctx.getSystemService(SensorPrivacyManager::class.java) ?: return false
        return spm.supportsSensorToggle(SensorPrivacyManager.Sensors.CAMERA)
    }

    override fun isBlocked(ctx: Context): Boolean? = null

    override fun requestBlock(activity: Activity) = openPrivacySettings(activity)

    override fun requestUnblock(activity: Activity) = openPrivacySettings(activity)

    override val guide = """
        가장 빠른 방법: 화면 위에서 두 번 내려 빠른 설정을 열고 "카메라 액세스" 버튼을 누르세요.
        (버튼이 없으면 빠른 설정의 연필(편집) 아이콘에서 "카메라 액세스"를 추가)

        설정 화면에서: 개인정보 보호(삼성: 보안 및 개인정보 보호 → 개인정보 보호 또는 추가 개인정보 보호 설정)에서 "카메라 액세스"를 끄거나 켜세요.
    """.trimIndent()

    /** 개인정보 보호 설정 → 안 되면 전체 설정. 열었으면 true */
    private fun openPrivacySettings(activity: Activity): Boolean {
        for (action in listOf(Settings.ACTION_PRIVACY_SETTINGS, Settings.ACTION_SETTINGS)) {
            try {
                activity.startActivity(Intent(action))
                return true
            } catch (_: ActivityNotFoundException) {
            }
        }
        return false
    }
}
