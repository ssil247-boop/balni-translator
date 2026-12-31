> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=19
VERSION_NAME=1.8.6

# Balni 양방향 통역 v1.8.6 (versionCode 19) — 턴 전환 프리웜·자막 35ms·배속 1.15×·내 말 한글 발음·다운(턴 전환) 수정·안경 녹색 사각형 3개 A/B

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종)** 양방향 통역을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.8.6 업데이트입니다.
기존 v1.8.5 와 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 실기기 v1.8.5 제보 **`"마치 책을 조금 느리게 읽는듯한 느낌야"` · `"다운증세 / 턴바뀌는 순간?"` · `"내가 한국어로 말하는건 음성으로 안경스피커로 나한테 들릴필요없어"` · `"안경 디스플레이에 한글과 일본어만 표시돼. 그 밑에 일본어 발음을 한글로 표시해줘야지"` · 어두운 TV 앞 480×640 녹색 사각형 발광** 을 반영하고, 턴 전환 1~2초 공백을 줄이는 **이중 Live 세션 프리웜(옵션)** 을 더했습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.8.6.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 19, versionName 1.8.6 (**19,920,531 bytes · 19.0MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.8.6.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 19, versionName 1.8.6 (**6,824,236 bytes · 6.51MB** · 비축소 · 내비와 동일) |
| `BalniTranslator-Glasses-v1.8.6-debug.apk` | **A/B 전용** 안경 앱 — 같은 앱·같은 서명 + `application-debuggable`(내비처럼 debug 변형) (**8,162,337 bytes · 7.78MB** · 녹색 사각형 원인 격리 D8) |
| `sha256.txt` | 세 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.8.6.apk` — `0ed7ed32193d4bd603b93f15a26c297b4c0a21a8a88289c8cf736e28dd998595`
- `BalniTranslator-Glasses-v1.8.6.apk` — `9c5d9fe872ba5d3f2693260ee43d557185c2c33faa48ce9997516b4e55d35368`
- `BalniTranslator-Glasses-v1.8.6-debug.apk` — `e4a1fc8ef590e22bbca062d42ed38f1f7617b70dffec39dcd95577e13306c04a`
- 서명: 기존 v1.0~v1.8.5 와 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 직링크
  - 폰 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.6/BalniTranslator-Phone-v1.8.6.apk`
  - 안경 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.6/BalniTranslator-Glasses-v1.8.6.apk`
  - 안경 앱 (debug A/B): `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.6/BalniTranslator-Glasses-v1.8.6-debug.apk`
  - 최신(apk-latest): `…/releases/download/apk-latest/BalniTranslator-Phone-v1.8.6.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.6.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.6-debug.apk`

---

## ⚡ ① `v1.8.6-LIVE-DUAL-SESSION-PREWARM-01` (P1 · 턴 전환 1~2초 제거 — 옵션, 기본 OFF)
- `LiveDualPrewarmPolicy`: `enabledByDefault=false` · `primaryTarget`/`warmTargetFor`(주 세션이 `ko` 면 웜은 대상어, 반대면 `ko`) · `canPromote(warmReady, warmTarget, desired)` · `shouldFallbackToSingle(code)`.
- `TranslatorRuntime`: 반대 턴 세션(웜)을 미리 연결(`startWarmSession`) — 오디오는 활성 세션에만 보내고 웜 세션 출력은 버립니다. 턴이 바뀌면 준비된 웜 세션을 **재연결 없이 즉시 승격**(`liveClient ↔ liveWarmClient` 교대, `liveActiveCid` 로 세션 판정). 웜이 거부/오류(무료 티어 동시 세션 제한 등)면 **웜만 닫고 단일 세션으로 계속**(`livePrewarmDegraded`).
- 설정 → 실시간 동시통역 카드에 `⚡ 이중 Live 세션 프리웜 (턴 전환 즉시 · 기본 OFF)` 토글.

## 🧾 ② `v1.8.6-LIVE-SUBTITLE-THROTTLE-30MS-01` (P1 · 글자번역 즉시성)
- 부분 자막 최소 간격 **80ms → 35ms**(`LiveSubtitleThrottleV186.SUBTITLE_THROTTLE_MS`) — `HudSendThrottle` 최신값 병합(`lastPayload`)·창 끝 trailing flush·세대 가드 유지. 직접 입력은 기존 스트리밍 경로(`showStreamingPartial`) 그대로.

## 🔊 ③ `v1.8.6-LIVE-AUDIO-LOW-BACKLOG-01` (P1 · 음성번역 밀림 축소)
- 오디오 재생 백로그 상한 **600ms → 300ms**(설정 토글 ON 기본, 끄면 600ms) — `LiveAudioTuningV186`.
- 오디오 청크는 공식 **100ms(3,200B)** 유지, 설정의 `🧪 초저지연 50ms 오디오 청크 (실험 · 기본 OFF)` 를 켜면 50ms(1,600B) 로 전송.

## 📊 ④ `v1.8.6-LIVE-LATENCY-TELEMETRY-01` (P2 · 병목 실측)
- `LiveLatencyTracker`: 발화 시작 → **첫 자막**(`onFirstText`) · **첫 음성**(`onFirstAudio`) · 현재 **백로그(ms)**. 폰 상태 줄에 `· ⏱ 첫 글자 420ms · 첫 음성 810ms · 백로그 96ms` 로 표시.

## 🗣️ ⑤ `v1.8.6-LIVE-SPEECH-PACE-SPEEDUP-01` (P1 · 실기기 제보 `"책을 조금 느리게 읽는듯한 느낌야"`)
- `LiveAudioPlayer`: `AudioTrack.setPlaybackParams(PlaybackParams().setSpeed(rate).setPitch(1.0f))` — **1.0× / 1.15×(기본 권장) / 1.25× / 1.35×**. 미지원/예외 시 **1.0× 안전 폴백**.
- 비-Live `TextToSpeech.setSpeechRate` 연동(기존 TTS 속도 × Live 배속).
- Live `systemInstruction` 에 간결 구어체 지시문 추가(*"Use natural, concise spoken wording like a quick interpreter — short conversational sentences, no filler words…"*).
- 설정 → `번역 음성 배속 (Live · 비-Live TTS 공통)` 칩.

## 👓 ⑥ `v1.8.6-GLASSES-GREEN-RECT-REMAINING-3-AB-01` (P0 · 안경 녹색 사각형 — 내비 대비 남은 차이 3개 A/B)
- **D8 빌드 변형**: 내비 = debug(`application-debuggable=true`, `baseline.prof` 없음) vs 통역 = release → **`BalniTranslator-Glasses-v1.8.6-debug.apk`** 를 같은 서명으로 별도 빌드·업로드(`application-debuggable` 확인 · `baseline.prof` 없음).
- **D10 초기화 시점**: `HudActivity` 의 `btClient.start()` · 배터리 읽기/주기 점검 · 밝기 동기화를 **첫 프레임 뒤 `window.decorView.post { runDeferredInit() }`** 로 지연(내비 `runDeferredInit` 과 동일).
- **D2 밝기 폴백**: `EcoModePolicy` 0.5 대신 내비 `HudBrightnessPolicy` 곡선 — **일출 후 주간 1.0 / 일출 전·일몰 후 야간 0.40**(`GlassesBrightnessCurveV186`, 저전력 0.2·야외 1.0 프리셋은 유지).
- **한계(솔직히)**: adb 연결 기기 0대 — 실기기 어두운 TV 앞에서 녹색 사각형이 사라졌는지는 **육안 확인 전까지 미확정**입니다. D8(debug APK) 부터 차례로 비교해 주세요.

## 🛡️ ⑦ `v1.8.6-CRASH-FREEZE-GUARD-AND-LOG-01` (P0 · 실기기 제보 `"다운증세 / 턴바뀌는 순간?"`)
- **확정 경로 수정**: `BoundedSendQueue.poll` 의 `lock.wait()` 가 `InterruptedException` 을 잡지 않아, 턴 전환 시 `reconnectLiveForTurn → stopLiveClientOnly → finally { senderThread?.interrupt() }` 가 **`gemini-live-send` 스레드를 uncaught 예외로 죽여 앱 프로세스가 크래시**하던 문제 → `poll` 이 인터럽트를 잡아 `null` 반환, `sendLoop` 전체 `catch (Throwable)`.
- `LiveAudioPlayer` 전면 **락(synchronized)** — 메인 스레드 `flush()` 와 오디오 스레드 `play()` 동시 접근 차단. `flush()` 는 `pause + flush` 만(stop 제거) → 해제·중지된 트랙 재사용 `IllegalStateException` 방지(발생 시 트랙 재생성). 연결이 닫힌 뒤 실행 거부된 오디오 조각은 버림(수신 스레드에서 재생하지 않음).
- 전역 `UncaughtExceptionHandler` 크래시 로그(기존 `CrashRecorder`) + **재기동 시 메인 상단 안내** `⚠ 직전 오류 기록 N건 — ⚙️ 설정 하단 '자가 크래시 기록'에서 확인하세요`(새 기록이 있을 때만).

## 🔇 ⑧ `v1.8.6-MINE-TURN-NO-GLASSES-AUDIO-01` (P1 · 실기기 제보 `"내가 한국어로 말하는건 음성으로 안경스피커로 나한테 들릴필요없어"`)
- `MineTurnAudioPolicy`: 내 말(`me`) 턴 — **`끄기 (자막만)`(기본)** / `폰 스피커만 (상대방용)`(`AudioTrack.setPreferredDevice(TYPE_BUILTIN_SPEAKER)`, 실패 시 음소거 폴백) / `안경 스피커`. 상대 말(`other`) 턴은 설정과 무관하게 기존처럼 안경 스피커 출력.

## 🔤 ⑨ `v1.8.6-LIVE-MINE-HANGUL-PRONUNCIATION-01` (P1 · 실기기 제보 `"일본어 발음을 한글로 표시해줘야지"`)
- Live 경로에 `pronunciation` 이 비어 있던 **코드 확정 버그** → `KanaHangulV186`: 가나 → 한글 독음 **즉시 변환기**(히라가나·가타카나 · 촉음 っ · 발음 ん · 장음 ー · 요음 きゃ 등). `finalizeLiveResult`·`broadcastLivePartial` 에서 `pronunciationHangul` 생성 → `SubtitleMessage.pronunciation`.
- **한자 독음 경량 보강**: 결과에 한자가 남으면(일본어 대상) 가나 변환본을 먼저 보여 주고, 경량 Gemini 호출(6초 타임아웃)로 한자 독음까지 채워 자막을 갱신(세대 가드).
- 안경 MY_PRON 말풍선 **3줄 — ① 한국어 원문 ② 일본어 원문 ③ 한글 발음**(`HudOverlapChecker` 겹침 0건).

---

## 검증
- **JVM 테스트**: **528건(debug) / 528건(release) = 1,056건 0 fail** — 기준선 505×2=1,010 + 신규 23건×2(`V186SharedFeatureTest` 12 · `V186PhoneAuditTest` 9 · `V186GlassesTest` 3). 기존 계약 갱신(의도적): 버전 핀 19/1.8.6, 대기 라벨 `v1.8.6 · b19`, User-Agent `BalniTranslator/1.8.6`, 35ms 스로틀, `ttsRate()` TTS 배속, 폴백 밝기 내비 곡선, 리스너 세션 id(cid), `release()`/`poll` 가드.
- **HUD 겹침**: `HudOverlapChecker` 겹침 **0건** · 실제 `HudView.onDraw` 렌더 PNG 4장(`/workspace/downloads/balni_translator_v1_8_6/`) — 대기 순검정 299,998/307,200(97.66%) · 발광 7,202 · alpha<255 0 · 콘텐츠 바깥 비검정 0 · `v1.8.6 · b19` 표기 · 자막+답장 273,580(89.06%) · **내 말 3줄(한국어/일본어/한글 발음) 281,586(91.66%)** · 대기+안내 299,021(97.34%) · `badBackgroundPixels=0`.
- **APK**: 폰 19,920,531B `0ed7ed32…dd998595` (R8 축소) · 안경 6,824,236B `9c5d9fe8…55d35368` (비축소) · 안경 debug A/B 8,162,337B `e4a1fc8e…e13306c04a`(debuggable · `baseline.prof` 없음) — `aapt2 badging` 셋 다 `versionCode 19` / `versionName 1.8.6`(안경 minSdk 28, 폰 29), apksigner 인증서 SHA-256 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` 동일 · dex 에 `LiveDualPrewarmPolicy`·`KanaHangulV186`·`MineTurnAudioPolicy`·`LiveLatencyTracker`·`LiveSpeechRatePolicy`·`GlassesBrightnessCurveV186`·`BalniTranslator/1.8.6` 포함(1.8.5 문자열 0).
- **원격**: GitHub Release `v1.8.6`(Latest) + `apk-latest` 자산 교체 — 6직링크(`v1.8.6`·`apk-latest` × 폰·안경·안경debug) HTTP 200 · SHA-256 · `cmp` 6/6 일치.

## 실기기 미확인 (adb 연결 0대 · 이 환경에 Live API 키 없음)
- **턴 전환 순간 다운**이 사라졌는지 — 코드 확정 경로(인터럽트 크래시)는 고쳤지만, 실기기 장시간 테스트로만 닫힙니다.
- **안경 녹색 사각형**: D8(debug APK) · D10 · D2 를 실기기 어두운 TV 앞에서 육안 확인 — D8 은 내비와 같은 debug 변형이라 "debug 만 켜서 녹색이면 빌드 변형(D8) 원인" 판별용입니다.
- **배속 1.15× 음질·자연스러움**(기기가 `setPlaybackParams` 를 지원하는지 포함 — 미지원이면 1.0× 폴백), 백로그 300ms·35ms 자막·50ms 청크 체감.
- **내 말 턴 폰 스피커 라우팅**(`TYPE_BUILTIN_SPEAKER` 고정이 실제로 되는지), 이중 세션 프리웜 동작·무료 티어 동시 세션 거부 여부.
- **한자 독음 품질**(경량 보강 호출 결과)과 3줄 표시 — 안경 실기기 확인 전.
