# 공무원 실무 도구함 (gongmuwon-tools)

`www/index.html`(공무원 여비·정산 도우미)을 Capacitor 6 Android 웹뷰 앱으로 감싼 프로젝트입니다.
GitHub Actions(`.github/workflows/build-apk.yml`)가 push 시마다 디버그 APK를 빌드해
`gongmuwon-tools-apk` 아티팩트로 업로드합니다.

- 앱 ID: `com.tipdam.gongmuwontools`
- 앱 이름: `공무원 실무 도구함`
- 웹 자산: `www/`
- 아이콘: `assets/icon.png` (512×512, `scripts/generate_icon.py`로 생성), `assets/icon_foreground.png`(적응형 아이콘 전경)
