> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=15
VERSION_NAME=1.8.2

# Balni 양방향 통역 v1.8.2 (versionCode 15) — Gemini Live WSS 주소 수정 · 실시간 저지연 · 안경 바탕 순검정 강제

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종)** 양방향 통역을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.8.2 업데이트입니다.
기존 v1.8.1 과 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 실기기 v1.8.1 에서 확인된 `⚡` 미표시 원인 1건(P0), "유튜브 실시간 번역처럼 빠릿하게" 지시에 따른 저지연 개선, 안경 옅은 녹색 배경 잔광 조사·강화 1건을 반영했습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.8.2.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 15, versionName 1.8.2 (**19,871,379 bytes · 18.9MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.8.2.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 15, versionName 1.8.2 (**6,783,312 bytes · 6.47MB** · 비축소 · 내비와 동일) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.8.2.apk` — `d87d4ee287b21cc8103c6c0fc0a3332026afe09b118bd00804b22aedcbf0c69e`
- `BalniTranslator-Glasses-v1.8.2.apk` — `01855473c3186e7147eec674f12e05a4bb348b1047de2167c0090b6ac422ad72`
- 서명: 기존 v1.0~v1.8.1 과 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 직링크
  - 폰 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.2/BalniTranslator-Phone-v1.8.2.apk`
  - 안경 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.2/BalniTranslator-Glasses-v1.8.2.apk`
  - 최신(apk-latest): `…/releases/download/apk-latest/BalniTranslator-Phone-v1.8.2.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.2.apk`

---

## ⚡ ① `v1.8.2-GEMINI-LIVE-WSS-URL-FIX-01` (P0 · 실기기 `⚡` 미표시 확정 버그) — `wss://` 는 `java.net.URL` 이 아니라 `java.net.URI` 로

실기기 v1.8.1 에서 폰 앱에 `⚡` 번개 표시가 전혀 뜨지 않던 원인을 찾아 고쳤습니다.
- **원인**: `GeminiLiveClient.kt` 의 `URL(LiveEndpointPolicy.WS_ENDPOINT)` — Android/Java `java.net.URL` 은 `wss://` 프로토콜을 지원하지 않아 **매번 `MalformedURLException: unknown protocol: wss` 를 던졌습니다.** 게다가 `runLoop()` 의 `catch (e: Exception)` 가 `listener.onError(...)` 를 부르지 않아 예외가 조용히 삼켜졌고, 재연결·사유 표시 없이 폴백되면서 `⚡` 가 사라지고 느린 청커(1.5초)+TTS 모드로만 동작했습니다.
- **수정**:
  - `URL(...)` **완전 제거** → `LiveEndpointPolicy.parseEndpoint()`(`java.net.URI`)로 스킴·호스트·포트·경로를 나누어 읽고, `SSLSocketFactory.createSocket(endpoint.host, endpoint.port)` 로 연결. HTTPS 호스트 이름 검증(`endpointIdentificationAlgorithm = "HTTPS"`)과 SNI(`SNIHostName`)를 명시.
  - 업그레이드 요청 경로도 같은 URI 파서 결과(`parseEndpoint().path`)를 쓰고, 응답 첫 줄은 `httpStatusOf` / `isUpgradeAccepted`(**101 Switching Protocols 만 성공**) 로 판정해 HTTP 코드를 `onError(code, …)` 로 전달(`Live 400/401/403` 등). 성공 시 `Live 업그레이드 성공: HTTP 101 …` 로그.
  - **`catch` 에서 조용히 삼키지 않는다**: `listener.onError(0, LiveSessionPolicy.exceptionMessage(e))` — 코드 0(전송 계층 예외). `TranslatorRuntime.onLiveError` 는 `isTransportError(0)` 이면 예외 이름(`MalformedURLException` 등)을 안내 줄에 남기고(중복 예약 없이 `onClosed` 가 재연결 예약), 500ms→1000ms 재연결 2회 뒤에도 실패하면 `실시간(Live) 연결이 안 되어 기존 번역 방식으로 자동 전환했어요 (MalformedURLException)` 처럼 **사유가 폰 안내 줄에 보입니다**. 재연결 중에도 `실시간(Live) 연결을 다시 잡는 중이에요… (MalformedURLException)` 로 표시(조용한 삼킴 0건).
  - 업그레이드 요청 헤더 재점검(RFC 6455 + Google `BidiGenerateContent`): `Host` · `Upgrade: websocket` · `Connection: Upgrade` · `Sec-WebSocket-Version: 13` · `Sec-WebSocket-Key`(16바이트 난수 base64) · `x-goog-api-key`(키는 헤더로만, URL 에 없음) · `User-Agent: BalniTranslator/1.8.2`. `Origin` 은 넣지 않습니다.
  - 수정 후 정상 연결되면 폰 `tvTurnHint` 에 **`· ⚡ 실시간 동시통역 연결됨`** 이 표시됩니다.

## 🚀 ② `v1.8.2-LIVE-AUDIO-LOW-LATENCY-01` (P1 · "최대한 유튜브 실시간 번역처럼 빠릿하게") — Live 출력 버퍼 400ms→83ms · 자막 즉시 표출

발니님 지시(2026-12-30 15:21) `"최대한 유튜브 실시간번역처럼 빠릿하게 해봐"` 에 따른 저지연 개선입니다.
- **출력 버퍼 축소**: `LiveAudioPlayer` 의 AudioTrack 버퍼를 `rate * 2 / 5`(24kHz 에서 **9,600B = 200ms**) → `LiveLowLatencyPolicy.outputBufferBytes(rate, minBuf)`(**24kHz 4,000B = 83ms**, 기기 최소 버퍼보다 작게는 잡지 않음)로 줄이고 `PERFORMANCE_MODE_LOW_LATENCY` 추가. 첫 Live 음성 재생 지연이 짧아집니다.
- **오디오 전용 스레드**: 버퍼가 작아지면 `AudioTrack.write` 가 자주 블록되는데, 그동안 수신 스레드가 막히면 자막이 늦어집니다. 오디오 재생만 전용 단일 스레드(`gemini-live-audio`)로 넘겨 **수신·자막 처리와 분리**(종료 시 `shutdownNow`). v1.8.1 `released`·`flush()` 가드와 `liveActive && sessionActive` 확인은 그대로 동작합니다.
- **스트리밍 자막 즉시 표출**: 부분 자막 스로틀을 **200ms → 80ms**(SPP 폭주 방지 최소 상한)로 줄이고, 폰 화면(`streamingPreview`)은 스로틀 검사보다 먼저 갱신해 **조각이 도착하자마자** 뜨게 했습니다. 80ms 창에 걸려 못 보낸 **마지막 조각은 창이 끝나는 즉시 한 번 더 전송**(trailing flush — Live·폴백 `onPartial` 둘 다)해, `turnComplete` 나 문장 끝을 기다리지 않고 안경 HUD·폰 카드가 갱신됩니다.
- v1.8.1 의 `ttsEpoch` · `LiveAudioPlayer.flush()` · TTL 10초 폐기 가드는 그대로 유지합니다.

## 👓 ③ `v1.8.2-GLASSES-BG-HARD-BLACK-INVESTIGATION-01` (P1 · `v1.8.1 · b14` 에서도 남은 옅은 녹색 잔광) — 내비와 남은 미세 차이 전수 대조 + 순검정(alpha=255) 강제

`Balni 내비`(rokid-maps) 안경 앱과 `balni-translator` 안경 앱을 테마·매니페스트·레이아웃·`HudActivity`·`HudView`·리소스까지 전수 대조한 결과, v1.8.1 에서 맞춘 항목(테마 `#000000`·`nosensor`·Fullscreen·`super.onDraw` 먼저 → `bgPaint drawRect`·기본 밝기 패스스루·minSdk 28·비축소 빌드) 외에 **남은 미세 차이 3가지**를 찾아 적용했습니다.
1. **`window.setFormat(PixelFormat.OPAQUE)`** — `HudActivity.onCreate` 에서 `setContentView` **전에** 창 표면을 불투명(PixelFormat.OPAQUE)으로 고정. 반투명(RGBA) 표면이면 합성기가 뒤 프레임과 alpha 블렌드를 할 수 있습니다.
2. **내비와 같은 wake 플래그** — 내비 `HudWakeController.applyWakeFlags` 와 동일하게 `setShowWhenLocked(true)` · `setTurnScreenOn(true)` + `FLAG_SHOW_WHEN_LOCKED`/`FLAG_TURN_SCREEN_ON`/`FLAG_KEEP_SCREEN_ON` 을 `goFullscreen()` 뒤에 적용(잠금 화면 뒤 합성 상태 방지).
3. **`HudView.bgPaint` 순검정 강제** — `xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)`(이전 픽셀을 alpha 까지 덮어 **alpha=255** 고정) · `isAntiAlias = false` · `isDither = false`(가장자리·디더링으로 저휘도 녹색이 번지지 않게).
- **픽셀 히스토그램 확인**(실제 `HudView.onDraw` 렌더 PNG 4장, 480×640 = **307,200 px**):
  - 대기 화면: 순검정 **`#000000` 300,017 px (97.66%)** · 발광 7,183 px (2.34%) · alpha<255 **0 px** · 콘텐츠(글자·박스·선·말풍선) 바깥 비검정 **0 px** · 상위색 `#00FF66`(887) · `#00A344`(568) · `#00CC52`(492) — 나머지는 글자 안티앨리어스 혼합색뿐.
  - 자막+답장: 순검정 273,580 px (89.06%) · 발광 33,620 px · alpha<255 0 · 바깥 비검정 0 · `#00FF66`(8,398)·`#00CC52`(2,349)·`#00A344`(1,880).
  - 내 말 발음: 순검정 288,545 px (93.93%) · 발광 18,655 px · alpha<255 0 · 바깥 비검정 0.
  - 대기+안내: 순검정 299,040 px (97.34%) · 발광 8,160 px · alpha<255 0 · 바깥 비검정 0.
  - **채움 박스(반투명 박스·테두리 채움) 0건** — 모든 글자·박스·선·말풍선 색이 불투명(alpha=255) 3색(`#00FF66`/`#00CC52`/`#00A344`) 또는 그 안티앨리어스 혼합색입니다. 어두운 녹색(`G<0x60`) 픽셀 2,523 px(대기 화면)도 전부 글자 획 가장자리이며 콘텐츠 바깥에는 0 px.
- 실기기에서 `Balni 내비` 와 나란히 놓고 육안 확인하기 전에는 "잔광 완전 해결"로 표기하지 않습니다(adb 연결 0대).

---

## 검증
- **JVM 테스트**: **459건(debug) / 459건(release) = 918건 0 fail** — 기준선 446×2=892 + 신규 13건×2(`V182SharedFeatureTest` 6 · `V182PhoneAuditTest` 4 · `V182GlassesTest` 3). `java.net.URL` 이 `wss://` 에서 `MalformedURLException` 을 던지는 원인 재현 + `URI` 파싱·업그레이드 요청 전문·`onError(0, …)` 전달·버퍼 83ms·스로틀 80ms·`bgPaint` SRC 계약 포함.
- **HUD 겹침**: `HudOverlapChecker` 겹침 **0건** · 실제 `HudView.onDraw` 렌더 PNG 4장(`/workspace/downloads/balni_translator_v1_8_2/`) — `badBackgroundPixels=0` · `alphaLt255=0` · `strayLitPixels=0` · `v1.8.2 · b15` 표기.
- **APK**: 폰 19,871,379B `d87d4ee2…cbf0c69e` (R8 축소) · 안경 6,783,312B `01855473…c422ad72` (비축소) — `aapt2 badging` 폰·안경 `versionCode 15` / `versionName 1.8.2`(안경 minSdk 28, 폰 29), 서명 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` 동일.
- **원격**: GitHub Release `v1.8.2`(Latest) + `apk-latest` 자산 교체 — 4직링크(`v1.8.2`·`apk-latest` × 폰·안경) HTTP 200 · SHA-256 · `cmp` 4/4 일치.

## 실기기 미확인 (adb 연결 0대 · 이 환경에 Live API 키 없음)
- 실제 Gemini Live 키 연결로 `⚡` 표시·폰·안경 동시 음성·연속 번역 체감(모델 `gemini-4-live-translate` 실세션) — 이번 P0 수정이 실기기에서 연결되는지는 실 API 키로만 확인됩니다.
- 유튜브 실시간 번역 수준의 체감 지연(버퍼 83ms·자막 80ms·오디오 전용 스레드) — 실기기 미확인.
- 안경 실기기에서 `Balni 내비` 와 나란히 놓고 빛 가린 상태의 옅은 녹색 잔광 소멸 육안 확인 — 미확인.
- 정지·영상 종료 뒤 뒤늦은 번역 음성 0건 실기기 확인 — 미확인.
