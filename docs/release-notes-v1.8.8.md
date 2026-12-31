> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=21
VERSION_NAME=1.8.8

# Balni 양방향 통역 v1.8.8 (versionCode 21) — 정지→재시작 시 자동 감지 언어 유지(스페인어 등) · 배속 1.35× 고정·1.5/1.65× (씹힘 주의) · 안경 녹색 사각형 실측 기록

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종)** 양방향 통역을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.8.8 업데이트입니다.
기존 v1.8.7 과 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 실기기 v1.8.7 확인 **`"듣던중에는 상대언어 스페인어 떴었어. 그런데 통역정지후 내가 말하니 일본어로 변경됐구"` · `"1.65× 뭉개짐 · 1.5×도 말이 좀 씹힘 → 1.35가 좋겠어"` · 안경 녹색 사각형 진단 결과(`Br0.07/0.07 f 0` · 검정 비트맵 · 밝은 패턴 · 밝기 100% 모두 재현)** 을 반영했습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.8.8.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 21, versionName 1.8.8 (**19,955,583 bytes · 19.0MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.8.8.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 21, versionName 1.8.8 (**6,864,200 bytes · 6.55MB** · 비축소 · 내비와 동일) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.8.8.apk` — `2f66468391563e0b6c23640834091f7364c946d8b14b8cc79e4e90a536b25c63`
- `BalniTranslator-Glasses-v1.8.8.apk` — `d3c6bbcf5f4300671512176ee4d70d5eef890810c0c1d6fc753c1dc956f08a10`
- 서명: 기존 v1.0~v1.8.7 과 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 직링크
  - 폰 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.8/BalniTranslator-Phone-v1.8.8.apk`
  - 안경 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.8/BalniTranslator-Glasses-v1.8.8.apk`
  - 최신(apk-latest): `…/releases/download/apk-latest/BalniTranslator-Phone-v1.8.8.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.8.apk`

---

## 🔁 ① `v1.8.8-KEEP-AUTODETECT-ACROSS-RESTART-01` (P0 · 정지→재시작 시 자동 감지 언어 유지)
- **원인(확정 1줄 버그)**: `TranslatorRuntime.startSession()` 의 `autoDetectedLang = ""` 한 줄이, 통역 정지 → 다시 시작 때 방금 `LiveAutoLangV187` 이 잡은 스페인어(`es`)를 지워 내 말이 기본값 `ja` 로 돌아갔다.
- **수정**: `AutoDetectRestartV188.carried(prefs.autoLangMode, autoDetectedLang)` — **자동 감지 모드면 감지 언어를 그대로 유지**하고, 사용자가 대상 언어를 직접 바꾸거나 자동 감지 모드를 끌 때(`onTargetLangChanged`)만 리셋한다. `stopSession()` 은 감지 언어를 건드리지 않는다.
- 재시작 뒤 `me` 턴은 `activeTargetLang()`(예 `es`) → `syncLiveTargetWithTurn` → `targetForTurn("me", "es")` 로 새 `setup` 재연결(기존 v1.8.5/v1.8.7 경로 유지).
- **보강**: 듣는 중(`final = false`)에도 판별이 애매하면(`needsRefine`) 12자 이상일 때 경량 언어 판별을 1회 보조 호출한다 — `LiveAutoRefineV188` (10자 이상 늘거나 5초 쿨다운일 때만 다시 호출, 같은 조각 반복 방지).

## 🔇 ② `v1.8.8-SPEECH-RATE-DEFAULT-135-01` (P1 · 배속 기본 1.35× 고정 + 1.5×/1.65× 주의 표시)
- 발니님 실기기 확인: `1.65×` 뭉개짐 · `1.5×`도 말이 좀 씹힘 → **1.35× 확정**.
- `LiveSpeechRatePolicy` 기본값 `1.35×` 유지·고정. 값 자체는 그대로 두어 기존 저장값 `1.5×`/`1.65×` 도 정상 동작합니다.
- 설정 라벨: `1.5× (씹힘 주의)` · `1.65× (씹힘 주의)` (`SpeechRateHintV188`), 안내 문구도 "기본 1.35× 고정 — 1.5×·1.65× 는 말이 씹힐 수 있어 (씹힘 주의)" 로 갱신.

## 🟩 ③ `v1.8.8-GLASSES-GREEN-RECT-FW-LEVEL-01` (P0 · 안경 녹색 사각형 — 실측 기록만, 추측 수정 금지)
- 실기기 v1.8.7 진단 결과를 [docs/translator-v1-8-7-green-rect-diff.md](translator-v1-8-7-green-rect-diff.md) 에 기록: 진단 줄 **`Br0.07/0.07 f 0`**, **`검정 비트맵`(D14) · `밝은 패턴`(D16) 둘 다 녹색 배경 재현**, **밝기 100% 로 올려도 그대로**.
- 배제 완료: `minSdk/targetSdk` · 테마 · 레이아웃 · `onDraw` · `drawBitmap`(D14) · 발광 밀도(D16) · `debug/release` · 지연 초기화 · 밝기(0.07~1.0) · 수면 밝기 `0.02` · `PorterDuff SRC` · `OPAQUE` · `700ms`.
- 남은 차이: `Balni 내비` 와의 패키지명·시스템 화이트리스트/펌웨어 처리 차이, 실제 기기 `adb` 연결 시 `dumpsys window`·`SurfaceFlinger` 1:1 비교.
- **추측 수정 없음** — 진단 모드(`HudDiagV187`, 기본 `off`) 그대로 유지. **실기기 육안 확인 전까지 해결 표기 안 함.**

---

## 검증
- **JVM 테스트**: **554건(debug) / 554건(release) = 1,108건 0 fail** — 기준선 543×2=1,086 + 신규 11건×2(`V188SharedFeatureTest` 4 · `V188PhoneAuditTest` 5 · `V188GlassesTest` 2). 기존 계약 갱신(의도적): 버전 핀 21/1.8.8 · User-Agent `BalniTranslator/1.8.8` · V187 보강 호출 단언 1건.
- **HUD 겹침**: `HudOverlapChecker` 겹침 **0건** · 실제 `HudView.onDraw` 렌더 PNG `/workspace/downloads/balni_translator_v1_8_8/hud_v1_8_8_waiting_version.png` — 대기 순검정 300,006/307,200(97.66%) · `v1.8.8 · b21` 표기 · alpha<255 0 · 콘텐츠 바깥 비검정 0 · `badBackgroundPixels=0`.
- **APK**: 폰 19,955,583B `2f664683…36b25c63` (R8 축소) · 안경 6,864,200B `d3c6bbcf…56f08a10` (비축소) — `aapt2 badging` 둘 다 `versionCode 21` / `versionName 1.8.8`(안경 minSdk 28, 폰 29), apksigner 인증서 SHA-256 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` 동일 · Verify OK(v2) · dex 에 `AutoDetectRestartV188`·`LiveAutoRefineV188`·`SpeechRateHintV188`·`BalniTranslator/1.8.8` 포함(1.8.7 문자열 0).
- **원격**: GitHub Release `v1.8.8`(Latest) + `apk-latest` 자산 교체 — 4직링크(`v1.8.8`·`apk-latest` × 폰·안경) HTTP 200 · SHA-256 · `cmp` 4/4 일치.
- **동료 검토 이슈**: https://github.com/ssil247-boop/balni-translator/issues/1#issuecomment-8241324367 (v1.8.8 체크리스트)

## 실기기 미확인 (adb 연결 0대 · 이 환경에 Live API 키 없음)
- 스페인어 등 상대 언어 감지 → 통역 정지 → 재시작 → 내 말(`me`) 턴에서 감지 언어(`es`) 그대로 유지되는지.
- 듣는 중 보조 판별(12자 이상·성장/쿨다운 가드)이 실제 `inputTranscription` 조각에서 도는지.
- 설정 칩 `1.5× (씹힘 주의)`·`1.65× (씹힘 주의)` 표시와 1.35× 기본값 체감.
- **안경 녹색 사각형**: 실기기 육안 확인 전까지 미해결(다음: `adb` 연결 시 `dumpsys window`·`SurfaceFlinger` 1:1 비교).
