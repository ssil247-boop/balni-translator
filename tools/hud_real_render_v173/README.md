# v1.7.3 실제 HudView.onDraw 렌더 추출기

안경 앱 소스(`glasses/.../HudView.kt` · `HudState.kt`)와 `shared` 소스를 **그대로 컴파일**해,
`android.graphics.Canvas/Paint/Path/RectF/Typeface/Color`·`android.view.View/GestureDetector` 를
AWT 기반 소프트웨어 스텁(`src/android/...`)으로 바꿔치기해 JVM 에서 `HudView.onDraw()` 를 실행하고
480×640 PNG 로 저장한다.

- `HudView.draw(canvas)` → `setBackgroundColor(Color.BLACK)` 로 칠한 뷰 바탕 + `onDraw()` 첫 줄 `canvas.drawColor(Color.BLACK)` → 순수 `#000000`(0xFF000000) 바탕 확인
- `HudOverlapChecker.check(frame)` 결과 겹침 0건을 함께 확인
- 출력: `/workspace/downloads/balni_v1_7_3/hud_v1_7_3_other_reply.png` · `hud_v1_7_3_mine_pron.png`

실행: `bash tools/hud_real_render_v173/render.sh` (실기기 adb 연결 0대 — 실제 안경 화면 캡처가 아니라 `HudView.onDraw` 코드가 그린 픽셀)
