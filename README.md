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

## 온디바이스 영수증 OCR (v1.1~v1.3)

영수증 PDF 도구에서 영수증 사진의 글자를 기기 안에서 읽어 금액·날짜·상호·항목을 자동으로 채웁니다.
Google ML Kit 한국어 텍스트 인식 번들 모델(`com.google.mlkit:text-recognition-korean:16.0.1`)을 사용하며
인터넷 연결 없이 동작하고 사진은 외부로 전송되지 않습니다. (브라우저/미니앱에서는 OCR UI가 숨겨지고 수동 입력으로 동작)

- v1.2 OCR 정확도 개선: OCR용 이미지를 최대 1800px·대비 보정(`contrast(1.25) brightness(1.04) grayscale(0.6)`) JPEG 0.92로 전송,
  `합게/함계→합계`, `금엑→금액`, 숫자 문맥 `O/o→0`, `l/I→1` 정규화, 괄호 우편번호 `(48746)`·주소 줄 숫자·전화/FAX·사업자번호·카드번호 마스킹 숫자를 금액 후보에서 제외
- v1.3 OCR 디버깅·정확도 개선:
  - OCR 전처리: 과한 필터를 걷어내고 원본 컬러 그대로 최대 변 2048px·JPEG 품질 0.94로 생성, 인식 후에도 고해상도 OCR 원본(`ocrDataUrl`)을 유지해 `🔍 영수증 자동 인식`을 다시 눌러도 640px 썸네일이 아닌 2048px 원본으로 재인식
  - 네이티브 줄 정렬: `ReceiptOcrPlugin.extractText`가 `TextBlock` 순서 대신 모든 `Text.Line`을 `boundingBox` 세로 중심(`centerY`)으로 정렬하고, 같은 가로줄(세로 거리 ≤ 줄 높이의 0.55배)의 왼쪽 열·오른쪽 열 라인을 `left` 순으로 공백 연결해 한 줄로 병합. `TextRecognizer`는 플러그인 필드로 지연 생성·재사용
  - 파서 디버그 로그: `rcParseReceiptText`가 원문 줄 수, 찾은 날짜, 제외된 주소/우편번호/전화/카드/사업자번호 줄, 금액 후보 상위 5개(점수·이유), 최종 선택 상호·항목을 `debugLog`로 생성하고 `#rcOcrResult`의 `details.rc-ocr-raw` 안에 표시
  - `📋 원문·로그 복사` 버튼: `navigator.clipboard`가 막힌 WebView에서는 선택 가능한 텍스트 영역(`#rcOcrCopyArea`)을 펼쳐 보여 주는 폴백 제공
  - 오타 보정 사전: `합게/함계/함께→합계`, `금엑/급액/글액→금액`, `총엑/송액/층액→총액`, `승인금엑/승인급액/숭인금액→승인금액`, `결제금엑/결제급액/결재금액→결제금액`, `부과세/부기세→부가세`, `공급가엑→공급가액`, `가맹점멍→가맹점명`, `사업자변호→사업자번호` 등 정확 사전 + 2~5글자 핵심 라벨 자모 유사도(한 글자 오타) 매칭은 금액 점수·라벨·업종 판별용 사본에만 적용해 실제 상호·본문은 덮어쓰지 않음. 적용된 보정은 디버그 로그에 표시

## 영수증 항목 순서·PDF 사진 배열 (v1.3)

- 영수증 목록(`#rcList`)의 각 항목에 `▲`/`▼` 순서 이동 버튼을 추가해 항목과 첨부 사진 순서를 위/아래로 바꿀 수 있습니다(첫 항목 `▲`·마지막 항목 `▼`는 비활성).
- `#receiptView`의 `영수증 PDF 사진 배열` 세그먼트(`#rcPdfLayoutSeg`)에서 `1장 크게 (1×1)` · `2장 나란히 (2×1)` · `2×2 (4장, 기본)`을 고릅니다.
  선택한 배열(cols×rows)에 맞춰 영수증 사진을 잘림 없는 `contain` 비율로 배치하고, 한 페이지에 다 안 들어가면 다음 A4 페이지로 이어지는 다페이지 PDF(`buildPdfBlobFromJpegs`)로 저장·공유합니다.

## 네이티브 파일 저장·공유·인쇄 (v1.4)

Capacitor Android WebView에서는 웹용 `<a download="blob:...">`, `navigator.share({ files })`, `window.print()`가 동작하지 않아,
`FileExportPlugin`(`@CapacitorPlugin(name = "FileExport")`, `MainActivity`에 등록)이 PDF·PNG 내보내기를 네이티브로 처리합니다.

- `saveFile({ dataUrl | base64, filename, mimeType })` → `{ ok, displayName, uri }`
  - API 29+: `MediaStore.Downloads`(PDF 등) / `MediaStore.Images.Media`(PNG·JPG, `Pictures/공무원실무도구함`)
  - API 28 이하: `Environment.getExternalStoragePublicDirectory(DIRECTORY_DOWNLOADS)` (`WRITE_EXTERNAL_STORAGE`, maxSdkVersion 28)
- `shareFile({ dataUrl, filename, mimeType, title })`: `cacheDir/shared_exports/` 임시 파일 + `FileProvider`(`.fileprovider`, `res/xml/file_paths.xml`) URI로 `ACTION_SEND` chooser
- `printPdf({ dataUrl, title })`: `PrintManager` + 커스텀 `PrintDocumentAdapter`로 다페이지 PDF를 시스템 인쇄 스풀러에 전달(다페이지 인쇄·PDF 저장), `printImage`도 제공
- JS(`www/index.html`) 공용 함수 `exportBlobOrDataUrl`/`fileExportPlugin`: `#pdfBackdrop` 모달의 `PDF 저장`·`이미지 저장`(전 페이지 PNG)·`공유하기`·`인쇄`와 가린 사진 저장(`pmSave`)이 네이티브 브리지를 타고, 일반 웹/미니앱에서는 기존 blob 다운로드·`navigator.share`·`window.print()` 폴백을 탑니다.
- 모달 미리보기(`#pdfPreviewWrap`)는 모든 페이지를 순서대로 스크롤해 보여주며 2페이지 이상이면 각 페이지에 `i / N 페이지` 뱃지를 표시합니다.
- 영수증 정산서 v1.4: 2페이지부터는 집계표·헤더 없이 한 줄 페이지 헤더(`첨부 영수증 사진 · 2/2`) + 사진만 크게. `#receiptView`의 `첫 페이지에 영수증 집계표 포함`(`#rcIncludeSummary`, 기본 체크)을 끄면 1페이지부터 집계표 없이 사진만 배열대로 배치합니다.
- 대표 상호명 OCR 후처리: 첫 1~4줄 안에 `TRADERs/트레이더스`, `이마트`, `코스트코`, `롯데마트`, `홈플러스`, `스타벅스`, `투썸플레이스`, `메가커피`, `컴포즈`, `다이소`, `올리브영`, `GS25`, `CU`, `세븐일레븐`, `코레일/한국철도`, `SRT`, `카카오T`, `하이패스`, `유니클로` 등이 보이면 뒤에 뭉개져 붙은 외계어를 쳐내고 대표 상호명으로 정리합니다(예: `TRADERs 그06550킨on 50` → `트레이더스`).
- 버전: v1.4 (`versionCode 5`)

## 카메라 촬영 (v1.2)

영수증 PDF · 개인정보 가림(사진) · 현장 사진대지 화면에 `📷 카메라 촬영` 버튼(`<input type="file" accept="image/*" capture="environment">`)을 추가해
기존 사진 선택 핸들러(썸네일 추가·OCR 자동 인식·모자이크·사진대지 2×2)를 그대로 탑니다.
Android WebView가 시스템 카메라를 호출하도록 `android/app/src/main/AndroidManifest.xml`에 `CAMERA` 권한과 `IMAGE_CAPTURE` `<queries>`를 선언합니다.

네이티브 소스는 `native/android/`에 그대로 보관합니다. Capacitor가 생성한 `android/` 프로젝트에 아래처럼 복사하면 됩니다.

- `native/android/app/src/main/java/com/tipdam/gongmuwontools/ReceiptOcrPlugin.java` → `android/app/src/main/java/com/tipdam/gongmuwontools/`
  - JS 브리지: `Capacitor.Plugins.ReceiptOcr.recognize({ dataUrl })` → `{ text }`
- `native/android/app/src/main/java/com/tipdam/gongmuwontools/FileExportPlugin.java` → `android/app/src/main/java/com/tipdam/gongmuwontools/`
  - JS 브리지: `Capacitor.Plugins.FileExport.saveFile/shareFile/printPdf/printImage`
- `native/android/app/src/main/java/com/tipdam/gongmuwontools/MainActivity.java` → `android/app/src/main/java/com/tipdam/gongmuwontools/` (`ReceiptOcrPlugin`·`FileExportPlugin` 등록)
- `native/android/app/src/main/AndroidManifest.xml` → `android/app/src/main/AndroidManifest.xml` (`CAMERA` 권한·`IMAGE_CAPTURE` `<queries>`, `WRITE_EXTERNAL_STORAGE` maxSdkVersion 28, `FileProvider`)
- `native/android/app/src/main/res/xml/file_paths.xml` → `android/app/src/main/res/xml/file_paths.xml` (`cache-path` 포함)
- `native/android/app/build.gradle` → `android/app/build.gradle` (`versionCode 5` / `versionName "1.4"`, ML Kit 의존성 추가)
