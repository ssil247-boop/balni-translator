> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=17
VERSION_NAME=1.8.4

# Balni 양방향 통역 v1.8.4 (versionCode 17) — Live `setup` 첫 프레임 보장 · 안경 주기 화면 갱신

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종)** 양방향 통역을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.8.4 업데이트입니다.
기존 v1.8.3 과 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 실기기 v1.8.3 스크린샷의 **`종료 1007: First message in the stream must be a setup message`** — 마이크 스레드가 `setup` 보다 먼저 오디오 프레임을 보내던 **100% 확정 레이스 버그(P0)** 를 막고, 안경 배경 지글지글 잔상의 남은 마지막 차이인 **주기적 화면 갱신(P1)** 을 추가했습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.8.4.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 17, versionName 1.8.4 (**19,871,379 bytes · 18.9MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.8.4.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 17, versionName 1.8.4 (**6,793,396 bytes · 6.48MB** · 비축소 · 내비와 동일) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.8.4.apk` — `7e9e465f7f643142094cd0c530118a74611ff1e4cac9a8c0d06f41a15face914`
- `BalniTranslator-Glasses-v1.8.4.apk` — `c8d6635e5803d47277305533ca63149ae056dbd570660f929c191f49b54a40d8`
- 서명: 기존 v1.0~v1.8.3 과 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 직링크
  - 폰 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.4/BalniTranslator-Phone-v1.8.4.apk`
  - 안경 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.4/BalniTranslator-Glasses-v1.8.4.apk`
  - 최신(apk-latest): `…/releases/download/apk-latest/BalniTranslator-Phone-v1.8.4.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.4.apk`

---

## ⚡ ① `v1.8.4-LIVE-SETUP-FIRST-GATE-01` (P0 · 실기기 100% 확정 — `1007: First message in the stream must be a setup message`)

실기기 v1.8.3 스크린샷: **`ℹ 실시간(Live) 연결이 안 되어 기존 번역 방식으로 자동 전환했어요 (종료 1007: First message in the stream must be a setup message)`**.
- **원인**: `GeminiLiveClient.runLoop()` 이 WebSocket 업그레이드(HTTP 101) 직후 **`out = o` 를 `sendTextFrame(setup)` 보다 먼저** 대입했습니다. 이미 돌고 있던 마이크 스레드가 `feedAudio → sendAudio` 에서 `out != null` 을 보고 **`setup` 보다 먼저 `realtimeInput.audio` 프레임을 전송**해, Google 이 스트림 첫 메시지가 `setup` 이 아니라고 **즉시 1007(INVALID_FRAME_PAYLOAD_DATA) 로 종료**했습니다. 게다가 `setupComplete` 를 받기 전에도 오디오가 나가고 있었습니다.
- **수정** (`GeminiLiveClient.kt` · `LiveSetupOrderPolicy` shared `v184`):
  - **`@Volatile private var setupSent = false`** · `setupComplete = false` 를 `connect()` 와 `runLoop()` 시작 시, `finally` 종료 시 **반드시 false 로 초기화**하고 `framer.clear()`.
  - 업그레이드 성공 뒤 `setup` 프레임(FIN|OP_TEXT `0x81` · 마스킹)을 **`writeLock` 안에서 소켓 `o` 에 직접 기록**하고 flush 한 뒤에야 **`setupSent = true` → `out = o`** 를 설정합니다. `out` 은 그 전까지 null 이라 마이크 스레드가 아무것도 보낼 수 없습니다.
  - **`sendAudio(pcm)`(폰의 `feedAudio` 경로)는 `if (!LiveSetupOrderPolicy.canSendAudio(running, setupSent, setupComplete)) return`** — `running && setupSent && setupComplete` 셋 다 true 가 아니면 오디오 프레임을 **0건** 보냅니다(`framer.push` 도 하지 않음).
  - **`setupComplete` 수신 시 `framer.clear()` 후 `setupComplete = true`** 로 열어, 깨끗한 첫 100ms(3,200바이트) 오디오 프레임부터 전송합니다(공식 문서: `setupComplete` 직후부터 스트리밍).
  - `LiveSetupOrderPolicy.inspectClientFrame()` 은 클라이언트 프레임 바이트를 풀어 **첫 바이트 `0x81` · 마스킹 비트 `0x80` · 언마스크 JSON 최상위 키가 정확히 `setup`** 인지 검증합니다 — 단위 테스트로 바이트 레벨 확인.

## 👓 ② `v1.8.4-GLASSES-PERIODIC-REDRAW-01` (P1 · 안경 배경 지글지글 잔상 — 남은 마지막 동작 차이)

v1.8.1~v1.8.3 에서 정적 배경·창·테마·밝기·빌드(`PixelFormat.OPAQUE` · `WakeFlags` · `PorterDuff SRC` · `minSdk 28` · 비축소)를 `Balni 내비` 와 1:1 로 맞췄는데도 안경 배경이 계속 지글지글했습니다. `work/rokid-maps` 와 남은 마지막 차이인 **주기적 화면 갱신**을 번역앱 `HudView` 에 가볍게 추가했습니다.
- `HudView`: `onAttachedToWindow` ~ `onDetachedFromWindow` 동안 **700ms**(500~1000ms 범위 · `HudPeriodicRedrawPolicy.INTERVAL_MS`) 간격으로 **`postInvalidate()`** — `attachedToWindow && periodicRedrawAllowed` 일 때만.
- **잠들지 않았을 때만**: `HudActivity` 가 슬립(`sleepRunnable`) 시 `periodicRedrawAllowed = false`, 깨면(`touchHudActivity`) `true`, `onStart` 는 `!sleeping`, `onStop`·`onDestroy` 는 `false`. `onDetachedFromWindow` 에서 `removeCallbacks(periodicRedraw)` — 배터리 부담 최소화·콜백 누수 0.

---

## 검증
- **JVM 테스트**: **483건(debug) / 483건(release) = 966건 0 fail** — 기준선 470×2=940 + 신규 13건×2(`V184SharedFeatureTest` 6 · `V184GlassesTest` 3 · `V184PhoneAuditTest` 4). setup 첫 프레임 바이트 레벨(`0x81`·마스킹·최상위 키 `setup`·확장 길이 126·resume) · `canSendAudio` 8조합 · `sendAudio` 가드 순서 · `setupComplete` 처리 · HudView 주기 갱신 계약 포함. 기존 계약 갱신(의도적): 버전 핀 16/1.8.3→17/1.8.4, 대기 라벨 `v1.8.4 · b17`, User-Agent `BalniTranslator/1.8.4`.
- **HUD 겹침**: `HudOverlapChecker` 겹침 **0건** · 실제 `HudView.onDraw` 렌더 PNG 4장(`/workspace/downloads/balni_translator_v1_8_4/`) — 대기: 순검정 300,027/307,200(97.67%) · 발광 7,173 · alpha<255 0 · 콘텐츠 바깥 비검정 0 · `v1.8.4 · b17` 표기 · 자막+답장 273,580(89.06%) · 내 말 288,545(93.93%) · 대기+안내 299,050(97.35%) · `badBackgroundPixels=0`.
- **APK**: 폰 19,871,379B `7e9e465f…5face914` (R8 축소) · 안경 6,793,396B `c8d6635e…54a40d8` (비축소) — `aapt2 badging` 폰·안경 `versionCode 17` / `versionName 1.8.4`(안경 minSdk 28, 폰 29), apksigner 인증서 SHA-256 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` 동일 · APK dex 에 `LiveSetupOrderPolicy`·`HudPeriodicRedrawPolicy`·`BalniTranslator/1.8.4` 포함 확인.
- **원격**: GitHub Release `v1.8.4`(Latest) + `apk-latest` 자산 교체 — 4직링크(`v1.8.4`·`apk-latest` × 폰·안경) HTTP 200 · SHA-256 · `cmp` 4/4 일치.

## 실기기 미확인 (adb 연결 0대 · 이 환경에 Live API 키 없음)
- 실제 Google Live 세션이 `setup` 첫 프레임 뒤 `setupComplete` 를 돌려주고 `⚡` 실시간 동시통역이 연결되는지 — 실기기·실 API 키로만 확인됩니다.
- 안경 실기기에서 주기 갱신(700ms)으로 배경 지글지글 잔상이 사라지는지 — 실기기 육안 확인 전.
