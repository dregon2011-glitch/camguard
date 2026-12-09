# 향후 Samsung Knox 연동 방안

v1.1에는 Knox 코드가 없다. Knox 라이선스(KPE) 승인 후 아래만 추가하면 된다.

## 1. 새 파일 `KnoxCameraProvider.kt`
`CameraControlProvider`를 구현한다.
- `isSupported`: 삼성 기기 + 펌웨어에 `com.samsung.android.knox.EnterpriseDeviceManager` 존재 + 관리자 활성 + 라이선스 활성
- `canVerify = true`, `isBlocked`: `RestrictionPolicy.isCameraEnabled(false)`의 반대값
- `requestBlock/requestUnblock`: `RestrictionPolicy.setCameraState(false/true)` 호출 후 `isCameraEnabled`로 재확인
- Knox SDK jar는 `compileOnly`(삼성 안내 방식) 또는 리플렉션으로 사용 (v1.0 초기 설계의 `CameraControl.Knox` 참고)

## 2. 매니페스트
- `com.samsung.android.knox.permission.KNOX_HW_CONTROL`
- 기기 관리자 `DeviceAdminReceiver` + `device_admin.xml` (`<disable-camera/>`)
- 라이선스 활성화: `KnoxEnterpriseLicenseManager.activateLicense(key)` 결과 방송 처리

## 3. 교체
`CameraStatusManager.provider`를 "Knox 사용 가능하면 KnoxCameraProvider, 아니면 SensorPrivacyProvider"로 바꾼다.
`canVerify = true`이므로 상태가 자동으로 "카메라 차단 확인(청색, 시스템 검증)"까지 올라가고, 진입 시 자동 잠금도 가능하다 (사용자 동의형 → 정책형 전환은 별도 승인·고지 필요).

## 4. 주의
- Samsung은 기기 관리자(DA) 방식의 Knox API 사용을 Android 15부터 단계적으로 제한하고 Device Owner/Profile Owner 전환을 권고한다. 배포 방식(Knox Mobile Enrollment 등)을 함께 결정해야 한다.
- 라이선스 키는 앱에 포함하지 않고 배포 체계(MDM/설정)에서 주입한다.
