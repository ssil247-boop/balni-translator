# v1.8.8 실제 HudView.onDraw 렌더 추출기

안경 앱 소스(`glasses/.../HudView.kt` · `HudState.kt`)와 `shared` 소스를 **그대로 컴파일**해,
`android.graphics.Canvas/Paint/Path/RectF/Typeface/Color`·`android.view.View/GestureDetector` 를
AWT 기반 소프트웨어 스텁(`src/android/...`)으로 바꿔치기해 JVM 에서 `HudView.onDraw()` 를 실행하고
480×640 PNG 로 저장한다.

- v1.8.8 변경: 안경 표시 코드 변경 없음(녹색 사각형 추측 수정 금지 · 진단 모드 기본 off 유지).
  대기 화면 버전 라벨 **`v1.8.8 · b21`**(`SubtitleWaitingPolicy.versionLabel("1.8.8", 21)`).
- PNG 를 다시 읽어 다음을 숫자로 출력하고 0 이 아니면 실패 종료한다:
  - `pureBlack` · `lit` 픽셀 수와 비율, `alphaLt255`(반투명 픽셀) `= 0`
  - `strayLitPixels`(글자·박스·선·말풍선 영역 바깥의 비검정 픽셀) `= 0`, `badBackgroundPixels` `= 0`
  - 전체 RGB 히스토그램 상위 8색, 저휘도 녹색(`G<0x60`) 픽셀 수, `litG` 범위
- `HudOverlapChecker.check(frame)` 겹침 0건 자동 단언
- 출력: `/workspace/downloads/balni_translator_v1_8_8/hud_v1_8_8_waiting_version.png`

실행: `bash tools/hud_real_render_v188/render.sh` (실기기 adb 연결 0대 — 실제 안경 화면 캡처가 아니라 `HudView.onDraw` 코드가 그린 픽셀)
