# Balni 양방향 통역 v1.1 (versionCode 2) — 릴리스 노트

v1.0(versionCode 1) 의 감사·시나리오 1~5차에서 나온 P0/P1 결함을 고치고, 사용자가 확정한
**2지선다 답장 제안 + 한글 발음**을 안경 HUD(25px × 2행)와 폰에 넣은 업데이트입니다.

## 내려받기

| 파일 | 패키지 | 버전 | 크기 |
|---|---|---|---|
| `BalniTranslator-Phone-v1.1.apk` | `com.balni.translator.phone` | versionCode 2 · versionName 1.1 | 27,535,721 bytes (26.3MB · arm64-v8a) |
| `BalniTranslator-Glasses-v1.1.apk` | `com.balni.translator.glasses` | versionCode 2 · versionName 1.1 | 6,343,132 bytes (6.0MB) |
| `sha256.txt` | — | 두 APK 의 SHA-256 (앱이 대조 후에만 설치) | — |

- `BalniTranslator-Phone-v1.1.apk` — `18b8be7ff067b6bf133ac76eb062bce242d7c18fc7ac1547ae761608c3eaac09`
- `BalniTranslator-Glasses-v1.1.apk` — `64ee36b7de14ac7478be9a9f9f98c8fea52d3dacf88a5ddf96d0ec1efc5bad07`
- 서명: 기존 v1.0 과 **같은 debug 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.

## v1.1 새 기능

### 1. 2지선다 답장 제안 + 한글 발음 (사용자 확정)
- 상대 말을 번역하면 상황에 맞는 **짧은 답장 후보 2개**(현지어 문장 + 한글 발음 + 한국어 뜻)를 Gemini `responseSchema`의 `reply_suggestions`로 받습니다(`MAX_OUTPUT_TOKENS` 400→**800**).
- **안경 HUD**: 상대 말 아래 **25px × 2행**으로 한글 발음 표시(`1. 예스, 아이 해브 어 레저베이션`), 선택 행은 밝게 강조. 480×640 모든 상태에서 **겹침 0px**.
- **안경 1탭 = pick(선택)** `tap kind="pick"` — 고른 답장을 `SHOW_MINE`으로 바로 띄우고 읽기 잠금. **폰 카드 버튼 2개**도 같은 동작.
- **REPLY_WAIT** 상태 신설 — 3.5초 대기 중 선택해도 `SHOW_OTHER + mic=false` 에 고착되지 않습니다.
- 톤 정렬: 처가·어르신 격식(敬語·vous·Sie·usted·您) / 배우자·친구 반말·친밀 / 상사·거래처 완곡한 거절·확약 금지 / 긴급은 짧고 명확.

### 2. 톤 · 관계 프로필 (⚙️ 통역 설정)
- `톤 모드` 자동/격식/반말/친밀 + **상대 프로필**(이름·호칭 / 관계) + **용어집**(`원어=번역`).
- `SYSTEM_PROMPT` 분기: 격식/반말/친밀 지시, `meaning_note`(슬랭·비꼬기·관용구 뜻, 폰 카드 '뜻' 줄), 경계·동의 배지 **`⚠ 확인 필요 · 원문 병기`**, 친족·직급 호칭·경조사 상투어·완곡 거절·코드스위칭 지시.
- 캐주얼·친밀 톤은 `temperature 0.3`(기본 0.1).

### 3. 안경 HUD · 턴 상태머신
- **상태줄 ↔ 배터리 박스 겹침(1~11px) 수정** — 상태줄 `maxW`를 배터리 박스 좌측 기준(410)으로 제한하고, 넘치면 12px까지 자동 축소. 스트립 유무·배터리 0~100·야간 모두 0px.
- **턴 수정**: `SHOW_OTHER + GLASSES_TAP → LISTEN_ME` · 잠금 중 2페이지 내 말도 `next` 우선 · 끼어들기(`TAP_ME`) 후 `RESULT_MINE → SHOW_MINE` 보장 · 긴 사연(≥8초)은 표시 후에도 `LISTEN_OTHER` 유지.
- **야간/클럽 저휘도 모드** · **터치 잠금(길게 두 번)** · **종료 확인(두 번 탭·ENTER 두 번, 2.4초)** · **저전력 ≤15% 경고 + 자동 절전** · 톤 표시.
- **잠금 타임아웃 세대 가드**(TTS·통화 중 옛 타임아웃이 새 잠금을 풀지 않음) · **TTS '내 말' 차례에 한국어 원문 낭독 금지** · 안경 자막 원문 로그 제거.

### 4. 음성 · 번역 품질
- **소음 적응형 VAD** — 고정 520/800 RMS 문턱 제거, 세션 시작 0.6초 소음 바닥 학습. 이자카야 650 소음 오발화 0, 속삭임 320 인식, **짧은 기침 필터(0.4초 미만 큰 소리)**, 최소 발화 200ms, 최대 25초.
- **통화·잠금 중 `AudioRecord` 버퍼 계속 비움**(해제 직후 400ms 묵은 소리 방지) · **오디오 포커스** 요청/반납 · **번역 중 `mic_req off`** · **`chunk.seq` 검증**.
- **금액·단위 파서**: `Rp 150.000`, `50.000₫`, `12,50 €`, `€1.234,56`, `4,50유로`, `1,500만원`, `6만 5천원`, `500mg`, `30%`, `38.5°C`, `1+1`, `net-30`, `F-6-1`, `A-2026-121`, `010-1234-5678`, `2027-02-28`, `11:00`, `14時30分`, `@handle`, `Room 5`, 다중 통화·환산문 모두 추출(중복 제거).
- **한글 발음 가드** — 라틴 전사(`sawasdee krub`)는 발음 칸에 넣지 않고 원문 폴백.
- **언어 14종 + 번체(zh-TW) 분리** (en·ja·zh·zh-tw·th·vi·id·fr·de·es·it·pt·ru·hi) — 미지원 언어를 `en`으로 몰래 바꾸지 않음, ML Kit 미지원은 정직한 안내.
- **Gemini 타임아웃** 연결 5초·응답 12초, **HTTP 200 파싱 실패 재전송 금지**, **SAFETY 차단**(`finishReason`/`promptFeedback.blockReason`)은 재시도·ML Kit 폴백 금지 + 전용 안내.
- **문맥 12턴/800자 + 줄 경계 절단** · 턴당 600자 보관 · ML Kit **`문맥 없음`** 배지 · 캡티브 포털(`NET_CAPABILITY_VALIDATED`) 구분 안내 · 오프라인/한도 안내 안경 상태줄 표시.
- **줄바꿈 개선**: 고아 줄(`30` 단독) 방지, 일본어 금칙(`。`가 줄 첫머리 금지), 복합 문자(태국어·힌디어·아랍어·NFD 베트남어) 폭/절단.

### 5. 프라이버시 · 세션 기록
- **세션 종료 시 초기화**: `recentTurns`·`pendingPages`·`lastResult`·스트립·`idempotency`·`prefs.last*`/`sessionJson` 제거 + **`최근 번역 지우기`** 버튼.
- **온디바이스 전용(ML Kit)** 토글(SHAKE 없음 — Gemini 로 안 보냄) · **FLAG_SECURE** 토글 · 화면·최근 앱 가리기.
- **세션 대화 기록(옵트인)** + **SRT / VTT / CSV 내보내기·공유** (타임코드 · 원문/번역 · 발음 · 엔진).
- **런타임 권한 요청**(RECORD_AUDIO · BLUETOOTH_CONNECT · POST_NOTIFICATIONS) + 거부 시 `sessionActive` 동기화 · §`<queries>` TTS_SERVICE/RecognitionService.
- `glassesLinkOn` 기본 ON · 안경 앱 설치 권한 확인 · HTTPS 리디렉션 검증 · 평문 키 폴백 고지 · ML Kit 모델 미리 받기 버튼 · 상대 보여주기 카드 실시간 갱신 · `@handle` 탭 복사 · 직접 입력 방향 표시 · `autoDetect` 뱃지 연동 · 무음 clear 반복 해소 · **펌업 `lastPushedVersionCode` 는 안경 `apk_result` 성공 후에만** · 재연결 replay 중복 제거.

## 검증
- JVM 단위·회귀 테스트 **138개(debug) / 276개(debug+release) 통과, 실패 0** — `:shared 95 · :phone 34 · :glasses 9`.
  - 통화·단위 파서 30여 케이스, 한글 발음 가드, SAFETY 차단, 적응형 VAD(이자카야·속삭임·기침·25초), 2지선다 프로토콜·REPLY_WAIT, HUD 답장 제안 25px×2행·상태줄/배터리 박스 **겹침 0px** (배터리 0~100 · 야간 · 선택 · 스트립 유무), SRT/VTT/CSV, 톤·용어집 프롬프트, 복합 문자 폭.
  - `CompletenessAuditTest`·`V11PhoneAuditTest`: 생명주기 순서·`lateinit`·`R.id`/리소스·Manifest/`<queries>`·버전 2/1.1·권한·프라이버시 초기화·`mic_req off`·`chunk.seq`·펌업 순서·TTS 원문 금지·FLAG_SECURE·온디바이스 전용.
- 예상화면 2장: `downloads/balni_translator_v1_1/preview_v1_1_phone.png`, `preview_v1_1_glasses.png`.
- 빌드: `versionCode='2' versionName='1.1' targetSdkVersion:'36'` · `apksigner` 인증서 SHA-256 `e1044484…7a8462` (v1.0 과 동일한 debug 키 → 덮어쓰기 업데이트 가능).
- 릴리스 업로드 후 원격 재다운로드 바이트 크기·SHA-256 일치 확인.

## 정직하게 남긴 항목 (v1.1 미구현·미확인)
- **미구현(다음 버전 후보)**: 스트리밍 부분 자막(PartialUpdateFilter 실연결) · 12초 초과 발화의 `CONTINUE` 겹침(pre-roll) 이어 붙이기(대신 최대 25초로 확대) · 다자 화자 라벨/자동 턴 · 사진/OCR 번역 · 원터치 복구 카드·이모지 보드 · 안내방송 지속 듣기(롤링 캡션) · 세션 일시정지 · 촬영 모드(카메라 앱 마이크 점유 감지) · 이어폰 연결 시에만 TTS.
- **실기기·실API 미확인**: 안경 `AudioRecord` 직접 녹음 · SPP 16kHz 연속 전송 안정성·지연 · 안경 배터리(210mAh) · 안경 스피커/TTS 누설·AEC · HFP/SCO 빔포밍 · 실제 Gemini 3.5 Flash-Lite 의 `reply_suggestions` 스키마 응답 품질·TTFT·계정별 무료 RPD · ML Kit 실기기 모델 다운로드·오프라인 음성인식 · 480×640 25px 답장 2행 실기기 가독성 · 터치 잠금·종료 확인 제스처 체감.
