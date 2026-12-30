> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=14
VERSION_NAME=1.8.1

# Balni 양방향 통역 v1.8.1 (versionCode 14) — Gemini Live setup 수정 · 안경 내비 1:1 통일 · 정지 시 TTS 큐 즉시 폐기

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종)** 양방향 통역을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.8.1 업데이트입니다.
기존 v1.8 과 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 v1.8 실기기 확정 버그 2건과 안경 화면 제보 1건을 고쳤습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.8.1.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 14, versionName 1.8.1 (**19,854,995 bytes · 18.9MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.8.1.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 14, versionName 1.8.1 (**6,776,352 bytes · 6.46MB** · 비축소 · 내비와 동일) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.8.1.apk` — `74d07345c785b42fdd0c979372c9cfb0f2ce819c03744dbf2d43bcb14cc3e296`
- `BalniTranslator-Glasses-v1.8.1.apk` — `bd1d75cc94132804abb10851925c985ec752392a459dba242148cf3a4bee56d7`
- 서명: 기존 v1.0~v1.8 과 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 직링크
  - 폰 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.1/BalniTranslator-Phone-v1.8.1.apk`
  - 안경 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.1/BalniTranslator-Glasses-v1.8.1.apk`
  - 최신(apk-latest): `…/releases/download/apk-latest/BalniTranslator-Phone-v1.8.1.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.1.apk`

---

## ⚡ ① `v1.8.1-GEMINI-LIVE-SETUP-FIX-01` (P0 · 실기기 확정 버그) — Gemini Live `setup` 공식 스키마

실기기 v1.8 증상: 유튜브는 안경에서 정상 재생되는데 `Balni 통역 v1.8`은 초기 폰·안경 모두 무음 + `⚡` 번개 표시가 잠깐 떴다 사라짐 + 문장이 끝나야 번역(폴백).

공식 문서(`https://aistudio.google.com/docs/live-api/live-translate`) 대조로 확정한 3대 원인을 수정했습니다.
- **전사 설정 위치**: `inputAudioTranscription` / `outputAudioTranscription` 을 `generationConfig` 안에서 **`setup` 최상위(형제)** 로 이동.
- **`translationConfig` 추가**: `gemini-4-live-translate` 필수 설정 **`generationConfig.translationConfig: { targetLanguageCode, echoTargetLanguage: true }`** 추가(`targetLanguageCode` 는 BCP-47 정규화 — `zh-tw`·`yue` 유지, 빈 값·`auto` 는 `en`). `systemInstruction` 도 공식 안내에 맞게 대상 언어 번역 지시만 남겼습니다.
- **에이전트용 VAD 제거**: `realtimeInputConfig.automaticActivityDetection` 삭제(연속 스트림 번역 모델 규격).
- **실패 사유 코드 표시**: 폴백 안내 줄에 짧게 원인 코드를 표시합니다 — HTTP 업그레이드 실패 `Live 400/401/403`, WebSocket 종료 `종료 1008/1011`, 재연결까지 실패 시 `close:<코드>`·`upgrade_failed` 등. `x-goog-api-key` 업그레이드 인증 헤더 유지(User-Agent `BalniTranslator/1.8.1`).

## 👓 ② `v1.8.1-GLASSES-SIGNAL-NOISE-PARITY-01` (P1 · 실기기 제보) — 안경 신호 잡음형 옅은 녹색 잔광, `Balni 내비` 와 남은 4가지 코드 차이 1:1 통일

`v1.8 · b13` 설치 · `야외 모드 OFF` 에서도 빛을 가리면 번역앱을 켤 때 신호 잡음 같은 옅은 녹색 잔광이 보이던 제보를 반영해, `Balni 내비`(rokid-maps) 안경 앱과 남은 코드 차이를 모두 내비 기준으로 맞췄습니다.
- **밝기**: 기본(야외·절전 옵션 OFF)에서는 내비처럼 **시스템 기본 밝기 그대로(`resolve`)** — 배터리 절약 모드(eco)만 켜져 있고 깨어 있을 때 걸리던 0.5 상한을 없앴습니다. 프리셋(절전 0.02 · 저전력 0.2 · 야외 1.0)은 **야외·절전(잠듦)·저전력일 때만** 적용합니다.
- **그리기 순서**: `HudView.onDraw` 를 내비와 동일하게 **`super.onDraw(canvas)` 먼저 → `bgPaint`(FILL `#000000`) `canvas.drawRect`** 순서로 통일.
- **minSdk**: 안경·shared **`29 → 28`** (내비 28과 통일, 폰은 29 유지).
- **빌드 방식**: 안경 release 를 내비와 동일한 **비축소 빌드**(`isMinifyEnabled=false`, `isShrinkResources=false`)로 변경 — 기존 debug 서명 키(`e1044484…7a8462`) 그대로 유지. 안경 APK 크기는 1.45MB → 6.46MB 로 커집니다(내비와 동일한 비축소 방식).
- **렌더 검증**: `tools/hud_real_render_v181` 실제 `HudView.onDraw` PNG 4장(`/workspace/downloads/balni_translator_v1_8_1/`) — 전부 배경 RGB `#000000`(모서리·테두리 `badBackgroundPixels=0`), `HudOverlapChecker` 겹침 0, 대기 화면 **`v1.8.1 · b14`** 표기.
- 실기기 안경에서 내비와 나란히 비교하기 전에는 "잔광 완전 해결"로 표기하지 않습니다(adb 연결 0대).

## 🛑 ③ `v1.8.1-STOP-FLUSH-TTS-QUEUE-01` (P1 · 실기기 확정 버그) — 번역 정지·세션 세대 변경 시 대기 TTS 큐·오디오 즉시 폐기

실기기 v1.8 증상: 테스트 영상이 꺼진 뒤 오래 지나 안경에서 번역 음성이 뒤늦게 한꺼번에 출력됨.
- **에포크(세션 세대) 가드**: `TranslatorService.ttsEpoch` 를 두고 정지(`stopSession`)·비정상 종료(`onServiceStopped`·`onServiceStartFailed`·`abortSessionForPermission`)·서비스 정리(`cleanupAudio`) 때 `flushTtsQueue()` 실행 — `tts.stop()`, `pendingTts`, 대기 타임아웃 핸들러, `ttsPendingUtterances` 즉시 비움. 모든 발화 ID 에 에포크를 붙여(`utt-<epoch>-<seq>`) 정지 뒤 늦게 오는 지연 콜백·`onDone` 은 무시합니다.
- **TTL 폐기**: 생성 시각 기준 **10초(10,000ms)** 를 넘긴 대기 문장은 `TtsSentenceQueue.drainAll(now)`·`doTts` 에서 버려 뒤늦은 버스트 재생을 막습니다.
- **Live 오디오 버퍼**: `LiveAudioPlayer` 에 `released` 가드와 `flush()`(pause·flush·stop)를 추가 — 정지·폴백·세션 종료 뒤 늦게 도착한 Live 오디오 콜백은 재생하지 않습니다(`onAudio` 도 `liveActive && sessionActive` 확인).
- **검증**: 정지 직후 보류 TTS/오디오 콜백 재생 0건·에포크 불일치 무시·TTL 초과 문장 폐기 단위 테스트 추가.

---

## 검증
- **JVM 테스트**: **446건(debug) / 446건(release) = 892건 0 fail** — 기준선 433×2=866 + 신규 13건(`V181SharedFeatureTest` 4 · `V181GlassesTest` 4 · `V181PhoneAuditTest` 5).
- **HUD 겹침**: `HudOverlapChecker` 겹침 **0건** · 실제 `HudView.onDraw` 렌더 PNG 4장 배경 RGB `#000000` · `badBackgroundPixels=0` · `v1.8.1 · b14` 표기.
- **APK**: 폰 19,854,995B `74d07345…4cc3e296` (R8 축소) · 안경 6,776,352B `bd1d75cc…bee56d7` (비축소) — `aapt2 badging` 폰·안경 `versionCode 14` / `versionName 1.8.1`(안경 minSdk 28), 서명 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` 동일.
- **원격**: GitHub Release `v1.8.1`(Latest) + `apk-latest` 자산 교체 — 4직링크(`v1.8.1`·`apk-latest` × 폰·안경) HTTP 200 · SHA-256 · `cmp` 4/4 일치.

## 실기기 미확인 (adb 연결 0대 · 이 환경에 Live API 키 없음)
- 실제 Gemini Live 키 연결로 `⚡` 표시·폰·안경 동시 음성·연속 번역 체감(모델 `gemini-4-live-translate` 실세션).
- 안경 실기기에서 `Balni 내비` 와 나란히 놓고 빛 가린 상태의 옅은 녹색 잔광 소멸 육안 확인.
- 정지·영상 종료 뒤 뒤늦은 번역 음성 0건 실기기 확인.
- 안경 앱 비축소 APK(6.46MB) SPP 펌업 전송 시간.
