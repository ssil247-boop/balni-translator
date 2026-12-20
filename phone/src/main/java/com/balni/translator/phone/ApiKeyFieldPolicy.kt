package com.balni.translator.phone

import android.text.InputType

/**
 * v1.1 — API 키 입력 칸의 **`👁️ 보기/숨기기`** · **`📋 복사`** 정책 (순수 함수, 단위 테스트 대상).
 *
 * 사용자 요청: "Api키가 ...으로 보여 앞으로 내가만든앱 내가볼때는 ...보기 기능과 복사기능 넣어"
 *  · 사용자가 자기 휴대폰 화면에서 자기 API 키를 펼쳐 확인하고 클립보드로 복사할 수 있다.
 *  · 키는 이 휴대폰에만 있다 — 복사는 이 기기의 클립보드로만 가고 네트워크로 나가지 않는다.
 *  · 처음에는 항상 숨김(`TYPE_TEXT_VARIATION_PASSWORD`), 다른 엔진을 고르면 다시 숨김으로 돌아간다.
 *  · Gemini · OpenAI · Groq 셋 다 같은 필드(엔진 선택에 따라 내용이 바뀜)에 같은 정책을 쓴다.
 *  · **펌업 비밀번호([UpdatePasswordGate])에는 이 정책을 절대 쓰지 않는다** — 계속 `numberPassword`
 *    마스킹 · 공란 시작 · 복사 불가(평문 비노출)다.
 */
object ApiKeyFieldPolicy {

    const val BUTTON_SHOW = "👁️ 보기"
    const val BUTTON_HIDE = "🙈 숨기기"
    const val BUTTON_COPY = "📋 복사"
    const val COPIED_MESSAGE = "복사됐어요"
    const val NOTHING_TO_COPY_MESSAGE = "복사할 API 키가 없어요 — 먼저 API 키를 입력하거나 불러와 주세요"
    const val CLIP_LABEL = "Balni 양방향 통역 API 키"

    /** 처음 상태 — 숨김 */
    const val DEFAULT_VISIBLE = false

    /** 토글 버튼 글자 — 숨김 상태면 `👁️ 보기`, 보이는 상태면 `🙈 숨기기` */
    fun toggleLabel(visible: Boolean): String = if (visible) BUTTON_HIDE else BUTTON_SHOW

    /** `👁️ 보기/숨기기` 를 누르면 바뀌는 다음 상태 */
    fun nextVisible(visible: Boolean): Boolean = !visible

    /** 다른 엔진으로 바꾸면 항상 숨김으로 돌아간다 */
    fun visibleAfterEngineSwitch(): Boolean = DEFAULT_VISIBLE

    /** 보기 상태면 평문(visible password), 숨김이면 `••••` 마스킹 */
    fun inputType(visible: Boolean): Int =
        if (visible) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }

    /** 클립보드에 넣을 값 — 앞뒤 공백만 다듬고, 비어 있으면 null */
    fun copyValue(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

    /** 복사 후 토스트 문구 — 복사했으면 `복사됐어요`, 빈 값이면 안내 */
    fun copyMessage(raw: String?): String =
        if (copyValue(raw) == null) NOTHING_TO_COPY_MESSAGE else COPIED_MESSAGE

    /** 화면에 함께 보여 주는 짧은 안내 */
    fun note(): String =
        "👁️ 보기로 이 화면에서만 잠깐 펼쳐 확인하고 📋 복사로 다른 앱에 붙여넣을 수 있습니다. 펌업 비밀번호는 계속 •••• 로 숨겨지며 보기·복사가 되지 않습니다."
}
