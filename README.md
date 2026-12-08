# CamGuard v1.0

GPS 기반 부대 구역 출입 시 카메라 자동 잠금·해제 **표시** 앱 (Android, 패키지 `com.example.camguard`)

> 이 버전은 실제 카메라를 제어하지 않는다. 구역 안/밖 판정에 따라 화면·알림·운용 기록에 "카메라 잠금 / 해제"를 표시한다.
> 실제 제어에는 기기 관리자 권한(Device Owner 또는 Samsung Knox 라이선스)이 필요해 일반 배포 APK로는 불가능하다.

## 기능
| 항목 | 내용 |
|---|---|
| 배포 | 일반 APK (testOnly 없음, 폰에서 바로 설치) · versionCode 10 / versionName 1.0 |
| 서명 | GitHub Secrets의 고정 릴리스 키 (없으면 디버그 키 + 경고) |
| 설정 마법사 | 최초 실행 시 기기 확인 → 권한 → 감시 시작 |
| 홈 | 카메라 잠금/해제 표시, 감시 상태, GPS 수신 상태·마지막 갱신·오차, 오류 안내, 비상 해제 |
| 구역 설정 | Esri 위성지도에서 꼭짓점 탭으로 다각형 지정, MGRS 좌표 입력(자동 정렬), 저장·불러오기 |
| 시범 운용 | 가상 인원이 구역 안팎을 오가며 잠금·해제 시연 |
| 백그라운드 감시 | Foreground Service, 앱을 닫아도 5초마다 판정. 위치는 기기 안에서만 처리 |
| GPS 안정성 | 안 2회 연속 → 잠금, 경계에서 (10m + 오차/2) 넘게 밖 3회 연속 → 해제, 오차 100m 초과·30초 지난 위치 무시, 60초 무수신 시 GPS 손실 표시(상태 유지) |
| 복구 | 재부팅·업데이트 후 자동 재개 (위치 '항상 허용' 시) 또는 재개 알림 |
| 운용 기록 | 잠금·해제·감시 시작/중지·구역 변경 시각 (최근 5건) |
| 오프라인 | 지도만 인터넷 필요. 판정은 저장된 구역으로 동작 |

## 문서
- [docs/INSTALL.md](docs/INSTALL.md) 설치·사용
- [docs/SUPPORT_MATRIX.md](docs/SUPPORT_MATRIX.md) Android 버전별 지원
- [docs/RELEASE_SIGNING.md](docs/RELEASE_SIGNING.md) 서명 키와 GitHub Secrets
- [docs/TEST_CHECKLIST.md](docs/TEST_CHECKLIST.md) 검증 현황

## 빌드
GitHub에 올리면 `.github/workflows/build.yml`이 릴리스 APK를 빌드하고, 최종 Manifest에 testOnly가 없는지·버전·서명을 검사한 뒤 `CamGuard-v1.0.apk`를 Artifacts로 올린다.

## 코드 구성
| 파일 | 역할 |
|---|---|
| `MainActivity.kt` | 홈 / 구역 설정 / 시범 운용 |
| `WizardActivity.kt` | 초기 설정 마법사 |
| `GuardService.kt` | 백그라운드 감시 |
| `Judge.kt` | 히스테리시스·연속 판정 |
| `Geo.kt` | 구역 저장, 다각형 판정, 경계 거리, MGRS→위경도, 운용 기록 |
| `BootReceiver.kt` | 재부팅·업데이트 후 복구 |
| `Ui.kt` | 다크 테마 공용 부품 |

## 변경 사항 (v0.8 → v1.0)
- 실제 카메라 제어(Device Owner) 제거 → 표시 전용. testOnly 제거로 일반 설치 가능
- 버전 10/1.0, 릴리스 서명 구조, APK 자동 검증
- 설정 마법사, 홈 상태 표시, 비상 해제
- 히스테리시스 판정, GPS 손실·저정확도 처리, 재부팅·업데이트 복구

## 알려진 제한사항
- 실제 카메라는 막지 않는다 (표시 전용).
- 개발 환경에서 Android 빌드 서버에 접근할 수 없어 Kotlin 타입 검사만 했다(오류 0건). Gradle 빌드는 GitHub Actions에서 처음 확인된다. 실기기 테스트는 하지 못했다.
- 재부팅 후 자동 재개는 위치 '항상 허용'이 있어야 한다.
- 일부 제조사 절전 기능이 백그라운드 감시를 늦출 수 있다. 배터리 최적화 예외 설정을 권장한다.
- Esri 무키 지도 타일은 예고 없이 막힐 수 있다 (판정에는 영향 없음).
