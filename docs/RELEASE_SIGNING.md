# 릴리스 서명 키 · GitHub Secrets

APK 업데이트가 덮어쓰기로 설치되려면 매번 **같은 키**로 서명해야 한다. 키는 저장소에 넣지 않고 GitHub Secrets에만 둔다.

## 등록할 Secrets (저장소 > Settings > Secrets and variables > Actions)
| 이름 | 값 |
|---|---|
| `KEYSTORE_BASE64` | release.jks 파일을 base64로 바꾼 문자열 |
| `KEYSTORE_PASSWORD` | 키스토어 비밀번호 |
| `KEY_ALIAS` | 키 별칭 (예: camguard) |
| `KEY_PASSWORD` | 키 비밀번호 |

Secrets가 없으면 빌드는 디버그 키로 서명하고 경고를 남긴다. (설치는 되지만 다음 빌드와 서명이 달라질 수 있음)

## 키를 직접 만들 때 (JDK 필요)
```
keytool -genkeypair -keystore release.jks -storetype PKCS12 -alias camguard -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks > KEYSTORE_BASE64.txt      # 윈도우: certutil -encode release.jks tmp.txt (머리·꼬리 줄 제거)
```
키 파일과 비밀번호를 잃어버리면 같은 패키지로 업데이트할 수 없다. 별도로 백업한다.
