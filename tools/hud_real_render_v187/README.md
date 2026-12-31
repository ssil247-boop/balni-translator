# v1.8.5 실제 HudView.onDraw 렌더 추출기

안경 앱 소스(`glasses/.../HudView.kt` · `HudState.kt`)와 `shared` 소스를 **그대로 컴파일**해,
`android.graphics.Canvas/Paint/Path/RectF/Typeface/Color`·`android.view.View/GestureDetector` 를
AWT 기반 소프트웨어 스텁(`src/android/...`)으로 바꿔치기해 JVM 에서 `HudView.onDraw()` 를 실행하고
480×640 PNG 로 저장한다.

- v1.8.5 변경: 대기 화면 버전 라벨 **`v1.8.5 · b18`**(`SubtitleWaitingPolicy.versionLabel("1.8.5", 18)`) — 안경은 `bgPaint` 원복(D3)·`setFormat` 제거(D4)·주기 갱신 기본 꺼짐(D5)·수면 밝기 0.02 제거(H1), HUD 레이아웃 자체는 변경 없음.
- 대기 화면 `v1.8.5 · b18` 표기(구석 13px) · 자막+답장 · 내 말 발음 카드 · 소음 안내+버전 4장
- 모든 이미지에서 `HudView.onDraw()` 는 `super.onDraw(canvas)` 먼저 → `bgPaint` `drawRect` `#000000`(0xFF000000) 바탕,
  PNG 를 다시 읽어 다음을 숫자로 출력하고 0 이 아니면 실패 종료한다:
  - `pureBlack` · `lit` 픽셀 수와 비율, `alphaLt255`(반투명 픽셀) `= 0`
  - `strayLitPixels`(글자·박스·선·말풍선 영역 바깥의 비검정 픽셀) `= 0`, `badBackgroundPixels` `= 0`
  - 전체 RGB 히스토그램 상위 8색, 저휘도 녹색(`G<0x60`) 픽셀 수, `litG` 범위
- `HudOverlapChecker.check(frame)` 겹침 0건 자동 단언
- 출력: `/workspace/downloads/balni_translator_v1_8_5/`

실행: `bash tools/hud_real_render_v185/render.sh` (실기기 adb 연결 0대 — 실제 안경 화면 캡처가 아니라 `HudView.onDraw` 코드가 그린 픽셀)
