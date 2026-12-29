> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=12
VERSION_NAME=1.7.4

# Balni 양방향 통역 v1.7.4 (versionCode 12) — Wave 1

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종 — en-GB · en-AU · es-419 · pt-BR) 양방향 통역**을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.7.4 업데이트입니다.
기존 v1.7.3 과 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 **Wave 1 — P0·안정성 핵심 9건**만 반영했습니다. Wave 2(`#4 · #9 · #10 · #13~#18`), 2차 점검 6건, `v1.8`(`gemini-4-live-translate`)은 대기 유지입니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.7.4.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 12, versionName 1.7.4 (**19,805,843 bytes · 18.9MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.7.4.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 12, versionName 1.7.4 (**1,492,721 bytes · 1.42MB** · R8 축소) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.7.4.apk` — `800b362a01b7157159bf52745dba8ce5feca2db419d79384df4360a8621eb130`
- `BalniTranslator-Glasses-v1.7.4.apk` — `688ba16597123176adebbc8f95dc771f7bf60d7d4685d14ee9f02fa75fc69a8f`
- 서명: 기존 v1.0~v1.7.3 과 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.

## Wave 1 — 9건

### 🔁 1. 정지 → 즉시 재시작 뒤 음성인식이 또 안 되던 레이스 (`v1.7.4-RESTART-RACE-MIC-FIX-01`, P0)
- **원인**: `TranslatorService.stopSession()` 뒤 OS 가 이전 서비스의 `onDestroy()` 를 늦게 호출하면서 `TranslatorRuntime.onServiceStopped()` 가 새로 켠 `sessionActive=true` 를 다시 꺼 버렸고, `stopPhoneMic()` 이 이전 `AudioRecord` release 완료를 기다리지 않아 마이크 핸들이 충돌할 수 있었습니다.
- **수정**:
  - `TranslatorService` 인스턴스마다 고유 **`serviceToken`(Long)** 부여 → `TranslatorRuntime.onServiceStopped(serviceToken)` 이 **최신 토큰과 일치할 때만** 세션을 종료하고, `instance = null` 도 `instance === this` 일 때만 수행합니다. `stopSession()` 은 토큰을 즉시 무효화합니다.
  - 마이크 개방·해제를 **단일 마이크 워커(`micWorker`)** 로 직렬화하고, 이전 레코드 release 완료(`micReleasedLatch`, 최대 **250ms**)는 **마이크 워커에서만** 기다립니다(메인 스레드 대기 0 → ANR 없음).
- **검증**: `ServiceTokenPolicy`·`MicReleaseLatchPolicy` 단위 테스트 + 소스 계약 감사.

### 👓 2. 번역 음성은 나오는데 안경 화면이 `통역 대기 중` 에 머물던 문제 (`v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01`, P0)
- **수정**:
  - `GlassesLink` 가 마지막 자막(`lastSubtitleJson`)을 기억하고 **`resendLastSubtitle()`** 로 다시 보냅니다 — 안경 재연결(`onClientChanged`) 때 세션이 살아 있으면 마지막 자막을 즉시 재전송합니다(`replaySessionToGlasses()` 누락 경로 보완).
  - `StatusMessage` 에 세션 진행 여부 **`sa`(sessionActive)** 를 추가하고, 안경은 **세션 중 방금(1.5초 안) 받은 자막은 조기 `clear` 로 지우지 않습니다**(레이스 가드). 폰이 세션 종료(`sa=false`)를 알리면 남은 자막을 바로 지웁니다.
  - 안경 **`통역 대기 중` 화면 구석(우하단 13px, DIM)**에 실제 설치 버전 **`v1.7.4 · b12`** 를 작게 표시합니다 — 구버전 설치 여부를 눈으로 1초에 확인.
- **검증**: 대기 화면 버전 표기 렌더 겹침 0건(480×640 · 320×480 스케일), `sa` 왕복(키 없는 구버전 폰 메시지는 `true`), 조기 clear 1.5초 가드 단위 테스트. 실제 `HudView.onDraw` 렌더 PNG `hud_v1_7_4_waiting_version.png` · `hud_v1_7_4_waiting_notice.png` 에서 `v1.7.4 · b12` 표기 확인.

### ⬛ 3. 안경 화면 옅은 녹색 잔광 — 창·데코 바탕 순수 검정 강제 (`v1.7.4-GLASSES-BLACK-OPTICAL-CHECK-01`, P1)
- **수정**: `HudActivity.onCreate()` 에 `window.setBackgroundDrawable(ColorDrawable(Color.BLACK))` · `window.decorView.setBackgroundColor(Color.BLACK)` 추가. `themes.xml` 불투명 검정(`#000000` · `windowIsTranslucent=false`)·`activity_hud.xml` 루트 `#000000`·`HudView.onDraw` 첫 줄 `canvas.drawColor(Color.BLACK)` 재검증.
- **검증**: 실제 `HudView.onDraw` 렌더 PNG 4장 전 픽셀 배경 RGB `#000000` 자동 단언(모서리·테두리·배경 표본 `badBackgroundPixels=0`, `frame.background=0xff000000`, `HudOverlapChecker` 겹침 0). 단위 테스트 `V174GlassesTest`.

### ✂️ 5. 4.5초 넘는 발화에서 꼬리 침묵을 final 로 중복 전송하던 버그 (`v1.7.4-CHUNKER-TAIL-SILENCE-REQ-01`, P1)
- **원인**: chunk 전송 뒤 남은 침묵(0.4~0.8초)이 `UTTERANCE_END` 에서 final 로 한 번 더 Gemini 에 전송돼 호출 2배·정상 번역 덮어쓰기가 났습니다.
- **수정**: 발화 버퍼에서 문턱을 넘은 **유성 시간(`voicedMsInBuffer`)** 을 세고 `ChunkerTailPolicy.shouldSendFinal(voicedMs, partsSent)` 로 **chunk 뒤 남은 침묵만 있는 final 을 차단**합니다(폰 마이크·안경 직접 녹음 경로 모두). `de·ja` 8.5초 청커는 그대로 유지.
- **검증**: 5초·10초 발화 시뮬레이션 → chunk 1건·final 0건·꼬리 버림 1건 / 3초 → final 1건 / chunk 뒤 유성 있는 final 은 유지.

### ⏱ 6. TTS 를 켜면 6초↑/10초↑ 번역 뒤 마이크가 닫힌 채 갇히던 문제 (`v1.7.4-TTS-LOCKED-TIMER-STUCK-01`, P1)
- **원인**: `scheduleDisplayDone`·`scheduleReplyTimeout` 타이머가 `TTS_START → LOCKED` 상태에서 소모돼 버렸습니다.
- **수정**: `TtsTimerPolicy` — 타이머가 `LOCKED` 에서 만료되면 소모하지 않고 **400ms 뒤 재예약**(답장 대기 남은 초도 함께 연장)하고, TTS 가 끝나 `SHOW_OTHER`/`REPLY_WAIT` 로 돌아오면 이어서 발동합니다. TTS 재생 중 안경 1탭이 표시 타이머를 지우지 않도록 가드.
- **검증**: 가상 시계 시뮬레이션 — 6.2초 TTS 중 6초 표시 타이머 만료 → 재예약 1회 → TTS 뒤 발동 → `LISTEN_ME` 복귀 / 12초 TTS 중 10초 답장 타이머 만료 → TTS 뒤 발동.

### 🎙 7. 작은 소리·"Yes" 같은 짧은 대답을 놓치던 VAD (`v1.7.4-SOFT-VOICE-GAIN-THRESHOLD-01`, P1)
- **수정**:
  - **소프트 게인 1~6×** (`SoftGainPolicy`, `70 / 원본 소음` 제한) — 마이크 프레임을 먼저 증폭해 **VAD·RMS·전송 PCM·폴백 판정을 같은 게인 도메인**으로 통일.
  - 문턱 하한 `max(90(1:1)·70(주변 전체), 소음 바닥 × 1.9)` · **히스테리시스 0.65**(말 중 유지 문턱) · **`minSpeech 150ms`**.
  - **실제 300ms 프리롤 링버퍼**(`PrerollBuffer`) — 디지털 무음 150ms 대신 발화 직전 실제 PCM 을 앞에 붙입니다. 캡처 블록을 **50ms 서브프레임 2개**로 나눠 VAD 입도를 높였습니다.
- **검증**: 조용한 방(20~25 RMS)에서 **50·80·120 RMS 발화 감지**, **150ms "Yes" 통과**, 게인 1~6×·클리핑·프리롤 300ms 단위 테스트. 기존 태블릿 스피커 400~1,200 RMS 회귀 보존.

### 🔇 8. 식당·거리 소음(RMS 220~450)을 말로 오인해 계속 전송하던 문제 (`v1.7.4-NOISY-ENV-SNR-GATE-01`, P1)
- **수정**:
  - **SNR 2프레임 연속 게이트** — `rms ≥ 문턱 && rms ≥ 소음 바닥×1.5+40` 이 2프레임(50ms×2=100ms) 연속일 때만 발화 시작.
  - **평탄 지속 소음만** 차단 — 3초 이상 이어지고 프레임 RMS 변동계수(CV)≤0.18 인 평탄 신호는 Gemini 전송을 막고 `주변이 너무 시끄러워요 — …` 안내를 띄우며, 그 세션의 **평탄 신호 전용 적응 상한**(평균×1.15, 최대 900)을 올립니다.
  - 변조 있는 태블릿 스피커 음성(400/800/1200 RMS)은 평탄 판정·적응 상한 대상이 아니어서 그대로 감지됩니다.
- **검증**: 식당 소음 220~300·300~400·380~450 RMS 30초 시뮬레이션 → **전송 0건**+안내+상한 설정 / 변조 있는 태블릿 스피커 400·800·1200 RMS 60초 → 초반·중반·후반 모두 `SPEECH_START`.

### 🩺 11. 마이크가 한 번 오류를 내면 세션 내내 죽던 문제 (`v1.7.4-MIC-DEATH-RECOVER-01`, P2)
- **수정**: `rec.read < 0`/예외 시 세대 토큰(`gen == micGeneration.get()`)과 녹음 중 여부를 검사해 같은 소스로 **자동 재개(최대 2회)** + `마이크가 끊겨 자동으로 다시 연결했어요` 안내. 복구 불가면 `마이크가 끊겼어요 — 통역을 다시 시작해 주세요`.

### 🔄 12. 무음 2.5~4초마다 소스가 바뀌고 일시정지 뒤 원소스로 회귀하던 문제 (`v1.7.4-MIC-SOURCE-FALLBACK-RESET-01`, P2)
- **수정**: 약한 이득(4초 최대 RMS 150 미만) 폴백은 **그 소스에서 발화가 한 번이라도 잡혔을 때만**(`MicSourceFallbackPolicy.allowed`) — 조용한 방에서 말이 없을 때 소스가 바뀌며 보정이 재시작되지 않습니다. 입력이 아예 죽은 경우(2.5초 최대 RMS 8 미만)는 기존대로 폴백. 마지막으로 발화를 잡은 소스(`preferredMicSource`)를 기억해 **일시정지(음성제보·답장 음성 인식) 뒤 재개 때 그 소스부터** 시작합니다.

## 검증 요약
- JVM 테스트 **411건(debug) / 411건(release) = 822건 통과, 실패 0** — 기준선 v1.7.3 385건 × 2 = 770건 + 신규 26건(`V174SharedFeatureTest` 13 · `V174GlassesTest` 4 · `V174PhoneAuditTest` 9).
- 기존 계약 갱신(의도적 변경): 버전 핀 `11/1.7.3`→`12/1.7.4`, `onServiceStopped(serviceToken)` 서명, `HudActivity` 검정 창 배경, `withSubtitle(message, nowElapsed)`.
- `HudOverlapChecker` **겹침 0건** — 대기(버전 표기)·상대 말+답장·내 말 발음·긴급 조합, 320×480 스케일 포함.
- 실제 `HudView.onDraw` 렌더 PNG 4장 → `/workspace/downloads/balni_translator_v1_7_4/` (`hud_v1_7_4_waiting_version.png` · `hud_v1_7_4_other_reply.png` · `hud_v1_7_4_mine_pron.png` · `hud_v1_7_4_waiting_notice.png`) — 전부 배경 RGB `#000000` 자동 단언 통과.
- 두 APK 같은 서명 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` (v1.7.3 과 동일) · `aapt2 badging` versionCode 12 / versionName 1.7.4 · 새 클래스(`NoisyEnvPolicy`·`SoftGainPolicy`·`PrerollBuffer`·`TtsTimerPolicy`·`ChunkerTailPolicy`·`SubtitleWaitingPolicy`·`resendLastSubtitle` 등) dex 포함 확인.
- GitHub 릴리스 재다운로드 `v1.7.4`·`apk-latest` 폰·안경 4링크 HTTP 200 + SHA-256 + `cmp` 일치.
- **실기기 미확인(adb 연결 기기 0대)**: 정지→즉시 재시작 뒤 마이크 정상 여부, 안경 실기기 `통역 대기 중` 화면의 `v1.7.4 · b12` 표시와 MicroLED 옅은 녹색 잔광 소멸, 작은 소리·"Yes" 감지, 식당 소음 차단, 안경 직접 녹음 경로.
