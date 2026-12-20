# 공무원 실무 도구함 (gongmuwon-tools)

`www/index.html`(공무원 여비·정산 도우미)을 Capacitor 6 Android 웹뷰 앱으로 감싼 프로젝트입니다.

- 앱 ID: `com.tipdam.gongmuwontools`
- 앱 이름: `공무원 실무 도구함`
- 웹 자산: `www/`
- 아이콘: `assets/icon.png` (512×512, `scripts/generate_icon.py`로 생성), `assets/icon_foreground.png`(적응형 아이콘 전경)

## 빌드

GitHub Actions 워크플로우 `.github/workflows/build-apk.yml`은 push 또는 수동 실행(`workflow_dispatch`) 시
Capacitor Android 프로젝트를 생성하고 아이콘을 적용한 뒤 `./gradlew assembleDebug`로 디버그 APK를 빌드해
`gongmuwon-tools-apk` 아티팩트로 업로드합니다.

> 참고: 현재 커밋에는 `.github/workflows/build-apk.yml` 파일이 포함되어 있지 않습니다(workflow 쓰기 권한이 있는 계정/토큰으로 추가 필요).

## 온디바이스 영수증 OCR (v1.1)

영수증 PDF 도구에서 영수증 사진의 글자를 기기 안에서 읽어 금액·날짜·상호·항목을 자동으로 채웁니다.
Google ML Kit 한국어 텍스트 인식 번들 모델(`com.google.mlkit:text-recognition-korean:16.0.1`)을 사용하며
인터넷 연결 없이 동작하고 사진은 외부로 전송되지 않습니다. (브라우저/미니앱에서는 OCR UI가 숨겨지고 수동 입력으로 동작)

네이티브 OCR 소스는 `native/android/`에 그대로 보관합니다. Capacitor가 생성한 `android/` 프로젝트에 아래처럼 복사하면 됩니다.

- `native/android/app/src/main/java/com/tipdam/gongmuwontools/ReceiptOcrPlugin.java` → `android/app/src/main/java/com/tipdam/gongmuwontools/`
  - JS 브리지: `Capacitor.Plugins.ReceiptOcr.recognize({ dataUrl })` → `{ text }`
- `native/android/app/src/main/java/com/tipdam/gongmuwontools/MainActivity.java` → `android/app/src/main/java/com/tipdam/gongmuwontools/`
- `native/android/app/build.gradle` → `android/app/build.gradle` (`versionCode 2` / `versionName "1.1"`, ML Kit 의존성 추가)
