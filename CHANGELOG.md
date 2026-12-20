# 변경 이력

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
