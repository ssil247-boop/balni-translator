# 변경 기록 (Balni 양방향 통역)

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
