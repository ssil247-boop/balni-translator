# Balni 양방향 통역 (Balni Translator)

> **개인 개발·테스트용 앱입니다.** 실기기(폰·로키드 AI 글래스) 동작은 일부 항목이 아직 확인 전입니다 — 아래 [실기기·실API 미확인 항목](#실기기실api-미확인-항목)을 꼭 읽어 주세요.

폰(안드로이드)과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 영어/일본어/중국어(간체·번체)/태국어/베트남어 등 18개 언어(+지역 변이 3종) 양방향 통역**을 하고, 안경 480×640 화면에 **#00FF66 단색 녹색 HUD** 로 결과를 띄우는 **2-APK 앱**입니다.

- 폰 앱: **Balni 양방향 통역** (`com.balni.translator.phone`, versionCode 21 / versionName 1.8.8)
- 안경 앱: **Balni 통역 HUD** (`com.balni.translator.glasses`, versionCode 21 / versionName 1.8.8)
- 릴리스: GitHub `apk-latest` 태그 (폰·안경 APK · `sha256.txt` · `release-notes.md`)
- 빌드: `targetSdk 36` · `minSdk 29`(안경·shared 28) · Kotlin · Android Gradle Plugin 8.7.3 · Gradle 8.11.1
- **v1.8.8 (versionCode 21)**: **정지→재시작 시 자동 감지 언어 유지**(`AutoDetectRestartV188`: `startSession` 의 `autoDetectedLang` 무조건 리셋 제거 — 자동 감지 모드면 스페인어(`es`) 등 유지, `onTargetLangChanged` 에서만 리셋 · 듣는 중에도 `needsRefine` + 12자 이상이면 경량 판별 1회 보조 호출 `LiveAutoRefineV188` (10자 성장·5초 쿨다운 가드)) · **배속 1.35× 기본 고정 + 1.5×/1.65× `(씹힘 주의)` 표시**(`SpeechRateHintV188`, 값 자체는 유지) · **안경 녹색 사각형 실측 기록**(`Br0.07/0.07 f 0` · 검정 비트맵 D14 · 밝은 패턴 D16 · 밝기 100% 모두 재현 → 추측 수정 없음, 진단 모드 기본 off 유지). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.8.7 (versionCode 20)**: **자동인식 언어 고정(ja) 수정**(`LiveAutoLangV187`: Live inputTranscription·확정 원문에서 스크립트+라틴 철자/어휘+경량 보강으로 `de/es/en/it/fr/pt/vi/id/nl/ms/ja/zh/ru/ar/th/hi` 즉시 판별 · ko 오갱신 차단 · `me` 턴 전환 시 해당 언어로 재연결) · **전 언어 순수 한글 발음 3줄**(`PronHangulV187`: 한자·가나·라틴 0자 필터 + 전 언어 경량 보강 프롬프트 · 짧은 문장 1줄 자동 축소(하한 20px) / 긴 문장 어절 기준 균형 2줄) · **배속 1.0~1.65×(기본 1.35×)** · **50ms 청크 기본 ON** · **자막 16ms** · **재생 시작 버퍼 ~42ms** · 즉각 동시통역 지시문 · **안경 녹색 사각형 심층 대조 + 진단 모드**(진단 줄/검정 비트맵/밝은 패턴 — 설정, 기본 끄기). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.8.6 (versionCode 19)**: **턴 전환 프리웜**(이중 Live 세션 옵션 · 기본 OFF · 동시 세션 거부 시 단일 세션 폴백) · **부분 자막 35ms** · **오디오 백로그 300ms(토글) + 50ms 청크 실험 토글** · **지연 계측**(첫 글자·첫 음성·백로그 ms) · **번역 음성 배속 1.0/1.15(기본)/1.25/1.35× + TTS 연동 + 간결 구어체 지시문** · **다운(턴 전환) 수정**(송신 스레드 인터럽트 크래시 · AudioTrack 락 · 재기동 크래시 안내) · **내 말 턴 안경 스피커 차단(3택)** · **내 말 한글 발음 3줄**(가나→한글 즉시 변환 + 한자 독음 경량 보강) · **안경 녹색 사각형 3개 A/B**(debug APK · 첫 프레임 뒤 지연 초기화 · 밝기 폴백 내비 곡선 1.0/0.40). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.8.5 (versionCode 18)**: **Live 번역 대상 언어를 턴에 맞게**(`LiveTurnPolicy` — 상대 차례는 `ko`, 내 차례는 `activeTargetLang()` · `echoTargetLanguage` 기본 `false` · setup 지시문 방향 명시 · `liveGeneration` 세대 가드 · 턴 전환 즉시 새 setup 재연결 · HUD 모드/배지 `liveSetupTarget` 분기 — 실기기 v1.8.4 "일본어를 일본어로 번역" 수정) · **안경 밝기 0.02 제거**(H1: 수면(절전)이 창 밝기를 더 낮추지 않음 · `bgPaint` 원복 · `setFormat(OPAQUE)` 제거 · 700ms 주기 갱신 기본 꺼짐) · **외국어 실시간 번역 음성+한국어 자막**(`interrupted` flush · 오디오 백로그 600ms 상한 · 마이크 스레드 비블로킹 유한 송신 큐 · `inputTranscription` 원문 보존). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.8.4 (versionCode 17)**: **Live `setup` 첫 프레임 보장**(`setupSent`/`setupComplete` 초기화 · `setup` 프레임을 writeLock 안에서 소켓에 직접 쓴 뒤에야 `setupSent=true`·`out=o` · `sendAudio`는 `running && setupSent && setupComplete` 엄격 가드 · `setupComplete` 수신 시 `framer.clear()` 후 개방 — 실기기 100% 확정 `1007: First message in the stream must be a setup message` 레이스 수정) · **안경 주기 화면 갱신**(attach~detach 동안 700ms `postInvalidate()`, 잠듦·onStop·onDestroy 시 중지 — `Balni 내비` 와 남은 마지막 차이). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.8.3 (versionCode 16)**: **Live 종료 1007 상세 사유 표시**(CLOSE 프레임 UTF-8 사유 디코드·제어문자 정리·160자 · `REASON_MAX` 24→160 · `onError`에 상세 사유 · 폴백/재연결 안내 줄에 `종료 1007: <Google 필드 오류>` 그대로 · **`tvNotice`를 메인 화면 상단으로 이동**해 스크롤 없이 표시) · **공식 100ms 청크**(`FRAME_MS` 20→100 · 3,200바이트) · **Live 텍스트 입력 가드**(`buildTextMessage`·`sendText` 제거, 직접 입력은 기존 번역 경로). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.8.2 (versionCode 15)**: **Gemini Live `wss://` 주소 수정**(`java.net.URL` 이 `wss://` 에서 `MalformedURLException` → `java.net.URI` `LiveEndpointPolicy.parseEndpoint()` 로 호스트·포트·경로 파싱 · HTTPS 호스트 이름 검증·SNI · 업그레이드 101 판정 · `catch` 에서 `onError(0, 예외)` 반드시 전달 · 재연결·폴백 안내 줄에 사유 표시) · **실시간 저지연**(Live 출력 버퍼 200ms→83ms + `PERFORMANCE_MODE_LOW_LATENCY` · 오디오 전용 스레드로 수신 분리 · 부분 자막 스로틀 200ms→80ms · 마지막 조각 창 끝 즉시 전송) · **안경 바탕 순검정 강제**(`window.setFormat(PixelFormat.OPAQUE)` · `applyWakeFlags` · `bgPaint` PorterDuff `SRC`/비안티앨리어스/비디더 — 렌더 픽셀 alpha<255 0px). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.8.1 (versionCode 14)**: **Gemini Live `setup` 공식 스키마 수정**(`inputAudioTranscription`/`outputAudioTranscription` → `setup` 최상위 · `generationConfig.translationConfig:{targetLanguageCode, echoTargetLanguage:true}` · `realtimeInputConfig` 제거 · 폴백 안내에 실패 코드 `Live 400/401/403`·`종료 1008` 표시) · **안경 내비 1:1 통일**(기본 밝기는 시스템 밝기 그대로·프리셋은 야외/절전/저전력만 · `super.onDraw` 먼저 → `drawRect` · `minSdk 28` · 안경 비축소 빌드) · **정지 시 TTS 큐 즉시 폐기**(`ttsEpoch` 세대 가드 · TTL 10초 초과 문장 폐기 · `LiveAudioPlayer` flush·재생 가드). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.8 (versionCode 13 · Wave 2 16건 + Gemini Live)**: **Gemini Live 실시간 동시통역**(`gemini-4-live-translate` BidiGenerateContent WSS · 16kHz 입력 → 실시간 자막 + 24kHz 음성 · 60분 · goAway 갱신 · 120초 무입력 · 설정 토글 기본 ON · 429/오류 시 기존 방식 자동 폴백 · 무료 티어 음성 활용 고지) · **안경 배경 내비 1:1 통일**(`nosensor`·Fullscreen 테마·`BrightnessSyncPolicy`·`bgPaint` drawRect) · **짧은 슬라이딩 청커 1.5초** + 문장 단위 TTS `QUEUE_ADD` · **지연 3s/8s·9초 예산·4xx 폴백 금지·큐 4·폰 streamingPreview** · `#13~#18` · `S2-T01~T06`. 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.7.4 (versionCode 12 · Wave 1)**: **정지→즉시 재시작 레이스**(`serviceToken` 가드·단일 마이크 워커·release latch 250ms) · **안경 `통역 대기 중` 고착 수정**(마지막 자막 재전송·조기 clear 1.5초 가드·대기 화면 구석 `v1.7.4 · b12` 표기) · **안경 창·데코 바탕 순수 검정 강제** · **꼬리 침묵 중복 final 차단** · **TTS 6초↑ 뒤 타이머 고착 수정** · **작은 소리 소프트 게인 1~6×·문턱 90/70·히스테리시스·300ms 실제 프리롤·minSpeech 150** · **식당 평탄 소음 SNR 게이트·세션 적응 상한**(태블릿 스피커 400~1200 보존) · **마이크 사망 자동 복구** · **소스 폴백 리셋/선호 소스**. 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.7.3 (versionCode 11)**: 안경 HUD **순수 검정 `#000000` 바탕 강제 원복**(v1.7 투명 바탕 → 옅은 녹색 잔광 제거: `HudView.onDraw` 첫 줄 `canvas.drawColor(Color.BLACK)`·`setBackgroundColor(Color.BLACK)`·테마/레이아웃 리터럴 `#000000`·`windowIsTranslucent=false`·`HudFrame.background 0xFF000000`) · **연속 발화 중 답변힌트 지연**(중간 조각·`UtteranceQueue` 잔여·상대 발화 중에는 `replies` 억제하고 `LISTEN_OTHER` 유지, 발화가 완전히 끝난 뒤에만 1회 `REPLY_WAIT`) · **태블릿 등 일정 볼륨 스피커 음성 VAD 수정**(소음 바닥 상한 220·최종 문턱 상한 380 RMS·중간 볼륨 상승 학습 차단·무음 빠른 하향 복구·`WIDE` MIC 우선·약한 이득 MIC 폴백·음량 막대 옆 `소음 n/220 · 문턱상한` 표시). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.7.2 (versionCode 10)**: 영상·말이 먼저 나와도 즉시 감지되는 VAD 재설계 · 마이크 입력 소스 자동 폴백(VOICE_RECOGNITION→MIC)과 폰 메인 실시간 음량 막대·문턱·수집 상태 · 안경 SPP seq 1조각 누락 시 즉시 재동기화 · `주변 전체` 모드 상대 듣기 유지(P0 53~56) + 전 세계 점검 1~52번(빈 main 페이지 증발 수정, 차단망 학습·오프라인 폴백, 출국 전 오프라인 준비 카드, 글로벌 통화/시각/날짜 키정보, 응급 카드 국가 선택·의료 카드 병기, 독일어 분할, HUD 글자 크기·발음 카드·상태줄 ASCII·RTL, 화자 성별 프롬프트, TextCut 유니코드/금칙/RTL, 그리고 R8 축소로 폰 18.9MB·안경 1.41MB). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.7.1 (versionCode 9)**: 빠른 발화 중간 분할 뒤 뒷말 증발 수정 · 답장 음성 뒤 폰 마이크 먹통 수정 · 번역 중 다음 발화 실제 큐잉·드레인 · 스트림 잘림 시 lean 재요청 누락 수정 · 3단 말풍선 페이지를 말풍선 실측 폭(380px)·줄 수 기준으로 나누고 최대 페이지 수 동기화 · 세션 종료 뒤 늦은 응답 폐기(`SessionGeneration`) · 전화 통역 모드 5초 자동 OFF 회귀 수정·안경 경로 통화 감지 · `TranslatorService` 생명주기(`START_NOT_STICKY`·FGS 예외 롤백·`onTimeout/onDestroy` 동기화) · 자동 감지 오프라인 ML Kit/데이터 절약 STT 언어 통일 · 오프라인 STT 마이크 해제 · 안경 SPP 비동기 큐·중복 연결 정리 · 설정 `이 나라 오프라인 팩 받기` 버튼 무반응 수정(상태 안내·Toast·10문장 미리보기/다시 받기·오타). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.7 (versionCode 8)**: 안경 HUD **바탕화면(흐린 옅은 녹색 배경) 제거 → 완전 투명**(글자·아이콘·1px 테두리만, 채움 박스 0) · 폰 헤더에 **폰·안경 배터리 `%` 상시 표시**(미연결/미수신 `--%`) · 빠른 외국인 발화 대응(**스트리밍 자막** `:streamGenerateContent` → 실패 시 `:generateContent` 폴백 · 4.5초 뒤 호흡 틈 **중간 분할** · 번역 중 다음 발화 **큐잉**) · 자동 감지 답장 TTS 언어 수정 · 긴 내 말 3단 말풍선 `…` 표시·페이지 분배·발음 중복 제거 · 답장 대기 페이지 넘김 유지 · 장문 토큰(내 말 1,200·lean 1,600·`MAX_TOKENS` 감지) · 키스트립 중국어/베트남어/태국어/프랑스어 · 답장 음성 선택 마이크 가드 · 번역 실패 시 턴 유지 · 날짜/숫자 오해 힌트. 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.6 (versionCode 7)**: 폰 `음성제보` 탭(말로 제보 → "음성제보/음성저장" → STT 글 + `.m4a` 자동 저장 · 통역 마이크 일시 해제) · 앱 종료 시 비공개 GitHub `translator-feedback/` 자동 업로드(WorkManager 백오프·dedupe·private 검증·토큰 미하드코딩) · 우리말 발화 표시 ① 한글 원문 → ② 외국어 원문 → ③ 한글 발음 · 선택 답변 스피커 버튼 = 현지어 TTS · 안경테 원터치 = 나↔상대 화자 즉시 전환 · 상대 질문 뒤 최대 10초 대기(`10→0` 카운트·0.4초 에코 가드·자동 상대 차례 전환). 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.5 (versionCode 6):** 화자별 아바타+꼬리 말풍선 HUD · `LangRegistry` 18개 언어(nl·ms·yue·ar + 변이 en-GB/es-419/pt-BR) · 자동 감지 보강(지원 밖도 한국어 번역 보존·감지 언어로 내 말/TTS) · NET VALIDATED 오판 제거 · 오프라인 필수 문장 팩 10문장 · 전화 통역 모드(옵트인) · 데이터 절약(글자 우선) · 로그 타임코드 상대시간 · 옵트인 6개월 대화 기록함 · 응급 카드(세계 응급번호 원탭 다이얼+의료 카드 180° — v1.7.2 국가 선택 30여 개국) · TTS 로케일 세분화 · 야외 프리셋(1.0/30초) · 조용한 곳 모드 · 태국어 단어 줄바꿈 · RTL · 키정보 국제화 · 초기화 현지시각 · 답장 2줄 · `ACTION_SEND` 공유 수신 · 프로필 팩 · 여행 전 일괄 비우기 · `Locale.ROOT` · 글리프 QA. 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.4 (versionCode 5)**: ⑬ 발음 강약·억양 큰 카드(같은 1콜 응답) · ⑭ 복구 문장 4종 · ⑮ 되묻기 질문 2개 · ⑯ 최근 요점 1탭(저장 안 함) · ⑰ 준비 메모 · ⑱ 자동 언어 감지(선택) · ⑲ 듣기 범위 프리셋 · ⑳ 상대 안내 카드 · ㉑ 무음 자동 일시정지 · ㉒ 배터리 절약 + 눈 피로 방지(기본 ON) · ④ 대화 기록 말풍선 · ⑤ 현지어 TTS. 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.3 (versionCode 4)**: 음성 발음 매칭 답장 선택 · `[직접 말하기]` 3번째 칸(한국어→현지어→한글 발음, 발음 읽으면 완료) · 탄력 레이아웃 · 안경 1탭 나↔상대 전환(자동 턴 전환 기본 OFF) · 자주 쓰는 문장(로컬 0원) · 세션 요약 카드(옵트인) · 안경 글자 크기 3단계 · 프롬프트/문구/화면 자연스러움. 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.2 (versionCode 3)**: 상단 우측 배터리 % 상시 · 추천 답변 3단×2건 레이아웃 · HUD 터치 복구(P0-04) · 첫 설치 연결 복구(P0-05) · 언어칩 4개+14개 그리드 · 가독성 상향 · 3초 자동 이어듣기 · 블루투스 이어폰 TTS · 사용량(추정치) · 읽기 잠금 최대 12초. 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).
- **v1.1 (versionCode 2)**: 2지선다 답장 제안(안경 25px×2행 한글 발음 · 1탭 pick) · 톤·관계 프로필/용어집 · 적응형 VAD · 통화/단위 파서 · SAFETY 차단 · 프라이버시 초기화 · 세션 기록 SRT/VTT/CSV · HUD 겹침 0px. 자세한 내용은 [CHANGELOG.md](CHANGELOG.md).

---

## 무엇을 해 주나

| 구분 | 내용 |
|---|---|
| 방향 | **턴 기반** — 1탭 = 나 말하기(한국어 → 현지어 + 한글 발음), 길게 누르기 = 상대 말하기(현지어 → 한국어). 자동 감지로 방향이 뒤집히지 않습니다(자동 감지는 선택적 참고 뱃지·v1.1 뱃지 연동). |
| 내 말 | 안경에 **현지어 원문(작게) + 한글 발음(30px 3줄, 내가 읽기)**. 읽는 동안 **마이크 잠금(3~4초)** — 안경 1탭으로 즉시 재개. |
| 상대 말 | 안경에 **한국어 번역(자동 30px 3줄)** + 현지어 원문(작게) + **추천 답변 2건 3단(외국어 원문→한글 발음→해석) + `[직접 말하기]` 칸**. 안경 1탭 또는 **발음·번호를 말해 선택**, 없으면 한국어로 답하면 3번째 칸에 떠오르고 발음을 읽으면 완료(v1.3). |
| 하단 스트립 | **숫자·금액·시간·게이트** 추출 고정 스트립(`₩65,000 · 14:30 · Gate 12`) + 연결/턴/마이크/잠금 + 배터리. 사용자가 확인(1탭)할 때까지 유지. |
| 에코·역번역 방지 | ① 한글 발음 읽는 동안 마이크 잠금 ② **TTS 기본 OFF**(켤 때만 재생 중 게이트 + 종료 후 300ms 쿨다운) ③ 통화 중(`MODE_IN_CALL`/`MODE_IN_COMMUNICATION`) 마이크 차단. |
| 번역 1차 | **Gemini API `gemini-3.5-flash-lite`** (설정에서 모델 ID 변경 가능, 2026-12-01 종료된 `gemini-2.5-flash`/`pro`는 자동 차단). `responseSchema` JSON · `requestId` 멱등 캐시 · 타임아웃·지수 백오프. 키는 `x-goog-api-key` 헤더로만. |
| 번역 2차(오프라인) | **Google ML Kit Translation**(온디바이스, 한국어↔영/일/중). 키 공란·오프라인·무료 한도 소진·429/503/타임아웃/키 오류 시 자동 폴백. 음성은 기기 음성인식(오프라인 선호)으로 글자를 얻어 번역합니다. |
| 폰 메인 | **심플** — 언어 쌍(한↔영/일/중) · 시작/종료 · 나/상대 턴 버튼 · 핵심 결과(원문·한국어 번역·한글 발음·키 스트립) · 직접 입력 · 상대에게 보여주기 카드(180° 회전) · 무료 한도/원화 비용 배지. |
| ⚙️ 설정(우측 상단 드롭다운) | ⚙️ 통역 설정 · ⭐ 자주 쓰는 문장 · 🔑 API 입력 · 🔄 펌업 (업데이트) · ☕ 후원하기. **하위 화면에서 뒤로가기 → 앱 종료가 아니라 ⚙️ 드롭다운 복귀**(`OnBackPressedCallback`, Android API 36). |
| 마이크 경로 3종 | ① **폰 마이크**(기본) ② **안경 앱 직접 녹음**(`AudioRecord` 16kHz 모노 → SPP, **실기기 미확인**) ③ **HFP/SCO 폴백**(빔포밍·A2DP 중단 경고 표시). |
| v1.1 음성·프라이버시 | 소음 적응형 VAD(기침 필터·최대 25초) · 오디오 포커스 · 번역 중 `mic_req off` · `chunk.seq` 검증 · 세션 종료 시 문맥·최근 번역 초기화 · `최근 번역 지우기` · 온디바이스 전용 · FLAG_SECURE · 옵트인 세션 기록 **SRT/VTT/CSV** · 톤·관계 프로필·용어집(⚙️ 통역 설정). |

---

## 내려받기 (apk-latest 릴리스)

| 파일 | 설명 |
|---|---|
| `BalniTranslator-Phone-v1.8.8.apk` | 폰 앱 — `com.balni.translator.phone` · versionCode 21 · versionName 1.8.8 |
| `BalniTranslator-Glasses-v1.8.8.apk` | 로키드 안경 앱 — `com.balni.translator.glasses` · versionCode 21 · versionName 1.8.8 |
| `sha256.txt` | 두 APK 의 SHA-256 (앱은 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |
| `release-notes.md` | 릴리스 노트 |

릴리스 페이지: `https://github.com/ssil247-boop/balni-translator/releases/tag/apk-latest`

---

## 처음 실행 고지 3종

첫 실행 때 다이얼로그로 알려 줍니다(⚙️ 통역 설정 → 안내 · 안전에서 다시 보기).

1. **해외 서버 전송** — 음성(녹음)과 번역할 문장은 번역을 위해 Google 서버(미국)로 전송됩니다. 오프라인일 때만 기기 안의 ML Kit 번역을 씁니다.
2. **무료 API 키 주의** — 본인이 발급한 Gemini 무료 API 키는 입력·출력이 Google 제품 개선(학습)에 사용될 수 있습니다. 사적인 대화는 유료 키를 권합니다. 키는 이 휴대폰 Keystore 에만 암호화 저장됩니다.
3. **상대방에게 미리 알리세요** — 대화 상대의 말을 녹음·번역합니다. 통역 전에 상대에게 알려 주세요(국가·지역에 따라 녹음 동의 법이 다릅니다).

---

## 무료 한도 · 비용 · 약관

- Gemini **무료 티어** 기준: `gemini-3.5-flash-lite` 약 **500 RPD**, `gemini-3.8-flash` 약 **20 RPD**(계정별로 다를 수 있음 — Google AI Studio 에서 확인). 한도는 **태평양 자정(한국 시간 16~17시)** 에 초기화됩니다.
- 비용 어림(2026-12-21 공식 가격표): 오디오 25토큰/초 · 프롬프트 약 1,240토큰 · 출력 약 70토큰 기준 **Flash-Lite 턴당 약 0.8원**. 앱 메인에 `오늘 42/500 · 약 34원` 배지를 띄웁니다.
- 무료 키의 입력·출력은 Google 제품 개선(학습)에 사용될 수 있습니다(유료 티어는 아님).
- ML Kit Translation 은 Google 의 ML Kit 약관을 따르며, 언어 모델(약 30MB/언어)을 기기에 내려받아 사용합니다.
- 이 앱은 **비공식 크롤링·상용 앱 복제·키 하드코딩이 없습니다.** 사용자 본인이 발급한 키를 그 휴대폰에만 저장합니다.

---

## 개인정보 · 보안

- API 키: **`EncryptedSharedPreferences`**(Android Keystore AES256_GCM · 키 이름 AES256_SIV)에 저장. 평문 `SharedPreferences`·소스·APK·저장소·로그·크래시 기록에 남기지 않습니다.
- API 키 입력 칸: 마스킹(`••••`) + **`👁️ 보기`/`🙈 숨기기`** + **`📋 복사`**(Android 13+ 민감 클립보드 `EXTRA_IS_SENSITIVE`) · **`onPause()` 자동 다시 가림** · `bindViews()` 완료 후 와이어링.
- 키 전송: **`x-goog-api-key` 헤더로만**. URL 쿼리(`?key=`)에 넣지 않으며, 보내기 전 URL 검증(`GeminiSecurity.assertSafeUrl`).
- **대화 원문·음성은 저장하지 않습니다.** 최근 번역 1건(복원용)과 날짜별 사용량 합계(횟수·토큰)만 이 기기에 남습니다.
- 로그에 발화 원문·API 키를 남기지 않습니다(정적 테스트로 강제).
- 안경 링크: **본드(페어링) 기기만** 접속(secure RFCOMM 우선 → insecure 폴백), 연결별 송신 스레드 + 유한 큐(v1.7.1 — 메인 스레드 동기 write/flush 0, 64KB 줄 상한).
- 펌업: 새 APK 내려받기에 **4자리 비밀번호 게이트**(솔트 + SHA-256 해시로만 검증, 원문은 코드·테스트·문서에 없음). 입력란은 항상 공란·`numberPassword`·보기/복사 불가.

---

## Balni 공통 가이드라인 준수 체크

| # | 가이드라인 | 적용 |
|---|---|---|
| 1 | 폰+안경 2-APK · 자동 펌업 ON/OFF · 수동 펌업 비밀번호 게이트(평문 금지) | ✅ 2-APK · `swAutoPush`/`swUpdateAutoPush` 기본 ON · `UpdatePasswordGate`(솔트+SHA-256) |
| 2 | 심플 메인 + ⚙️ 드롭다운에 API·세부조건·펌업·후원 | ✅ 메인 8요소 · ⚙️ 4줄(통역 설정/API 입력/펌업/후원) |
| 3 | 설정 뒤로가기 → ⚙️ 복귀 (`OnBackPressedCallback`, API 36) | ✅ `SettingsActivity.returnToMenu()` → `RESULT_OK` → MainActivity 가 ⚙️ 팝업 재표시 |
| 4 | API 키 마스킹·👁️ 보기·📋 복사·`onPause` 가림·`EncryptedSharedPreferences`·`bindViews()` 후 와이어링 | ✅ `ApiKeyFieldPolicy` · `SecureKeyStore` · `wireApiKeyRevealAndCopy()` (정적 테스트) |
| 5 | 녹색(`#00FF66`/`#00E676`) 테마 · 다크 배경 | ✅ 안경 `#00FF66` 3단계, 폰 `#00E676`/`#070C09`/`#0F1813` |
| 6 | GitHub 유사 앱 벤치마킹 + 출처 표기 + 무료 한도/약관 고지 | ✅ 아래 벤치마킹 · `LICENSE` · 온보딩 3고지 · API 화면 고지 |
| 7 | 시뮬레이션·회귀 테스트 0 fail + 480×640 겹침 0건 + 예상화면 2장 | ✅ **107개 테스트 통과/실패 0** · 겹침 0건(12상태) · `downloads/balni_translator_v1_0/preview_v1_0_*.png` |
| 8 | 진행률 10% 단위 막대 보고 · 실기기/실API 미확인 항목 구분 | ✅ |
| 추가 | 앱 실행 완결성 점검(생명주기 순서·R.id·복원·실패 경로·Manifest) | ✅ `CompletenessAuditTest` (아래 참고) |

---

## 벤치마킹한 공개 패턴 (코드 복제 없음)

| 출처 | 패턴 | 적용 |
|---|---|---|
| Even Realities G2 공식 문서 | 글래스는 한 방향, 반대 방향 번역은 폰 앱에 | 안경=상대 번역/내 한글 발음, 폰=대화 카드 |
| RayNeo iO / X3 Pro | 렌즈=상대 번역, 폰=내 말 보여주기(뒤집기) | **상대에게 보여주기 카드**(180° 회전) |
| Rokid Glasses 공식 | 모드별 지원 언어 분리(자동감지 vs 언어쌍 고정) | 언어쌍 고정 기본 + 선택적 자동 감지(참고용) |
| MentraOS LiveTranslation (공개 아이디어) | 신뢰도 기반 필터, AR 자동 줄바꿈, 40초 무음 자동 지움 | `PartialUpdateFilter` · `TextCut` · `SilenceClearPolicy` |
| Android HFP 문서 | HFP 는 착용자 빔포밍·A2DP 동시 불가 | 마이크 3경로 + HFP 경고 |

---

## 저장소 구조

```
balni-translator/
├── shared/     순수 Kotlin/JVM — 프로토콜, 480×640 HUD 레이아웃, TextCut, 한글 발음, 키 정보 추출,
│               턴 상태머신·에코 가드, Gemini 프로토콜·멱등 캐시, 사용량 미터, 폴백, 세션, 펌업 릴리스
├── phone/      Balni 양방향 통역 — MainActivity, SettingsActivity, TranslatorRuntime,
│               TranslatorService(FGS microphone), GlassesLink/GlassesLinkService, GeminiClient,
│               MlKitTranslator, OfflineSpeechRecognizer, SecureKeyStore, Prefs, UpdateManager …
├── glasses/    Balni 통역 HUD — HudActivity, HudView, BluetoothClient, GlassesMicRecorder, HudState
├── docs/       architecture.md, release-notes-v1.0.md, translator-v1-8-7-green-rect-diff.md, release-body-apk-latest.md, github-workflow-build.yml
├── tools/      build.sh, render_preview.py
└── downloads preview (저장소 밖: downloads/balni_translator_v1_0/)
```

자세한 설계는 [`docs/architecture.md`](docs/architecture.md) 참고.

---

## 검증 결과

### JVM 단위·회귀 테스트 — **107개 통과, 실패 0**

| 모듈 | 테스트 수 | 주요 내용 |
|---|---:|---|
| `:shared` | 72 | HUD 480×640 겹침 0건(20종 문장·배터리 7값·상태 4종) · 30px 14자/24px 18자 · 서로게이트 안전 절단 · 금액/시간/게이트 추출 · 한글 발음 길이·읽기 잠금 3~4초 · 턴 상태머신 · 에코 가드(잠금·해제·TTS 300ms·통화) · 부분 자막 필터·300ms 스로틀 · 40초 무음 · Gemini 요청(헤더 키·URL 노출 0·종료 모델 차단·스키마) · 멱등 캐시·백오프 · 무료 한도 500/20·비용 0.8원·태평양 자정 리셋 · ML Kit 폴백 · 프로토콜 왕복 · 세션·펌업 · VAD/WAV |
| `:phone` | 26 | 설정 기본값·정규화 · 마스킹/키 형식 · 모델 ID 검증 · API 키 보기/복사 정책 · 펌업 비밀번호 해시 검증(평문 없음) · 마이크 3경로 · 후원 · UI 정책 · EdgeInset · CrashRecorder · **실행 완결성 정적 감사**(생명주기 순서·lateinit 초기화·R.id/리소스 일치·복원 필드·실패 경로·Manifest/FGS/targetSdk 36·뒤로가기 복귀·키 보안) |
| `:glasses` | 9 | HudState(스트립 유지·확인·연결 끊김·우선순위) · HUD 프레임 12상태 겹침 0건 · BluetoothClient 본드 검증/secure 우선/synchronized/64KB · HudActivity 탭 매핑·마이크 권한 · GlassesMicRecorder 16kHz·3200바이트·해제 · 프로토콜 왕복 |

### 빌드·서명

- `phone`: `versionCode 1`, `versionName 1.0`, `targetSdkVersion 36`, 27.4MB (arm64-v8a — ML Kit 네이티브 라이브러리 포함)
- `glasses`: `versionCode 1`, `versionName 1.0`, `targetSdkVersion 36`, 6.3MB
- 서명: `debug.keystore`(기존 Balni 앱과 같은 키) — `apksigner` 인증서 SHA-256 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462`
- 릴리스 `apk-latest` 업로드 후 **원격 재다운로드 `sha256sum -c` 일치 검증**

---

## 실기기·실API 미확인 항목

정직하게 구분합니다 — 아래는 단위 테스트·정적 감사·빌드로 검증할 수 없는 항목입니다.

1. **안경 앱 직접 녹음** — 로키드 안경에서 `AudioRecord` 가 마이크를 잡을 수 있는지, 16kHz PCM 100ms 조각의 **SPP 연속 전송 안정성·지연**, **배터리(210mAh) 소모**.
2. **안경 스피커/TTS 누설·AEC** — TTS 기본 OFF 가 맞는지, TTS 를 켰을 때 SCO 전환 지연·되먹임.
3. **HFP/SCO 폴백** — 빔포밍으로 상대 말이 얼마나 줄어드는지, A2DP 중단 체감.
4. **실제 Gemini 3.5 Flash-Lite** — 실키로 TTFT·JSON 스키마 안정성·계정별 무료 RPD(500) 확인 필요. 이 저장소에는 API 키가 없습니다.
5. **ML Kit 실기기 모델 다운로드** — 첫 언어 모델(약 30MB/언어) 다운로드·오프라인 번역 품질, 기기 음성인식(오프라인 선호) 언어팩 유무.
6. **실기기 가독성** — 480×640 30px 3줄(주간 1500니트/야간 저휘도), 12cps 체감.
7. **안경 링크·펌업 실기기** — `Glasses_7727` 본드 연결, 재연결 시 세션 복원, SPP 펌업 전송 속도.
8. 폰·안경 앱의 실제 설치·실행·권한 요청 흐름은 실기기에서 확인해야 합니다. (에뮬레이터·실기기 실행은 이 작업 환경에 없습니다.)

---

## 라이선스 · 출처

- 이 저장소의 코드: **MIT License** ([`LICENSE`](LICENSE)).
- 사용한 공개 라이브러리: AndroidX Core/AppCompat/Security-Crypto (Apache-2.0), **Google ML Kit Translation** (Google APIs Terms / ML Kit Terms), **Gemini API** (Google APIs Terms).
- 벤치마킹은 공개 문서·오픈소스의 **아이디어만** 참고했고 코드·문구를 복제하지 않았습니다.
- 이 앱은 Google·Rokid 와 공식 제휴 관계가 없는 개인 개발 앱입니다.
