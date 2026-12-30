> [!WARNING]
> ### ⚠️ 다운로드 주의 — 개인 개발·테스트용 저장소입니다
>
> **이 저장소와 APK 빌드는 개인 실험·개발 중인 테스트 빌드이며, 실기기(폰·로키드 AI 글래스) 동작이 일부 확인 전입니다. 일반 사용자는 다운로드 및 설치하지 마세요.**

VERSION_CODE=18
VERSION_NAME=1.8.5

# Balni 양방향 통역 v1.8.5 (versionCode 18) — Live 번역 대상 언어를 턴에 맞게(상대=한국어·나=현지어) · 안경 밝기 0.02 제거

폰과 **로키드 AI 글래스**가 블루투스 SPP 로 연결되어 **한국어 ↔ 18개 언어(+지역 변이 4종)** 양방향 통역을 하고, 안경 **480×640 `#00FF66` 단색 HUD** 로 결과를 띄우는 **폰·안경 두 APK 앱**의 v1.8.5 업데이트입니다.
기존 v1.8.4 와 **같은 debug 키**로 서명해 덮어쓰기 업데이트가 됩니다(인증서 SHA-256 `e1044484…7a8462`). 샘플 키·토큰 하드코딩 0 · 비공식 크롤링 0 · 새 유료 API 0 · 새 권한 0.
이번 버전은 실기기 v1.8.4 제보 **`"음성번역은 한국어로 해야지 일본어번역을 일본어로 안경에 띄우고 일본어로 말하면 어떻해?"`** — Live 세션의 `targetLanguageCode` 가 턴과 무관하게 `ja` 로 고정돼 있던 **P0 버그**를 고치고, 안경 옅은 녹색 지글지글의 1순위 가설(**수면 밝기 0.02**)을 제거하고, 외국어 실시간 번역 음성·한국어 자막이 지체·누락 없이 나오도록 **`interrupted`·오디오 백로그·송신 큐·입력 원문** 을 손봤습니다.

## 내려받기
| 파일 | 설명 |
| --- | --- |
| `BalniTranslator-Phone-v1.8.5.apk` | 폰 앱 — `com.balni.translator.phone`, versionCode 18, versionName 1.8.5 (**19,887,763 bytes · 18.9MB** · R8 축소) |
| `BalniTranslator-Glasses-v1.8.5.apk` | 로키드 안경 앱 — `com.balni.translator.glasses`, versionCode 18, versionName 1.8.5 (**6,800,844 bytes · 6.49MB** · 비축소 · 내비와 동일) |
| `sha256.txt` | 두 APK 의 SHA-256 (앱이 내려받은 APK 를 이 값과 대조한 뒤에만 설치합니다) |

- `BalniTranslator-Phone-v1.8.5.apk` — `4f5f9d0a9054645ec36efe4990eb7344683e7286301619bb1a49e66942a963b4`
- `BalniTranslator-Glasses-v1.8.5.apk` — `dd31cf7705669e46ee69d85cd2db2ff8d3860f8f9c560030ea76d651cd1a59f6`
- 서명: 기존 v1.0~v1.8.4 와 **같은 키** (인증서 SHA-256 `e1044484…7a8462`) — 덮어쓰기 업데이트 가능.
- 직링크
  - 폰 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.5/BalniTranslator-Phone-v1.8.5.apk`
  - 안경 앱: `https://github.com/ssil247-boop/balni-translator/releases/download/v1.8.5/BalniTranslator-Glasses-v1.8.5.apk`
  - 최신(apk-latest): `…/releases/download/apk-latest/BalniTranslator-Phone-v1.8.5.apk` · `…/apk-latest/BalniTranslator-Glasses-v1.8.5.apk`

---

## 🎯 ① `v1.8.5-LIVE-TARGET-LANG-BY-TURN-01` (P0 · 실기기 v1.8.4 확정 버그 — 일본어를 일본어로 번역)

v1.8.4 는 `startLiveTranslator()`·`reconnectLiveNow()` 가 턴을 보지 않고 `GeminiLiveClient(key, activeTargetLang(), …)`(예 `ja`)로 고정 + `echoTargetLanguage:true` 라서, **상대(일본어) 차례에도 일본어를 일본어로** 자막·음성 출력했습니다(공식 문서: `echoTargetLanguage=true` → 입력이 대상 언어면 그대로 따라 말함).
- **`LiveTurnPolicy`** (shared `v185/V185Policy.kt`): `targetForTurn(turn, activeTargetLang)` — **상대 차례(`other`) → `ko`** (외국어 → 한국어), **내 차례(`me`) → `activeTargetLang()`** (한국어 → 현지어). `ECHO_TARGET_LANGUAGE = false`.
- **`LiveProtocol.buildSetupMessage`**: `echoTargetLanguage` 파라미터(기본 `false`)로 바꿔 하드코딩 `true` 제거. `sourceLang` 을 실제로 써서 지시문에 방향을 명시합니다 — `ko` 대상이면 *"The speaker may speak any language (commonly Japanese). Translate every utterance into Korean."*, 그 외면 *"The speaker speaks Korean. Translate Korean speech into Japanese."*
- **턴 전환 즉시 재연결**: 모든 턴 전환이 부르는 `sendStatus()` 와 5초 `liveWatch` 안전망에서 `syncLiveTargetWithTurn()` → 지금 세션 대상(`liveSetupTarget`)과 원하는 대상이 다르면 `reconnectLiveForTurn()` — 재개 핸들·누적 자막·미리보기 폐기, 재생 버퍼 flush, 안경 `clear`, 새 `setup` 으로 즉시 재연결(`턴 전환 — … 실시간 연결 다시 잡는 중…` 안내).
- **세대 가드(B2)**: `liveGeneration` 을 올리고 `liveListenerFor(gen)` 리스너를 세대별로 만들어, 이전 세션에 늦게 도착한 **자막·오디오·오류·종료 콜백을 모두 무시**합니다(이전 언어 자막이 새 문장 앞에 붙지 않음). 재개 핸들은 대상이 바뀌면 버립니다(`resumptionHandleFor`).
- **HUD 모드·배지·기록 방향(B7)**: Live 부분 자막·최종 결과 모두 `liveSetupTarget` 으로 분기 — `ko` 세션이면 `OTHER_KO` · `[JA → KO] 상대 말 · 실시간` · `TARGET_TO_KO`, 내 말 세션이면 `MY_PRON` · `[KO → JA] 내 말 · 실시간` · `KO_TO_TARGET`(+ 한국어 원문 `koSource`).

## 👓 ② `v1.8.5-GLASSES-GREEN-NOISE-NEXT-CHECK-01` (P1 · 안경 옅은 녹색 지글지글 — 실제 APK 1:1 대조로 찾은 최유력 가설 H1)

사전 감사(`notes/translator-v185-pre-audit-2026-12-30.md`)에서 내비 v0.90 안경 APK 와 정적 설정(테마·매니페스트·레이아웃·리소스·minSdk·비축소)이 1:1 동일함을 확인했고, 남은 차이는 **밝기·그리기·빌드 5가지**뿐이었습니다. 그중 1순위 가설을 이번에 반영했습니다.
- **H1 수면 밝기 0.02 제거(가장 유력)**: 통역만 기본 `eco=true` → 무음 9초 뒤 창 밝기를 **2%(0.02)** 로 떨어뜨렸습니다(내비는 잠그지 않고 야간 하한 0.40). `BrightnessSyncPolicy.applyPresets` 에서 `sleeping` 강하 삭제 · `GlassesNaviParityPolicy.shouldApplyPresets` 에서 수면 제외 · `HudActivity` 폴백 밝기도 `sleeping=false` 로 계산 → **잠들어도 창 밝기는 안경 시스템 밝기 그대로**, 프리셋은 저전력(0.2)·야외(1.0)만. (`GlassesSleepBrightnessPolicy`: 하한 0.40 · `SLEEP_LOWERS_BRIGHTNESS=false`)
- **D3 `bgPaint` 원복**: v1.8.2 에서 얹은 `PorterDuff.Mode.SRC` · `isDither=false` · `isAntiAlias=false` 제거 → 내비와 같은 평범한 `Paint().apply { color = BLACK; style = FILL }`.
- **D4 `window.setFormat(PixelFormat.OPAQUE)` 제거**: 내비에는 없는 호출이었습니다.
- **D5 700ms 주기 갱신 끔**: 증상 변화 0 → `HudPeriodicRedrawPolicy.ENABLED=false` 로 내비와 1:1.
- **한계(솔직히)**: adb 연결 기기 0대 — 실제 도파관에서 잔광이 사라졌는지는 **실기기 육안 확인 전까지 미확정**입니다. H1~H4 중 무엇이 원인이었는지는 발니님 확인으로만 닫힙니다.

## 🔊 ③ `v1.8.5-FOREIGN-REALTIME-VOICE-AND-KO-TEXT-01` (P1 · 외국어 실시간 번역 음성 + 한국어 자막 — 지체·누락·잔존 정리)

- **B4 `interrupted` 처리**: 서버 끼어들기(이전 응답 폐기)를 받으면 재생 버퍼 즉시 `flush()`, 누적 자막·입력·미리보기 폐기, 안경 `clear` — 옛 문장이 이어 울리거나 새 문장 앞에 붙지 않습니다. 클라이언트는 오디오 세대(`audioEpoch`)를 올려 대기 중이던 옛 오디오 조각도 버립니다.
- **B3 오디오 재생 백로그 상한**: 24kHz 16bit 모노 = 48 B/ms. 재생 대기를 600ms(`MAX_BACKLOG_MS`)로 제한하고, 넘으면 **가장 오래된 조각을 건너뛰어** 지금 말해지고 있는 소리에 맞춥니다(마지막 조각은 언제나 재생).
- **B6 마이크 스레드 비블로킹 송신**: 마이크 캡처 스레드가 소켓 write/flush 에서 블록되지 않도록 **유한 송신 큐(`BoundedSendQueue`, 8프레임=0.8초)** 에 넣기만 하고 전용 스레드 `gemini-live-send` 가 씁니다. 가득 차면 가장 오래된 프레임을 버립니다.
- **B5 `inputTranscription` 보존**: `LiveServerEvent.inputText` 추가 → `liveInputAcc` 에 모아 상대 말 원문(일본어)·내 말 한국어 원문을 결과의 `original`/`koSource` 로 채웁니다.

## 🧪 ④ `v1.8.5-TRANSLATION-DATA-REFINEMENT-01` (P2 · 반복 오류 패턴 회귀 방지)

- 지난 이력에서 반복된 실패(언어 혼선 · 무음 · 지연 · 정지 후 잔존 · 안경 미표시 · 자막 겹침)를 회귀 테스트로 고정: `V185SharedFeatureTest` 10 · `V185GlassesTest` 3 · `V185PhoneAuditTest` 9.
- GitHub `ssil247-boop/Balni-navi-feedback-/contents/translator-feedback` 재확인 → **404(0건)** — 번역 앱 음성제보 데이터는 아직 없음(기존 백로그·감사·대화 이력 기반으로 반영).

---

## 검증
- **JVM 테스트**: **505건(debug) / 505건(release) = 1,010건 0 fail** — 기준선 483×2=966 + 신규 22건×2(`V185SharedFeatureTest` 10 · `V185GlassesTest` 3 · `V185PhoneAuditTest` 9). 턴별 대상 언어·`echo=false`·setup 지시문·세대 가드·턴 전환 재연결·`interrupted`/입력 원문 파싱·오디오 백로그 48B/ms·유한 송신 큐·수면 밝기 비강하·D3/D4/D5 원복 포함. 기존 계약 갱신(의도적): 버전 핀 17/1.8.4→18/1.8.5, 대기 라벨 `v1.8.5 · b18`, User-Agent `BalniTranslator/1.8.5`, `echoTargetLanguage` 기본 false, 수면 밝기 0.02 제거, 주기 갱신 기본 꺼짐, `setFormat(OPAQUE)`/`PorterDuff SRC` 제거.
- **HUD 겹침**: `HudOverlapChecker` 겹침 **0건** · 실제 `HudView.onDraw` 렌더 PNG 4장(`/workspace/downloads/balni_translator_v1_8_5/`) — 대기: 순검정 300,003/307,200(97.66%) · 발광 7,197 · alpha<255 0 · 콘텐츠 바깥 비검정 0 · `v1.8.5 · b18` 표기 · 자막+답장 273,580(89.06%) · 내 말 288,545(93.93%) · 대기+안내 299,026(97.34%) · `badBackgroundPixels=0`.
- **APK**: 폰 19,887,763B `4f5f9d0a…42a963b4` (R8 축소) · 안경 6,800,844B `dd31cf77…cd1a59f6` (비축소) — `aapt2 badging` 폰·안경 `versionCode 18` / `versionName 1.8.5`(안경 minSdk 28, 폰 29), apksigner 인증서 SHA-256 `e1044484fa7416eb97bf5f90d2465766775c59e5d20df848bd5679b81d7a8462` 동일 · APK dex 에 `LiveTurnPolicy`·`LiveAudioBacklogPolicy`·`BoundedSendQueue`·`GeminiLiveClient(1.8.5)` 포함 확인.
- **원격**: GitHub Release `v1.8.5`(Latest) + `apk-latest` 자산 교체 — 4직링크(`v1.8.5`·`apk-latest` × 폰·안경) HTTP 200 · SHA-256 · `cmp` 4/4 일치.

## 실기기 미확인 (adb 연결 0대 · 이 환경에 Live API 키 없음)
- 실제 Google Live 세션에서 상대 일본어 발화 → **한국어 자막 + 한국어 음성**이 나오고, 내 차례로 바꾸면 한국어 → 일본어로 바뀌는지 — 실기기·실 API 키로만 확인됩니다.
- 턴 전환 재연결(1~2초 가정) 동안의 공백 체감, `interrupted`·오디오 백로그 600ms·송신 큐 0.8초의 실제 체감 지연.
- 안경 실기기에서 0.02 밝기 제거 후 옅은 녹색 지글지글이 사라졌는지 — 육안 확인 전.
- `inputTranscription` 이 실제로 어떤 언어·형태로 오는지(내 말 한국어 원문이 그대로 오는지) — 실서버 확인 전.
