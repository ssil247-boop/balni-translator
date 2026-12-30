> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=13
VERSION_NAME=1.8

# Balni 양방향 통역 v1.8 (versionCode 13) — Wave 2 16건 + Gemini Live 실시간 동시통역

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종)** 양방향 통역을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.8 업데이트입니다.
기존 v1.7.4 와 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 **Wave 2 16건 전부 + `v1.8-GEMINI-LIVE-TRANSLATE-WS-01` (Gemini Live 동시통역, 기본 ON)** 을 한 번에 통합했습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.8.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 13, versionName 1.8 (**19,854,995 bytes · 18.9MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.8.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 13, versionName 1.8 (**1,521,085 bytes · 1.45MB** · R8 축소) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.8.apk` — `878c38f3208e3d5a1ab85c225f19374234dc22082a91d35d2f4195e56fa8effa`
- `BalniTranslator-Glasses-v1.8.apk` — `8000800d2d06999860ee592c620389954c91c467f4e1f187ef95e295e44a3330`
- 서명: 기존 v1.0~v1.7.4 와 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 직링크
  - 폰 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8/BalniTranslator-Phone-v1.8.apk`
  - 안경 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8/BalniTranslator-Glasses-v1.8.apk`
  - 최신(apk-latest): `…/releases/download/apk-latest/BalniTranslator-Phone-v1.8.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.apk`

---

## ⚡ 최우선 — Gemini Live 실시간 동시통역 (`v1.8-GEMINI-LIVE-TRANSLATE-WS-01`)

발니님 지시(2026-12-30 09:41) `"아니 바로 제미나이 라이브로 해."` 로 Wave 2 와 함께 한 번에 통합했습니다.

- **모델·연결**: `gemini-4-live-translate` · `BidiGenerateContent` WebSocket(`wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent`). 외부 라이브러리 없이 `SSLSocket` 위에 RFC 6455 WebSocket 을 직접 구현(`WebSocketFrameCodec`, `GeminiLiveClient`).
- **입력 `16kHz 16-bit PCM 모노` → 출력: 실시간 텍스트 자막 + `24kHz 16-bit PCM` 번역 음성**
  - 폰 마이크·안경 마이크 PCM 을 소프트 게인 뒤 **20ms(640바이트) 프레임**으로 잘라 base64 로 `realtimeInput.audio` 전송(`LiveAudioFramer`).
  - 서버 텍스트 자막은 안경·폰에 받는 대로 표시(200ms 스로틀), 한 문장(`turnComplete`)이 끝나면 문맥·말풍선·기록·안경 자막에 확정 반영.
  - 서버 24kHz PCM 오디오는 `AudioTrack` 스트리밍으로 바로 재생(`LiveAudioPlayer`). Live 모드에서는 로컬 TTS 를 쓰지 않습니다.
- **수명 관리**: 최대 **60분** 세션(도달 시 자동 새 세션) · **`goAway`** 수신 시 남은 시간이 5초 이하면 재개 핸들(`sessionResumption`)로 자동 갱신 · **120초 무입력**이면 연결을 닫고 다음 소리 때 재연결 · 끊김 시 최대 2회 백오프 재연결.
- **ON/OFF 토글(설정 → v1.8 카드)**: 기본 **ON**(발니님 지시). 끄면 기존 방식(방법 A 스트리밍)으로 동작합니다.
- **자동 폴백 + 안내**: 무료 한도(429)·키 오류(401/403)·미지원(400/404)·연속 실패 시 **기존 방식(방법 A)으로 즉시 자동 전환**하고 안내 문구를 띄웁니다(`실시간(Live) 무료 한도를 다 써서 기존 번역 방식으로 자동 전환했어요` 등). 폴백 후 10분 동안은 Live 를 다시 시도하지 않습니다.
- **고지 문구(필수)**: 설정 카드에 **`무료 체험(무료 티어)에서는 입력한 음성이 Google 제품 개선에 활용될 수 있어요 — 민감한 대화는 주의하세요`** 를 표시합니다.
- **키**: URL 에 넣지 않고 업그레이드 요청의 **`x-goog-api-key` 헤더로만** 전송합니다(`LiveEndpointPolicy.isSafeEndpoint` 가 `?key=` URL 거부).
- **검증(모킹/단위)**: setup 메시지·재개 setup·20ms 오디오 프레이밍·서버 메시지 파싱(setupComplete · 텍스트 자막 · 24kHz 오디오 · goAway · resumption · 429 오류 · usage) · WebSocket 프레임(마스킹·7/16/64bit 길이·continuation·ping) · 60분/goAway/120초/폴백 정책 — `V18SharedFeatureTest` · `V18PhoneAuditTest`.
- **실기기·실키 미확인**: 이 작업 환경에는 API 키가 없고 `adb` 연결 기기도 0대라, **실제 Google Live 키 연결·실기기 음질·에코 특성은 확인하지 못했습니다.** 첫 실사용에서 문제가 있으면 설정 토글을 끄거나, 자동 폴백으로 기존 방식이 동작합니다.

---

## Wave 2 — 16건 전부

### 🥇 #16 안경 배경 옅은 녹색 — `Balni 내비` 와 1:1 통일 (`v1.7.5-GLASSES-BG-PARITY-WITH-NAVI-01`, P1)
- `themes.xml`·`AndroidManifest.xml`: 내비 `Theme.RokidGlasses` 와 같은 구조 — `windowBackground`/`colorBackground` 리터럴 `#000000`, `Theme.BalniTranslatorGlasses.Fullscreen`(`windowFullscreen=true`, `windowContentOverlay=@null`). `windowIsTranslucent`·`statusBarColor`·`navigationBarColor` 항목 제거.
- `screenOrientation` `portrait` → **`nosensor`**.
- `HudActivity`: `window.setBackgroundDrawable(ColorDrawable(BLACK))`·`decorView.setBackgroundColor(BLACK)` 제거. **`BrightnessSyncPolicy`** 도입 — 안경 시스템 밝기(`Settings.System.SCREEN_BRIGHTNESS`)를 실시간 옵저버로 따라가고(내비와 동일), 절전 0.02 · 저전력 0.2 · 야외 1.0 · 배터리 절약 0.5 상한으로 MicroLED 잔광을 억제.
- `HudView`: `setBackgroundColor(Color.BLACK)`·`canvas.drawColor(Color.BLACK)` → 내비와 동일하게 **`bgPaint`(FILL `#000000`) `canvas.drawRect(0,0,w,h)`**.
- **렌더 검증**: `tools/hud_real_render_v18` 실제 `HudView.onDraw` PNG 4장(`/workspace/downloads/balni_translator_v1_8/`) — 전부 배경 RGB `#000000`(모서리·테두리 `badBackgroundPixels=0`), `HudOverlapChecker` 겹침 0, 대기 화면 **`v1.8 · b13`** 표기.
- 실기기 안경에서 내비와 나란히 비교하기 전에는 "완전 해결"로 표기하지 않습니다(adb 0대).

### ⚡ #4·#10·#6 실시간 번역 + TTS 큐 통일 (`SIMULTANEOUS-STREAM-A-01` · `TTS-MIDUTTERANCE-MIC-RESET-01`)
- **짧은 슬라이딩 구간**: 1:1·주변 전체 청커 `4.5초 → 1.5초`(dip 120ms · ratio 0.70 · 최대 4초). **de·ja 8.5초 청커는 유지**(일괄 단축 금지). VAD 종료 대기(무음) 구간에서는 dip 을 세지 않아 꼬리 침묵에서 먼저 잘리지 않습니다.
- **부분 자막 즉시 갱신**: `onPartial` 스트림 결과를 안경·폰에 나오는 대로 표시(첫 조각 즉시 · 이후 200ms 스로틀).
- **문장 단위 TTS 큐**: 상대 발화 중에는 **TTS 를 보류하고 완성 문장만 버퍼링**(`. ! ? , 。！？…` 경계, 숫자 `1.5`/`1,000` 제외, 중복 0건) → 발화가 끝나면 문장 단위 **`QUEUE_ADD`** 로 이어 읽기. 부분 조각엔 절대 `speak()` 하지 않습니다. **에코 게이트 해제는 TTS 큐가 완전히 비었을 때만**(`TtsTimeoutPolicy.shouldEndGate`) — 문장마다 게이트를 풀지 않습니다.
- **TTS 중 마이크 유지**: TTS 재생 중 `resetCapture()` 로 수집 중이던 상대 발화를 버리지 않고, 번역 중에도 마이크를 열어 다음 발화를 큐에 모읍니다.

### 🌐 #9 지연·취소·큐 (`NET-FALLBACK-LATENCY-01`)
- 연결 타임아웃 `5초 → 3초`, 읽기 `12초 → 8초`, **오디오 요청 전체 9초 예산**(최악 46.5초 → 9초), 백오프 300/700/1200ms.
- **스트림 HTTP 4xx(429 포함)는 비스트리밍 재호출 금지** — 429 중복 호출 0.
- `UtteranceQueue` 용량 2 → **4** — 짧은 조각 요청이 늘어도 다음 발화가 조용히 사라지지 않습니다.
- **`streamingPreview` 폰 메인 카드 표시** — 안경과 같이 폰에서도 받는 대로 글자가 보입니다.

### 🔁 #13 끼어들기 턴 되돌림 차단 (`INTERRUPT-TURN-OVERRIDE-01`)
- `chooseMe`/`chooseOther`/토글 직후 1.2초 안에 늦게 도착한 **반대 턴 발화는 버립니다** — 이미 모으던 상대 발화가 턴을 `LISTEN_OTHER` 로 되돌리지 않습니다.

### 📄 #14 부분 자막 중 이전 페이지 표시 차단 (`STREAM-PARTIAL-PAGES-STALE-01`)
- `showStreamingPartial` 이 `pendingPages` 를 현재 부분 자막 페이지로 교체 — 스트리밍 중 1탭에 직전 결과의 2/2 페이지가 나오던 버그 수정.

### ⚠️ #15 장문 경고 표시 (`LONG-WARN-DURING-SPEECH-01`)
- 12초 넘는 발화의 `장문 발화예요 — 나눠 말하면 더 정확해요` 경고를 `applyResult` 가 덮어쓰지 않습니다(`pendingLongWarn`).

### 🔄 #16-orig 재연결 replay 부분 자막 제외 (`REPLAY-PARTIAL-SUBTITLE-01`)
- `… · 받는 중` 부분 자막은 `replayJson`·`lastSubtitleJson` 에 남기지 않습니다 — BT 재연결 뒤 대기 화면에 부분 자막이 다시 실리지 않습니다.

### 🧹 #17 미사용 `gateUntilMs` 정리 (`GATE-UNTIL-MS-CLEANUP-01`)
- 아무도 읽지 않던 `EchoGuard.gateUntilMs` 쓰기 제거 — 마이크 게이트는 `micBlockReason`(읽기 잠금·TTS 쿨다운·TTS 재생·통화)만으로 판단.

### ⏳ #18 보류 답변힌트 고착 폴백 (`DEFERRED-REPLY-ORPHAN-01`)
- `deferReply` 로 보류된 답변힌트가 새 결과 없이 고착되면 **1.5초 뒤 1회 표시**(`DeferredReplyPolicy`, 세션·표시중·요청중·대기열·상대 발화 조건 검사).

### 🎙 S2-T01~T06 (독립 2차 점검 6건)
- **S2-T01 안경 직접 녹음**: 번역 중에도 `mic_req on` 유지(연속 발화를 이어 들음), `mic_stop` 파편(150ms 미만) 폐기, 안경 VAD·청커가 **듣기 범위·대상 언어 설정**을 따름, 번역 중 시작한 다음 발화 끝까지 수신(`glassesArmedWhileTranslating`).
- **S2-T02 세션 중 설정 변경**: `onTargetLangChanged`·설정의 듣기 범위 변경 시 **`restartPhoneMicForPolicy()`** 로 마이크 루프 VAD·청커를 새 설정으로 즉시 재생성(마이크 루프 안에서도 변경 감지 → `RESTART_POLICY`).
- **S2-T03 TTS 초기화 전 첫 문장**: `ttsReady=false` 면 버리지 않고 보관 → 초기화 완료 콜백에서 1회 재생(2초 타임아웃 시 게이트 해제).
- **S2-T04 TTS 타임아웃**: 상한 25초 → **60초**(155자+ 장문에서 TTS 중 게이트가 먼저 열리던 문제).
- **S2-T05 BT A2DP 지연**: 블루투스 출력이면 TTS 종료 쿨다운에 **+250ms**(300 → 550ms), 유선·스피커는 기존 300ms.
- **S2-T06 `clear_reply` 자막 타이머**: 안경 `onReply` 가 `message != null` 일 때만 `clearSubtitleRunnable` 을 취소 — `clear_reply` 가 자막 자동 소멸 타이머를 취소하지 않습니다.

---

## 검증 요약
- JVM 테스트 **433건(debug) / 433건(release) = 866건 통과, 실패 0** — 기준선 v1.7.4 411건 × 2 = 822건 + 신규 22건(`V18SharedFeatureTest` 13 · `V18GlassesTest` 3 · `V18PhoneAuditTest` 6).
- 기존 계약 갱신(의도적 변경): 버전 핀 `12/1.7.4`→`13/1.8`, 안경 창·테마 구조(내비 1:1), 청커 파라미터(1:1 1.5s~4s), Gemini 지연 상수(3s/8s), `UtteranceQueue` 4, `EchoGuard.onTtsEnd(now, btOutput)`·`gateUntilMs` 제거.
- `HudOverlapChecker` **겹침 0건** — 대기(`v1.8 · b13`)·자막·내 말 발음·긴급, 320×480 스케일 포함.
- 실제 `HudView.onDraw` 렌더 PNG 4장 → `/workspace/downloads/balni_translator_v1_8/` (`hud_v1_8_waiting_version.png` · `hud_v1_8_other_reply.png` · `hud_v1_8_mine_pron.png` · `hud_v1_8_waiting_notice.png`) — 전부 배경 RGB `#000000` 자동 단언 통과.
- APK: 폰 19,854,995B `878c38f3…8effa` · 안경 1,521,085B `8000800d…a3330` — `aapt2 badging` versionCode 13 / versionName 1.8, 서명 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462`(동일), R8 축소 유지.
- GitHub 릴리스 재다운로드 `v1.8`·`apk-latest` 폰·안경 4링크 HTTP 200 + SHA-256 + `cmp` 일치.
- **실기기·실키 미확인(adb 연결 기기 0대)**: 실제 Gemini Live 키 연결·안경 실기기 음질·에코, 안경 배경 옅은 녹색(내비와 나란히 육안 비교), 작은 소리·문장 단위 TTS·부분 자막 체감 지연, 안경 직접 녹음 경로.
