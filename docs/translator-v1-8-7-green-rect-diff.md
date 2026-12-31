# v1.8.7 `GLASSES-GREEN-RECT-DEEP-DIFF-01` — 안경 녹색 사각형: Balni 내비 대비 실제 코드 대조

> 대조 대상: `work/rokid-maps`(Balni 내비 v0.91 · glasses debug APK) ↔ `work/balni-translator` v1.8.6 release APK (v1.8.7 작업 기준).
> 실기기 확인: v1.8.6 **release** 와 **debug A/B** 둘 다 어두운 TV 앞 480×640 옅은 녹색 사각형 재현 · 같은 조건 `Balni 내비`는 현상 없음(발니님 2026-12-31 09:34~09:37).
> 따라서 D8(debuggable/baseline.prof/dex)·D10(지연 초기화)·D2(밝기 폴백 곡선)는 **배제 완료** — 추측성 자잘한 수정은 하지 않는다.

## 1. 컴파일 산출물 대조 (aapt2 dump xmltree / dump resources)

| 항목 | Balni 내비 `com.rokid.hud.glasses` | Balni 통역 `com.balni.translator.glasses` | 일치 |
| --- | --- | --- | --- |
| `uses-sdk` min / target | 28 / 36 | 28 / 36 | ✅ |
| `<application>` theme / allowBackup / supportsRtl / extractNativeLibs | `@0x7f0d010a` / false / true / false | `@0x7f0d010a` / false / true / false | ✅ |
| `HudActivity` theme | `@0x7f0d010b` | `@0x7f0d010b` | ✅ |
| `HudActivity` `launchMode` / `screenOrientation` / `configChanges` | 2 / 5(`nosensor`) / `0x4a0` | 2 / 5(`nosensor`) / `0x4a0` | ✅ |
| `Theme.*` (0x7f0d010a) | `windowBackground=#000000` · `colorBackground=#000000` | 동일 | ✅ |
| `Theme.*.Fullscreen` (0x7f0d010b) | `windowFullscreen=true` · `windowContentOverlay=@null` | 동일 | ✅ |
| `activity_hud.xml` | `FrameLayout #000000` + `HudView` match_parent | 동일(클래스명만 다름) | ✅ |

- 내비만 있는 것: `HudWakeService`·`BtStandbyService`·`BootReceiver`·`networkSecurityConfig`·`fullBackupContent`·`dataExtractionRules` — 모두 화면 그리기와 무관.
- 내비 debug APK 의 `debuggable=true` 는 v1.8.6 에서 이미 A/B 로 배제됨.

## 2. `HudActivity` 대조

| 항목 | 내비 | 통역 | 일치 |
| --- | --- | --- | --- |
| 초기화 순서 | `setContentView` → `goFullscreen()` → `applyWakeFlags` → findViewById → `decorView.post { runDeferredInit() }` | 동일 | ✅ |
| `goFullscreen()` | `FLAG_KEEP_SCREEN_ON` + API30 `hide(statusBars|navigationBars)` + 레거시 `systemUiVisibility` 6플래그 | 동일 | ✅ |
| `applyWakeFlags` | `setShowWhenLocked(true)` · `setTurnScreenOn(true)` + `FLAG_SHOW_WHEN_LOCKED|TURN_SCREEN_ON|KEEP_SCREEN_ON` | 동일 | ✅ |
| 밝기 | `Settings.System.SCREEN_BRIGHTNESS` 실시간 ContentObserver 연동 · `window.attributes.screenBrightness = 시스템 비율` · 못 읽을 때만 주야간 곡선(1.0 / 0.40) | 동일 기본 경로 · 못 읽을 때 내비 곡선 1.0/0.40(`GlassesBrightnessCurveV186`) · 저전력 0.2/야외 1.0 프리셋만 추가 | ✅(기본 동일) |
| 수면 밝기 하강 | 없음 | 없음(v1.8.5 H1 제거) | ✅ |
| `window.setFormat` / `setBackgroundDrawable` / `decorView.setBackgroundColor` | 없음 | 없음 | ✅ |
| `setLayerType` / `wareAccelerated` 지정 | 없음(기본 HW 가속) | 없음(기본 HW 가속) | ✅ |
| `onStart` | `HudWakeController.applyWakeFlags(this)` 재적용 | `applyWakeFlags` 재적용은 onCreate 에서만(창 플래그는 Activity 수명 동안 유지) | △ 미세 |
| `textAlpha` | 기본 1f 로 강제 | 해당 필드 없음(모든 색 alpha 0xFF/0xCC/0x99 고정) | △ 미세 |

## 3. `HudView` 대조

| 항목 | 내비 | 통역 | 일치 |
| --- | --- | --- | --- |
| `onDraw` 시작 | `super.onDraw(canvas)` → `canvas.drawRect(0,0,w,h,bgPaint)` | 동일 | ✅ |
| `bgPaint` | `Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }` | 동일(antialias/dither/xfermode 없음) | ✅ |
| 뷰 배경 | `setBackgroundColor` 없음 · 레이아웃 FrameLayout `#000000` | 동일 | ✅ |
| 그리기 API | `drawBitmap`(타일) + `drawRect/Line/Text/Path/Arc/Circle/RoundRect` | `drawRect/Line/Text/Path/Arc/Circle/RoundRect` 만(비트맵 0) | ❌ **차이 D14** |
| 발광 면적(콘텐츠 밀도) | 지도 타일·속도판·표지판·상태바로 넓음 | 대기 화면 2.34% 발광(97.66% 검정), 자막 7~8% | ❌ **차이 D16** |
| 프레임 캐시 | 없음(매 onDraw 계산) | `frameCache`(상태 동일 시 재계산 생략, invalidate 시 무효화) | △ 무관 |

## 4. 결론 · 다음 확인 (추측 수정 금지)

1. **View/Window 구동 방식은 컴파일 산출물·테마·레이아웃·Activity 호출 순서까지 1:1 동일**하다. 남은 실제 코드 차이는 ⓐ `drawBitmap` 경로 유/무(D14) ⓑ 콘텐츠 밀도(D16) 두 가지다.
2. 이 둘은 실기기에서만 가를 수 있어, v1.8.7 에 **원인 비교용 진단 모드 3종**(설정 → 실시간 동시통역 카드 · 기본 끄기 · 상태 메시지 `diag`)을 추가했다.
   - `진단 줄`(`info`): 안경 화면 위에 실제 런타임 값 `br=창밝기/목표 f=0xflags lt=layerType fmt=format hw=0/1 WxH` — 내비와 같은 순간의 값을 비교하기 위한 것.
   - `검정 비트맵`(`bitmap`): 내비처럼 `Canvas.drawBitmap(1×1 검정 비트맵 → 화면 전체)`을 먼저 그린 뒤 통역 화면을 그린다(D14 A/B).
   - `밝은 패턴`(`dense`): 화면 약 45% 를 밝은 녹색 바로 채운 패턴(D16 A/B).
3. **판별 기준**: `검정 비트맵` 에서만 녹색이 사라지면 → 비트맵 그리기 경로(D14) / `밝은 패턴` 에서만 사라지면 → 패널 구동·자동노출 등 콘텐츠 밀도(D16) / 둘 다 그대로면 → 앱 코드 밖(안경 펌웨어·광학) 원인.
4. 실기기 어두운 TV 앞에서 검증되기 전까지 본 항목은 **해결 완료로 표기하지 않는다**(adb 연결 0대).

## 5. v1.8.7 실기기 진단 결과 (2026-12-31 10:41~10:43 · 발니님 제보)

> v1.8.7 `HudDiagV187` 진단 모드 3종을 실기기(어두운 TV 앞)에서 확인한 **실측 사실**만 기록한다. 추측 수정 없음.

| 확인 항목 | 실기기 결과 |
| --- | --- |
| 진단 줄(`info`) | **`Br0.07/0.07 f 0`** — 창 밝기 0.07 · 목표 0.07 · flags 0 |
| `검정 비트맵`(D14 A/B · 내비와 같은 `drawBitmap` 경로) | **녹색 배경 지글지글 그대로 재현** → D14 **배제** |
| `밝은 패턴`(D16 A/B · 화면 45% 밝은 녹색) | **녹색 배경 지글지글 그대로 재현** → D16 **배제** |
| 안경 밝기 **100%** | 녹색 배경 **그대로 유지** → 밝기(0.07~1.0) **배제** |

- **배제 완료 목록**: `minSdk/targetSdk` · 테마 · 레이아웃 · `onDraw` · `drawBitmap`(D14) · 발광 밀도(D16) · `debug/release`(D8) · 지연 초기화(D10) · 밝기(0.07~1.0 · D2) · 수면 밝기 `0.02`(H1) · `PorterDuff SRC` · `OPAQUE` · `700ms` 주기 갱신(D5).
- **남은 차이(앱 코드 밖 포함)**: `Balni 내비` 와의 **패키지명(`com.balni.translator.glasses` vs `com.rokid.hud.glasses`)·시스템 화이트리스트/펌웨어 처리 차이**, 그리고 실제 기기 `adb` 연결 시 `dumpsys window` · `SurfaceFlinger` 1:1 비교.
- **v1.8.8 처리**: 추측 수정 없음. 진단 모드(`HudDiagV187` · 기본 `off`)는 그대로 유지 — 평소 화면 경로 변경 0.
- **해결 표기 금지**: 실기기 육안 확인 전까지 미해결 상태로 둔다(adb 연결 0대).
