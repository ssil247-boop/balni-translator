package com.balni.translator.shared.v183

/**
 * v1.8.3 (`versionCode 16`) 정책 — 순수 Kotlin/JVM.
 *
 *  ① `v1.8.3-LIVE-CLOSE-REASON-VISIBLE-01` — [LiveCloseReasonPolicy]: WebSocket CLOSE 프레임의
 *     앞 2바이트 코드 뒤 **UTF-8 사유**를 읽어 정리(제어문자·개행 제거, 최대 160자). Google 이
 *     `1007 INVALID_FRAME_PAYLOAD_DATA` 와 함께 보내는 정확한 필드 오류 문구를 폰 안내 줄에 그대로 보여 준다.
 *  ② `v1.8.3-LIVE-CHUNK-100MS-OFFICIAL-01` — [LiveAudioChunkPolicy]: 공식 live-translate 문서
 *     (`Chunk Size and Latency: Send audio in chunks of 100ms`, 16kHz 16bit 모노 = 3,200 bytes).
 *  ③ `v1.8.3-LIVE-NO-TEXT-INPUT-GUARD-01` — [LiveInputModePolicy]: 공식 문서
 *     `"Only audio input is supported for translation. Text input is not supported."` — Live 세션에는
 *     텍스트를 보내지 않는다(텍스트 입력은 기존 번역 방식 경로로).
 */
object LiveCloseReasonPolicy {
    /** 안내 줄에 붙이는 종료 사유 최대 글자 수 (v1.8.2 까지 24자 — Google 필드명이 잘리지 않게 160자로 확대) */
    const val DETAIL_MAX = 160

    /** RFC 6455 Close 페이로드 앞 2바이트(빅엔디언) = 종료 코드. 없으면 0 */
    fun closeCodeOf(payload: ByteArray): Int {
        if (payload.size < 2) return 0
        return ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
    }

    /**
     * RFC 6455 Close 페이로드의 3번째 바이트부터가 UTF-8 종료 사유다.
     *  · 정상 코드는 2바이트뿐이라 사유가 없다 → 빈 문자열
     *  · 개행·탭·제어문자(C0/C1/DEL)는 공백 하나로 접거나 지운다(안내 줄 한 줄 표시)
     *  · 앞뒤 공백 제거 후 최대 [DETAIL_MAX]자
     */
    fun closeReasonOf(payload: ByteArray): String {
        if (payload.size <= 2) return ""
        val raw = String(payload, 2, payload.size - 2, Charsets.UTF_8)
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val code = ch.code
            when {
                ch == '\n' || ch == '\r' || ch == '\t' || ch == ' ' -> {
                    if (sb.isNotEmpty() && sb[sb.length - 1] != ' ') sb.append(' ')
                }
                code < 0x20 || code == 0x7F || code in 0x80..0x9F -> {}
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim().take(DETAIL_MAX)
    }

    /** `onClosed(reason)` 에 남기는 값 — `close:<코드>: <사유>` / 사유가 없으면 `close:<코드>` · 코드가 없으면 `server_close` */
    fun closeReasonString(code: Int, detail: String): String {
        val d = detail.trim().take(DETAIL_MAX)
        return when {
            code <= 0 -> "server_close"
            d.isBlank() -> "close:$code"
            else -> "close:$code: $d"
        }
    }

    /** `listener.onError(closeCode, message)` 로 넘기는 문구 — 상세 사유를 함께 담는다 */
    fun closeErrorMessage(code: Int, detail: String): String {
        val d = detail.trim().take(DETAIL_MAX)
        return if (d.isBlank()) "Live WebSocket 종료 코드 $code"
        else "Live WebSocket 종료 코드 $code: $d"
    }

    /** `closeErrorMessage` 가 만든 문구에서 상세 사유만 꺼낸다. 형식이 다르면 빈 문자열 */
    fun detailFromCloseMessage(message: String): String {
        val m = message.trim()
        val prefix = Regex("^Live WebSocket 종료 코드 \\d+:\\s*").find(m) ?: return ""
        return m.substring(prefix.range.last + 1).trim().take(DETAIL_MAX)
    }

    /**
     * 오류 코드 + 메시지에서 안내 줄에 붙일 사유를 만든다.
     *  · CLOSE 문구(`Live WebSocket 종료 코드 1007: <사유>`) → `종료 1007: <사유>`
     *  · JSON 오류 이벤트처럼 코드와 사유가 따로 오면 그 사유를 그대로
     *  · HTTP 코드(400/401/403/429/404)는 기존처럼 `Live <코드>` 만
     */
    fun noticeTag(code: Int, message: String): String {
        val base = when {
            code in 1000..4999 -> "종료 $code"
            code > 0 -> "Live $code"
            else -> ""
        }
        val m = message.trim()
        val detail = when {
            code !in 1000..4999 -> ""
            detailFromCloseMessage(m).isNotBlank() -> detailFromCloseMessage(m)
            m.isBlank() || m == "Live WebSocket 종료 코드 $code" -> ""
            else -> m.take(DETAIL_MAX)
        }
        return when {
            base.isBlank() -> detail.ifBlank { "code=$code" }
            detail.isBlank() -> base
            else -> "$base: $detail"
        }
    }
}

/** v1.8.3 `LIVE-CHUNK-100MS-OFFICIAL-01`: 업링크 오디오 청크 — 공식 문서의 100ms(3,200바이트) */
object LiveAudioChunkPolicy {
    const val CHUNK_MS = 100
    const val CHUNK_BYTES = CHUNK_MS * 32
    /** v1.8.2 까지 쓰던 20ms(640바이트) 청크 (회귀 비교용) */
    const val PREVIOUS_CHUNK_MS = 20
    const val PREVIOUS_CHUNK_BYTES = PREVIOUS_CHUNK_MS * 32
    /** 공식 문서 예시 값 — 16kHz 16bit 모노 100ms */
    const val OFFICIAL_DOC_BYTES = 3_200
}

/** v1.8.3 `LIVE-NO-TEXT-INPUT-GUARD-01`: live-translate 는 오디오 입력만 지원한다 */
object LiveInputModePolicy {
    const val AUDIO_ONLY = true
    const val TEXT_INPUT_SUPPORTED = false

    /** Live 세션에 텍스트를 보내도 되는가 — 언제나 false */
    fun canSendTextToLive(): Boolean = false
}
