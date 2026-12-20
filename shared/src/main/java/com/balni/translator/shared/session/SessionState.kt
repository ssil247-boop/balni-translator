package com.balni.translator.shared.session

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.TranslationResult
import com.balni.translator.shared.num
import com.balni.translator.shared.str

/**
 * 세션 상태 — 안경 재연결·앱 재시작 때 **지금 세션·언어쌍·최근 번역**을 복원하기 위한 순수 데이터.
 *
 *  · 안경이 `hello` 로 접속하면 폰이 [SessionCodec.encode] 한 `status` + 마지막 `subtitle` 을 다시 보낸다.
 *  · 앱이 재시작되면 Prefs 에 저장해 둔 세션 JSON 으로 언어쌍·턴·최근 번역을 되살린다.
 */
data class SessionState(
    val active: Boolean = false,
    val direction: Direction = Direction.TARGET_TO_KO,
    val targetLang: String = "en",
    val micPath: String = "phone",
    val turn: String = "other",
    val keyStrip: String = "",
    val lastGoText: String = "",
    val lastKoText: String = "",
    val lastPron: String = "",
    val updatedAtMs: Long = 0L
) {
    companion object {
        val EMPTY = SessionState()
    }
}

object SessionCodec {

    fun encode(s: SessionState): String {
        val sb = StringBuilder(512)
        sb.append('{')
        sb.append("\"active\":").append(s.active).append(',')
        sb.append("\"direction\":").append(MiniJson.quote(s.direction.key)).append(',')
        sb.append("\"targetLang\":").append(MiniJson.quote(s.targetLang)).append(',')
        sb.append("\"micPath\":").append(MiniJson.quote(s.micPath)).append(',')
        sb.append("\"turn\":").append(MiniJson.quote(s.turn)).append(',')
        sb.append("\"keyStrip\":").append(MiniJson.quote(s.keyStrip)).append(',')
        sb.append("\"lastGoText\":").append(MiniJson.quote(s.lastGoText.take(200))).append(',')
        sb.append("\"lastKoText\":").append(MiniJson.quote(s.lastKoText.take(200))).append(',')
        sb.append("\"lastPron\":").append(MiniJson.quote(s.lastPron.take(200))).append(',')
        sb.append("\"updatedAtMs\":").append(s.updatedAtMs)
        sb.append('}')
        return sb.toString()
    }

    fun decode(json: String?): SessionState {
        if (json.isNullOrBlank()) return SessionState.EMPTY
        val map = runCatching { MiniJson.parseObject(json) }.getOrNull() ?: return SessionState.EMPTY
        val dir = if (map.str("direction") == Direction.KO_TO_TARGET.key) Direction.KO_TO_TARGET else Direction.TARGET_TO_KO
        return SessionState(
            active = map.str("active") == "true" || map.str("active") == "1",
            direction = dir,
            targetLang = map.str("targetLang").ifBlank { "en" },
            micPath = map.str("micPath").ifBlank { "phone" },
            turn = map.str("turn").ifBlank { "other" },
            keyStrip = map.str("keyStrip"),
            lastGoText = map.str("lastGoText"),
            lastKoText = map.str("lastKoText"),
            lastPron = map.str("lastPron"),
            updatedAtMs = map.num("updatedAtMs").toLong()
        )
    }

    /** 번역 결과 한 건을 세션에 반영 */
    fun applyResult(s: SessionState, r: TranslationResult, nowMs: Long): SessionState = s.copy(
        direction = if (r.direction == Direction.KO_TO_TARGET) Direction.TARGET_TO_KO else Direction.KO_TO_TARGET,
        lastGoText = r.targetText,
        lastKoText = r.translationKo,
        lastPron = r.pronunciationHangul,
        updatedAtMs = nowMs
    )
}
