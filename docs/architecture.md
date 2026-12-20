# Balni 양방향 통역 v1.0 — 구조

## 1. 2-APK 구조

```
┌──────────────────────────── 폰 앱 (com.balni.translator.phone) ────────────────────────────┐
│ MainActivity ── ⚙️ PopupWindow(4줄) ──▶ SettingsActivity(CAPTION/API/UPDATE/SUPPORT)         │
│      │                                    ▲ 뒤로가기 = RESULT_OK → ⚙️ 드롭다운 복귀           │
│ TranslatorRuntime (턴 상태머신 · 에코 가드 · 세션 복원 · 사용량)                              │
│   ├─ TranslatorService (FGS microphone) — 폰 마이크/HFP AudioRecord + VAD(0.7s 종료, 12s 최대)│
│   ├─ GlassesLinkService (FGS connectedDevice) — GlassesLink SPP 서버(본드 검증 · secure 우선) │
│   ├─ TranslatorRepository — Gemini 1차 → ML Kit 2차(+OfflineSpeechRecognizer)                │
│   ├─ GeminiClient — x-goog-api-key 헤더 · requestId 멱등 캐시 · 백오프 · 타임아웃            │
│   ├─ SecureKeyStore(EncryptedSharedPreferences AES256_GCM) · Prefs · UsageTracker             │
│   └─ UpdateManager(GitHub apk-latest · SHA-256) + UpdatePasswordGate(4자리 · 솔트+SHA-256)    │
└───────────────────────────────┬──────────────────────────────────────────────────────────────┘
                                │ Bluetooth SPP (JSON 한 줄, UTF-8, \n)
                                ▼
┌──────────────────────────── 로키드 안경 앱 (com.balni.translator.glasses) ────────────────────┐
│ HudActivity — 480×640 fullscreen · 배터리 수신 · 탭 매핑 · 마이크 권한 요청                    │
│   ├─ HudView — shared HudLayoutEngine.build() 결과를 그대로 Canvas 에 그림 (#00FF66 3단계)     │
│   ├─ BluetoothClient — 본드 기기만 · secure RFCOMM 우선 → insecure → 채널1 · writer synchronized│
│   └─ GlassesMicRecorder — AudioRecord 16kHz 모노 PCM 100ms 조각 Base64 (실기기 미확인)         │
└───────────────────────────────────────────────────────────────────────────────────────────────┘
```

## 2. SPP 프로토콜 (`shared/protocol/TranslatorCodec.kt`)

| 방향 | 타입 | 필드 요약 |
|---|---|---|
| 폰→안경 | `subtitle` | id, mode(`ko`/`pron`), main(줄바꿈 포함), orig, pron, badge, fs, lines, dur, strip, turn, mic, state, urgent, page, pages, sentAt |
| 폰→안경 | `status` | text, count, message, connected, batteryPercent(-1=미보고), micOn, turn, locked |
| 폰→안경 | `clear` / `mic_req{on}` | 자막 지움 / 안경 직접 녹음 시작·정지 |
| 폰→안경 | `apk_start` / `apk_chunk` / `apk_end` | 안경 앱 무선 펌업 (3,072B 조각 → Base64) |
| 안경→폰 | `hello` / `version_info` / `tap{kind}` / `longpress` / `toggle` | 접속 인사·버전·터치(`resume`/`next`/`confirm`)·길게·전환 |
| 안경→폰 | `mic_start` / `mic_chunk{seq,sr,final,data}` / `mic_stop` | 안경 앱 직접 녹음 16kHz 모노 PCM |
| 안경→폰 | `apk_result{ok,msg}` | 수신·SHA-256 검증 결과 |

- 한 줄 최대 65,536자(폰 수신). 안경 writer·폰 writer 모두 `synchronized`.
- 재연결: 안경이 `hello` → 폰이 현재 `status` + 마지막 `subtitle`(또는 Prefs 에 저장한 최근 번역)을 다시 보냄.

## 3. 턴 상태머신 (`shared/turn/TurnAndEcho.kt`)

```
IDLE ─START─▶ LISTEN_OTHER ─VAD_END─▶ TRANSLATING ─RESULT_OTHER─▶ SHOW_OTHER ─DISPLAY_DONE─▶ LISTEN_ME
                    ▲                                                                          │ VAD_END
                    │                                                                          ▼
                    └─LOCK_TIMEOUT / GLASSES_TAP─ SHOW_MINE ◀─RESULT_MINE─ TRANSLATING ◀─────────┘
TAP_ME → LISTEN_ME · LONG_PRESS_OTHER → LISTEN_OTHER · TOGGLE_TURN → 반대편
TTS_START / CALL_START → LOCKED → TTS_END / CALL_END → 복귀
```

`EchoGuard`: 읽기 잠금(`HangulPronunciation.readingLockMs` 3~4초), 안경 1탭 즉시 해제, TTS 재생 게이트 + 300ms 쿨다운, 통화(`MODE_IN_CALL`/`MODE_IN_COMMUNICATION`, HFP 경로는 자기 모드와 구분해 `MODE_IN_CALL` 만) 차단.

`PartialUpdateFilter`: partial 신뢰도 ≥ 0.85 · 접두사 유지 · 300ms 간격. `HudSendThrottle`: 300ms. `SilenceClearPolicy`: 40초 무음 자동 지움(키 스트립은 확인 전까지 유지).

## 4. 480×640 HUD (`shared/hud/HudLayoutEngine.kt`)

- 상단/중앙: 뱃지(18px) + 본문 30px 3줄(한 줄 14자, 42자) — 긴급/장문/`small` 설정이면 24px 3줄(18자, 54자) + 원문 19px 2줄 + 상태 메모 15px.
- 상단 영역 끝 420px · 구분선 446px · 하단 스트립 시작 458px.
- 하단 스트립: 키 스트립 20px 굵게(가용 폭 448−44=404px) · 상태 줄 16px(연결/턴/마이크/잠금/배터리) · 조작 힌트 13px · 배터리 박스 3개(오른쪽 위).
- `HudOverlapChecker`: 글자 경계·영역 침범·글자 겹침·구분선/박스 겹침·폭 초과·글자 크기(12~40px) 검사 → 테스트에서 0건.
- `TextCut`: 그래핌 클러스터(서로게이트·ZWJ·피부색·지역 표시기·결합 문자) 안전 절단, 숫자·금액·시간·게이트·라틴 단어 줄바꿈 금지 토큰, 3줄 페이지 나누기(`paginate`).

## 5. 번역 파이프라인 (`shared/engine/GeminiProtocol.kt`, `phone/TranslatorRepository.kt`)

1. 보내기 전 판단: 키 공란 / 오프라인 / 오늘 한도 소진 → 즉시 ML Kit.
2. Gemini 요청: `POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`
   - 헤더 `x-goog-api-key` (URL 키 금지 · 보내기 전 `assertSafeUrl`)
   - 본문: `systemInstruction` + `contents`(오디오 `inlineData audio/wav` 또는 텍스트 `<<<발화>>>`) + `generationConfig`(`responseSchema` JSON: translation_ko / pronunciation_hangul / target_text / detected_lang / confidence / safety_flag)
   - `requestId` 멱등 캐시(10분·32건) — 재시도 시 네트워크 없이 저장 결과
   - 타임아웃 연결 10s·응답 35s, 백오프 0.5→1→2s(최대 3회, 429 는 재시도 안 함)
3. 실패 → `FallbackPolicy.decide` → ML Kit:
   - 텍스트 입력이 있으면 바로 ML Kit
   - 음성이면 `OfflineSpeechRecognizer`(기기 음성인식, `EXTRA_PREFER_OFFLINE`) → ML Kit
   - ML Kit 은 한↔영/일/중만 지원, 한글 발음은 없음(안내 표시)
4. 사용량: 성공한 Gemini 요청만 `UsageTracker.record` (입력 1,240+25×초, 출력 약 70토큰) → Prefs 합계 저장.

모델 정책: 기본 `gemini-3.5-flash-lite`(무료 500 RPD, 턴당 약 0.8원) · 품질 `gemini-3.8-flash`(20 RPD) · 종료 모델(`gemini-2.5-flash`/`pro`/`2.0-*`)은 `normalize` 에서 자동으로 기본값.

## 6. 설정 저장 목록 (`Prefs.kt` + `SecureKeyStore.kt`)

| 저장소 | 키 |
|---|---|
| EncryptedSharedPreferences (Keystore AES256_GCM) | `gemini_api_key` |
| `balni_translator_prefs` | target_lang, auto_detect, mic_path, font_size, max_lines, tts_on, model_id, onboarding_accepted, last_turn, session_json, last_original, last_korean, last_pron, last_badge, last_engine, last_at, usage_day/requests/input_tokens/output_tokens/model, auto_push_glasses, glasses_link_on, glasses_version_code/name, last_pushed_glasses_version_code, last_update_check_at, donate_link |

## 7. 펌업

- `UpdateManager`: `https://api.github.com/repos/ssil247-boop/balni-translator/releases/tags/apk-latest` → 본문 `VERSION_CODE`/`VERSION_NAME`, 자산 `BalniTranslator-Phone-v1.0.apk`/`BalniTranslator-Glasses-v1.0.apk`(접두사 매칭), `sha256.txt` 와 대조, `Accept-Encoding: identity`.
- 수동 경로: `UpdatePasswordGate.prompt` → 4자리 검증 → 내려받기·설치(폰) / SPP 전송(안경).
- 자동 펌업: 안경 `version_info` 수신 시 **이미 내려받아 둔 안경 APK** 만 전송(`UpdatePolicy.shouldPushGlasses`).
