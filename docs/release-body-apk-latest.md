> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=20
VERSION_NAME=1.8.7

# Balni 양방향 통역 v1.8.7 (versionCode 20) — 자동인식 언어 고정(ja) 수정 · 전 언어 순수 한글 발음 1줄/균형 2줄 · 배속 1.35× 기본·1.5/1.65×·50ms 청크 기본 ON·16ms 자막 · 안경 녹색 사각형 심층 대조+진단 모드

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종)** 양방향 통역을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.8.7 업데이트입니다.
기존 v1.8.6 과 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 실기기 v1.8.6 제보 **`"한국어로 현지발음 표시할때 한자등 표시되는 오류있어"` · `"한줄표시 가능하게 글자크기 조정해주던지 아니면 보기좋게 두줄로 정리해 표시해줘"` · `"번역시 음성과 번역글을 최대한 발음을 빨리해줘. 아직도 조금 느려"` · `"응. 1.5 도 가능하게 추가하구"` · `"자동인식에서 독일어 음성을 넣으면 언어 표시는 ja로 고정되고 내 말은 일본어로 번역"` · 어두운 TV 앞 480×640 녹색 사각형(release·debug A/B 둘 다 재현)** 을 반영했습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.8.7.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 20, versionName 1.8.7 (**19,939,199 bytes · 19.0MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.8.7.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 20, versionName 1.8.7 (**6,861,072 bytes · 6.54MB** · 비축소 · 내비와 동일) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.8.7.apk` — `2c5c41946732ccfe70edfb27559222a23e56f9657a01e868f8a59d7af3c2a926`
- `BalniTranslator-Glasses-v1.8.7.apk` — `f97c75409bd6851ee282fd119682e511f259ef173937d159ee41df8200211b00`
- 서명: 기존 v1.0~v1.8.6 과 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 직링크
  - 폰 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.7/BalniTranslator-Phone-v1.8.7.apk`
  - 안경 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.7/BalniTranslator-Glasses-v1.8.7.apk`
  - 최신(apk-latest): `…/releases/download/apk-latest/BalniTranslator-Phone-v1.8.7.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.7.apk`

---

## 🌐 ① `v1.8.7-LIVE-AUTO-DETECT-STUCK-JA-01` (P0 · 자동인식 `ja` 고정 수정)
- **원인**: 비-Live 경로는 `AutoLangDetect.decide(...)` 로 `autoDetectedLang` 을 갱신했지만, Live 경로(`onLiveInputText`/`finalizeLiveResult`)는 `autoDetectedLang` 을 전혀 갱신하지 않아 독일어·스페인어 등을 말해도 `me` 턴이 기본값 `ja` 로 돌아갔다.
- **`LiveAutoLangV187`**(shared `v187/V187Policy.kt`): Live `inputTranscription`/확정 원문에서 스크립트(가나→ja · 한자→zh · 키릴→ru · 아랍→ar · 태국→th · 데바나가리→hi) + 라틴 철자(움라우트 äöüß · ñ¿¡ · ãõ · çœ · 베트남어 고유 철자) + 고빈도 어휘 점수로 `de/es/en/it/fr/pt/vi/id/nl/ms` 를 즉시 판별. 점수가 낮거나 1·2위가 팽팽하면 `needsRefine` → 경량 Gemini 판별 1회(4초 타임아웃 · 세대 가드 · `parseRefineCode`).
- **한국어 오갱신 방지**: 한글이 있으면 `ko` 를 돌려 **절대 외국어로 덮지 않는다**. `prefs.autoLangMode` 일 때 · 상대(`ko`) 세션의 입력 원문만 본다.
- 흐름: 상대가 독일어로 말하면 `autoDetectedLang = "de"` → `me` 턴 전환(`chooseMe` → `sendStatus` → `syncLiveTargetWithTurn`) 시 `targetLanguageCode = "de"` 로 새 `setup` 재연결(프리웜 승격 포함).

## 🈶 ② `v1.8.7-LIVE-HANGUL-PRON-NO-KANJI-AND-FIT-01` (P1 · 전 언어 순수 한글 발음 + 1줄/균형 2줄)
- **전 언어 적용**: `me` 턴 안경 3줄 = ① 한국어 원문 ② 감지된 해당 언어 번역 ③ **해당 언어 발음의 순수 한국어 표기**. `PronHangulV187.instantReading`(일본어 가나는 즉시 변환, 한자 있으면 보강 전까지 숨김) + `buildPronRequestJson`/`parsePronResponse`(전 언어 경량 보강, 6초 타임아웃 · 세대 가드).
- **표시 전 필터** `PronHangulV187.pureHangul`: 한글 음절·공백·기본 문장부호만 남기고 한자·가나·라틴·숫자 제거. 보강 프롬프트에 *"Output ONLY Hangul syllables… NEVER output Chinese characters (hanzi or kanji), kana, Latin letters, romaji, digits"* 명시. 보강 전/실패 시 발음 줄에 한자·원문이 새지 않는다(한글이 없으면 빈 값).
- **안경 레이아웃**: `PronHangulV187.layout` — 1줄에 들어가면 글자 크기를 자동 축소(가독 하한 `BUBBLE_FONT_PRON_MIN = 20px`), 그 이상 길면 **어절(공백) 기준 균형 2줄**(`balancedTwoLines`). 페이지 분할(`BubblePagePolicy`)도 하한 20px·2줄 기준으로 변경.

## ⚡ ③ `v1.8.7-LIVE-FASTEST-SPEECH-AND-TEXT-01` (P1 · 더 빠른 음성·글자)
- **배속 확장**: `LiveSpeechRatePolicy` **1.0 / 1.15 / 1.25 / 1.35(기본) / 1.5 / 1.65×** · `setPitch(1.0f)` · 미지원/예외 시 `1.0×` 안전 폴백 · 비-Live `TextToSpeech.setSpeechRate` 연동(클램프 0.5~2.0).
- **`50ms` 청크 기본 ON 승격**: `liveFastChunk50On` 기본값 ON(`LiveFastChunkV187.DEFAULT_ON = true`) — 설정에서 OFF 로 `100ms(3,200B)` 복귀 가능.
- **자막 스로틀 35ms → 16ms**(`LiveSubtitleThrottleV187`), **`AudioTrack` 재생 시작 버퍼 83ms → 약 42ms**(`LiveOutputBufferV187`, rate/24 · 기기 minBuf 하한 유지, `PERFORMANCE_MODE_LOW_LATENCY` 유지).
- **Live `systemInstruction` 강화**: `LiveInterpreterToneV187` — *"Simultaneous interpretation: output the most concise conversational translation word by word… no filler, no explanations, no commentary, no repetition"*.
- 설정 라벨 갱신: `번역 음성 배속` 칩 6개(기본 1.35× 표시), `⚡ 초저지연 50ms 오디오 청크 (기본 ON · 끄면 100ms)`.

## 🟩 ④ `v1.8.7-GLASSES-GREEN-RECT-DEEP-DIFF-01` (P0 · 안경 녹색 사각형 — 내비와 실제 코드 대조 + 진단 모드)
- `Balni 내비`(`rokid-maps` v0.91)와 `balni-translator` v1.8.6 의 `HudActivity`/`HudView`·컴파일된 APK `AndroidManifest.xml`·리소스(테마)·레이아웃을 1:1 대조한 결과를 [docs/translator-v1-8-7-green-rect-diff.md](translator-v1-8-7-green-rect-diff.md) 에 정리했습니다.
- **이미 동일 확인**: 컴파일 매니페스트 activity 속성(`launchMode=2` · `screenOrientation=5` · `configChanges=0x4a0` · 테마 `@0x7f0d010b`) · 테마 리소스(`windowBackground`/`colorBackground` `#000000` · `windowFullscreen` · `windowContentOverlay=@null`, 속성값 완전 일치) · 레이아웃(`FrameLayout #000000` + `HudView`) · `super.onDraw → bgPaint drawRect` · `bgPaint = Paint().apply { color = BLACK; style = FILL }` · `applyWakeFlags` · `goFullscreen` · 첫 프레임 뒤 `runDeferredInit` · 기본 밝기 = 시스템 밝기 연동 · `screenBrightness` 덮어쓰기 없음 · `LayerType` 지정 없음 · `setFormat` 없음 · 비축소 안경 빌드 · `minSdk 28` · `targetSdk 36`.
- **남은 실제 코드 차이 2가지(추측 수정 금지)**: ⓐ 그리기 경로 — 내비는 `Canvas.drawBitmap` 타일 렌더(`TileManager`), 통역은 텍스트·도형 전용(비트맵 0) ⓑ 콘텐츠 밀도 — 통역 대기 화면 97.66% 검정/발광 2.34%, 내비는 지도 타일·속도판·표지판으로 발광 영역이 넓다.
- **원인 비교용 진단 모드**(폰 `⚙️ 통역 설정 → 실시간 동시통역` 카드, 기본 끄기):
  - `진단 줄` — 안경 화면 위에 실제 런타임 값(`br=창밝기/목표 f=0x… lt=layerType fmt=format hw=0/1 WxH`) 표시.
  - `검정 비트맵` — 내비처럼 **`drawBitmap` 경로로 검정 1×1 비트맵을 화면 전체에 먼저 덮은 뒤** 그림(D14 A/B).
  - `밝은 패턴` — 화면 약 45%를 밝은 녹색 바로 채운 패턴(D16 콘텐츠 밀도 A/B).
  - 상태 메시지에 `diag` 키 추가(구버전 폰/안경은 없는 키 → `off`, 호환 유지).

---

## 검증
- **JVM 테스트**: **543건(debug) / 543건(release) = 1,086건 0 fail** — 기준선 528×2=1,056 + 신규 15건×2(`V187SharedFeatureTest` 6 · `V187PhoneAuditTest` 5 · `V187GlassesTest` 4). 기존 계약 갱신(의도적): 버전 핀 20/1.8.7, User-Agent `BalniTranslator/1.8.7`, 배속 기본 1.35·범위 1.65, 50ms 청크 기본 ON, 16ms 스로틀, Live 하네스 버퍼 `LiveOutputBufferV187`, 발음 줄 가독 하한 20px(테스트 필터 19.5px), TTS 클램프 2.0, V187 발음 보강 함수.
- **HUD 겹침**: `HudOverlapChecker` 겹침 **0건** · 실제 `HudView.onDraw` 렌더 PNG 5장(`/workspace/downloads/balni_translator_v1_8_7/`) — 대기 순검정 300,016/307,200(97.66%) · `v1.8.7 · b20` 표기 · alpha<255 0 · 콘텐츠 바깥 비검정 0 · `badBackgroundPixels=0`.
  - `hud_v1_8_7_mine_es_3line.png` — 스페인어 3줄, 발음 1줄 자동 축소(21px).
  - `hud_v1_8_7_mine_es_long_2line.png` — 긴 스페인어 발음 어절 기준 균형 2줄(21px, 두 줄 폭 315/307 ≤ 319).
  - `hud_v1_8_7_mine_de_3line.png` — 독일어 3줄, 발음 균형 2줄(24px).
  - `hud_v1_8_7_mine_ja_3line.png` — 일본어(한자 원문) 3줄, 발음 줄 한자·가나·라틴 **0자**.
- **APK**: 폰 19,939,199B `2c5c4194…f3c2a926` (R8 축소) · 안경 6,861,072B `f97c7540…0211b00` (비축소) — `aapt2 badging` 둘 다 `versionCode 20` / `versionName 1.8.7`(안경 minSdk 28, 폰 29), apksigner 인증서 SHA-256 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` 동일 · Verify OK(v2) · dex 에 `LiveAutoLangV187`·`PronHangulV187`·`HudDiagV187`·`LiveInterpreterToneV187`·`LiveOutputBufferV187`·`LiveSubtitleThrottleV187`·`BalniTranslator/1.8.7` 포함(1.8.6 문자열 0).
- **원격**: GitHub Release `v1.8.7`(Latest) + `apk-latest` 자산 교체 — 4직링크(`v1.8.7`·`apk-latest` × 폰·안경) HTTP 200 · SHA-256 · `cmp` 4/4 일치.
- **동료 검토 이슈**: https://github.com/ssil247-boop/balni-translator/issues/1#issuecomment-8240477126 (v1.8.7 체크리스트)

## 실기기 미확인 (adb 연결 0대 · 이 환경에 Live API 키 없음)
- 자동인식 모드에서 실제 독일어·스페인어 발화 → `de/es` 감지 → `me` 턴에서 해당 언어로 번역되는지(실제 `inputTranscription` 형태·타이밍 포함).
- 전 언어 한글 발음 경량 보강 품질(영어·독일어·스페인어·이탈리아어·중국어 등)과 1줄 축소/균형 2줄 안경 표시.
- 배속 1.35×(기본)/1.5×/1.65× 음질·기기 `setPlaybackParams` 지원 여부, 50ms 청크 기본·16ms 자막·~42ms 버퍼 체감.
- **안경 녹색 사각형**: 진단 모드(`진단 줄`/`검정 비트맵`/`밝은 패턴`)를 실기기 어두운 TV 앞에서 켜서 원인(D14 그리기 경로 vs D16 콘텐츠 밀도) 판별 — 육안 확인 전까지 해결 표기하지 않습니다.
