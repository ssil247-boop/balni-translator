> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=11
VERSION_NAME=1.7.3

# Balni 양방향 통역 v1.7.3 (versionCode 11)

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종 — en-GB · en-AU · es-419 · pt-BR) 양방향 통역**을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.7.3 업데이트입니다.
기존 v1.7.2 와 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 발니님 실기기 제보 3건(안경 HUD 옅은 녹색 잔광 · 연속 발화 중 답변힌트 · 태블릿 스피커 음성이 중간부터 안 들림)만 정확히 반영했습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.7.3.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 11, versionName 1.7.3 (**19,789,463 bytes · 18.9MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.7.3.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 11, versionName 1.7.3 (**1,480,405 bytes · 1.41MB** · R8 축소) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.7.3.apk` — `13a73de6961fc771e10ab2676f4585fff5d0d0a156738b6975abb53d4f10a901`
- `BalniTranslator-Glasses-v1.7.3.apk` — `8d0a847771c80d89d7cf90fbe21974c44314f49406529b9bcc6ca748777f613b`
- 서명: 기존 v1.0~v1.7.2 와 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.

## P0 — 실기기 제보 2건 + P1 1건

### ⬛ 1. 안경앱 배경 옅은 녹색 잔광 차단 — `#000000` 순수 검정 바탕 강제 원복 (`v1.7.3-HUD-FORCE-PURE-BLACK-01`)
- **증상**: v1.7 에서 HUD 바탕을 완전 투명으로 바꾼 뒤 안경 화면이 옅은 녹색으로 번져 보였습니다.
- **원인**: v1.7(`f22d909`)에서 `HudView` 바탕·`activity_hud.xml` 루트를 `Color.TRANSPARENT`/`@android:color/transparent` 로 바꿨습니다. 단색 녹색 MicroLED 안경에서 RGB `#000000`(LED OFF)은 사람 눈에 **완전 투명**하게 보이지만, Android `Color.TRANSPARENT` 는 OS·합성 레이어가 비쳐 옅은 녹색 잔광을 만듭니다.
- **수정**:
  - `themes.xml` — `windowBackground`·`colorBackground`·`statusBarColor`·`navigationBarColor` 를 리터럴 **`#000000`** 으로, `windowIsTranslucent` **`false`** 추가(반투명 창 차단).
  - `activity_hud.xml` — 루트 `android:background="#000000"`.
  - `HudView.kt` — `init` 에서 `setBackgroundColor(Color.BLACK)`, `onDraw()` **첫 줄**에서 `canvas.drawColor(Color.BLACK)` 로 전체 화면을 불투명 순수 검정(`0xFF000000`)으로 채운 뒤 글자·아이콘·테두리만 그림.
  - `HudLayoutEngine.kt` — `HudFrame.background` 기본값을 `0xFF000000`(불투명 순수 검정)으로 원복.
  - 채움 박스 0·1px 테두리·틀은 그대로 유지.
- **점검(R8·EcoMode)**:
  - 릴리스 R8 `isMinifyEnabled = true`·`isShrinkResources = true` 는 그대로 유지. 실제 축소된 안경 APK 리소스 테이블에서 `layout/activity_hud`·`style/Theme.BalniTranslatorGlasses` 가 보존되고 컴파일된 레이아웃 루트 배경이 `#ff000000`, 테마 `windowBackground`/`colorBackground` 가 `#ff000000`·`windowIsTranslucent=false` 인 것을 확인했습니다.
  - `EcoModePolicy` 밝기 값(`0.5f` 절전 · `1.0f` 야외 · `0.02f` 슬립 · `0.2f` 저전력)은 **그대로** 두었습니다. 이 값은 창 밝기(`screenBrightness`) 속성만 바꾸며 색·레이어를 칠하지 않습니다 — 바탕이 불투명 `#000000` 이라 합성 레이어 비침 없음.
- **검증**: 단위 테스트로 `HudView.onDraw` 첫 그리기 문장이 `canvas.drawColor(Color.BLACK)` 인지, 테마·레이아웃이 리터럴 `#000000`·`windowIsTranslucent=false` 인지, `HudFrame.background == 0xFF000000`, `HudOverlapChecker` 겹침 **0건**을 확인. 실제 `HudView.onDraw` 코드를 컴파일해 JVM 소프트웨어 Canvas 로 렌더한 PNG 2장을 추출(`hud_v1_7_3_other_reply.png` · `hud_v1_7_3_mine_pron.png`) — 모서리 픽셀·상단 좌측 ARGB 모두 `0xFF000000`, 비검정 픽셀은 글자·아이콘 부분만.

### ⏸ 2. 상대방 연속 발화 중 실시간 한국어 번역만 이어가고, 말이 끝난 뒤에만 답변힌트 (`v1.7.3-CONTINUOUS-TRANSLATE-DEFER-REPLY-01`)
- **증상**: 상대가 길게 이어 말하는 중간에도 답변힌트(`REPLY_WAIT`)가 바로 떠 10초 대기로 넘어가고, 실시간 번역 흐름이 끊겼습니다.
- **원인**: `TranslatorRuntime.kt` `applyResult` 가 분할 chunk(4.5초·12초)나 `UtteranceQueue` 잔여 조각, `주변 전체(WIDE)` 모드여도 Gemini 가 답변 후보를 내려주면 곧바로 `REPLY_WAIT` 로 전환했습니다.
- **수정**:
  - `onUtteranceChunk` 가 **중간 조각(`finalPart = false`)** 임을 전달하고, 마이크 VAD 의 발화 중 상태를 `TranslatorRuntime.onMicSpeechActivity(vad.speaking)` 로 보고합니다(안경 직접 녹음 경로는 `glassesVad.speaking`).
  - `ReplyHintDeferPolicy` — ① 처리 중인 요청이 중간 조각이거나 ② `UtteranceQueue` 에 남은 조각이 있거나 ③ 상대가 아직 말 중이면 **답변힌트를 억제**하고, `TurnState` 를 **`LISTEN_OTHER`** 로 유지하며 마이크를 계속 엽니다(실시간 한국어 번역만 연속 표시).
  - 마지막 조각 결과가 와서 **침묵 + 대기열 0** 이 되면 그때 **1회만** `REPLY_WAIT`(답변힌트)를 엽니다. 중간 조각에서 나온 답변 후보는 보관해 두었다가 마지막 결과에 후보가 없으면 1회 사용합니다(가능하면 누적 문맥 기준의 마지막 결과 우선).
  - 내가 말하거나(직접 말하기·턴 전환) 세션 종료·언어 변경 시 보관 후보를 버립니다.
- **검증**: 연속 3조각 발화 시뮬레이션 회귀 테스트 — 1·2조각은 `replies = null`·`LISTEN_OTHER` 유지, 마지막 3조각 종료 뒤 `REPLY_WAIT` 정확히 1회. 정책 단위 테스트·런타임 소스 계약 감사 포함. `HudOverlapChecker` 겹침 0건.

### 🎙 3. 태블릿 등 일정 볼륨 외부 스피커 음성 「처음엔 듣다가 중간에 못 듣는」 문제 (`v1.7.3-VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01`)
- **증상**: 태블릿 영상을 스피커로 들으며 통역하면 처음 몇 초는 번역되다가 금방 인식하지 못했습니다.
- **원인**: `AdaptiveVadDetector` 의 소음 바닥 상한 `900 × 2.2 = 1,980 RMS` 까지 문턱이 치솟아 400~1,200 RMS 일정 볼륨 스피커 음성을 「정지 소음」으로 학습해 삼켰고, `VOICE_RECOGNITION` 소스는 첫 신호가 조금이라도 있으면 `MIC` 로 폴백하지 않아 원거리 소리가 AGC/노이즈 억제에 깎였습니다.
- **수정**:
  - **상한 현실화**: `maxNoiseFloor = 220`(소음 바닥 상승 한계) · `maxThresholdRms = 380`(최종 문턱 상한). `currentThreshold() = max(base, min(min(noiseFloor, 220) × 배수, 380))`. 이제 문턱이 400~1,200 RMS 스피커 음성을 삼키지 않습니다.
  - **중간 볼륨 상승 학습 차단**: 정지(저분산) 판정이어도 `rms > maxNoiseFloor`(220)인 중간 볼륨/음성 대역은 소음 바닥으로 흡수하지 않고 바로 문턱 검사(태블릿 영상 감지). 조용한 배경(≤220)만 학습합니다.
  - **무음 복귀 시 빠른 하향**: `rms < noiseFloor × 0.5` 인 무음 프레임에서 `silenceDecayRate 0.40` 으로 소음 바닥을 빠르게 내립니다.
  - **MIC 폴백 보강**: `주변 전체(WIDE)` 모드의 `자동` 소스는 **`MIC` 우선**(→ 음성인식). `자동` 은 기존 저이득(2.5초 최대 RMS < 8) 폴백에 더해 **약한 이득(4초 최대 RMS < 150)** 이어도 다음 소스(`MIC`)로 전환합니다. WIDE 에서 MIC 가 죽었으면 음성인식으로 폴백합니다.
  - **음량 막대 디버깅 표시**: 폰 메인 실시간 음량 막대 옆에 현재 `noiseFloor` 와 상한 도달 상태를 표시 — 예: `🎚 입력 ▮▮▮▯▯▯▯▯▯▯ 600 / 문턱 380 · 소음 220/220 · 문턱상한 · 소리 감지됨 · MIC`. 안경 직접 녹음 경로도 동일.
- **검증**: 400~1,200 RMS 일정 볼륨 스피커 음성 **60초 시뮬레이션**(연속 발화 · 1.6초 간헐 침묵 · 평탄 400 RMS · 1:1/WIDE 모두)에서 **초반(0~20초)·중반(20~40초)·후반(40~60초) 모두 `SPEECH_START` 정상 발생**, 정지 650·900 RMS 상승 학습 차단, 문턱 380 상한, 무음 4프레임 빠른 하향 복구, WIDE MIC 우선·약한 이득 폴백 단위 테스트 통과.

## 검증 요약
- JVM 테스트 **385건(debug) / 385건(release) = 770건 통과, 실패 0** — 기준선 v1.7.2 367건 × 2 = 734건 + 신규 18건(`V173SharedFeatureTest` 9 · `V173GlassesTest` 4 · `V173PhoneAuditTest` 5). 기존 v1.0~v1.7.2 계약 중 의도적으로 바뀐 부분(투명 HUD→순수 검정, 중간 볼륨 정지 음성 감지)은 v1.7.3 동작에 맞게 갱신.
- `HudOverlapChecker` **겹침 0건** — 상대 말+답장 3칸, 내 말 발음 카드, 말풍선·eco·배터리 조합.
- 두 APK 같은 서명 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` (v1.7.2 와 동일) · `aapt2 badging` versionCode 11 / versionName 1.7.3 · `sha256.txt` 일치 · GitHub 릴리스 재다운로드 `SHA-256` + `cmp` 바이트 일치.
- **실기기 미확인(adb 연결 기기 0대)**: 안경 MicroLED 실제 녹색 잔광 소멸 여부, 연속 발화 중 답변힌트 지연 체감, 태블릿 스피커 실기기 감지, WIDE MIC 우선·약한 이득 폴백 실동작, 음량 막대 `소음/문턱상한` 표시.
