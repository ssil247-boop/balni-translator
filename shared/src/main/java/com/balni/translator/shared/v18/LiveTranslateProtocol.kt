package com.balni.translator.shared.v18

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asMap
import com.balni.translator.shared.num
import com.balni.translator.shared.str
import com.balni.translator.shared.v185.LiveTurnPolicy
import com.balni.translator.shared.v186.LiveSpeechRatePolicy
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.URI
import java.util.Locale

/**
 * v1.8 (`versionCode 13`) — **`v1.8-GEMINI-LIVE-TRANSLATE-WS-01`** Gemini Live 동시통역 프로토콜 (순수 Kotlin/JVM).
 *
 *  · `BidiGenerateContent` WebSocket (`wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent`)
 *  · 모델 `gemini-4-live-translate` · 입력 `16kHz 16-bit PCM 모노` · 출력 텍스트 자막 + `24kHz 16-bit PCM` 번역 음성
 *  · API 키는 **URL 쿼리에 넣지 않고** 업그레이드 요청의 `x-goog-api-key` 헤더로만 보낸다([LiveEndpointPolicy]).
 *  · 최대 60분 세션 · `goAway` 수신 시 자동 재연결(남은 시간 임박) · 120초 무입력 종료/재연결 가드.
 *  · 무료 한도(429)·네트워크 오류·미지원 응답이면 기존 방식(방법 A 스트리밍)으로 즉시 폴백한다([LiveSessionPolicy]).
 *
 *  이 파일은 JSON·프레이밍·정책만 담당한다(네트워크 소켓은 폰의 `GeminiLiveClient`). 그래서 JVM 단위 테스트로
 *  핸드셰이크 메시지·오디오 프레이밍·GoAway·폴백을 그대로 검증할 수 있다.
 */
object LiveEndpointPolicy {
    const val HOST = "generativelanguage.googleapis.com"
    const val WS_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    const val MODEL = "gemini-4-live-translate"
    const val API_KEY_HEADER = "x-goog-api-key"
    const val USER_AGENT = "BalniTranslator/1.8.6"

    /** v1.8.2 GEMINI-LIVE-WSS-URL-FIX-01: 소켓 연결에 필요한 값만 꺼낸다 */
    data class Endpoint(val scheme: String, val host: String, val port: Int, val path: String)

    /**
     * v1.8.2 `v1.8.2-GEMINI-LIVE-WSS-URL-FIX-01`: **`java.net.URL` 은 `wss://` 프로토콜을 모른다**(`MalformedURLException: unknown protocol: wss`).
     * `java.net.URI` 는 스킴·호스트·포트·경로를 그대로 파싱하므로 소켓 연결과 업그레이드 요청 경로는 여기서 만든다.
     * (경로에는 키를 넣지 않는다 — `isSafeEndpoint` 가 막는다)
     */
    fun parseEndpoint(url: String = WS_ENDPOINT): Endpoint {
        val uri = URI(url)
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = uri.host.orEmpty()
        val port = if (uri.port > 0) uri.port else defaultPort(scheme)
        val path = uri.rawPath.orEmpty().ifBlank { "/" }
        return Endpoint(scheme, host, port, path)
    }

    /** wss → 443, 그 외 → 80 (URI 에 포트가 없을 때의 기본값) */
    fun defaultPort(scheme: String): Int = if (scheme.lowercase(Locale.ROOT) == "wss") 443 else 80

    /** v1.8.2: 업그레이드 응답 첫 줄 → HTTP 상태 코드. 예: `HTTP/1.1 101 Switching Protocols` → 101, 못 읽으면 0 */
    fun httpStatusOf(statusLine: String): Int =
        Regex("^HTTP/\\d(?:\\.\\d)?\\s+(\\d{3})(?=\\s|$)").find(statusLine.trim())?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** v1.8.2: RFC 6455 업그레이드가 101 Switching Protocols 로 수락됐는가 */
    fun isUpgradeAccepted(statusLine: String): Boolean = httpStatusOf(statusLine) == 101

    /** URL 에 키가 들어가지 않았고 허용된 Google Live 엔드포인트인가 */
    fun isSafeEndpoint(url: String, apiKey: String = ""): Boolean {
        if (url != WS_ENDPOINT) return false
        if (apiKey.isNotBlank() && url.contains(apiKey)) return false
        val lower = url.lowercase(Locale.ROOT)
        if (Regex("[?&](key|api_key|apikey|x-goog-api-key)=").containsMatchIn(lower)) return false
        return true
    }

    /** 업그레이드 요청에 붙일 헤더 — 키는 헤더로만 */
    fun upgradeHeaders(apiKey: String, host: String = HOST): List<Pair<String, String>> = listOf(
        "Host" to host,
        "Upgrade" to "websocket",
        "Connection" to "Upgrade",
        "Sec-WebSocket-Version" to "13",
        API_KEY_HEADER to apiKey.trim(),
        "User-Agent" to USER_AGENT
    )

    /** RFC 6455 HTTP Upgrade 요청 전문 — Sec-WebSocket-Key 는 클라이언트가 16바이트 난수로 만든 base64 */
    fun buildUpgradeRequest(apiKey: String, wsKeyBase64: String): String {
        val sb = StringBuilder(256)
        // v1.8.2: 문자열 자르기 대신 URI 파싱 결과의 경로를 그대로 쓴다(소켓 연결과 같은 파서)
        val path = parseEndpoint().path
        sb.append("GET ").append(path).append(" HTTP/1.1\r\n")
        for ((k, v) in upgradeHeaders(apiKey)) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("Sec-WebSocket-Key: ").append(wsKeyBase64).append("\r\n")
        sb.append("\r\n")
        return sb.toString()
    }
}

object LiveAudioPolicy {
    const val INPUT_SAMPLE_RATE = 16_000
    const val OUTPUT_SAMPLE_RATE = 24_000
    const val INPUT_MIME = "audio/pcm;rate=16000"
    const val OUTPUT_MIME = "audio/pcm;rate=24000"
    /**
     * v1.8.3 `v1.8.3-LIVE-CHUNK-100MS-OFFICIAL-01`: 공식 live-translate 문서(`Chunk Size and Latency`)
     * "Send audio in chunks of 100ms" — 16kHz 16bit 모노 100ms = **3,200 바이트**
     * (v1.8.2 까지 20ms = 640 바이트)
     */
    const val FRAME_MS = 100
    const val BYTES_PER_MS = 32
    const val FRAME_BYTES = FRAME_MS * BYTES_PER_MS

    /** 16kHz PCM → 24kHz PCM 단순 선형 보간 재생용 (출력 오디오가 24kHz 로 올 때만) */
    fun resample16kTo24k(pcm: ByteArray): ByteArray {
        if (pcm.size < 4) return pcm
        val inSamples = pcm.size / 2
        val outSamples = inSamples * 3 / 2
        val out = ByteArray(outSamples * 2)
        fun sample(i: Int): Double {
            if (i < 0 || i >= inSamples) return 0.0
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            return ((hi shl 8) or lo).toShort().toDouble()
        }
        for (o in 0 until outSamples) {
            val srcPos = o * 2.0 / 3.0
            val i0 = srcPos.toInt()
            val frac = srcPos - i0
            val v = sample(i0) * (1.0 - frac) + sample(i0 + 1) * frac
            val s = v.toInt().coerceIn(-32768, 32767)
            out[o * 2] = (s and 0xFF).toByte()
            out[o * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return out
    }
}

/** 임의 크기 PCM 스트림을 100ms(3,200바이트) 프레임으로 잘라 준다(나머지는 다음 호출로 이월) */
class LiveAudioFramer(private val frameBytes: Int = LiveAudioPolicy.FRAME_BYTES) {
    private val carry = ByteArrayOutputStream()

    fun push(pcm: ByteArray, offset: Int = 0, length: Int = pcm.size - offset): List<ByteArray> {
        if (length <= 0) return emptyList()
        carry.write(pcm, offset, length)
        if (carry.size() < frameBytes) return emptyList()
        val all = carry.toByteArray()
        val frames = ArrayList<ByteArray>(all.size / frameBytes)
        var p = 0
        while (p + frameBytes <= all.size) {
            frames.add(all.copyOfRange(p, p + frameBytes))
            p += frameBytes
        }
        carry.reset()
        if (p < all.size) carry.write(all, p, all.size - p)
        return frames
    }

    fun pendingBytes(): Int = carry.size()

    fun clear() = carry.reset()
}

data class LiveServerEvent(
    val setupComplete: Boolean = false,
    val text: String = "",
    val audioBase64: String = "",
    val audioMime: String = "",
    val goAwayTimeLeftMs: Long = -1L,
    val resumptionHandle: String = "",
    val turnComplete: Boolean = false,
    val generationComplete: Boolean = false,
    val interrupted: Boolean = false,
    /** v1.8.5 B5: `serverContent.inputTranscription.text` — 입력 원문(상대 외국어·내 말 한국어) */
    val inputText: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val errorCode: Int = 0,
    val errorMessage: String = ""
) {
    val isError: Boolean get() = errorCode != 0 || errorMessage.isNotBlank()
    val hasAudio: Boolean get() = audioBase64.isNotBlank()
}

object LiveProtocol {
    const val MAX_INLINE_CHARS = 900_000

    /**
     * v1.8.1 `v1.8.1-GEMINI-LIVE-SETUP-FIX-01`: 공식 문서(`https://aistudio.google.com/docs/live-api/live-translate`)의
     * `gemini-4-live-translate` setup 스키마 그대로 —
     *  · `inputAudioTranscription` / `outputAudioTranscription` 은 `setup` 최상위
     *  · `generationConfig` 안에 `responseModalities:["AUDIO"]` 와 `translationConfig:{targetLanguageCode, echoTargetLanguage:true}`
     *  · 에이전트용 `realtimeInputConfig.automaticActivityDetection` 은 넣지 않는다(연속 스트림 번역 모델 규격)
     */
    fun buildSetupMessage(
        targetLang: String,
        sourceLang: String = "ko",
        systemText: String = "",
        echoTargetLanguage: Boolean = LiveTurnPolicy.ECHO_TARGET_LANGUAGE
    ): String {
        val target = languageName(targetLang)
        val source = languageName(sourceLang)
        // v1.8.5 `LIVE-TARGET-LANG-BY-TURN-01`: 대상 언어가 ko 면 "외국어 → 한국어", 그 외는 "한국어 → 대상어" 방향을 지시문에 명시한다
        val instruction = systemText.ifBlank {
            if (targetLanguageCode(targetLang) == LiveTurnPolicy.KO) {
                "You are a real-time interpreter. The speaker may speak any language (commonly $source). " +
                    "Translate every utterance into Korean. " +
                    "Speak the translation naturally and briefly in Korean. " +
                    "Never add explanations or commentary. " +
                    LiveSpeechRatePolicy.conciseStyleClause()
            } else {
                "You are a real-time interpreter. The speaker speaks Korean. " +
                    "Translate Korean speech into $target. " +
                    "Speak the translation naturally and briefly in $target. " +
                    "Never add explanations or commentary. " +
                    LiveSpeechRatePolicy.conciseStyleClause()
            }
        }
        val sb = StringBuilder(512)
        sb.append("{\"setup\":{")
        sb.append("\"model\":\"models/${LiveEndpointPolicy.MODEL}\",")
        sb.append("\"systemInstruction\":{\"parts\":[{\"text\":${MiniJson.quote(instruction)}}]},")
        sb.append("\"inputAudioTranscription\":{},")
        sb.append("\"outputAudioTranscription\":{},")
        sb.append("\"generationConfig\":{\"responseModalities\":[\"AUDIO\"],")
        sb.append("\"translationConfig\":{\"targetLanguageCode\":${MiniJson.quote(targetLanguageCode(targetLang))},")
        // v1.8.5 `LIVE-TARGET-LANG-BY-TURN-01`: `echoTargetLanguage` 는 기본 false — true 면 이미 대상 언어인 입력을 그대로 따라 말한다(일본어 → 일본어 패러팅)
        sb.append("\"echoTargetLanguage\":").append(if (echoTargetLanguage) "true" else "false").append("}}")
        sb.append("}}")
        return sb.toString()
    }

    /** BCP-47 대상 언어 코드 — `zh-tw`·`yue` 같은 코드는 그대로, 빈 값·auto 는 `en` */
    fun targetLanguageCode(raw: String?): String {
        val code = raw?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        if (code.isEmpty() || code == "auto") return "en"
        return code
    }

    fun languageName(code: String): String = when (com.balni.translator.shared.lang.LangRegistry.baseCode(code).lowercase(Locale.ROOT)) {
        "ko" -> "Korean"
        "en" -> "English"
        "ja" -> "Japanese"
        "zh" -> "Chinese"
        "de" -> "German"
        "fr" -> "French"
        "es" -> "Spanish"
        "it" -> "Italian"
        "pt" -> "Portuguese"
        "vi" -> "Vietnamese"
        "th" -> "Thai"
        "id" -> "Indonesian"
        "ru" -> "Russian"
        "ar" -> "Arabic"
        else -> "the target language"
    }

    /** 16kHz PCM 조각을 base64 로 감싼 realtimeInput 메시지 */
    fun buildAudioMessage(pcmBase64: String, mimeType: String = LiveAudioPolicy.INPUT_MIME): String =
        "{\"realtimeInput\":{\"audio\":{\"data\":${MiniJson.quote(pcmBase64)},\"mimeType\":${MiniJson.quote(mimeType)}}}}"

    // v1.8.3 `v1.8.3-LIVE-NO-TEXT-INPUT-GUARD-01`: 공식 live-translate 문서
    //  "Only audio input is supported for translation. Text input is not supported."
    //  — Live 세션에 텍스트를 보내는 빌더(`buildTextMessage` → realtimeInput.text)를 제거했다.
    //  직접 입력 텍스트는 TranslatorRuntime.submitText 의 기존 번역 방식 경로로만 보낸다.

    /** 사용자 발화 끝 표시(수동 VAD) — 자동 VAD 사용 시에는 보내지 않는다 */
    fun buildAudioStreamEndMessage(): String = "{\"realtimeInput\":{\"audioStreamEnd\":true}}"

    /** 세션 재개 핸들이 있으면 setup 에 실어 보낸다 */
    fun buildResumeSetupMessage(targetLang: String, handle: String, sourceLang: String = "ko"): String {
        val base = buildSetupMessage(targetLang, sourceLang)
        if (handle.isBlank()) return base
        return base.replaceFirst("{\"setup\":{", "{\"setup\":{\"sessionResumption\":{\"handle\":${MiniJson.quote(handle)}},")
    }

    /** 서버 JSON 메시지 1개 파싱 — setupComplete · serverContent(text/audio) · goAway · resumption · usage · error */
    fun parseServerMessage(json: String): LiveServerEvent {
        val root = runCatching { MiniJson.parseObject(json) }.getOrNull() ?: return LiveServerEvent()
        if (root.containsKey("setupComplete")) {
            return LiveServerEvent(setupComplete = true)
        }
        root["error"].asMap()?.let { err ->
            return LiveServerEvent(
                errorCode = err.num("code").toInt(),
                errorMessage = err.str("message")
            )
        }
        root["goAway"].asMap()?.let { ga ->
            val raw = ga["timeLeft"]
            val ms = parseDurationMs(raw)
            if (ms >= 0L || ga.isNotEmpty()) {
                return LiveServerEvent(goAwayTimeLeftMs = ms)
            }
        }
        root["sessionResumptionUpdate"].asMap()?.let { ru ->
            return LiveServerEvent(resumptionHandle = ru.str("newHandle"))
        }
        root["usageMetadata"].asMap()?.let { um ->
            return LiveServerEvent(
                inputTokens = um.num("promptTokenCount").toInt(),
                outputTokens = um.num("responseTokenCount").toInt()
            )
        }
        val sc = root["serverContent"].asMap()
        if (sc != null) {
            var text = ""
            val outText = sc["outputTranscription"].asMap()?.str("text").orEmpty()
            val inText = sc["inputTranscription"].asMap()?.str("text").orEmpty()
            if (outText.isNotBlank()) text = outText
            // v1.8.5 B5: 입력 원문 전사도 버리지 않고 이벤트에 싣는다(상대 원문·내 말 한국어 원문)
            var audio = ""
            var mime = ""
            val parts = sc["modelTurn"].asMap()?.get("parts")
            val list = (parts as? List<*>) ?: emptyList<Any?>()
            for (p in list) {
                val pm = p.asMap() ?: continue
                val inline = pm["inlineData"].asMap()
                if (inline != null) {
                    val d = inline.str("data")
                    if (d.isNotBlank()) {
                        audio = d
                        mime = inline.str("mimeType")
                    }
                }
                val t = pm.str("text")
                if (t.isNotBlank() && text.isBlank()) text = t
            }
            return LiveServerEvent(
                text = text,
                audioBase64 = audio,
                audioMime = mime,
                turnComplete = sc["turnComplete"].let { it == true || it == "true" },
                generationComplete = sc["generationComplete"].let { it == true || it == "true" },
                interrupted = sc["interrupted"].let { it == true || it == "true" },
                inputText = inText
            )
        }
        return LiveServerEvent()
    }

    /** "3s" · "1.5s" · "3.2秒" · 숫자(ms) → ms. 모르면 -1 */
    fun parseDurationMs(raw: Any?): Long = when (raw) {
        null -> -1L
        is Double -> raw.toLong()
        is String -> {
            val s = raw.trim()
            val m = Regex("^([0-9]+(?:\\.[0-9]+)?)\\s*(ms|s|m)?$").find(s)
            if (m == null) -1L else {
                val v = m.groupValues[1].toDoubleOrNull() ?: return -1L
                when (m.groupValues[2]) {
                    "ms" -> v.toLong()
                    "m" -> (v * 60_000).toLong()
                    else -> (v * 1_000).toLong()
                }
            }
        }
        else -> -1L
    }
}

/**
 * Live 세션 수명·재연결·폴백 정책.
 *  · 최대 60분 세션 — 도달하면 스스로 끊고 새 세션으로 재연결.
 *  · `goAway` 를 받으면 남은 시간이 [GOAWAY_RENEW_LEAD_MS] 이하일 때 새 세션으로 갈아탄다.
 *  · 입력(마이크 오디오·텍스트)이 [IDLE_TIMEOUT_MS] 120초 동안 없으면 연결을 닫고 다음 입력 때 재연결한다.
 *  · 429(무료 한도 소진)·401/403(키 오류)·400(미지원 모델)·연속 실패는 기존 방식(방법 A)으로 즉시 폴백.
 */
object LiveSessionPolicy {
    const val MAX_SESSION_MS = 60 * 60_000L
    const val IDLE_TIMEOUT_MS = 120_000L
    const val GOAWAY_RENEW_LEAD_MS = 5_000L
    const val RECONNECT_BACKOFF_MS = 500L
    const val MAX_RECONNECT_ATTEMPTS = 2

    const val PRIVACY_NOTICE =
        "무료 체험(무료 티어)에서는 입력한 음성이 Google 제품 개선에 활용될 수 있어요 — 민감한 대화는 주의하세요"
    const val FALLBACK_NOTICE = "실시간(Live) 연결이 안 되어 기존 번역 방식으로 자동 전환했어요"
    const val RATE_LIMIT_FALLBACK_NOTICE = "실시간(Live) 무료 한도를 다 써서 기존 번역 방식으로 자동 전환했어요"
    const val RECONNECTING_NOTICE = "실시간(Live) 연결을 다시 잡는 중이에요…"

    fun shouldStartNewSession(elapsedMs: Long): Boolean = elapsedMs >= MAX_SESSION_MS

    /** goAway 를 받았을 때 지금 새 세션으로 갈아타야 하는가 */
    fun shouldRenewOnGoAway(timeLeftMs: Long): Boolean = timeLeftMs in 0..GOAWAY_RENEW_LEAD_MS

    fun isIdle(idleMs: Long): Boolean = idleMs >= IDLE_TIMEOUT_MS

    /** 오류 코드 → 기존 방식으로 즉시 폴백할지(재연결해도 소용없는 오류 포함) */
    fun shouldFallbackOnError(code: Int): Boolean = when (code) {
        429, 401, 403, 400, 404 -> true
        in 500..599 -> false
        else -> code != 0
    }

    /** v1.8.1: 폴백 안내에 실패 사유 코드를 짧게 붙인다 — HTTP 400/401/403/429 · WebSocket 종료 1008 등 */
    fun failureCodeTag(code: Int): String = when {
        code in 1000..4999 -> "종료 $code"
        code > 0 -> "Live $code"
        else -> ""
    }

    fun fallbackNotice(code: Int): String = when (code) {
        429 -> RATE_LIMIT_FALLBACK_NOTICE
        else -> {
            val tag = failureCodeTag(code)
            if (tag.isBlank()) FALLBACK_NOTICE else "$FALLBACK_NOTICE ($tag)"
        }
    }

    /** 재연결까지 실패했을 때 — 마지막 연결 종료 사유를 짧게 표시 */
    fun fallbackNoticeForReason(reason: String): String {
        val r = reason.trim()
        return if (r.isBlank()) FALLBACK_NOTICE else "$FALLBACK_NOTICE (${r.take(REASON_MAX)})"
    }

    /**
     * v1.8.3 `v1.8.3-LIVE-CLOSE-REASON-VISIBLE-01`: 사유를 안내 줄에 붙일 때 최대 글자 수 —
     * v1.8.2 까지 24자라 Google 이 `1007` 과 함께 보내는 필드 오류 사유가 잘렸다 → 160자.
     */
    const val REASON_MAX = 160

    /**
     * v1.8.2 `v1.8.2-GEMINI-LIVE-WSS-URL-FIX-01`: 연결 예외를 **조용히 삼키지 않고** 리스너에 넘길 짧은 이유.
     * 예: `MalformedURLException` → `Live 연결 예외: MalformedURLException`
     */
    fun exceptionMessage(e: Throwable): String = "Live 연결 예외: ${e.javaClass.simpleName}"

    /** v1.8.2: 코드 0 = 소켓·TLS·프로토콜 **전송 계층 예외** — 즉시 폴백하지 않고 재연결로 처리한다(사유는 안내 줄에 표시) */
    fun isTransportError(code: Int): Boolean = code == 0

    /**
     * v1.8.2: 예외 메시지 `Live 연결 예외: MalformedURLException` 에서 안내 줄에 넣을 짧은 예외 이름만 꺼낸다
     * (24자 제한 안에 예외 클래스 이름이 통째로 들어가게)
     */
    fun transportErrorReason(message: String): String {
        val name = message.trim().removePrefix("Live 연결 예외:").trim()
        return name.ifBlank { "전송 오류" }.take(REASON_MAX)
    }

    /** v1.8.2: 재연결 중에도 마지막 종료 사유를 안내 줄에 함께 보여 준다 */
    fun reconnectingNotice(reason: String = ""): String {
        val r = reason.trim()
        return if (r.isBlank()) RECONNECTING_NOTICE else "$RECONNECTING_NOTICE (${r.take(REASON_MAX)})"
    }

    fun canReconnect(attempt: Int): Boolean = attempt < MAX_RECONNECT_ATTEMPTS

    fun reconnectDelayMs(attempt: Int): Long = RECONNECT_BACKOFF_MS * (attempt + 1)
}

/**
 * RFC 6455 최소 WebSocket 프레임 코덱 — 외부 라이브러리 없이 SSLSocket 위에서 동작하게 한다.
 *  · 클라이언트 → 서버 프레임은 항상 마스킹(RFC 6455 §5.3).
 *  · 서버 → 클라이언트 프레임(마스킹 없음, 7/16/64bit 길이)을 읽고, continuation 프레임을 조립한다.
 */
object WebSocketFrameCodec {
    const val OP_CONTINUATION = 0x0
    const val OP_TEXT = 0x1
    const val OP_BINARY = 0x2
    const val OP_CLOSE = 0x8
    const val OP_PING = 0x9
    const val OP_PONG = 0xA

    data class Frame(val fin: Boolean, val opcode: Int, val payload: ByteArray)

    /** 클라이언트 프레임 인코딩 — maskKey 는 4바이트 */
    fun encodeClientFrame(opcode: Int, payload: ByteArray, maskKey: ByteArray = byteArrayOf(0x12, 0x34, 0x56, 0x78), fin: Boolean = true): ByteArray {
        require(maskKey.size == 4) { "mask key must be 4 bytes" }
        val out = ByteArrayOutputStream(payload.size + 14)
        out.write((if (fin) 0x80 else 0) or (opcode and 0x0F))
        val len = payload.size
        when {
            len < 126 -> out.write(0x80 or len)
            len <= 0xFFFF -> {
                out.write(0x80 or 126)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x80 or 127)
                var l = len.toLong()
                val b = ByteArray(8)
                for (i in 7 downTo 0) {
                    b[i] = (l and 0xFF).toByte()
                    l = l ushr 8
                }
                out.write(b)
            }
        }
        out.write(maskKey)
        val masked = ByteArray(len)
        for (i in 0 until len) {
            masked[i] = (payload[i].toInt() xor maskKey[i and 3].toInt()).toByte()
        }
        out.write(masked)
        return out.toByteArray()
    }

    fun encodeClientText(text: String, maskKey: ByteArray = byteArrayOf(0x12, 0x34, 0x56, 0x78)): ByteArray =
        encodeClientFrame(OP_TEXT, text.toByteArray(Charsets.UTF_8), maskKey)

    /** 서버 프레임 1개 읽기 — 스트림 끝이면 null */
    fun readServerFrame(input: InputStream): Frame? {
        val b0 = input.read()
        if (b0 < 0) return null
        val b1 = input.read()
        if (b1 < 0) throw EOFException("프레임 헤더 잘림")
        val fin = (b0 and 0x80) != 0
        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var len = (b1 and 0x7F).toLong()
        if (len == 126L) {
            val hi = input.read(); val lo = input.read()
            if (lo < 0) throw EOFException("길이 잘림")
            len = ((hi shl 8) or lo).toLong()
        } else if (len == 127L) {
            len = 0L
            for (i in 0 until 8) {
                val v = input.read()
                if (v < 0) throw EOFException("길이 잘림")
                len = (len shl 8) or v.toLong()
            }
        }
        if (len < 0 || len > 8_000_000L) throw IllegalArgumentException("프레임 길이 비정상: $len")
        val mask = if (masked) ByteArray(4) { val v = input.read(); if (v < 0) throw EOFException("마스크 잘림"); v.toByte() } else null
        val payload = ByteArray(len.toInt())
        var got = 0
        while (got < payload.size) {
            val n = input.read(payload, got, payload.size - got)
            if (n < 0) throw EOFException("페이로드 잘림")
            got += n
        }
        if (mask != null) {
            for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
        }
        return Frame(fin, opcode, payload)
    }

    /** continuation 프레임을 조립해 완성 메시지(opcode, payload)만 돌려준다 */
    class MessageAssembler {
        private var acc = ByteArrayOutputStream()
        private var msgOpcode = -1

        /** 완성된 (opcode, payload) 를 돌려주거나 아직 조립 중이면 null. 제어 프레임(핑/퐁/클로즈)은 즉시 그대로 돌려준다 */
        fun accept(frame: Frame): Pair<Int, ByteArray>? {
            if (frame.opcode >= 0x8) return frame.opcode to frame.payload
            if (frame.opcode == OP_TEXT || frame.opcode == OP_BINARY) {
                acc = ByteArrayOutputStream()
                msgOpcode = frame.opcode
                acc.write(frame.payload)
            } else if (frame.opcode == OP_CONTINUATION && msgOpcode >= 0) {
                acc.write(frame.payload)
            } else {
                return null
            }
            if (frame.fin) {
                val out = msgOpcode to acc.toByteArray()
                acc = ByteArrayOutputStream()
                msgOpcode = -1
                return out
            }
            return null
        }
    }
}
