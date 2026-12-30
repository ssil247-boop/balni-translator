> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=16
VERSION_NAME=1.8.3

# Balni 양방향 통역 v1.8.3 (versionCode 16) — Live 종료 1007 사유 표시 · 100ms 청크 · Live 텍스트 입력 가드

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종)** 양방향 통역을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.8.3 업데이트입니다.
기존 v1.8.2 와 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 실기기 v1.8.2 스크린샷의 `실시간(Live) 연결이 안 되어 기존 번역 방식으로 자동 전환했어요 (종료 1007)` — **왜 끊겼는지 알 수 없던 1007 사유를 화면 상단에 그대로 보여 주는 수정(P0)**, 공식 문서에 맞춘 **100ms 오디오 청크(P1)**, Live 세션에 텍스트를 보내지 않는 **오디오 전용 가드(P2)** 를 반영했습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.8.3.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 16, versionName 1.8.3 (**19,871,379 bytes · 18.9MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.8.3.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 16, versionName 1.8.3 (**6,786,644 bytes · 6.47MB** · 비축소 · 내비와 동일) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.8.3.apk` — `f9eee0224541eb406df31e50fa40a69b5aa19d6f6717d402dd8f86233d080c79`
- `BalniTranslator-Glasses-v1.8.3.apk` — `15d1666691c9b4af3adfdb85970903375b6283a1edc3b8eb99d408459b2a9a1e`
- 서명: 기존 v1.0~v1.8.2 와 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 직링크
  - 폰 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.3/BalniTranslator-Phone-v1.8.3.apk`
  - 안경 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.3/BalniTranslator-Glasses-v1.8.3.apk`
  - 최신(apk-latest): `…/releases/download/apk-latest/BalniTranslator-Phone-v1.8.3.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.3.apk`

---

## ⚡ ① `v1.8.3-LIVE-CLOSE-REASON-VISIBLE-01` (P0 · 실기기 `종료 1007` 사유 미표시) — Google 이 보낸 정확한 필드 오류를 화면 상단에

실기기 v1.8.2 스크린샷: **`ℹ 실시간(Live) 연결이 안 되어 기존 번역 방식으로 자동 전환했어요 (종료 1007)`**.
- **원인**: `wss://` 업그레이드와 `x-goog-api-key` 인증은 성공했고(**HTTP 101**), Google `BidiGenerateContent` 서버가 보낸 setup JSON 필드 오류로 **WebSocket CLOSE 코드 `1007`(INVALID_FRAME_PAYLOAD_DATA)** 를 보내 연결을 닫았습니다. 그런데 기존 `GeminiLiveClient` 는 CLOSE 페이로드의 앞 2바이트 코드만 읽고 **뒤의 UTF-8 사유(`payload[2..]`, Google 의 정확한 영문 필드 오류)를 버렸고**, `tvNotice` 가 결과 카드 맨 아래(대화 카드 밑)에 있어 **스크롤해야만 보였습니다**.
- **수정**:
  - `LiveCloseReasonPolicy`(shared `v183`) + `GeminiLiveClient.closeReasonOf(payload)` 추가 — 페이로드 길이 > 2면 `payload[2..]` 를 UTF-8 로 디코드하고, 개행·탭·제어문자(C0/C1/DEL)를 공백 하나로 접거나 지운 뒤 **최대 160자**로 정리.
  - CLOSE 처리 시 `onClosed` 사유가 `close:1007` → **`close:1007: <사유>`**, `onError` 메시지도 `Live WebSocket 종료 코드 1007` → **`Live WebSocket 종료 코드 1007: <사유>`**.
  - `LiveSessionPolicy.REASON_MAX` **24 → 160** — Google 이 알려 주는 필드명(`translationConfig`, `outputAudioTranscription` 등)이 중간에 잘리지 않습니다.
  - `TranslatorRuntime.onLiveError` 가 1000~4999 종료 코드에서 **`종료 1007: <사유>`** 태그를 만들어 `fallbackNoticeForReason` 으로 폴백 안내 줄에 그대로 표시 → 화면에 **`실시간(Live) 연결이 안 되어 기존 번역 방식으로 자동 전환했어요 (종료 1007: <Google 필드 오류>)`** 가 뜹니다. 재연결 중에도 `reconnectingNotice` 에 같은 사유가 보입니다. HTTP 400/401/403·429 표시 형식은 그대로입니다.
  - **`tvNotice` 를 메인 화면 상단(헤더 → 상태줄 → 음량 막대 바로 아래, 스크롤 영역 밖 root)** 으로 이동 — 오류·재연결·폴백 안내가 **스크롤 없이 즉시** 보입니다. 오류가 아니면 보조색(primary), 오류이면 경고색(`warn_text`)으로 표시하고 음성제보 탭에서는 숨깁니다.
- 다음 실기기에서 Live 가 다시 끊기면 이제 **상단 한 줄에 Google 의 정확한 필드명·사유**가 보입니다. 그 문구로 `setup` 스키마를 정확히 고칠 수 있습니다.

## 🎚️ ② `v1.8.3-LIVE-CHUNK-100MS-OFFICIAL-01` (P1) — 공식 문서의 100ms(3,200바이트) 오디오 청크

- 공식 `live-translate` 문서(`Chunk Size and Latency: Send audio in chunks of 100ms`, 3,200 bytes)에 맞춰 `LiveAudioPolicy.FRAME_MS` **20 → 100** · `FRAME_BYTES` **640 → 3,200** (16kHz 16bit 모노). `LiveAudioFramer` 는 정책 상수를 그대로 씁니다(3,200바이트마다 1프레임, 나머지는 다음 호출로 이월).

## 🚫 ③ `v1.8.3-LIVE-NO-TEXT-INPUT-GUARD-01` (P2) — Live 는 오디오 입력만

- 공식 문서: `"Only audio input is supported for translation. Text input is not supported."`
- `LiveProtocol.buildTextMessage`(`realtimeInput.text`)와 `GeminiLiveClient.sendText` 를 **제거**했고, `TranslatorRuntime.submitText` 의 `실시간 동시통역으로 보냈어요` 우회 경로를 지워 **직접 입력 텍스트는 항상 기존 번역 방식 경로**로 보냅니다.
- 텍스트 요청이 진행 중(`pendingRequest`)일 때는 Live 마이크 입력(`feedLiveAudio`)·Live 오디오 출력(`onAudio`)·Live 자막(`onLiveText`)을 쉬어 두 결과가 겹치지 않게 했습니다.

---

## 검증
- **JVM 테스트**: **470건(debug) / 470건(release) = 940건 0 fail** — 기준선 459×2=918 + 신규 11건×2(`V183SharedFeatureTest` 6 · `V183PhoneAuditTest` 5). `closeReasonOf` UTF-8 디코드·빈 payload·제어문자 정리·160자 제한, `fallbackNoticeForReason` 필드명 비절단(REASON_MAX 160), `FRAME_MS=100` / `FRAME_BYTES=3200`, 텍스트 입력 가드 포함. 기존 계약 갱신(의도적): 버전 핀 15/1.8.2→16/1.8.3, 대기 라벨 `v1.8.3 · b16`, User-Agent `BalniTranslator/1.8.3`, Live 프레임 640→3,200, `REASON_MAX` 24→160.
- **HUD 겹침**: `HudOverlapChecker` 겹침 **0건** · 실제 `HudView.onDraw` 렌더 PNG 4장(`/workspace/downloads/balni_translator_v1_8_3/`) — 대기: 순검정 300,004/307,200(97.66%) · 발광 7,196 · alpha<255 0 · 콘텐츠 바깥 비검정 0 · `v1.8.3 · b16` 표기 · 자막+답장 273,580(89.06%) · 내 말 288,545(93.93%) · 대기+안내 299,027(97.34%).
- **APK**: 폰 19,871,379B `f9eee022…33d080c79` (R8 축소) · 안경 6,786,644B `15d16666…459b2a9a1e` (비축소) — `aapt2 badging` 폰·안경 `versionCode 16` / `versionName 1.8.3`(안경 minSdk 28, 폰 29), 서명 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` 동일.
- **원격**: GitHub Release `v1.8.3`(Latest) + `apk-latest` 자산 교체 — 4직링크(`v1.8.3`·`apk-latest` × 폰·안경) HTTP 200 · SHA-256 · `cmp` 4/4 일치.

## 실기기 미확인 (adb 연결 0대 · 이 환경에 Live API 키 없음)
- Google Live 가 1007 을 보낼 때 그 뒤의 실제 사유 문구가 상단에 어떻게 표시되는지 — 실기기·실 API 키로만 확인됩니다.
- 100ms 청크로 바꾼 뒤 실시간 체감 지연·연속 번역 품질 — 실기기 미확인.
- 직접 입력 텍스트가 Live 와 겹치지 않고 기존 번역 경로로 정상 동작하는지 — 실기기 미확인.
