# v1.8.1 실제 HudView.onDraw 렌더 추출기

안경 앱 소스(`glasses/.../HudView.kt` · `HudState.kt`)와 `shared` 소스를 **그대로 컴파일**해,
`android.graphics.Canvas/Paint/Path/RectF/Typeface/Color`·`android.view.View/GestureDetector` 를
AWT 기반 소프트웨어 스텁(`src/android/...`)으로 바꿔치기해 JVM 에서 `HudView.onDraw()` 를 실행하고
480×640 PNG 로 저장한다.

- 대기 화면 `v1.8.1 · b14` 표기(구석 13px) · 자막+답장 · 내 말 발음 카드 · 소음 안내+버전 4장
- 모든 이미지에서 `HudView.onDraw()` 는 `super.onDraw(canvas)` 먼저 → `bgPaint` `drawRect` `#000000`(0xFF000000) 바탕,
  PNG 를 다시 읽어 테두리·모서리·배경 표본 픽셀이 RGB `#000000` 인지 자동 단언(아니면 실패 종료)
- `HudOverlapChecker.check(frame)` 겹침 0건 자동 단언
- 출력: `/workspace/downloads/balni_translator_v1_8_1/`

실행: `bash tools/hud_real_render_v181/render.sh` (실기기 adb 연결 0대 — 실제 안경 화면 캡처가 아니라 `HudView.onDraw` 코드가 그린 픽셀)
