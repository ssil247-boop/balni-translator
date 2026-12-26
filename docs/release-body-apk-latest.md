> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=9
VERSION_NAME=1.7.1

# Balni 양방향 통역 v1.7.1 (versionCode 9)

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 3종) 양방향 통역**을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.7.1 업데이트입니다.
기존 v1.7 과 같은 debug 키로 서명해 덮어쓰기 업데이트가 됩니다. 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.7.1.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 9, versionName 1.7.1 (31,785,283 bytes · 30.3MB) |
| `BalniTranslator-Glasses-v1.7.1.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 9, versionName 1.7.1 (7,954,098 bytes · 7.6MB) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.7.1.apk` — `dc4d091f6443c645ce45a7defe4fccb5784884eaacb3fc19efa8feff1c6db4d9`
- `BalniTranslator-Glasses-v1.7.1.apk` — `285b1802e41deebbf135e8cd5daad759cfce695b32253a343194f1af92202829`
- 서명: 기존 v1.0~v1.7 과 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 사전 확인: 비공개 피드백 저장소 `ssil247-boop/Balni-navi-feedback-` `translator-feedback/` 폴더 HTTP 404 → **반영할 신규 음성제보 0건**.

## v1.7.1 핵심 변경 — 오류 점검 대기 목록 1~12번 전부 반영

### 🎤 1. 빠른 발화 중간 분할 뒤 뒷말 증발 회귀 수정 (`v1.7.1-CHUNK-DROP-FIX-01`)
- 4.5초 호흡 틈·12초 강제 분할로 앞 조각을 보낸 직후, 번역 중(`pendingRequest`)이라 마이크 루프가 `vad.reset(); chunker.reset()` 으로 **같은 발화의 뒷부분을 통째로 버리던** v1.7 회귀를 고쳤습니다.
- 이제 분할한 발화는 `continuingUtterance` 로 표시해 번역이 끝날 때까지 **뒷조각을 계속 모으고** 조각 번호(0,1,2…)를 붙여 보냅니다 — 폰 마이크·안경 직접 녹음 모두. 남은 무음/후속 발화는 VAD 종료와 함께 별도 조각으로 처리합니다.
- **답장 대기(`REPLY_WAIT`)에서 상대의 이어 말을 답장 음성으로 오인하던 경로 차단**: 답장 음성 인식은 `partIndex == 0` 이면서 내 차례(`me`)일 때만 탑니다. 상대의 이어 말·새 상대 발화가 들어오면 앞 결과로 열린 답장 대기를 닫고 턴을 맞춥니다.

### 🎙 2. 답장 음성 뒤 폰 마이크 먹통 수정 (`v1.7.1-REPLY-MIC-RESUME-FIX-01`)
- 답장 음성 STT 동안 폰 마이크를 풀었다가, 그 사이 **10초 만료·답장 선택(`KIND_PICK`)·안경 1탭(`KIND_TOGGLE`)이 먼저 처리돼 `REPLY_WAIT` 를 벗어나면 `resumePhoneMic()` 이 불리지 않아 세션 재시작까지 폰 마이크가 죽던** 버그를 고쳤습니다.
- 이제 STT 콜백은 상태와 상관없이 **항상 먼저 폰 마이크 루프를 되살리고**, 루프 안의 게이트가 상태에 맞게 듣습니다. 기한이 이미 지났으면 10초를 다시 기다리지 않고 1.5초만 더 듣습니다(타임아웃 순서 정리).

### 📥 3. 번역 중 다음 발화 실제 큐잉·드레인 (`v1.7.1-UTTERANCE-QUEUE-FIX-01`)
- v1.7 에서는 `pendingRequest` 동안 마이크 루프가 닫혀 `utteranceQueue` 가 정상 경로로 채워질 수 없었습니다. 이제 **번역 중(`TRANSLATING`)에도 마이크를 닫지 않고** VAD 로 다음 발화를 모아 큐(최대 2건)에 넣고, 결과가 오면 `drainUtteranceQueue()` 가 순서대로 이어서 번역합니다(폰·안경 경로 모두).
- 긴 발화의 둘째 조각 결과가 앞 조각의 `SHOW_OTHER`·`REPLY_WAIT` 에 도착해도 `TurnStateMachine` 이 **`RESULT_OTHER` 를 무시해 턴이 `me` 로 남던 오표시**를 수정했습니다(SHOW_OTHER·REPLY_WAIT → SHOW_OTHER, SHOW_MINE 유지).

### ⚡ 4. 스트리밍 잘림 시 lean 재요청 누락 수정 (`v1.7.1-STREAM-LEAN-FALLBACK-01`)
- 스트리밍 결과가 `truncated=true` 면 **lean(1,600 토큰·되묻기/발음가이드 생략) 재요청을 건너뛰고 바로 반환하던 누락**을 고쳤습니다.
- 스트림 JSON 이 미완성으로 끊겼거나 연결이 끊겨 일부 글자만 왔을 때는, 비스트리밍 3회 재시도 → lean 까지 가던 최악 3회 호출·지연 폭증을 없애고 **바로 lean 1회**만 보냅니다(`StreamRetryPolicy`). SSE 가 아닌 응답·빈 응답만 기존 `:generateContent` 로 폴백합니다.

### 📐 5. 3단 말풍선 페이지 분배 — 실제 렌더 폭·줄 수 기준 + 최대 페이지 수 동기화 (`v1.7.1-BUBBLE-PAGE-FIT-FIX-01`)
- v1.7 의 `paginate(448px/3줄)` 이 말풍선 바깥 기준이라 실제 말풍선(안쪽 폭 **380px**)에서 페이지 경계 글자가 `…` 로 잘리고, 외국어 원문은 3줄로 나눴는데 렌더러는 2줄만 그려 잘리던 문제를 고쳤습니다.
- `BubblePagePolicy` 가 실제 렌더 치수로 나눕니다 — 내 말 3단: ① 한국어 원문 28px·3줄(태그 폭 제외) ② 외국어 원문 18px·2줄 ③ 한글 발음 24px·4줄. 상대 말: 번역 28px(답장 제안이 붙으면 3줄, 없으면 5줄)·원문 18px·2줄.
- **페이지 수는 세 갈래 중 가장 많은 쪽(최대 페이지 수)에 맞춥니다** — 발음보다 긴 한국어 원문·외국어 원문 페이지가 통째로 숨지 않습니다.
- 폰이 나눈 줄을 `\n` 그대로 넘겨 렌더러가 다시 줄바꿈하지 않게 했습니다(태국어 무공백 단어 경계 틀어짐 방지).

### 🛡 6. 세션 종료 뒤 늦게 온 응답 차단 (`v1.7.1-SESSION-GEN-GUARD-01`)
- `SessionGeneration` 세대 토큰을 도입해 `startSession`/`stopSession` 마다 세대를 올리고, `handleOutcome`·스트리밍 부분 자막·`sendFavorite`·직접 답변·`generateQuickGist`·`requestRescue`·`requestOfflinePack` 이 **세션이 끝난 뒤 도착한 응답으로 초기화된 `lastResult`·대화 기록·`prefs.last*`·안경 자막을 되살리지 않게** 했습니다.
- 진행 중 HTTP 도 취소합니다 — `GeminiClient` 의 `isCancelled` 가 재시도·스트림 읽기 사이사이에 확인하고 `cancelled=true` 로 끝나면 ML Kit 폴백 없이 조용히 버립니다.

### ☎ 7. 전화 통역 모드 5초 자동 OFF 회귀 수정 (`v1.7.1-CALL-MODE-AUTO-OFF-FIX-01`)
- 통화 전에 켜 둔 `☎ 전화 통역` 이 5초 안에 꺼지거나, HFP 경로가 매 프레임 `onCallActive(false)` 를 불러 전화 통역 모드를 지우고, 안경 직접 녹음 경로에서는 통화를 아예 감지하지 못하던 문제를 고쳤습니다.
- `EchoGuard.onCallActive` 는 **통화 중(true→false) 전이에서만** 모드를 끄고, 런타임은 **통화 활성을 최초로 감지한 뒤 비활성으로 넘어갈 때만** 자동 OFF 합니다. 안경 경로는 0.5초마다 `AudioManager.mode` 를 폴링해 통화를 감지합니다.

### 🔄 8. TranslatorService 생명주기 정리 (`v1.7.1-FGS-LIFECYCLE-FIX-01`)
- `onStartCommand` 는 세션이 없거나 시스템 재시작(`intent == null`)이면 바로 `stopForeground`·`stopSelf`(`START_NOT_STICKY`) — 강제 종료 뒤 좀비 알림·마이크 점유를 남기지 않습니다.
- 전경 서비스 기동 예외(ForegroundServiceStartNotAllowed 등)가 나면 `sessionActive` 를 롤백하고 안내합니다(배경 안경 1탭 뒤 세션 고착 방지). 마이크 경로 변경용 서비스 재시작은 세션을 끝내지 않습니다.
- `onTimeout`·`onDestroy` 에서 런타임 상태를 동기화합니다(`onServiceStopped`).

### 🌐 9. 자동 감지 + 오프라인 ML Kit·데이터 절약 STT 언어 통일 (`v1.7.1-AUTOLANG-OFFLINE-MLKIT-01`)
- `🌐 자동 감지` 모드에서 오프라인 ML Kit 폴백·데이터 절약 STT 가 수동 `prefs.targetLang` 대신 `AutoLangDetect.effectiveTargetLang`(감지된 대상 언어)을 쓰도록 통일했습니다 — 안내 문구·ML Kit 언어쌍·STT 언어가 모두 같은 언어입니다.

### 🔇 10. 오프라인 STT 동안 폰 마이크 해제 (`v1.7.1-OFFLINE-STT-MIC-SUSPEND-01`)
- 오프라인 ML Kit 폴백의 기기 음성인식·데이터 절약 STT 호출 전후에 `suspendPhoneMic()` / `resumePhoneMic()` 를 적용해 폰 `AudioRecord` 와 `SpeechRecognizer` 가 같은 마이크를 동시에 열지 않게 했습니다(성공·실패·취소 모두 재개).

### 📡 11. 안경 SPP 송신 비동기 큐 (`v1.7.1-SPP-ASYNC-QUEUE-FIX-01`)
- 메인 스레드에서 하던 동기 `write/flush` 를 없애고 **연결마다 송신 스레드 1개 + 유한 큐**(`SppOutboundQueue`)로 분리했습니다(ANR 방지).
- 상태(`status`)·자막(`subtitle`)은 전용 슬롯에 **최신값 덮어쓰기**하고 APK 조각보다 먼저 나가며, APK 조각은 버리지 않도록 자리가 날 때까지 잠시 기다립니다. APK 전송과 상태 송신 락이 분리됐습니다.
- 같은 본드 주소로 새 세션이 들어오면 **기존 중복 소켓을 닫고** 새 세션만 유지합니다.

### 📴 12. 설정 `이 나라 오프라인 팩 받기` 버튼 무반응 수정 (`v1.7.1-OFFLINE-PACK-SETTING-BTN-FIX-01`) [v1.7 실기기 제보]
- `SettingsActivity` 가 `TranslatorRuntime.addListener` 를 등록하지 않아 진행 상태를 전혀 받지 못했고, 어떤 경우에도 화면 반응이 없던 문제를 고쳤습니다.
- 버튼 아래 **상태 안내 문구**(`받는 중… (영어 · 10문장)` → 완료/실패)와 진행 표시(버튼 비활성·`받는 중…`), 즉시 **Toast**, 받아 둔 팩이 있으면 **10문장 미리보기 / [다시 받기]** 다이얼로그가 뜹니다. API 키 없음·오프라인도 안내를 바로 띄웁니다.
- 안내 오타 **`계속 수 있어요` → `계속 쓸 수 있어요`** 를 고치고 회귀 테스트를 추가했습니다.

### 검증
- JVM 테스트 **333건(debug) / 666건(debug+release) 통과, 실패 0** — 신규 `V171SharedFeatureTest`(14) · `V171PhoneAuditTest`(14). 기존 v1.0~v1.7 계약 갱신 후 유지.
- `HudOverlapChecker` **480×640 · 320×480 겹침 0건** — 새 페이지 분배로 긴 3단 말풍선(한국어·아랍어·태국어·영어)을 실제 말풍선으로 렌더해 `…` 잘림 0·글자 누락 0 확인.
- 두 APK 같은 서명 `e1044484…7a8462` · `aapt2 badging` versionCode 9 / versionName 1.7.1 · `sha256.txt` 일치 · GitHub 릴리스에서 재다운로드 `sha256sum -c` + `cmp` 바이트 일치.
- v1.7 기능 보존 확인: 안경 HUD 바탕 투명(`0x00000000`, 채움 박스 0) · 폰 헤더 폰·안경 배터리 `%` 상시 · 스트리밍 자막 · 키·토큰 하드코딩 0 · 새 권한 0.
- **실기기 미확인(adb 기기 0대)**: 분할 뒷부분 이어받기 체감, 번역 중 다음 발화 큐, 답장 음성 뒤 마이크 복귀(만료·선택·안경 1탭 경합), 스트림 잘림 lean 재요청, 3단 말풍선 실기기 줄바꿈·가독성, 전화 통역 모드 HFP·안경 경로 통화 감지와 자동 OFF, FGS 생명주기(강제 종료·배경 1탭), 자동 감지 오프라인 ML Kit/데이터 절약 STT, 오프라인 STT 마이크 해제, SPP 비동기 큐·중복 연결 정리, 설정 오프라인 팩 버튼 진행 표시·미리보기 다이얼로그.
