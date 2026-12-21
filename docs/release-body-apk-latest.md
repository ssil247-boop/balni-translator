> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=2
VERSION_NAME=1.1

# Balni 양방향 통역 v1.1 (versionCode 2)

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 영어/일본어/중국어 등 14개 언어 양방향 통역**을 하고, 안경 **480×640 #00FF66 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.1 업데이트입니다.
비공식 크롤링·서버 없음(사용자 본인 Gemini API 키, 키는 Keystore 암호화 저장). 기존 v1.0 과 같은 debug 키로 서명해 덮어쓰기 업데이트가 됩니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.1.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 2, versionName 1.1 (27,535,721 bytes · 26.3MB · arm64-v8a) |
| `BalniTranslator-Glasses-v1.1.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 2, versionName 1.1 (6,343,132 bytes · 6.0MB) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.1.apk` — `18b8be7ff067b6bf133ac76eb062bce242d7c18fc7ac1547ae761608c3eaac09`
- `BalniTranslator-Glasses-v1.1.apk` — `64ee36b7de14ac7478be9a9f9f98c8fea52d3dacf88a5ddf96d0ec1efc5bad07`

## v1.1 새 기능

### 1. 2지선다 답장 제안 + 한글 발음 (확정 기능)
- 상대 말 번역 뒤 **답장 후보 2개**(현지어 문장 · 한글 발음 · 한국어 뜻)를 Gemini `responseSchema`의 `reply_suggestions`로 받습니다(`MAX_OUTPUT_TOKENS` 800).
- 안경 HUD **25px × 2행** 한글 발음 · 선택 행 강조 · **1탭 = pick(선택)** · 폰 카드 버튼 2개도 같은 동작 · **REPLY_WAIT** 3.5초.
- 톤 정렬: 처가·어르신 격식(敬語/vous/Sie/usted) / 배우자·친구 반말·친밀 / 상사·거래처 완곡 거절·확약 금지 / 긴급 짧고 명확.

### 2. 톤 · 관계 프로필 (⚙️ 통역 설정)
- 톤 모드(자동/격식/반말/친밀) · 상대 프로필(이름·호칭/관계) · 용어집(`원어=번역`) · `meaning_note` 뜻 줄 · **`⚠ 확인 필요 · 원문 병기`** 경계·동의 배지 · 친족·직급 호칭·경조사·완곡 거절·코드스위칭 지시 · 캐주얼 temperature 0.3.

### 3. 안경 HUD · 턴 상태머신
- 상태줄↔배터리 박스 **겹침 0px**(모든 배터리·스트립 유무·야간·답장 상태 검증).
- `SHOW_OTHER + 안경 탭 → LISTEN_ME` · 잠금 중 2페이지 `next` 우선 · 끼어들기 후 `SHOW_MINE` 보장 · 긴 사연(≥8초) 뒤 상대 말 듣기 유지.
- 야간 저휘도 · 터치 잠금(길게 두 번) · 종료 확인(두 번 탭/ENTER 두 번) · 저전력 ≤15% 경고·절전 · 톤 표시 · 잠금 타임아웃 세대 가드 · TTS 내 말 차례 한국어 원문 금지 · 자막 원문 로그 제거.

### 4. 음성 · 번역 품질
- **소음 적응형 VAD**(이자카야 650 오발화 0 · 속삭임 320 인식 · 기침 0.4초 필터 · 최소 200ms · 최대 25초) · 잠금/번역 중 버퍼 비움 · 오디오 포커스 · 번역 중 `mic_req off` · `chunk.seq` 검증.
- **통화·단위 파서**: `Rp 150.000`, `50.000₫`, `12,50 €`, `€1.234,56`, `4,50유로`, `1,500만원`, `6만 5천원`, `500mg`, `30%`, `38.5°C`, `1+1`, `net-30`, `F-6-1`, `A-2026-121`, `010-1234-5678`, `2027-02-28`, `11:00`, `14時30分`, `@handle`, `Room 5`, 다중 통화·환산문.
- **한글 발음 가드** · **언어 14종 + 번체(zh-TW) 분리**(미지원 언어를 en 으로 몰래 바꾸지 않음) · 타임아웃 연결 5초/응답 12초 · 200 파싱 실패 재전송 금지 · **SAFETY 차단 폴백 금지** · 문맥 12턴/800자 줄 경계 절단 · ML Kit `문맥 없음` 배지 · 캡티브 포털 구분 · 오프라인/한도 안경 표시 · 고아 줄 방지·일본어 금칙·복합 문자 폭.

### 5. 프라이버시 · 세션 기록 · 완결성
- **세션 종료 시 문맥·최근 번역·스트립·멱등 캐시·세션 JSON 초기화** + `최근 번역 지우기` 버튼 · **온디바이스 전용(ML Kit)** · **FLAG_SECURE** · **세션 대화 기록(옵트인) + SRT/VTT/CSV 내보내기·공유**.
- 런타임 권한 요청(RECORD_AUDIO/BLUETOOTH_CONNECT/POST_NOTIFICATIONS) + 거부 시 sessionActive 동기화 · `<queries>` TTS_SERVICE/RecognitionService · glassesLinkOn 기본 ON · 안경 설치 권한 확인 · HTTPS 리디렉션 검증 · 평문 키 폴백 고지 · ML Kit 모델 미리 받기 · 상대 카드 실시간 갱신 · `@handle` 복사 · 직접 입력 방향 표시 · 펌업 `lastPushedVersionCode` 는 `apk_result` 성공 후 · 재연결 replay 중복 제거.

## 검증
- JVM 단위·회귀 테스트 **138개(debug) / 276개(debug+release) 통과, 실패 0** — `:shared 95 · :phone 34 · :glasses 9`
  - 통화·단위 파서, 한글 발음 가드, SAFETY, 적응형 VAD, 2지선다 프로토콜/REPLY_WAIT, HUD 25px×2행 0px 겹침, SRT/VTT/CSV, 톤/용어집, 복합 문자, `CompletenessAuditTest`·`V11PhoneAuditTest`
- 예상화면: `downloads/balni_translator_v1_1/preview_v1_1_phone.png` · `preview_v1_1_glasses.png`
- 빌드: `versionCode='2' versionName='1.1' targetSdkVersion:'36'` · 인증서 SHA-256 `e1044484…7a8462` (v1.0 동일 키)

## 정직하게 남긴 항목 (미구현·미확인)
- **미구현**: 스트리밍 부분 자막 · 12초 초과 `CONTINUE` 겹침(pre-roll, 25초로 확대 대체) · 다자 화자/자동 턴 · 사진/OCR 번역 · 원터치 복구·이모지 보드 · 안내방송 지속 듣기 · 세션 일시정지 · 촬영 모드(카메라 마이크 점유 감지) · 이어폰 전용 TTS.
- **실기기·실API 미확인**: 안경 직접 녹음·SPP 16kHz 연속 전송·배터리(210mAh) · 안경 TTS/AEC · HFP/SCO 빔포밍 · 실제 Gemini `reply_suggestions` 응답 품질·TTFT·무료 RPD · ML Kit 실기기 모델 다운로드·오프라인 음성인식 · 480×640 25px 답장 2행 가독성 · 터치 잠금/종료 확인 제스처.
