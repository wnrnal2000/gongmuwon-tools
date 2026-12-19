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
