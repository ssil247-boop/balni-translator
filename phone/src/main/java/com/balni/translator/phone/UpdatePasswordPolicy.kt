package com.balni.translator.phone

import java.security.MessageDigest

/**
 * **펌업(업데이트 다운로드) 비밀번호 정책** — 내비 v5.0~v5.1 과 같은 방식.
 *
 * · 4자리 숫자 비밀번호를 입력해야만 폰·안경 업데이트 APK 새 내려받기를 시작한다.
 * · 비밀번호 원문은 코드·리소스·주석·문서·릴리스 노트 어디에도 남기지 않는다.
 *   **솔트 + SHA-256 해시**([SALT] + [EXPECTED_HASH])로만 검증한다.
 * · 입력값은 앞뒤 공백을 다듬은 뒤 정확히 4자리 숫자일 때만 검증한다(빈 값·공백·자릿수 오류 차단).
 * · 안드로이드에 의존하지 않으므로 JVM 단위 테스트에서 그대로 검증한다.
 */
object UpdatePasswordPolicy {

    /** 솔트 — 해시 계산에만 쓰는 공개 상수(비밀번호 원문 아님). */
    const val SALT = "BalniTranslatorUpdateGate!v1.0#salt-2026"

    /** SHA-256([SALT] + 비밀번호) 16진수(소문자) — 이 해시와 일치할 때만 통과. */
    const val EXPECTED_HASH = "4100f8ef874d09d64e74262875b499350dc664c849a4078525aec707930ac9fe"

    /** 비밀번호 자릿수 */
    const val LENGTH = 4

    const val TITLE = "펌업 비밀번호"
    const val MESSAGE = "펌업 다운로드를 시작하려면 4자리 비밀번호를 입력하세요."
    const val HINT = "비밀번호 입력"
    const val WRONG_MESSAGE = "비밀번호가 맞지 않습니다."

    /** 문자열의 SHA-256 16진수(소문자). */
    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** 솔트 + 비밀번호 해시. */
    fun hashOf(password: String): String = sha256Hex(SALT + password)

    /** 입력값이 4자리 숫자인가(공백은 다듬지 않은 원문 기준). */
    fun isWellFormed(raw: String): Boolean =
        raw.length == LENGTH && raw.all { it in '0'..'9' }

    /**
     * 입력값 검증 — 앞뒤 공백은 다듬고, 정확히 4자리 숫자이며 솔트+SHA-256 해시가
     * [EXPECTED_HASH] 와 같을 때만 true.
     */
    fun verify(input: String?): Boolean {
        val raw = input?.trim().orEmpty()
        if (!isWellFormed(raw)) return false
        return constantTimeEquals(hashOf(raw), EXPECTED_HASH)
    }

    /** 검증 결과 문구 — 통과하면 빈 문자열, 아니면 오류 문구. */
    fun resultMessage(input: String?): String = if (verify(input)) "" else WRONG_MESSAGE

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }
}
