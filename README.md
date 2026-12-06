# CamGuard: 부대 진입 시 카메라 자동 차단 시제품

원주시 단구동 통일아파트를 "부대"로 가정한다.
중심(37.334146, 127.957447)에서 반경 150m 안에 들어가면 카메라를 차단하고, 나가면 해제한다.

## 1. 에뮬레이터 준비
1. Android Studio > File > Open > 이 폴더 선택 (Gradle 동기화 대기)
2. Device Manager > 새 기기 생성: Pixel 계열, 시스템 이미지는 **"Google Play"가 붙은 API 34 또는 35**
   (지오펜스는 Google Play 서비스가 있어야 동작)
3. 에뮬레이터를 켠 뒤 **구글 계정에 로그인하지 않는다** (Device Owner 등록 조건)

## 2. 설치 + Device Owner 등록
```
# Android Studio의 Run 버튼으로 설치하거나:
adb install -t app/build/outputs/apk/debug/app-debug.apk

adb shell dpm set-device-owner com.example.camguard/.AdminReceiver
```
"Success: Device owner set" 이 나오면 성공.

## 3. 테스트 순서
1. 앱 실행 → "1. 위치 권한 요청" → 허용
2. 다시 "1. 위치 권한 요청" → 설정 화면에서 **"항상 허용"** 선택
3. "2. 부대 영역 등록"
4. 에뮬레이터 옆 `...` (Extended controls) > Location
   - 트랙 위치에 핀 → **Set Location** → 1~2분 내 "부대 진입: 카메라 차단" 토스트
   - 멀리 떨어진 위치로 Set Location → "부대 이탈: 카메라 허용"
5. 차단 상태에서 카메라 앱을 열어 실제로 막혔는지 확인

> 위치를 바꿔도 반응이 없으면 에뮬레이터에서 구글 지도를 한 번 열어 위치 갱신을 깨운다.

## 4. 해제 방법 (안전장치 2개)
- 앱의 "관리자 해제" 버튼
- 또는 `adb shell dpm remove-active-admin com.example.camguard/.AdminReceiver`
그다음 앱을 일반 앱처럼 삭제할 수 있다.

## 알려진 한계 (시제품 범위 밖)
- 폰을 재부팅하면 지오펜스 등록이 지워진다 → 앱에서 "부대 영역 등록"을 다시 눌러야 함
- 지오펜스 감지는 수십 초~수 분 지연될 수 있다
- 마이크 차단 없음 (카메라만)


## GitHub Actions APK 빌드
압축파일 안의 `camguard/` 디렉터리 **내용 전체를 저장소 최상위**에 업로드한다 (`gradlew`, `app/`, `.github/`가 루트에 있어야 함). GitHub Actions의 **Build CamGuard APK** 실행이 완료되면, Run 페이지 하단 Artifacts에서 `camguard-debug-apk`를 다운로드하고 ZIP을 해제한다. 디버그 APK는 테스트 용도이다.
