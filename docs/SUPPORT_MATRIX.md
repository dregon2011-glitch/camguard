# Android 버전별 지원

| 항목 | Android 10~12 | 13 | 14 | 15+ |
|---|---|---|---|---|
| 설치·실행 | ✓ | ✓ | ✓ | ✓ |
| 알림 권한 요청 | 불필요 | 필요 | 필요 | 필요 |
| 백그라운드 감시 (위치 Foreground Service) | ✓ | ✓ | ✓ | ✓ |
| 재부팅 후 자동 재개 | '항상 허용' 필요 | 동일 | 동일 | 동일 |

- 제조사 무관 (Google Play 서비스 필요: 위치 API). Android 9 이하는 미지원 (minSdk 29).
- 실제 카메라 제어는 이 버전에 없다. 실제 제어가 필요하면 Device Owner(adb) 또는 Samsung Knox(기업 승인 라이선스)가 필요하다.
- 모든 항목은 실기기 검증 전이다 → [TEST_CHECKLIST.md](TEST_CHECKLIST.md)
