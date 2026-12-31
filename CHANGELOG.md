# 변경 기록 (Balni 양방향 통역)

## v1.8.8 (2026-12-31) — versionCode 21 · 정지→재시작 시 자동 감지 언어 유지 · 배속 1.35× 고정(1.5/1.65× 씹힘 주의) · 안경 녹색 사각형 실측 기록

### 실기기 v1.8.7 확인 3건(자동 감지 언어 소실 P0 · 배속 기본값 P1 · 안경 녹색 사각형 P0)
- **🔁 `v1.8.8-KEEP-AUTODETECT-ACROSS-RESTART-01` (P0)**: `startSession()` 의 `autoDetectedLang = ""` 무조건 리셋 제거 → `AutoDetectRestartV188.carried(prefs.autoLangMode, autoDetectedLang)` — 자동 감지 모드면 스페인어(`es`) 등 방금 감지한 언어 유지, `onTargetLangChanged()`(대상 언어 직접 변경·자동 감지 끔)에서만 리셋. 재시작 뒤 `me` 턴은 `activeTargetLang()` → `syncLiveTargetWithTurn` → 새 `setup` 재연결. 보강: 듣는 중(`final=false`)에도 `needsRefine` + 12자 이상이면 경량 판별 1회 보조 호출(`LiveAutoRefineV188` — 10자 성장 또는 5초 쿨다운 가드).
- **🔇 `v1.8.8-SPEECH-RATE-DEFAULT-135-01` (P1)**: `LiveSpeechRatePolicy` 기본값 `1.35×` 유지·고정 · `label("1.5")="1.5× (씹힘 주의)"` · `label("1.65")="1.65× (씹힘 주의)"`(`SpeechRateHintV188`) · 값 자체·기존 저장값(`1.5`/`1.65`) 유지 · 설정 안내 문구 갱신.
- **🟩 `v1.8.8-GLASSES-GREEN-RECT-FW-LEVEL-01` (P0)**: 추측 수정 없음. `docs/translator-v1-8-7-green-rect-diff.md` 에 v1.8.7 실기기 진단 실측 기록 추가 — `Br0.07/0.07 f 0` · `검정 비트맵`(D14) · `밝은 패턴`(D16) · 밝기 100% 모두 녹색 배경 재현 → 배제 완료 목록 갱신, 다음은 패키지명/화이트리스트·펌웨어 및 `adb` `dumpsys window`·`SurfaceFlinger` 비교. 진단 모드(`HudDiagV187`) 기본 `off` 유지.
- 검증: JVM **554건(debug)/554건(release)=1,108건 0 fail** (기준 543×2=1,086 + 신규 11×2: `V188SharedFeatureTest` 4 · `V188PhoneAuditTest` 5 · `V188GlassesTest` 2). `HudOverlapChecker` 겹침 0 · 실제 `HudView.onDraw` PNG `/workspace/downloads/balni_translator_v1_8_8/hud_v1_8_8_waiting_version.png`(대기 순검정 300,006/307,200=97.66% · `v1.8.8 · b21` · alpha<255 0 · stray 0). 서명 `e1044484…7a8462` 유지(versionCode 21 / versionName 1.8.8 · 폰 19,955,583B `2f664683…36b25c63` · 안경 6,864,200B `d3c6bbcf…56f08a10`). 실제 재시작 후 `es` 유지·듣는 중 보조 판별·설정 라벨 체감·녹색 사각형은 미확인(adb 0대).


## v1.8.7 (2026-12-31) — versionCode 20 · 자동인식 언어 고정(ja) 수정 · 전 언어 순수 한글 발음 1줄/균형 2줄 · 배속 1.35× 기본·50ms 청크 기본 ON·16ms 자막 · 안경 녹색 사각형 심층 대조+진단 모드

### 실기기 v1.8.6 제보 4건(자동인식 ja 고정 P0 · 한자 발음 P1 · 속도 P1 · 녹색 사각형 P0)
- **🌐 `v1.8.7-LIVE-AUTO-DETECT-STUCK-JA-01` (P0)**: Live `inputTranscription`·확정 원문에서 `LiveAutoLangV187.detect`(스크립트 + 라틴 움라우트/악센트 + 고빈도 어휘 + 경량 Gemini 보강 판별, `ko` 오갱신 차단) → `autoDetectedLang` 즉시 갱신 · `autoLangMode` 일 때만 · 상대(`ko`) 세션 입력만 · `me` 턴 전환 시 `syncLiveTargetWithTurn` 이 새 target 으로 재연결.
- **🈶 `v1.8.7-LIVE-HANGUL-PRON-NO-KANJI-AND-FIT-01` (P1)**: `PronHangulV187` — 전 언어 순수 한글 발음 필터(한자·가나·라틴·숫자 0자) + 전 언어 경량 보강 요청 프롬프트(한글만 출력 명시) + `layout`(짧은 문장 1줄 자동 축소 하한 20px / 긴 문장 어절 기준 균형 2줄) · `BubblePagePolicy` 페이지도 20px·2줄 기준.
- **⚡ `v1.8.7-LIVE-FASTEST-SPEECH-AND-TEXT-01` (P1)**: `LiveSpeechRatePolicy` 1.0/1.15/1.25/1.35(기본)/1.5/1.65× · `liveFastChunk50On` 기본 ON(`LiveFastChunkV187`) · 자막 스로틀 16ms(`LiveSubtitleThrottleV187`) · `AudioTrack` 시작 버퍼 ~42ms(`LiveOutputBufferV187`) · `LiveInterpreterToneV187` 즉각 동시통역 지시문 · TTS 클램프 2.0.
- **🟩 `v1.8.7-GLASSES-GREEN-RECT-DEEP-DIFF-01` (P0)**: 내비 v0.91 과 컴파일 매니페스트·테마 리소스·레이아웃·HudActivity/HudView 1:1 대조(`docs/translator-v1-8-7-green-rect-diff.md`). 남은 차이는 D14 `drawBitmap` 경로 유/무 · D16 콘텐츠 밀도 2가지 — 설정 `🟩 안경 녹색 사각형 원인 비교용 진단` 4택(끄기/진단 줄/검정 비트맵/밝은 패턴, 상태 메시지 `diag` 키) 추가. 실기기 육안 확인 전.
- 검증: JVM **543건(debug)/543건(release)=1,086건 0 fail** (기준 528×2=1,056 + 신규 15×2: `V187SharedFeatureTest` 6 · `V187PhoneAuditTest` 5 · `V187GlassesTest` 4). `HudOverlapChecker` 겹침 0 · `HudView.onDraw` 렌더 PNG 5장 `/workspace/downloads/balni_translator_v1_8_7/`(대기 순검정 97.66% · `v1.8.7 · b20` · es 1줄 21px / es 긴 2줄 21px / de 2줄 / ja 순수 한글 0자 · alpha<255 0 · stray 0). 서명 `e1044484…7a8462` 유지(versionCode 20 / versionName 1.8.7 · 폰 19,939,199B `2c5c4194…f3c2a926` · 안경 6,861,072B `f97c7540…0211b00`). 실제 Live 자동 언어 전환·전 언어 발음 보강 품질·배속/청크 체감·녹색 사각형 진단 모드는 미확인(adb 0대).


## v1.8.6 (2026-12-31) — versionCode 19 · 턴 전환 프리웜 · 자막 35ms · 배속 1.15× · 내 말 한글 발음 · 다운(턴 전환) 수정 · 안경 녹색 사각형 3개 A/B

### 실기기 제보 5건(다운 P0 · 녹색 사각형 P0 · 배속 · 내 말 소리 · 한글 발음) + 속도 4건 + 프리웜 1건 = 9건
- **⚡ `v1.8.6-LIVE-DUAL-SESSION-PREWARM-01` (P1)**: 이중 Live 세션 프리웜(설정 토글, 기본 OFF) — `LiveDualPrewarmPolicy` · 반대 턴 웜 세션 미리 연결(`startWarmSession`) · 오디오는 활성 세션만 · 턴 전환 시 준비된 웜 세션 즉시 승격(`liveClient ↔ liveWarmClient`, `liveActiveCid`) · 웜 거부/오류 시 단일 세션 자동 폴백(`livePrewarmDegraded`).
- **🧾 `v1.8.6-LIVE-SUBTITLE-THROTTLE-30MS-01` (P1)**: 부분 자막 최소 간격 80ms → 35ms(`LiveSubtitleThrottleV186` · 최신값 병합·trailing flush·세대 가드 유지).
- **🔊 `v1.8.6-LIVE-AUDIO-LOW-BACKLOG-01` (P1)**: 재생 백로그 상한 600ms → 300ms(설정 토글) · 공식 100ms(3,200B) 청크 유지 + 50ms(1,600B) 실험 토글(`LiveAudioTuningV186`).
- **📊 `v1.8.6-LIVE-LATENCY-TELEMETRY-01` (P2)**: `LiveLatencyTracker` — 첫 글자 · 첫 음성 · 백로그(ms) 실측을 폰 상태 줄에 표시.
- **🗣️ `v1.8.6-LIVE-SPEECH-PACE-SPEEDUP-01` (P1)**: `LiveAudioPlayer` `PlaybackParams().setSpeed(rate).setPitch(1.0f)` — 1.0/1.15(기본)/1.25/1.35× · 미지원 1.0× 폴백 · 비-Live `TextToSpeech.setSpeechRate` 연동(`ttsRate()`) · Live `systemInstruction` 간결 구어체 지시문(`LiveSpeechRatePolicy.conciseStyleClause()`).
- **👓 `v1.8.6-GLASSES-GREEN-RECT-REMAINING-3-AB-01` (P0)**: D8 `assembleDebug` 안경 A/B APK 별도 빌드·업로드(같은 서명 · `application-debuggable` · `baseline.prof` 없음) · D10 `HudActivity` `btClient.start()`·배터리·밝기 동기화를 첫 프레임 뒤 `window.decorView.post { runDeferredInit() }` 로 지연(내비와 동일) · D2 밝기 폴백을 내비 곡선(주간 1.0 / 야간 0.40, `GlassesBrightnessCurveV186`)으로. 실기기 육안 확인 전.
- **🛡️ `v1.8.6-CRASH-FREEZE-GUARD-AND-LOG-01` (P0)**: `BoundedSendQueue.poll` 의 `lock.wait()` `InterruptedException` 미처리 → 턴 전환 시 `senderThread.interrupt()` 가 `gemini-live-send` 스레드를 uncaught 예외로 죽여 앱 크래시하던 확정 경로 수정(poll 캐치 · `sendLoop` `catch (Throwable)`) · `LiveAudioPlayer` 전면 락 · `flush()` pause+flush(stop 제거) · 해제 트랙 재사용 `IllegalStateException` 가드 · `audioPlayback` 실행 거부 조각 버림 · `CrashRecorder.entryCount/restartNotice` + 메인 상단 재기동 크래시 안내(`CrashNoticePolicy`).
- **🔇 `v1.8.6-MINE-TURN-NO-GLASSES-AUDIO-01` (P1)**: `MineTurnAudioPolicy` — 내 말(`me`) 턴 `끄기(자막만)`(기본)/`폰 스피커만(상대방용)`(`setPreferredDevice(TYPE_BUILTIN_SPEAKER)` · 실패 시 음소거)/`안경 스피커` · 상대 턴은 기존 안경 스피커.
- **🔤 `v1.8.6-LIVE-MINE-HANGUL-PRONUNCIATION-01` (P1)**: `KanaHangulV186` 가나→한글 즉시 변환기 + 한자 독음 경량 보강(`buildReadingRequestJson`/`parseReadingText`, 6초 타임아웃, 세대 가드) → Live `me` 결과 `pronunciationHangul`·`SubtitleMessage.pronunciation` → 안경 MY_PRON 3줄(한국어/일본어/한글 발음).
- 검증: JVM **528건(debug)/528건(release)=1,056건 0 fail** (기준 505×2=1,010 + 신규 23×2: `V186SharedFeatureTest` 12 · `V186PhoneAuditTest` 9 · `V186GlassesTest` 3). `HudOverlapChecker` 겹침 0 · `HudView.onDraw` 렌더 PNG 4장 `/workspace/downloads/balni_translator_v1_8_6/`(대기 순검정 97.66% · 내 말 3줄 91.66% · alpha<255 0 · `v1.8.6 · b19`). 서명 `e1044484…7a8462` 유지(versionCode 19 / versionName 1.8.6 · 폰 19,920,531B `0ed7ed32…dd998595` · 안경 6,824,236B `9c5d9fe8…55d35368` · 안경 debug A/B 8,162,337B `e4a1fc8e…e13306c04a`). 실제 턴 전환 다운 해소·안경 녹색 사각형 A/B·배속 음질·폰 스피커 라우팅·한자 독음 품질은 미확인(adb 0대).


## v1.8.5 (2026-12-31) — versionCode 18 · Live 번역 대상을 턴에 맞게(상대=한국어·나=현지어) · 안경 밝기 0.02 제거 · 외국어 실시간 음성+한국어 자막

### 실기기 확정 버그 1건(P0) + 안경 잔광 1순위 가설 1건(P1) + 실시간 음성·자막 최적화 1건(P1) + 회귀 방지 1건(P2)
- **🎯 `v1.8.5-LIVE-TARGET-LANG-BY-TURN-01` (P0)**: 실기기 v1.8.4 제보 `"음성번역은 한국어로 해야지 일본어번역을 일본어로 안경에 띄우고 일본어로 말하면 어떻해?"` — `startLiveTranslator()`·`reconnectLiveNow()` 가 턴과 무관하게 `GeminiLiveClient(key, activeTargetLang(), "ko", …)`(예 `ja`) 로 고정 + `echoTargetLanguage:true` 라서 상대(일본어) 차례에도 일본어를 일본어로 출력했다. → `LiveTurnPolicy`(shared v185): `targetForTurn(turn, activeTargetLang)` — 상대 차례(`other`) → `ko`, 내 차례(`me`) → `activeTargetLang()` · `ECHO_TARGET_LANGUAGE=false` · `LiveProtocol.buildSetupMessage(targetLang, sourceLang, systemText, echoTargetLanguage=false)` (하드코딩 `true` 제거, 지시문에 방향 명시) · `liveSetupTarget` 상태 + `liveGeneration`/`liveListenerFor(gen)` 세대 가드(이전 세션의 늦은 자막·오디오·오류·종료 무시) · `sendStatus()`·`liveWatch` 에서 `syncLiveTargetWithTurn()` → 다르면 `reconnectLiveForTurn()`(재개 핸들·누적 자막 폐기 · 재생 flush · 안경 clear · 새 setup 재연결) · `broadcastLivePartial`/`finalizeLiveResult` 가 `liveSetupTarget` 으로 `OTHER_KO`/`MY_PRON` · 방향 · 배지 분기.
- **👓 `v1.8.5-GLASSES-GREEN-NOISE-NEXT-CHECK-01` (P1)**: 사전 감사(APK 1:1 대조) 최유력 가설 H1 — 기본 `eco=true` 로 무음 9초 뒤 창 밝기 **0.02(2%)** 강하(내비는 잠금 없음·하한 0.40). → `BrightnessSyncPolicy.applyPresets` sleeping 강하 삭제 · `GlassesNaviParityPolicy.shouldApplyPresets` 수면 제외 · `HudActivity` 폴백도 `sleeping=false` · `GlassesSleepBrightnessPolicy`(하한 0.40). D3 `bgPaint` 원복(PorterDuff SRC·isDither·isAntiAlias 제거) · D4 `window.setFormat(PixelFormat.OPAQUE)` 제거 · D5 `HudPeriodicRedrawPolicy.ENABLED=false`(700ms 주기 갱신 기본 꺼짐). 실기기 육안 확인 전 — 잔광 소멸은 미확정.
- **🔊 `v1.8.5-FOREIGN-REALTIME-VOICE-AND-KO-TEXT-01` (P1, B2~B7)**: `interrupted` 수신 시 오디오 `flush()` + 누적 폐기 + 안경 clear + `audioEpoch` 로 대기 오디오 폐기 · `LiveAudioBacklogPolicy`(48B/ms · 600ms 상한 · 오래된 조각 건너뜀, 마지막 조각은 재생) · B6 `BoundedSendQueue`(8프레임=0.8초) + 전용 `gemini-live-send` 스레드로 마이크 스레드 비블로킹 · B5 `inputTranscription` → `LiveServerEvent.inputText` → `liveInputAcc` 로 원문 표시 · B7 HUD 모드 하드코딩 정리.
- **🧪 `v1.8.5-TRANSLATION-DATA-REFINEMENT-01` (P2)**: 반복 오류 패턴(언어 혼선·무음·지연·정지 후 잔존·안경 미표시·겹침) 회귀 방지 테스트 22건(`V185SharedFeatureTest` 10 · `V185GlassesTest` 3 · `V185PhoneAuditTest` 9) · GitHub `translator-feedback` 404(0건) 재확인.
- 검증: JVM **505건(debug)/505건(release)=1,010건 0 fail** (기준 483×2=966 + 신규 22×2). `HudOverlapChecker` 겹침 0 · `HudView.onDraw` 렌더 PNG 4장 `/workspace/downloads/balni_translator_v1_8_5/`(대기 순검정 97.66% · alpha<255 0 · `v1.8.5 · b18`). 서명 `e1044484…7a8462` 유지(versionCode 18 / versionName 1.8.5 · 폰 19,887,763B 4f5f9d0a…42a963b4 · 안경 6,800,844B dd31cf77…cd1a59f6). 실제 Google Live 턴별 대상 전환·interrupted·실기기 잔광 소멸은 미확인(adb 0대).

## v1.8.4 (2026-12-30) — versionCode 17 · Live setup 첫 프레임 보장(setup 1번) · 안경 주기 화면 갱신

### 실기기 100% 확정 1007 레이스 1건(P0) + 안경 배경 잔상 남은 실험 1건(P1)
- **⚡ `v1.8.4-LIVE-SETUP-FIRST-GATE-01` (P0)**: 실기기 v1.8.3 스크린샷 `실시간(Live) 연결이 안 되어 기존 번역 방식으로 자동 전환했어요 (종료 1007: First message in the stream must be a setup message)` — `out = o` 가 `sendTextFrame(setup)` 보다 먼저 대입돼, 돌고 있던 마이크 스레드가 setup 보다 먼저 realtimeInput.audio 를 보내 Google 이 즉시 1007 로 종료했다. → `GeminiLiveClient`: `@Volatile setupSent`·`setupComplete` 를 `connect()`/`runLoop()` 시작·`finally` 에서 false 초기화 + `framer.clear()`, 업그레이드 뒤 setup 프레임(FIN|OP_TEXT `0x81`·마스킹)을 `writeLock` 안에서 소켓 `o` 에 직접 기록·flush 한 뒤에야 `setupSent = true` → `out = o`, `sendAudio` 는 `LiveSetupOrderPolicy.canSendAudio(running, setupSent, setupComplete)` 엄격 가드(아니면 오디오 0건·framer.push 도 안 함), `setupComplete` 수신 시 `framer.clear()` 후 `setupComplete = true` 로 깨끗한 첫 100ms 프레임부터 전송. `LiveSetupOrderPolicy`(v184): `canSendAudio` · `inspectClientFrame`(첫 바이트 `0x81`·마스킹 비트 `0x80`·언마스크 JSON 최상위 키가 정확히 `setup`) · `isValidSetupFirstFrame`.
- **👓 `v1.8.4-GLASSES-PERIODIC-REDRAW-01` (P1)**: 내비와 남은 마지막 동작 차이 — `HudView` 가 `onAttachedToWindow`~`onDetachedFromWindow` 동안 `HudPeriodicRedrawPolicy.INTERVAL_MS`(700ms · 500~1000ms 범위) 마다 `postInvalidate()`(`attachedToWindow && periodicRedrawAllowed` 일 때만), `HudActivity` 가 슬립 시 false·깨면 true·`onStart` 는 `!sleeping`·`onStop`/`onDestroy` 는 false, `onDetachedFromWindow` 에서 `removeCallbacks(periodicRedraw)`.
- 검증: JVM **483건(debug)/483건(release)=966건 0 fail** — 신규 `V184SharedFeatureTest`(6)·`V184GlassesTest`(3)·`V184PhoneAuditTest`(4). `HudOverlapChecker` 겹침 0 · `HudView.onDraw` 렌더 PNG 4장 `/workspace/downloads/balni_translator_v1_8_4/`(대기 순검정 97.67% · alpha<255 0 · `v1.8.4 · b17`). 서명 `e1044484…7a8462` 유지(versionCode 17 / versionName 1.8.4). 실제 Google Live setupComplete·⚡ 연결과 안경 실기기 잔상 소멸은 미확인(adb 0대).

## v1.8.3 (2026-12-30) — versionCode 16 · Live 1007 종료 사유 표시 · 100ms 청크 · Live 텍스트 입력 가드

### 실기기 `종료 1007` 사유 표시 1건(P0) + 공식 100ms 청크(P1) + 오디오 전용 가드(P2)
- **⚡ `v1.8.3-LIVE-CLOSE-REASON-VISIBLE-01` (P0)**: 실기기 v1.8.2 스크린샷 `실시간(Live) 연결이 안 되어 기존 번역 방식으로 자동 전환했어요 (종료 1007)` — `wss://` 업그레이드·API 키 인증은 성공했고 Google `BidiGenerateContent` 가 JSON 필드 오류(`1007 INVALID_FRAME_PAYLOAD_DATA`)로 연결을 닫았다. 기존 코드는 CLOSE 프레임의 2바이트 코드만 읽고 `payload[2..]` 의 정확한 영문 사유를 버렸고, `tvNotice` 가 결과 카드 맨 아래에 숨어 스크롤해야만 보였다. → `LiveCloseReasonPolicy`(v183) · `GeminiLiveClient.closeReasonOf(payload)`(UTF-8 디코드 · 제어문자·개행 정리 · 160자) · `onClosed` 사유 `close:1007: <사유>` · `onError(1007, "Live WebSocket 종료 코드 1007: <사유>")` · `LiveSessionPolicy.REASON_MAX` **24 → 160** 으로 필드명 비절단 · `TranslatorRuntime.onLiveError` 가 `종료 1007: <사유>` 를 만들고 `fallbackNoticeForReason` 로 폴백 안내 줄에 그대로 표시 · **`tvNotice` 를 메인 화면 상단(상태·음량 줄 바로 아래, 스크롤 밖 root)** 으로 이동.
- **🎚️ `v1.8.3-LIVE-CHUNK-100MS-OFFICIAL-01` (P1)**: 공식 live-translate 문서(`Chunk Size and Latency: Send audio in chunks of 100ms`, 3,200 bytes)에 맞춰 `LiveAudioPolicy.FRAME_MS` **20 → 100** (`FRAME_BYTES` 640 → **3,200**).
- **🚫 `v1.8.3-LIVE-NO-TEXT-INPUT-GUARD-01` (P2)**: 공식 문서 `"Only audio input is supported for translation. Text input is not supported."` — `LiveProtocol.buildTextMessage`·`GeminiLiveClient.sendText` 제거, `submitText` 의 Live `realtimeInput.text` 경로 제거(직접 입력은 기존 번역 경로). 텍스트 요청 중에는 Live 마이크 입력(`feedLiveAudio`)·오디오 출력(`onAudio`)·자막(`onLiveText`)을 쉬어 겹치지 않게 함.
- 검증: JVM **470건(debug)/470건(release)=940건 0 fail** — 신규 `V183SharedFeatureTest`(6)·`V183PhoneAuditTest`(5). `HudOverlapChecker` 겹침 0 · `HudView.onDraw` 렌더 PNG 4장 `/workspace/downloads/balni_translator_v1_8_3/`(순검정 97.66% 대기 · alpha<255 0 · `v1.8.3 · b16`). 서명 `e1044484…7a8462` 유지(versionCode 16 / versionName 1.8.3). 실제 Google Live 세션의 1007 필드 오류 문구·100ms 청크 체감은 실기기·실 API 키 미확인(adb 0대).

## v1.8.2 (2026-12-30) — versionCode 15 · Gemini Live WSS 주소 수정 · 실시간 저지연 · 안경 바탕 순검정 강제

### 실기기 `⚡` 미표시 확정 버그 1건 + 저지연 지시 1건 + 안경 배경 조사·강화 1건
- **⚡ `v1.8.2-GEMINI-LIVE-WSS-URL-FIX-01` (P0)**: `GeminiLiveClient` 의 `URL(LiveEndpointPolicy.WS_ENDPOINT)` 제거 — `java.net.URL` 은 `wss://` 를 몰라 매번 `MalformedURLException: unknown protocol: wss` 를 던졌고 `catch` 가 `onError` 없이 삼켰다. → `LiveEndpointPolicy.parseEndpoint()`(`java.net.URI`)로 호스트·포트·경로 파싱, `SSLSocketFactory.createSocket(endpoint.host, endpoint.port)` + HTTPS 호스트 이름 검증·SNI, 업그레이드 응답 `httpStatusOf`/`isUpgradeAccepted`(101만 성공). `catch` 에서 `listener.onError(0, LiveSessionPolicy.exceptionMessage(e))` 호출, `onLiveError` 는 `isTransportError(0)` 이면 예외 이름을 안내 줄에 남기고 `onClosed` 가 재연결 예약(500ms→1000ms, 2회 뒤 사유와 함께 폴백). 재연결 안내 줄에도 사유(`reconnectingNotice`). 요청 헤더 RFC 6455 + `x-goog-api-key`·User-Agent `BalniTranslator/1.8.2`·`Origin` 없음.
- **🚀 `v1.8.2-LIVE-AUDIO-LOW-LATENCY-01` (P1)**: `LiveAudioPlayer` 버퍼 `rate*2/5`(200ms·9,600B) → `LiveLowLatencyPolicy.outputBufferBytes`(24kHz 4,000B = **83ms**, 기기 minBuf 이상) + `PERFORMANCE_MODE_LOW_LATENCY`. `AudioTrack.write` 블록이 수신 스레드를 막지 않게 오디오 전용 단일 스레드(`gemini-live-audio`)로 분리(종료 시 `shutdownNow`). 부분 자막 스로틀 **200ms → 80ms**, 폰 `streamingPreview` 즉시 갱신, 80ms 창 끝에 마지막 조각 재전송(trailing flush — Live·폴백 `onPartial` 둘 다). v1.8.1 `released`/`flush()`·TTL 가드 유지.
- **👓 `v1.8.2-GLASSES-BG-HARD-BLACK-INVESTIGATION-01` (P1)**: 내비(rokid-maps)와 전수 대조로 남은 미세 차이 3가지 — ① `HudActivity.onCreate` 에서 `setContentView` 전에 `window.setFormat(PixelFormat.OPAQUE)`(불투명 표면) ② 내비와 같은 `applyWakeFlags()`(`setShowWhenLocked`/`setTurnScreenOn` + `FLAG_SHOW_WHEN_LOCKED`/`FLAG_TURN_SCREEN_ON`) ③ `HudView.bgPaint` 에 `xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)` · `isAntiAlias = false` · `isDither = false`(alpha=255 순검정 강제). 렌더 PNG 4장 픽셀 히스토그램: 순검정 97.66%(대기) / 89.06%(자막+답장) / 93.93%(내 말) / 97.34%(대기+안내), alpha<255 0px, 콘텐츠 바깥 비검정 0px, 채움 박스 0건.
- 검증: JVM **459건(debug)/459건(release)=918건 0 fail** — 신규 `V182SharedFeatureTest`(6)·`V182PhoneAuditTest`(4)·`V182GlassesTest`(3). HUD 겹침 0 · `badBackgroundPixels=0` · `v1.8.2 · b15`. 서명 `e1044484…7a8462` 유지(versionCode 15 / versionName 1.8.2). 실제 Live 키 연결·실기기 잔광·체감 지연은 미확인(adb 0대).

## v1.8.1 (2026-12-30) — versionCode 14 · Gemini Live setup 수정 · 안경 내비 1:1 · 정지 TTS 즉시 폐기

### 실기기 확정 버그 2건 + 안경 화면 제보 1건
- **⚡ `v1.8.1-GEMINI-LIVE-SETUP-FIX-01` (P0)**: `gemini-4-live-translate` 공식 `setup` 스키마 — `inputAudioTranscription`/`outputAudioTranscription` 을 `setup` 최상위로 이동 · `generationConfig.translationConfig:{targetLanguageCode, echoTargetLanguage:true}` 추가(BCP-47 정규화) · 에이전트용 `realtimeInputConfig.automaticActivityDetection` 제거. 폴백 안내에 실패 코드 표시(`Live 400/401/403`, `종료 1008/1011`, `close:<코드>` 등), WebSocket CLOSE 코드 파싱, `x-goog-api-key` 헤더 유지.
- **👓 `v1.8.1-GLASSES-SIGNAL-NOISE-PARITY-01` (P1)**: 내비와 남은 4가지 코드 차이 통일 — 기본 밝기는 시스템 기본 밝기 그대로(프리셋은 야외/절전/저전력일 때만 · eco 0.5 상한 제거) · `HudView.onDraw` `super.onDraw` 먼저 → `drawRect` · glasses·shared `minSdk 28` · 안경 release 비축소 빌드(R8 off, 같은 debug 서명 키 유지 · 안경 APK 6.46MB).
- **🛑 `v1.8.1-STOP-FLUSH-TTS-QUEUE-01` (P1)**: `TranslatorService.ttsEpoch` 세대 가드 — 정지/비정상 종료/서비스 정리 시 `flushTtsQueue()` 로 `tts.stop()`·`pendingTts`·타임아웃 핸들러·`ttsPendingUtterances` 즉시 비움, 발화 ID `utt-<epoch>-<seq>` 로 늦은 `onDone` 무시. 대기 문장 **TTL 10초** 초과 폐기(`TtsSentenceQueue.drainAll(now)`·`doTts`). `LiveAudioPlayer` `released` 가드·`flush()` + `onAudio` `liveActive && sessionActive` 확인 — 정지·폴백 뒤 늦은 Live 오디오 재생 0건.
- 검증: JVM **446건(debug)/446건(release)=892건 0 fail** — 신규 `V181SharedFeatureTest`(4)·`V181GlassesTest`(4)·`V181PhoneAuditTest`(5). HUD 겹침 0. 렌더 PNG 4장 배경 `#000000`·`v1.8.1 · b14`. 서명 `e1044484…7a8462` 유지(versionCode 14 / versionName 1.8.1). 실제 Live 키 연결·실기기 잔광·정지 음성 0건은 미확인(adb 0대).

## v1.8 (2026-12-30) — versionCode 13 · Wave 2 16건 + Gemini Live 동시통역

### ⚡ Gemini Live 실시간 동시통역 (`v1.8-GEMINI-LIVE-TRANSLATE-WS-01`, 기본 ON)
- `gemini-4-live-translate` · `BidiGenerateContent` WSS. 외부 라이브러리 없이 `SSLSocket` 위 RFC 6455 WebSocket 직접 구현(`WebSocketFrameCodec`·`GeminiLiveClient`·`LiveProtocol`). 키는 `x-goog-api-key` 헤더로만.
- 16kHz PCM 20ms 프레임 업링크 → 실시간 텍스트 자막 + 24kHz PCM `AudioTrack` 재생. 최대 60분 · `goAway` 재개 핸들 갱신 · 120초 무입력 종료/재연결 · 2회까지 백오프 재연결.
- 설정 토글(기본 ON, 끄면 방법 A) · `429/401/403/400/404`·연속 실패 시 기존 방식 자동 폴백 + 안내 · 무료 티어 음성 활용 고지 문구(`LiveSessionPolicy.PRIVACY_NOTICE`).

### Wave 2 16건
- **👓 `#16 GLASSES-BG-PARITY-WITH-NAVI-01`**: 테마·매니페스트(`nosensor`·`Fullscreen`)·`HudActivity` 창 배경 지정 제거·`BrightnessSyncPolicy`(시스템 밝기 연동+절전/저전력/야외/eco 배율)·`HudView` `bgPaint` drawRect — `Balni 내비` 와 1:1.
- **⚡ `#4 SIMULTANEOUS-STREAM-A-01`**: 1:1·wide 청커 1.5초/120ms/0.70/4초(de·ja 8.5초 유지), 무음 구간 dip 무시, 문장 단위 TTS `QUEUE_ADD`(발화 중 보류·중복 0·큐 소진 시에만 게이트 해제).
- **🌐 `#9 NET-FALLBACK-LATENCY-01`**: connect 3s · read 8s · 9초 예산 · 스트림 4xx(429) 비스트리밍 폴백 금지 · 백오프 300/700/1200 · `UtteranceQueue` 4 · `streamingPreview` 폰 메인 카드 표시.
- **🎙 `#10 TTS-MIDUTTERANCE-MIC-RESET-01`** · **🔁 `#13 INTERRUPT-TURN-OVERRIDE-01`** · **📄 `#14 STREAM-PARTIAL-PAGES-STALE-01`** · **⚠️ `#15 LONG-WARN-DURING-SPEECH-01`** · **🔄 `#16-orig REPLAY-PARTIAL-SUBTITLE-01`** · **🧹 `#17 GATE-UNTIL-MS-CLEANUP-01`**(`gateUntilMs` 제거) · **⏳ `#18 DEFERRED-REPLY-ORPHAN-01`**(1.5초 폴백).
- **🎙 `S2-T01~T06`**: 안경 직접 녹음 번역 중 마이크 유지·파편 폐기·범위/언어 반영 · 세션 중 설정 변경 마이크 루프 재시작 · TTS 초기화 전 첫 문장 보관 재생 · TTS 타임아웃 60초 · BT A2DP +250ms 쿨다운 · `clear_reply` 자막 타이머 유지.
- 검증: JVM **433건(debug)/433건(release)=866건 0 fail** — 신규 `V18SharedFeatureTest`(13)·`V18GlassesTest`(3)·`V18PhoneAuditTest`(6). HUD 겹침 0. 렌더 PNG 4장 배경 `#000000`. 서명 `e1044484…7a8462` 유지(versionCode 13 / versionName 1.8). 실제 Gemini Live 키 연결·실기기 음질은 미확인.

## v1.7.4 (2026-12-30) — versionCode 12 · Wave 1

### P0·안정성 핵심 9건 (Wave 2 · 2차 점검 · v1.8 은 대기)
- **🔁 `RESTART-RACE-MIC-FIX-01` (P0-1)**: `TranslatorService.serviceToken`(AtomicLong) — `TranslatorRuntime.onServiceStopped(serviceToken)` 이 최신 토큰과 일치할 때만 세션 종료(`instance = null` 도 `instance === this`), `stopSession()` 토큰 즉시 무효화. 마이크 개방·해제를 단일 `micWorker` 로 직렬화, `micReleasedLatch` 최대 250ms 대기는 워커에서만(메인 무대기).
- **👓 `GLASSES-SUBTITLE-WAIT-FIX-01` (P0-2)**: `GlassesLink.lastSubtitleJson`/`resendLastSubtitle()` · 재연결 시 마지막 자막 재전송 · `StatusMessage.sessionActive(sa)` + 안경 조기 clear 1.5초 레이스 가드 · 안경 대기 화면 우하단에 실제 설치 버전 **`v1.7.4 · b12`**(13px DIM).
- **⬛ `GLASSES-BLACK-OPTICAL-CHECK-01` (P1-3)**: `HudActivity` `window.setBackgroundDrawable(ColorDrawable(BLACK))` + `decorView.setBackgroundColor(BLACK)` · 테마/레이아웃/HudView 순검정 유지 · 렌더 PNG 4장 배경 RGB `#000000` 자동 단언.
- **✂️ `CHUNKER-TAIL-SILENCE-REQ-01` (P1-5)**: `ChunkerTailPolicy.shouldSendFinal(voicedMs, partsSent)` — chunk 뒤 남은 꼬리 침묵(0.4~0.8초)의 중복 final 차단(폰·안경 경로). `de·ja` 8.5초 청커 유지.
- **⏱ `TTS-LOCKED-TIMER-STUCK-01` (P1-6)**: `TtsTimerPolicy` — `LOCKED`(TTS) 중 만료된 표시/답장 타이머를 400ms 재예약(답장 남은 초 연장), TTS 중 탭의 타이머 취소 가드.
- **🎙 `SOFT-VOICE-GAIN-THRESHOLD-01` (P1-7)**: `SoftGainPolicy` 1~6×(게인 도메인 통일) · 문턱 `max(90/70, 소음×1.9)` · 히스테리시스 0.65 · `PrerollBuffer(300ms)` 실제 프리롤 · `minSpeech 150` · 50ms 서브프레임.
- **🔇 `NOISY-ENV-SNR-GATE-01` (P1-8)**: SNR 2프레임 연속 게이트(`nf×1.5+40`) · `NoisyEnvPolicy` 평탄 지속 소음(3초↑·CV≤0.18)만 전송 차단+안내+세션 적응 상한(×1.15, 최대 900) — 변조 있는 태블릿 스피커 400·800·1200 RMS 보존.
- **🩺 `MIC-DEATH-RECOVER-01` (P2-11)**: `rec.read<0`/예외 시 세대 토큰 검사 후 같은 소스 자동 재개(최대 2회)+안내.
- **🔄 `MIC-SOURCE-FALLBACK-RESET-01` (P2-12)**: 약한 이득 폴백은 그 소스에서 발화가 잡혔을 때만 · `preferredMicSource` 로 일시정지 뒤 재개 시 마지막 성공 소스부터.
- 검증: JVM **411건(debug)/411건(release)=822건 0 fail** — 신규 `V174SharedFeatureTest`(13)·`V174GlassesTest`(4)·`V174PhoneAuditTest`(9). HUD 겹침 0. 서명 `e1044484…7a8462` 유지(versionCode 12 / versionName 1.7.4).

## v1.7.3 (2026-12-29) — versionCode 11

### 실기기 제보 3건(안경 옅은 녹색 잔광 · 연속 발화 답변힌트 · 태블릿 스피커 음성) 반영
- **⬛ `HUD-FORCE-PURE-BLACK-01` (P0-1)**: v1.7 투명 바탕 원복 — `themes.xml` `windowBackground`/`colorBackground` 리터럴 `#000000` · `windowIsTranslucent=false` · `activity_hud.xml` 루트 `#000000` · `HudView.setBackgroundColor(Color.BLACK)` · `HudView.onDraw()` 첫 줄 `canvas.drawColor(Color.BLACK)` · `HudFrame.background = 0xFF000000`. R8 `isShrinkResources` APK에서도 레이아웃·테마 보존 확인, `EcoModePolicy` 밝기(0.5/1.0/0.02/0.2)는 무변경. `HudView.onDraw` 실제 렌더 PNG 추출(배경 0xFF000000 · 겹침 0).
- **⏸ `CONTINUOUS-TRANSLATE-DEFER-REPLY-01` (P1-2)**: `ReplyHintDeferPolicy` — 중간 chunk(`finalPart=false`) · `UtteranceQueue` 잔여 · 상대 VAD 발화 중(`onMicSpeechActivity`/`glassesVad.speaking`)이면 Gemini 답변 후보를 억제하고 `LISTEN_OTHER` 유지(실시간 한국어 번역만 연속). 발화 완전 종료(침묵+대기열 0) 뒤에만 `REPLY_WAIT` 1회. 중간 후보는 보관 후 마지막 결과에 후보 없을 때 1회 사용. 3조각 연속 발화 회귀 테스트.
- **🎙 `VAD-NOISEFLOOR-SPIKE-TABLET-FIX-01` (P0-3)**: `AdaptiveVadDetector` `maxNoiseFloor 220` · `maxThresholdRms 380` · 정지 중간 볼륨(`rms > 220`) 상승 학습 차단 · 무음(`rms < noiseFloor×0.5`) 시 `silenceDecayRate 0.40` 빠른 하향 · `thresholdCapped`/`noiseFloorCapped`. `MicSourcePolicy` WIDE `자동` = MIC 우선, 약한 이득(4초 최대 RMS < 150)이면 MIC 폴백. `MicMeterPolicy.line` 에 `소음 n/220 · 문턱상한` 표시. 400~1,200 RMS 60초 스피커 음성 시뮬레이션 초반·중반·후반 `SPEECH_START` 회귀 테스트.
- 검증: JVM 385건(debug)/770건(debug+release) 0 fail — 신규 `V173SharedFeatureTest`(9)·`V173GlassesTest`(4)·`V173PhoneAuditTest`(5). HUD 겹침 0. 서명 `e1044484…7a8462` 유지(versionCode 11 / versionName 1.7.3).

## v1.7.2 (2026-12-28) — versionCode 10

### P0 실기기 제보 4건(53~56) + 전 세계 점검 대기 목록 1~52 반영
- **🎬 `VAD-CONTINUOUS-SPEECH-P0-01` (P0-53)**: `AdaptiveVadDetector` 재설계 — 3프레임 워밍업·저분산(정지) 프레임만 소음 바닥 학습·`noiseFloor` 상한 900·음성 프레임은 소음 바닥 오염 금지·최소 발화 180ms → 영상/말이 먼저 나오는 상태에서 번역 시작해도 즉시 `SPEECH_START`, 일정 소음 650 오발화 0.
- **🎚 `MIC-LEVEL-METER-AND-SOURCE-P0-01` (P0-54)**: `MicSourcePolicy`(자동: VOICE_RECOGNITION→2.5초 저이득 시 MIC 폴백, 수동 MIC/VR) · 폰 메인 화면 실시간 음량 막대·문턱·수집 상태(`듣는 중`/`소리 감지됨`/`일시정지`/`번역 중`)·입력 소스 표시 · 안경 경로도 표시.
- **🔗 `GLASSES-SEQ-RESYNC-P0-01` (P0-55)**: `GlassesSeqTracker` — SPP `chunk.seq` 갭 감지 즉시 재동기화(버퍼만 정리 후 계속 수신), 중복 드롭, `0,1,2,4,5` 회귀 테스트.
- **🔁 `AMBIENT-KEEP-LISTEN-OTHER-P0-01` (P0-56)**: `AmbientTurnPolicy` — `주변 전체`(WIDE) 모드에서 표시 종료·10초 답장 대기·3초 자동 이어듣기 뒤에도 `LISTEN_OTHER` 유지(1:1 은 기존 `LISTEN_ME`).
- **📄 `BLANK-MAIN-PAGE-DROP-FIX-01` (1)**: `main` 이 비어도 `koSource`/`original` 이 있으면 자막 통과 + 내 말 발음 페이지 폴백(`encode→decode→HudLayoutEngine.build` 왕복 테스트).
- **🌐 `BLOCKED-NET-FAST-FALLBACK-01` (2)**: 차단망 학습(검증 안 된 망 타임아웃 1회 → 5분간 1회 시도) + 자동감지·오프라인 첫 턴 언어 선택 안내·ML Kit 순차 폴백, 오디오 시도 2회·데이터 절약 1회.
- **🌍 `PRETRIP-OFFLINE-WIZARD-01` (3)**: 설정 `출국 전 오프라인 준비` 카드(15개 언어 칩·ML Kit 모델·오프라인 팩·복구 문장·응급번호·현지어 TTS 테스트·준비 현황). 30문장 확장은 한도 검토 후 보류.
- **🔊 `REPLY-WAIT-OTHER-CONTINUE-01` (4)**: 답장 대기 중 외국인 이어 말(한국어 음절 없음) → 답장 대기 해제 후 상대 말 번역으로 전환.
- **💴 `KEYINFO-*` (5·35·36·51)**: 일본 万/億円·NT$/HK$/S$/US$·RM·₹/lakh/crore·통화코드·루블/lira/reais/soles/TL/ريال·유럽식·`14.30 Uhr`·`年月日`·아랍/중국/힌디 12시간제·전각 `￥１，５００`·벵골/크메르/미얀마/구자라트/타밀 숫자.
- **🆘 `EMERGENCY-*` (6·39·40)**: 응급 카드 국가 선택·벨기에 112/101/1733·en-GB 999 vs US 911·ar 고정 해제·국가 27개 추가·미국 "(예시)" 제거·의료 카드 한+영(＋현지어) 병기.
- **🇩🇪 `GERMAN-LONG-SPLIT-FIX-01` (7)**: de/ja 종료 무음 1,100ms·최소 분할 8.5초·문장 끝 우선 80ms 절단·뒷조각 문맥 전달.
- **🖥 HUD (8·11·15·45·46·48·50)**: 말풍선 글자 크기 반영·말풍선 발음 카드·상태줄 ASCII(`MIC`/`MUTE`/`LOCK`/`! 저전력`)·태국어 줄간격 1.35×·상대 원문 페이지 분배·답장 3칸+안내 생략·광둥어 6성·레거시 `\n`/RTL·RTL 답장·스트립 정렬.
- **🗣 `SPEAKER-GENDER-REGIONAL-PROMPT-01` (9)**: 화자 성별 설정·태국어 ครับ/ผม·ค่ะ/ฉัน·지역 표현(vosotros·망글리시·벨기에·인도네시아) 프롬프트.
- **🔤 LOCALE (10·38·49)**: 감지 변이 보존·es-AR/CO/CL/PE→es-419·en-AU 변이·zh-yue→yue·지원 밖 언어 감지어 보존.
- **📡 네트워크·안정성 (12·13·14·17·18·19·21·22·26)**: 캡티브 포털 복원·오프라인 팩 세션 무관 수신·직접 말하기 TTS 현지어·직접 입력 턴 보정·번역 중 캡처 유지·APK 전송 실패 감지/90초 상한·마이크 비차단 정지·짧은 통화 자동 OFF·비정상 종료 초기화.
- **⚡ SPP·최적화 (20·23·24·25·27·28·29·30·31·32·33)**: CLEAR 순서 역전 방지·제어 메시지 예약 칸·기록함 비동기 쓰기·오프라인 팩 라벨 자동감지 통일·**R8 코드·리소스 축소**(폰 18.9MB·안경 1.41MB)·WAV 백그라운드 인코딩·스트림 200ms 스로틀/프레임 캐시·세션 중 타이머만·요청 본문 용량 예약·안경 마이크 200ms 조각·API 키 캐시.
- **✂️ TextCut (34·42·43·44)**: 유니코드 낱말 중간 절단 방지·아랍 시각 보호·금칙 문장부호 줄머리 방지·한일 숫자단위 보호·독일어 하이픈 분절.
- **🛟 기타 (16·37·41·47·52)**: 생활 편의 정책(팁·날짜 병기·벨기에 프리셋 — UI 노출은 축소)·응급번호 오탐 제거·상대 안내 기록함 조건·스트림 `\uXXXX` 디코드·인도네시아 응급 키워드.
- 검증: JVM 367건(debug)/734건(debug+release) 0 fail — 신규 `V172SharedFeatureTest`(24)·`V172PhoneAuditTest`(10). HUD 겹침 0. 서명 `e1044484…7a8462` 유지.

## v1.7.1 (2026-12-27) — versionCode 9

### 오류 점검 대기 목록 1~12번 전부 반영 (+v1.7 실기기 제보 1건)
- **🎤 `CHUNK-DROP-FIX-01`**: 4.5초 호흡 틈·12초 강제 분할 뒤 번역 중(`pendingRequest`)이라 마이크 루프가 `vad.reset(); chunker.reset()` 으로 뒷말을 버리던 v1.7 회귀 수정 — `continuingUtterance` 로 뒷조각 계속 수집·조각 번호(0,1,2…) 부여(폰·안경 경로), 남은 무음/후속 발화는 VAD 종료로 별도 조각 처리. 답장 음성 인식은 `partIndex == 0`·`turn == "me"` 일 때만(`handleReplyVoice` 오인 차단), 상대 후속 말이면 앞 결과로 열린 답장 대기 종료, 조각 결과는 같은 화자 턴으로 맞춤(`expectedState`).
- **🎙 `REPLY-MIC-RESUME-FIX-01`**: STT 콜백에서 상태와 상관없이 항상 `resumePhoneMic()` — 10초 만료·`KIND_PICK`·안경 1탭이 먼저 와도 폰 마이크가 죽지 않음. 기한이 지났으면 `remainMs = 1.5초` 로만 더 듣기.
- **📥 `UTTERANCE-QUEUE-FIX-01`**: `TRANSLATING` 중에도 마이크 캡처(`translatingMic`)로 다음 발화를 실제로 `utteranceQueue` 에 큐잉하고 결과 뒤 `drainUtteranceQueue()` 로 이어 번역(폰·안경). `RESULT_OTHER` 를 `SHOW_OTHER`·`REPLY_WAIT` 에서도 받아 둘째 조각 뒤 턴이 `me` 로 남지 않게 `TurnStateMachine` 수정(`RESULT_MINE` 은 `SHOW_MINE` 유지).
- **⚡ `STREAM-LEAN-FALLBACK-01`**: 스트림 `truncated=true` 에서 lean 재요청이 누락되던 것 수정 — `StreamRetryPolicy.afterStream` (DONE · RETRY_LEAN · SAFETY · FALLBACK_NON_STREAM). 스트림 JSON 미완성 절단·연결 끊김에 남은 글자가 있으면 비스트리밍 재시도 없이 바로 lean 1회(`retryLean`).
- **📐 `BUBBLE-PAGE-FIT-FIX-01`**: `BubblePagePolicy` — 말풍선 실측 안쪽 폭 380px·태그 폭 제외·줄 수(내 말 ①28px·3줄 ②18px·2줄 ③24px·4줄, 상대 말 28px·답장 유무로 3/5줄·원문 18px·2줄)로 분배, 페이지 수 = 세 갈래 최대 페이지 수(긴 원문 페이지 숨김 0), 페이지 줄을 `\n` 그대로 넘겨 렌더러 `pageWrap` 이 다시 줄바꿈하지 않음(태국어 단어 경계 보존), `HudLayoutEngine` 발음 조각(`mainIsPronFragment`) 우선.
- **🛡 `SESSION-GEN-GUARD-01`**: `SessionGeneration`(`startSession`/`stopSession` 마다 bump) — `handleOutcome`·`showStreamingPartial`·`sendFavorite`·직접 답변·`generateQuickGist`·`requestRescue`·`requestOfflinePack` 의 늦은 응답 폐기, `GeminiClient`/`TranslatorRepository` `isCancelled` 로 HTTP 취소(`cancelled=true`, `FallbackPolicy.KIND_CANCELLED` → ML Kit 폴백 없음).
- **☎ `CALL-MODE-AUTO-OFF-FIX-01`**: `EchoGuard.onCallActive` 통화 true→false 전이에서만 모드 리셋(비활성 프레임 무시), `CallTranslationPolicy.armOnCall`/`shouldAutoOffNow` — 통화를 최초 감지한 뒤 비활성 전이에서만 자동 OFF. 안경 경로는 `pollCallModeOnGlassesPath` 0.5초 폴링으로 `AudioManager.mode` 감지.
- **🔄 `FGS-LIFECYCLE-FIX-01`**: `onStartCommand` 세션 없음·`intent==null` 즉시 종료(`START_NOT_STICKY`), FGS 기동 예외 롤백(`onServiceStartFailed`), `onTimeout`·`onDestroy` → `onServiceStopped()` 동기화, 마이크 경로 변경용 서비스 재시작(`beginServiceRestart`)은 세션 유지.
- **🌐 `AUTOLANG-OFFLINE-MLKIT-01`**: `AutoLangDetect.effectiveTargetLang` 을 오프라인 ML Kit 지원 판단·폴백·데이터 절약 STT 언어·안내 문구에 통일 적용.
- **🔇 `OFFLINE-STT-MIC-SUSPEND-01`**: 오프라인 ML Kit·데이터 절약 STT 전후 `suspendPhoneMicForStt()`/`resumePhoneMicAfterStt()`.
- **📡 `SPP-ASYNC-QUEUE-FIX-01`**: `SppOutboundQueue`(유한 큐·상태/자막 최신값 덮어쓰기·APK blocking·우선순위) + 연결별 송신 스레드(`GlassesLink.Session.writeLoop`) — 메인 스레드 동기 write/flush 제거, 같은 본드 주소 중복 세션 정리.
- **📴 `OFFLINE-PACK-SETTING-BTN-FIX-01`** (v1.7 실기기 제보): `SettingsActivity` 에 `TranslatorRuntime.addListener/removeListener` 연결, 버튼 아래 상태 안내(`tvOfflinePackStatus`)·`받는 중…` 진행 표시·Toast·10문장 미리보기/[다시 받기] 다이얼로그, 오타 `계속 쓸 수 있어요` 수정.
- 검증: JVM 333건(debug)/666건(debug+release) 0 fail — 신규 `V171SharedFeatureTest`(14)·`V171PhoneAuditTest`(14), 기존 계약 버전 9/1.7.1 갱신. HUD 겹침 0. 서명 `e1044484…7a8462` 유지.

## v1.7 (2026-12-26) — versionCode 8

### 대기 목록 1~11번 전부 반영
- **🖤 `HUD-BG-BLACK-CLEAR-01`**: 안경 HUD 바탕화면(흐린 옅은 녹색 배경 채움) 제거 — `HudView` 전체 화면 검정 채움 사각형(`bgPaint`) 삭제·뷰 바탕 투명, `activity_hud.xml` 투명, 테마 `android:colorBackground`/`windowContentOverlay` 정리(창 바탕 `#000000` = 안경 투명). `HudLayoutEngine` 의 모든 채움 박스(배터리 채움·캡 · `듣는 중` 파형 · 강약 막대)를 1px 테두리로, `HudFrame.background = 0x00000000`.
- **🔋 `PHONE-BATTERY-DISPLAY-01`**: 폰 헤더에 `🔋 폰 87% · 안경 64%` 상시 표시(`BatteryDisplayPolicy`, `ACTION_BATTERY_CHANGED` 수신 + 안경 `battery` 보고 5분 신선도). 미연결·미수신은 `안경 --%`, 폰 배터리 미확인은 `폰 --%`, 20% 이하 경고색.
- **⚡ `FAST-SPEECH-STREAM-CHUNK-01`**: ① `GeminiStream` + `GeminiClient.tryStreaming` — `:streamGenerateContent?alt=sse` 우선(부분 결과를 안경·폰에 나오는 대로 `· 받는 중` 자막), 실패 시 `:generateContent` 폴백. ② `UtteranceChunker` — 4.5초 후 180ms 호흡·에너지 저하 틈에서 중간 분할(틈 없으면 12초 강제), 폰 마이크 루프·안경 직접 녹음 모두 연결, 문맥 연결. ③ `UtteranceQueue` — 번역 중 다음 발화 최대 2건 버퍼링 후 순서대로 번역.
- **🌐 `AUTOLANG-REPLY-TTS-01`**: `pickReplyWith()` 의 `prefs.targetLang` → `activeTargetLang()` — 자동 감지 답장 TTS·뱃지 언어 일치.
- **📐 `HUD-MINE-CARD-FIT-01`**: 잘린 줄 끝 `…`(`cutLines`/`cutBig`), `buildPages` 페이지별 `koSource`(한국어 원문)·`original`(외국어 원문) 분배 + `pronunciation` 첫 페이지에만, 레거시 말풍선 분기 발음 중복 제거(`midRaw`).
- **📄 `REPLY-WAIT-PAGE-KEEP-01`**: `KIND_NEXT` 페이지 넘김 뒤 `pendingReplies` 재전송 + 안경 `HudState.withSubtitle` 이 같은 턴 `page>1` 에서 답장 제안 3개 유지.
- **📏 `LONG-UTTERANCE-BUDGET-01`**: `GeminiProtocol.maxOutputTokens(direction, lean)` — 상대 말 800 · 내 말 1,200 · lean 1,600. `Inspection.truncated`(finishReason `MAX_TOKENS`) 감지 → lean(되묻기·발음가이드 생략) 1회 재요청 → 그래도 실패면 나온 데까지. 12초 초과 발화 `LongUtterancePolicy.WARN_TEXT` 안내.
- **💴 `KEYINFO-CJK-VN-TH-01`**: `AMOUNT_CN`(万元/元/块/塊) · `AMOUNT_CN_WAN`(万/萬→만) · `AMOUNT_K`(50k·50k đồng→50k동·50k บาท→50k바트) · `AMOUNT_SUFFIX_THB`(후치 ฿) · `AMOUNT_WORD`(บาท/đồng/đ/元/块/塊) · `TIME_FR_HM`/`TIME_FR_H`(14h30→14:30, 9h→09:00).
- **🎙 `REPLY-VOICE-MIC-GUARD-01`**: 답장 음성 선택 STT 동안 `suspendPhoneMic()`/`resumePhoneMic()`, STT 타임아웃을 남은 `REPLY_WAIT` 에 맞춤(`OfflineSpeechRecognizer.recognize(timeoutMs)`), 빈 인식은 1회 확인·재시도(`replySttFails`) 후에만 `submitCustomReplyAudio`.
- **↔ `TURN-ERROR-KEEP-01`**: `TurnEvent.ERROR` 는 말한 사람의 듣기 상태를 유지(내 말 실패 → `LISTEN_ME`).
- **📅 `DATE-AMBIG-NOTE-01`**: `meaning_note` 에 `MM/DD vs DD/MM` · `14h30` · `15 vs 50` · `50k` 힌트 지시 1줄(추가 호출 0).
- 검증: JVM 305건(debug)/610건(debug+release) 0 fail — 신규 `V17SharedFeatureTest`(10)·`V17PhoneAuditTest`(13)·`V17GlassesTest`(4), 기존 계약 갱신. HUD 겹침 0(채움 박스 0·바탕 투명). 서명 `e1044484…7a8462` 유지. 실기기(adb 0대) 미확인은 릴리스 노트에 명시.

## v1.6 (2026-12-26) — versionCode 7

### 대기 목록 1~6번 + 보완 2종 전부 반영
- **🎙 `VOICE-FEEDBACK-TAB-01`**: 폰 앱 `[🎤 통역] [🎙 음성제보]` 탭. 탭을 열면 통역 마이크를 일시 해제(`beginFeedbackMic`/`suspendPhoneMic`·안경 `mic_req off`·`!feedbackMicActive`)하고 `AudioRecord`(16kHz mono)로 녹음, Android 13+는 같은 PCM 을 `EXTRA_AUDIO_SOURCE` 파이프로 `SpeechRecognizer` 에 흘려 실시간 STT(마이크 단독 점유). `"음성제보"`/`"음성저장"`(띄어쓰기 포함)이 나오면 자동 저장 — `filesDir/voice_feedback/translator_feedback_<epoch>.json|.m4a`(AAC-LC, `M4aAudioEncoder`). 2.5초 무음 자동 종료, 수동 `💾 저장`/`✕ 취소`, `FeedbackRecordState`(LISTENING/REVIEW/SAVING/SAVED/ERROR).
- **☁ `FEEDBACK-EXIT-UPLOAD-01`**: 앱 종료(`onDestroy`, `isFinishing`)·시작(`enqueueIfPending`) 시 WorkManager(`NetworkType.CONNECTED`, 지수 백오프 30초, 유니크 작업 KEEP, `Result.retry()`)로 비공개 GitHub `ssil247-boop/Balni-navi-feedback-` 의 **`translator-feedback/`** 폴더 자동 업로드. `private == true` 검증 · dedupe(원격 존재 확인·422 처리·성공 시 로컬 삭제) · 토큰은 Keystore(`SecureKeyStore.KEY_FEEDBACK_TOKEN`)에만, `⚙️ → 🔑 API 입력`에서 1회 입력 · 하드코딩 0. WorkManager 병합 권한: `WAKE_LOCK`·`RECEIVE_BOOT_COMPLETED`·`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`(앱 매니페스트 직접 추가 0).
- **🗣 `KO-TO-TARGET-PRONUNCIATION-01`**: 우리말 발화 시 모든 외국어 공통 ① 내 말 한글 원문(표기 오류 교정, `내 말 · KO`) → ② 상대 외국어 원문(`원문 · EN/JA/…`) → ③ 한글 발음(`한글 발음`) 순서. 안경 왼쪽 말풍선 3단 재배치(①굵게→②보통→구분선→③굵게), 폰 카드도 같은 순서. Gemini 프롬프트에 한글 원문 교정·발음 예시(ありがとうございます→아리가토 고자이마스, Thank you→땡큐)·3필드 지시 추가.
- **🔊 `REPLY-SPEAKER-TTS-01`**: 선택 답변 1·2항·`[직접 말하기]`마다 스피커 버튼(안경 HUD `HudButton` 스피커 아이콘 + `TapMessage.KIND_SPEAK` + `HudView.hitTestSpeaker` ±8px, 폰 `🔊`/직접 답변/결과 카드 버튼). 누르면 TTS 설정 OFF 여도 `force=true` 로 현지어 답변 TTS 재생.
- **👆 `GLASSES-TAP-SPEAKER-SWAP-01`**: 안경테 원터치 = 나 ↔ 상대 화자 즉시 전환. 답장 대기 중 1탭은 즉시 상대방 차례(`swapToOtherNow()`). 안경 1탭 답장 선택 순환(KIND_PICK 전송)은 음성·스피커·폰 버튼으로 대체.
- **⏱ `AUTO-TURN-HANDOFF-10S-01`**: 답장 대기 최대 10초(`REPLY_WAIT_MS = 10_000L`) + 왼쪽 위 `남은 10→1초` 카운트(`StatusMessage.count`·`HudLayoutEngine countdownSec`·`HudState.countdownForHud`·폰 답장 줄). 1·2항 음성 선택/스피커 버튼 → 현지어 TTS → **0.4초 에코 가드**(`REPLY_HANDOFF_ECHO_GUARD_MS = 400L`, `onTtsFinishedForHandoff`·watchdog) → 상대방 차례 자동 전환. 1·2항 외 한글 발화 → `[직접 말하기]` 3단(한국어→현지어→한글 발음)+스피커 버튼 → 직접 발음(`byReading`) 또는 스피커 → 상대방 차례 자동 전환.
- 검증: JVM 278건(debug)/556건(debug+release) 0 fail — 신규 `V16SharedFeatureTest`·`V16PhoneAuditTest`·`V16GlassesTest`(+16), 기존 계약 갱신. 480×640·320×480 겹침 0. 서명 `e1044484…7a8462`. 실기기(adb 0대) 미확인은 릴리스 노트에 명시.

## v1.5 (2026-12-25) — versionCode 6

## v1.5 (2026-12-25) — versionCode 6

### 대기 목록 전부 반영 (`"전부반영하는쪽"`) — 23건
- **🗨 화자별 아바타 + 꼬리 말풍선 HUD (`AVATAR-BUBBLE-01`)**: 안경 단색 `#00FF66` HUD — 상대(오른쪽: `듣는 중`·`상대방 · 언어`·한국어 크게+원문 작게·`원문 · EN`), 나(왼쪽: `나 · 실시간`·외국어 크게+한글 발음+한국어 원문 작게·`원문 · KO`). 사람 라인 아이콘(머리+어깨)+둥근 말풍선+삼각 꼬리, 글자 자동 축소(28→24), 480×640·320×480 겹침 0px. `avatarBubble` 옵션(기본 ON, 구버전 폰은 기존 레이아웃).
- **P0**: `LANG-REGISTRY-01` `LangRegistry` 단일 표(8곳 중복 제거+회귀 테스트) · `LANG-NL-MY-01` nl·ms·yue·ar 추가(18개+변이 en-GB/es-419/pt-BR) · `AUTO-DETECT-02` 지원 밖 감지에도 한국어 번역 보존·감지 언어로 내 말/TTS·프롬프트 충돌 수정·ISO 예시 확장 · `NET-VALIDATED-02` VALIDATED=false 캡티브 오판 제거(INTERNET 있으면 시도, 실패 시만 차단망·VPN 안내) · `OFFLINE-CARDS-01` 오프라인 필수 문장 10문장 팩(1콜 캐시·API 0회 재생·설정 버튼).
- **P1**: `CALL-MODE-01` 명시적 전화 통역 모드(기본 차단 유지·통화 종료 자동 OFF) · `DATA-SAVER-01` 로밍·미터드 감지 + 온디바이스 STT 글자 우선·15초 상한·WAV 1회 시도·전송량 표시 · `LOG-TIME-01` SRT/VTT/CSV epoch ms → 세션 상대시간 · `HISTORY-ARCHIVE-01` 옵트인 6개월 기록함(날짜별 파일·검색·내보내기·보존 자동 정리) · `EMERGENCY-CARD-01` 40개국 응급번호 원탭 다이얼(ACTION_DIAL)+의료 카드 180°+현지어 응급 키워드 · `TTS-LOCALE-02` 세분 로케일+Locale.forLanguageTag 폴백 · `BRIGHT-OUTDOOR-01` 야외 밝기 1.0·슬립 30초 분리.
- **P2**: `QUIET-MODE-01` 조용한 곳 원탭 · `THAI-WRAP-01` 공백 없는 문자 단어 경계 줄바꿈·금칙·charWeight · `RTL-01` 아랍어+히브리/페르시아 메타·문단 방향/오른쪽 정렬/격리문자 · `KEYINFO-INTL-01` dd/mm/yyyy·공백 천단위·R$ 오독 수정·각국 통화·현지 숫자/단위 · `RESET-LOCAL-01` 초기화 시각 기기 시간대 · `REPLY-WRAP-01` 답장 원문 2줄·HUD 원문 120자 · `SHARE-IN-01` ACTION_SEND(text/plain) 공유 글 바로 번역 · `ONDEVICE-NOTE-01` 온디바이스 지원 범위 표시 · `PROFILE-PACK-01` 프로필 팩(12건)+장기체류 프리셋 9종 · `TRIP-WIPE-01` 여행 전 일괄 비우기+보존 자동 정리 · `LOCALE-ROOT-01` 로캘 없는 대소문자 제거 · `HUD-GLYPH-QA-01` 글리프/폭 정책+실기기 QA 문서.
- 신규 파일: `LangRegistry.kt`, `OfflinePhrasePack.kt`, `DataSaverPolicy.kt`, `EmergencyCardPolicy.kt`, `ConversationArchive.kt`, `ProfilePack.kt`, `TripWipePolicy.kt`, `CallTranslationPolicy.kt`, `QuietModePolicy.kt`, `RtlPolicy.kt`, `HudGlyphPolicy.kt`, `HistoryArchiveStore.kt`, `docs/hud-glyph-qa-v1.5.md`.

### 검증
- JVM 테스트 **262건(debug) / 524건(debug+release) 통과, 실패 0** — 신규 `V15SharedFeatureTest`·`V15PhoneAuditTest`·`V15GlassesTest` (+36), 기존 452건 계약 갱신 후 유지.
- 480×640·320×480 HUD `HudOverlapChecker` 0건. 서명 `e1044484…7a8462` 유지. 새 권한 0 · 유료 API 0 · 키 하드코딩 0.
- 실기기(adb 0대) 미확인 항목은 `docs/hud-glyph-qa-v1.5.md` 로 인계.

## v1.4 (2026-12-24) — versionCode 5

### 후보 13~22 반영 (+1~12 중 ④·⑤)
- **⑬ 발음 강약·억양 큰 카드**: 같은 Gemini 1콜 응답(`pronunciation_guide`)에 음절별 화살표(▲↗↘→↑↓·)·강약(일 ▮▬▯)·성조 높이(중 5/3/1) → 안경 큰 카드(화살표·음절·강약 막대/성조 높이선·범례·한 줄 요약) + 폰 카드. 추가 API 호출 0 · ML Kit 폴백은 기존 발음 그대로 · 설정 ON/OFF(기본 ON).
- **⑭ 복구 문장 4종**: `⚠ 못 알아들었어요` → 다시 말해 주세요·조금 천천히·여기 써 주세요·알겠습니다(현지어+한글 발음) 1탭 전송. 14개 언어 내장(API 0회) + 없는 언어는 언어쌍별 Gemini 1콜 캐시 · 추천 답변 대기 중 비활성.
- **⑮ 되묻기 질문 2개**: 내 말 번역 응답 `follow_ups`(같은 1콜) → 폰 카드 `💬 되묻기 1·2` 1탭 전송.
- **⑯ 최근 요점**: 메모리 최근 6턴(1,500자) Gemini 1콜 → 지금 상황/상대가 원하는 것/내가 대답할 것. 저장 안 함 · 세션 종료 시 삭제 · 사용량 1회 · 답장 대기 중 금지.
- **⑰ 준비 메모**: 300자 + 상황 프리셋 5개(호텔·식당·병원·교통·쇼핑) · 요청 문맥(용어집과 합쳐 800자) · 세션 종료 시 초기화 · 저장 누른 것만 기기에 남김 · 민감정보 경고.
- **⑱ 자동 언어 감지 모드**(선택 · 기본 OFF): `🌐 자동 감지` 칩 · detected_lang/신뢰도로 지원 14개 언어 전환 · 지원 밖 안내+원문만 · 짧은 발화/저신뢰/한국어는 직전 언어 유지 · 자동 턴 전환 없음.
- **⑲ 듣기 범위 프리셋**: 앞사람 1:1(기본) / 주변 전체 — VAD 문턱·종료 대기·최대 발화 변경, 읽기 잠금 30초 상한.
- **⑳ 통역 중 상대 안내 카드**: 시작 때 상대 언어 1회 + 180° 회전 카드 · 기록 ON/OFF 문구 분기 · 14개 언어 정적 문구 · 설정 토글(기본 ON).
- **㉑ 무음 자동 일시정지**: 끄기/1분/3분(기본 3분) · 대기 중 1탭=재개만 · 소리 감지 재개 · 전경 알림·상태줄 `대기 중`.
- **㉒ 배터리 절약 + 눈 피로 방지**(발니님 확정 · 기본 ON): ① 9초 무음 자동 슬립·즉시 복귀(TTS/대기/안내 중 금지) ② 채움 박스 제거 1px 테두리·밝기 0.5·여백 20px(글자 크기 유지, 야간 DIM과 별도) ③ 20분 휴식 배지 `|| 20분 사용 · 눈 쉬기` 2.5초 1회.
- **④ 폰 대화 기록 말풍선**: 최근 20턴 · 나/상대 색 구분 · 메모리 전용(세션 종료 시 삭제).
- **⑤ 현지어 TTS**: 내 말 번역문을 대상 언어 TTS로 · 속도 3단계 · 목소리(피치 근사) · 미지원 로케일 한글 발음 폴백.
- v1.3 기존 기능(발음 매칭·직접 말하기·탄력 레이아웃·1탭 전환·자주 쓰는 문장·세션 요약·글자 크기 3단계·`#00FF66` 4단 밝기·심플 메인+⚙️) 그대로 유지.
- 보류: ⑩ 사진 OCR(L)·⑪ 듣기 전용 지속 자막(L)·⑫ 부분 스트리밍(보류)·⑥ 홈 위젯/퀵패널 타일·⑦ 역번역 확인·⑧ 원문 수정 재번역.

### 검증
- JVM 테스트 **226건(debug) / 452건(debug+release) 통과, 실패 0** — 신규 `V14SharedFeatureTest` · `V14PhoneAuditTest` · `V14GlassesTest` (+33).
- 480×640 HUD `HudOverlapChecker` 0건(발음 카드·생태모드·기존 조합). 서명 `e1044484…7a8462` 유지. 예상화면 `downloads/balni_translator_v1_4/`.

## v1.3 (2026-12-23) — versionCode 4

### 확정 5건 + 추가 3건
- **① 음성 발음 매칭 선택**: REPLY_WAIT 마이크 열림 · STT(한국어) 전사 → `ReplyVoiceMatcher`(외국어 원문·한글 발음·한국어 해석·번호 호칭, Dice+편집거리, 임계치 0.55·애매하면 대기) → 자동 선택 → 안경 `✓ 선택 완료` 0.65초 피드백.
- **② `[직접 말하기]`**: 매칭 안 되는 한국어 발화를 KO→TARGET 번역해 추천 2건 아래 3번째 칸으로 · 한글 발음/외국어 원문을 따라 읽으면 `✓ 완료` · 1탭 수동 완료 · 25초 무음 타임아웃 안전 복귀.
- **③ 탄력 레이아웃**: 답장 1~3건+커스텀 유무에 따라 글자·간격 비례 축소(최소 12px, 예산 242px) · 자동 글자 크기 30↔24px.
- **④ 수동 1탭 턴 전환**: 안경 1탭 `KIND_TOGGLE`(나↔상대, 잠금 중 재개) · 답장 표시 중 길게 `KIND_ME`(직접 말하기) · `3초 자동 이어듣기` 기본 OFF.
- **⑤ `[직접 말하기]` 순서**: 한국어 → 현지어 → 한글 발음 + 상단 `[직접 말하기]` 라벨.
- **⑥ 자주 쓰는 문장**(로컬 0원): 결과 카드 ★ 저장 · 메인 최근 3건 원탭 칸 · ⚙️ `⭐ 자주 쓰는 문장` 패널(검색·순서·삭제·보내기) · 같은 언어쌍 API 0회.
- **⑦ 세션 대화 요약 카드**: 옵트인 기록 ON일 때만 Gemini 텍스트 1콜(40턴·6,000자) → 핵심 3줄/정한 것/할 일/숫자·약속 · 키/오프라인/SAFETY 폴백 · 사용량 1회 · 기록 비우면 삭제.
- **⑧ 안경 글자 크기 3단계**: 자동/작게 24px·4줄/보통 30px·3줄/크게 36px·2줄 저장 · 변경 시 현재 자막 재전송 · hello 복원.

### 자체 최적화·화면 개선
- 프롬프트 자연스러움(직역 금지·구어체·숫자/고유명사 원표기), 턴·답장·잠금 문구 정리.
- 폰: 키보드 포커스 스크롤 · 요약 카드/자주 쓰는 문장 칸 위계. 안경: 안내 힌트 정리 · `HudView` 같은 상태면 재그리기 생략.
- 중복 선택/요청 가드, 수신기·리스너·오디오 해제 점검, API 키 하드코딩 0.

### 검증
- JVM 테스트 **193건(debug) / 386건(debug+release) 통과, 실패 0** — 신규 `V13SharedFeatureTest` 17 · `V13GlassesTest` 5 · `V13PhoneAuditTest` 8.
- 서명 지문 `e1044484…7a8462` 유지. 예상화면 `downloads/balni_translator_v1_3/`.

## v1.2 (2026-12-23) — versionCode 3

### 안경 HUD
- 상단 우측 16px급 배터리 아이콘 + `%` 상시 표시(미수신·5분 오래됨 `--%`, 20% 이하 강조), 하단 상태줄에서 배터리 분리.
- 추천 답변 2건 **3단**(외국어 원문→한글 발음→해석) + 구분선 1개 + `▶ 1.` 선택 강조(밝고 굵게) + 상단 줄 `[추천 답변] 1/2 ↑ 질문 보기`, 밑줄 제거, 실명 `[이름]` 마스킹.
- 하단 상태줄 축약(`3초 이어듣기 대기 · 이어폰 TTS · ⚠ 저전력`), 야간 DIM `#00A344`.
- **P0-04** `HudView` `onDown=true`·`isClickable=true`(1탭·두 번 탭 복구), 안내(notice) 자막 중 표시(P1-08), 스트립 확인 시 자막 스트립 동시 제거, 배터리 보고 메시지(`battery`) 추가, 5분 오래됨 `--%`, 저전력 해제 밝기 원복, 마이크 stop UI join 제거.

### 폰
- 언어칩 4개(`한↔영·한↔일·한↔중·🌐 더`) + 14개 언어 2열 그리드(56dp). 가독성 상향(크기·굵기·대비·패딩), 터치 타깃 48dp+, Switch 라벨 중복 제거(P1-10), 용어집 줄바꿈, 회전 입력 유지.
- **P0-05** 권한 허용 후 SPP 서버 재기동·첫 설치 순서·`onResume` 재기동, **P1-09** replay 중복 제거·언어 변경 시 이전 결과/replayJson 정리(P2-09), 배경 스레드 `notifyListeners` 메인 전환(P2-10), 방향 복원(P2-14), 답장 개수 문구(P2-17), 통역 중·카드 중 화면 꺼짐 방지(P1-04).
- 새 기능: **3초 자동 이어듣기**(기본 ON 토글, 6초/8초 표시·타임아웃), **블루투스 이어폰 TTS**(이어폰 전용·오디오 포커스 반납·0.75× 다시 듣기), **설정 사용량(추정치)**(월간 호출·토큰·예상 비용·무료 한도 대비).
- 평문화(P0-07 일부): `녹음 중`·`온라인 번역`·`인터넷 없이 번역`·`오늘 N번 사용 (500번까지)`·첫 실행 3줄 요약. 오류 원터치 복구 `다시 말하기`·`앱 설정 열기`(P0-11 일부). 읽기 잠금 최대 12초(P0-08 일부).
- 보류: 어르신 초단순 모드(P0-06), 오프라인 준비·6문장 카드(P0-12), 부부 공유 분할 카드(P0-13), 현지어 TTS, 응급 36px, 설정 3카드 재구성(P1-03), onStop 유예(P1-05) — 다음 펌업 후보.

### 검증
- JVM 테스트 163건(debug) 0 fail — v1.2 신규: `V12SharedFeatureTest` · `V12GlassesTest` · `V12PhoneAuditTest`.
- 서명 지문 `e1044484…7a8462` 유지. 예상화면 `downloads/balni_translator_v1_2/`.

# 변경 이력

## v1.1 (2026-12-22) — versionCode 2

v1.0 감사·시나리오 1~5차의 P0/P1 수정 + 사용자 확정 **2지선다 답장 제안 + 한글 발음**.

### 추가·수정
- **2지선다 답장 제안**: Gemini `responseSchema.reply_suggestions`(최대 2, `MAX_OUTPUT_TOKENS` 800) · `{"t":"reply"}` 프로토콜 · `tap kind="pick"` · **REPLY_WAIT** 상태 · 안경 HUD **25px×2행**(한글 발음, 0px 겹침) · 폰 카드 버튼 2개 · 톤 정렬(격식/반말/친밀/거래처·긴급).
- **톤·관계 프로필**: `Prefs.toneMode`(auto/formal/casual/intimate) · PartnerProfile(이름·호칭/관계) · 용어집 · `meaning_note` · `⚠ 확인 필요 · 원문 병기` 경계·동의 배지 · 敬語/vous/Sie/usted · 캐주얼 temperature 0.3 · 친족/직급/경조사/완곡 거절/코드스위칭 지시.
- **HUD**: 상태줄↔배터리 박스 겹침 0px(상태줄 maxW 410, 12px 자동 축소) · 야간 저휘도 · 저전력 ≤15% 경고·절전 · 톤 표시 · 답장 2행 25px.
- **턴 상태머신**: `SHOW_OTHER + GLASSES_TAP → LISTEN_ME` · 잠금 중 2페이지 `next` 우선 · 끼어들기 후 `SHOW_MINE` · 긴 사연(≥8초) 뒤 `LISTEN_OTHER` 유지 · 잠금 타임아웃 세대 가드 · TTS 내 말 차례 한국어 원문 금지.
- **음성·파서**: 소음 적응형 VAD(기침 필터·최소 200ms·최대 25초) · 잠금 중 버퍼 비움 · 오디오 포커스 · 번역 중 `mic_req off` · `chunk.seq` 검증 · 통화/단위 파서 대폭 확장(Rp·₫·€ 소수점/천단위·만원·mg·%·계약코드·전화·날짜·@handle) · 한글 발음 가드 · 언어 14종+번체 분리 · 타임아웃 5s/12s · 200 파싱 실패 재전송 금지 · SAFETY 폴백 금지 · 문맥 12턴/800자 줄 경계 절단 · ML Kit `문맥 없음` · 캡티브 포털 · 고아 줄/일본어 금칙/복합 문자.
- **프라이버시**: `stopSession()` 문맥·최근 번역·스트립·멱등·`prefs.last*`/sessionJson 초기화 · `최근 번역 지우기` · 온디바이스 전용 · FLAG_SECURE · 옵트인 세션 기록 + **SRT/VTT/CSV 내보내기·공유**.
- **완결성**: 런타임 권한 요청+거부 동기화 · `<queries>` TTS/RecognitionService · `glassesLinkOn` 기본 ON · 안경 설치 권한 확인 · HTTPS 리디렉션 검증 · 평문 키 폴백 고지 · ML Kit 모델 미리 받기 · 상대 카드 실시간 갱신 · `@handle` 복사 · 직접 입력 방향 표시 · `autoDetect` 뱃지 연동 · 무음 clear 반복 해소 · 펌업 `lastPushedVersionCode` 는 `apk_result` 성공 후 · 재연결 replay 중복 제거 · 자막 원문 로그 제거.

### 검증
- JVM 테스트 **138개(debug) / 276개(debug+release) 통과, 실패 0** (shared 95 · phone 34 · glasses 9).
- 예상화면: `downloads/balni_translator_v1_1/preview_v1_1_phone.png`, `preview_v1_1_glasses.png`.
- APK: `versionCode 2 / versionName 1.1` · 서명 `e1044484…7a8462` (v1.0 동일 키).

## v1.0 (2026-12-21) — versionCode 1

첫 배포. **폰 + 로키드 AI 글래스 2-APK 양방향 통역**.

### 추가
- **구조**: `shared` + `phone` + `glasses` · `targetSdk 36` · `versionCode 1` / `versionName "1.0"`.
- **연결**: 블루투스 SPP JSON 한 줄 프로토콜. 폰 서버 secure RFCOMM 우선(실패 시 insecure 폴백), **본드 기기 검증**, writer `synchronized`, 한 줄 64KB(안경 직접 녹음 PCM). 재연결(`hello`) 시 현재 세션·언어쌍·최근 번역 복원.
- **방향**: 턴 기반 — 1탭 나 말하기 / 길게 상대 말하기 / 수동 토글. 자동 감지는 선택적 참고 뱃지.
- **에코 방지**: 읽는 동안 마이크 잠금(3~4초, 안경 1탭 즉시 재개) · TTS 기본 OFF(재생 중 게이트 + 300ms 쿨다운) · 통화 중 차단.
- **안경 HUD**: 480×640 `#00FF66` 단색 · 상단 30px 3줄(42자) 기본 / 긴급·장문 24px 3줄(54자) · 한글 발음 + 현지어 원문 · 하단 키 스트립(숫자·금액·시간·게이트) + 상태·배터리 · 40초 무음 지움 · 300ms 부분 자막 스로틀.
- **폰 메인**: 심플 — 언어 쌍(한↔영/일/중) · 시작/종료 · 나/상대 턴 · 대화 카드(원문·한국어 번역·한글 발음·키 스트립) · 직접 입력 · 상대에게 보여주기 카드(180° 회전) · 무료 한도/원화 비용 배지.
- **⚙️ 드롭다운**: ⚙️ 통역 설정 · 🔑 API 입력 · 🔄 펌업 · ☕ 후원하기. 하위 화면 뒤로가기 → ⚙️ 복귀(`OnBackPressedCallback`).
- **마이크 경로 3종**: 폰 마이크(기본) · 안경 앱 직접 녹음(실기기 미확인) · HFP/SCO 폴백(경고).
- **번역 파이프라인**: Gemini `gemini-3.5-flash-lite`(기본) — `responseSchema`, `requestId` 멱등 캐시, 지수 백오프, `x-goog-api-key` 헤더 전용. 실패·오프라인·한도 초과 시 **ML Kit Translation** 온디바이스 폴백(+오프라인 음성인식).
- **보안**: API 키 `EncryptedSharedPreferences`(Keystore AES256) · 마스킹 · 👁️ 보기/🙈 숨기기 · 📋 복사(민감 클립보드) · `onPause` 자동 가림 · `bindViews()` 후 와이어링. 펌업 4자리 비밀번호 게이트(솔트+SHA-256, 평문 없음).
- **첫 실행 고지 3종**: 해외 서버 전송 · 무료 키 학습 가능성 · 상대방 녹음/번역 사전 안내.
- **업데이트**: GitHub `apk-latest` 확인 · SHA-256 대조 후 설치 · 자동 펌업 ON/OFF(기본 ON) · 수동 `지금 안경 펌업 보내기`(비밀번호 게이트).
- **안전**: `CrashRecorder` · `EdgeInsetPolicy` · FGS `onTimeout()` 안전 종료 · TTS/마이크/SCO 즉시 반납 · 로그에 원문·키 금지.

### 검증
- JVM 단위·회귀 테스트 **107개 통과, 실패 0** (shared 72 · phone 26 · glasses 9).
- 앱 실행 완결성 정적 감사(`CompletenessAuditTest`) 통과.
- 예상화면 2장: `downloads/balni_translator_v1_0/preview_v1_0_phone.png`, `preview_v1_0_glasses.png`.
