package com.balni.translator.phone

import android.util.Log
import com.balni.translator.shared.engine.BackoffPolicy
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.GeminiSecurity
import com.balni.translator.shared.engine.GeminiStream
import com.balni.translator.shared.engine.IdempotencyStore
import com.balni.translator.shared.engine.StreamRetryPolicy
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.engine.TranslationResult
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.v18.NetLatencyPolicy
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Gemini 번역 호출 클라이언트.
 *
 * · URL: `…/v1beta/models/{model}:generateContent` — **키는 URL 에 넣지 않고 `x-goog-api-key` 헤더로만** 보낸다.
 * · v1.7-FAST-SPEECH-STREAM-CHUNK-01: `onPartial` 이 있으면 **`:streamGenerateContent?alt=sse`** 로 먼저 보내
 *   번역 글자가 나오는 대로 즉시 [onPartial] 로 흘린다. 스트리밍이 안 되는 응답(4xx·SSE 아님·연결 실패)이면
 *   **`:generateContent` 로 폴백**한다(키·헤더·백오프 규칙 동일).
 * · v1.7-LONG-UTTERANCE-BUDGET-01: `finishReason=MAX_TOKENS` 면 되묻기·발음가이드를 뺀 **lean 요청(1,600 토큰)** 을
 *   한 번 더 보내 잘린 부분을 채운다. 그래도 안 되면 나온 데까지 돌려준다.
 * · v1.7.1-STREAM-LEAN-FALLBACK-01: **스트리밍** 결과가 `truncated=true`(MAX_TOKENS 또는 미완성 JSON 절단)면
 *   비스트리밍 재시도를 건너뛰고 **바로 lean 1회**만 보낸다(최악 호출 3회·지연 폭증 완화).
 * · v1.7.1-SESSION-GEN-GUARD-01: [isCancelled] 가 true 면(세션 종료·새 세션) 남은 재시도·스트림 읽기를 멈추고
 *   `cancelled=true` 로 돌려준다 — 호출부는 ML Kit 폴백 없이 버린다.
 * · v1.1 타임아웃 단축 — 연결 5초 · 응답 12초 (SSE 는 연결·조각 간 12초), 지수 백오프(0.5s → 1s → 2s, 최대 3회).
 *   429 는 재시도하지 않고 즉시 오프라인 폴백.
 * · **HTTP 200 파싱 실패는 재전송하지 않는다**(같은 요청을 다시 보내도 같은 응답).
 * · **Gemini SAFETY 차단**(`finishReason=SAFETY` · `promptFeedback.blockReason`)은 재시도·ML Kit 폴백 없이
 *   전용 안내(`KIND_SAFETY`)로 돌려준다.
 * · 같은 `requestId` 가 [IdempotencyStore] 에 있으면 네트워크를 타지 않고 저장된 결과를 돌려준다.
 * · 오류 메시지는 [GeminiSecurity.maskSecrets] 로 키를 가린다. 원문·음성은 로그에 남기지 않는다.
 */
class GeminiClient(
    private val apiKey: String,
    private val modelId: String,
    private val idempotency: IdempotencyStore
) {
    companion object {
        private const val TAG = "GeminiClient"
        /** v1.8 #9 v1.7.4-NET-FALLBACK-LATENCY-01: 연결 5초→3초 · 읽기 12초→8초 · 전체 9초 예산 */
        const val CONNECT_TIMEOUT_MS = NetLatencyPolicy.CONNECT_TIMEOUT_MS
        const val READ_TIMEOUT_MS = NetLatencyPolicy.READ_TIMEOUT_MS
        private const val MAX_RESPONSE_BYTES = 512 * 1024
    }

    data class CallResult(
        val result: TranslationResult?,
        val errorKind: String? = null,
        val message: String = "",
        val httpCode: Int = 0,
        val fromCache: Boolean = false,
        /** v1.7: 스트리밍으로 받았는가 · MAX_TOKENS 로 잘렸는가 */
        val streamed: Boolean = false,
        val truncated: Boolean = false,
        /** v1.7.1: 세션 종료로 취소됐는가 */
        val cancelled: Boolean = false
    )

    /**
     * @param onPartial 스트리밍 중간 결과(글자가 나오는 대로) — null 이면 비스트리밍만.
     *                  호출 스레드(백그라운드)에서 불리므로 UI 반영은 호출부가 main 으로 옮긴다.
     * @param isCancelled 세션 세대가 바뀌었는지 — true 면 남은 요청·재시도·스트림 읽기를 멈춘다.
     */
    fun call(
        request: TranslationRequest,
        nowMs: Long = System.currentTimeMillis(),
        maxAttempts: Int = BackoffPolicy.MAX_ATTEMPTS,
        onPartial: ((TranslationResult) -> Unit)? = null,
        isCancelled: () -> Boolean = { false }
    ): CallResult {
        val key = apiKey.trim()
        if (key.isBlank()) return CallResult(null, FallbackPolicy.KIND_NO_KEY, "API 키가 없습니다")
        val attempts = maxAttempts.coerceIn(1, BackoffPolicy.MAX_ATTEMPTS)
        if (isCancelled()) return CallResult(null, FallbackPolicy.KIND_CANCELLED, "취소됨", cancelled = true)

        idempotency.get(request.requestId, nowMs)?.let { cached ->
            return CallResult(cached.copy(elapsedMs = 0L), fromCache = true)
        }

        val model = GeminiModelPolicy.normalize(request.model.ifBlank { modelId })
        val url = GeminiModelPolicy.endpoint(model)
        val callStartedAt = System.currentTimeMillis()
        try {
            GeminiSecurity.assertSafeUrl(url, key)
        } catch (e: Exception) {
            return CallResult(null, FallbackPolicy.KIND_BAD_REQUEST, e.message ?: "잘못된 엔드포인트")
        }
        val safeRequest = request.copy(model = model)
        val headers = GeminiSecurity.headers(key)

        // v1.7 ①: 스트리밍 먼저(지원·성공하면 나오는 대로 onPartial) — 안 되면 아래 비스트리밍으로 폴백
        if (onPartial != null) {
            val streamed = tryStreaming(safeRequest, model, key, headers, onPartial, isCancelled)
            if (streamed != null) {
                // v1.7.1: 결과 종류에 따라 DONE / SAFETY / RETRY_LEAN / FALLBACK_NON_STREAM
                val action = StreamRetryPolicy.afterStream(
                    hasResult = streamed.result != null,
                    truncated = streamed.truncated,
                    blocked = streamed.errorKind == FallbackPolicy.KIND_SAFETY,
                    events = if (streamed.result != null || streamed.truncated) 1 else 0
                )
                when (action) {
                    StreamRetryPolicy.Action.DONE -> return streamed
                    StreamRetryPolicy.Action.SAFETY -> return streamed
                    StreamRetryPolicy.Action.RETRY_LEAN -> {
                        // v1.7.1: 스트리밍이 잘렸으면(MAX_TOKENS·미완성 JSON) 비스트리밍 재시도 없이 바로 lean 1회
                        Log.i(TAG, "스트리밍 MAX_TOKENS·미완성 잘림 → lean 재요청(비스트리밍 재시도 생략)")
                        val lean = retryLean(safeRequest, model, url, headers, isCancelled)
                        if (lean.cancelled) return lean
                        if (lean.result != null) return lean.copy(streamed = true)
                        if (streamed.result != null) return streamed
                        return lean
                    }
                    StreamRetryPolicy.Action.FALLBACK_NON_STREAM -> { /* 아래 비스트리밍 폴백 */ }
                }
            }
            if (isCancelled()) return CallResult(null, FallbackPolicy.KIND_CANCELLED, "취소됨", cancelled = true)
            // v1.8 #9: 전체 시간 예산(9초) — 스트림 실패 뒤 비스트리밍 폴백까지 포함해 이 예산을 넘기면 즉시 시간 초과
            if (NetLatencyPolicy.overBudget(callStartedAt, System.currentTimeMillis())) {
                return CallResult(null, FallbackPolicy.KIND_TIMEOUT, "응답 시간 초과")
            }
            Log.i(TAG, "스트리밍 미지원·실패 → :generateContent 폴백")
        }

        val body = GeminiProtocol.buildBody(safeRequest).toByteArray(Charsets.UTF_8)
        var res = execute(safeRequest, model, url, body, headers, attempts, isCancelled)
        if (res.cancelled) return res
        // v1.7 ⑦: MAX_TOKENS 로 잘렸으면 lean(되묻기·발음가이드 생략 · 1,600 토큰)으로 한 번 더
        if (res.truncated) {
            Log.i(TAG, "MAX_TOKENS 잘림 → lean 재요청")
            val lean = retryLean(safeRequest, model, url, headers, isCancelled)
            if (lean.result != null) return lean
            if (res.result != null) return res
            return lean
        }
        return res
    }

    /** lean(되묻기·발음가이드 생략 · 1,600 토큰) 1회 재요청 — 실패해도 재시도하지 않는다 */
    private fun retryLean(
        safeRequest: TranslationRequest,
        model: String,
        url: String,
        headers: Map<String, String>,
        isCancelled: () -> Boolean
    ): CallResult {
        val leanBody = GeminiProtocol.buildBody(safeRequest, lean = true).toByteArray(Charsets.UTF_8)
        val lean = execute(safeRequest, model, url, leanBody, headers, 1, isCancelled)
        return lean
    }

    /** 스트리밍 시도 — 성공/안전차단/잘림은 그대로 돌려주고, **폴백해야 하면 null** */
    private fun tryStreaming(
        request: TranslationRequest,
        model: String,
        key: String,
        headers: Map<String, String>,
        onPartial: (TranslationResult) -> Unit,
        isCancelled: () -> Boolean
    ): CallResult? {
        val url = GeminiModelPolicy.streamEndpoint(model)
        try {
            GeminiSecurity.assertSafeUrl(url, key)
        } catch (_: Exception) {
            return null
        }
        val body = GeminiProtocol.buildBody(request).toByteArray(Charsets.UTF_8)
        val started = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        val acc = StringBuilder()
        var events = 0
        var code = 0
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                instanceFollowRedirects = false
                for ((k, v) in headers) setRequestProperty(k, v)
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("User-Agent", "BalniTranslator/${BuildConfig.VERSION_NAME}")
                setFixedLengthStreamingMode(body.size)
            }
            conn.outputStream.use { it.write(body) }
            code = conn.responseCode
            if (code !in 200..299) {
                // v1.8 #9: 스트림 HTTP 4xx(429·400·403)는 비스트리밍으로 재호출하지 않는다 — 429 중복 호출 차단
                if (!NetLatencyPolicy.shouldFallbackToNonStream(code)) {
                    val kind = when (code) {
                        401, 403 -> FallbackPolicy.KIND_AUTH
                        429 -> FallbackPolicy.KIND_RATE_LIMIT
                        else -> FallbackPolicy.KIND_BAD_REQUEST
                    }
                    Log.w(TAG, "스트리밍 HTTP $code → 4xx 폴백 금지(즉시 오류)")
                    return CallResult(null, kind, GeminiSecurity.maskSecrets("HTTP $code", apiKey), code)
                }
                Log.w(TAG, "스트리밍 HTTP $code → 폴백")
                return null
            }
            var lastPartialKey = ""
            var finishReason = ""
            var blocked = false
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                var line: String? = reader.readLine()
                var total = 0
                while (line != null && total < MAX_RESPONSE_BYTES) {
                    if (isCancelled()) {
                        try { conn.disconnect() } catch (_: Exception) {}
                        return CallResult(null, FallbackPolicy.KIND_CANCELLED, "취소됨", code, cancelled = true)
                    }
                    total += line.length + 1
                    val ev = GeminiStream.parseLine(line)
                    if (ev != null) {
                        events++
                        if (ev.blocked) blocked = true
                        if (ev.finishReason.isNotBlank()) finishReason = ev.finishReason
                        if (ev.text.isNotEmpty()) {
                            acc.append(ev.text)
                            val partial = GeminiStream.partialResult(acc.toString(), request)
                            val keyNow = (partial?.translationKo.orEmpty() + "\u0000" + partial?.targetText.orEmpty() + "\u0000" + partial?.pronunciationHangul.orEmpty())
                            if (partial != null && keyNow != lastPartialKey) {
                                lastPartialKey = keyNow
                                try { onPartial(partial) } catch (_: Exception) {}
                            }
                        }
                        if (ev.done) break
                    }
                    line = reader.readLine()
                }
            }
            val accumulated = acc.toString()
            if (blocked) {
                return CallResult(
                    null, FallbackPolicy.KIND_SAFETY,
                    "안전 정책으로 차단된 표현이 있습니다 — 원문을 그대로 보여 주니 다른 표현으로 다시 말해 주세요", code
                )
            }
            if (accumulated.isBlank()) {
                // SSE 가 아니거나 빈 응답 — 폴백
                return null
            }
            val wrapped = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":${quote(accumulated)}}]}" +
                (if (finishReason.isNotBlank()) ",\"finishReason\":\"$finishReason\"" else "") + "}]}"
            val ins = GeminiProtocol.inspectResponse(wrapped, request)
            val result = ins.result
            if (result == null) {
                // v1.7.1: 스트림 JSON 이 덜 와서 해석 불가 — 비스트리밍 3회 재시도 대신 바로 lean 1회로
                return CallResult(
                    null, FallbackPolicy.KIND_EMPTY_RESPONSE, "스트리밍 응답이 잘렸습니다 — 다시 요청합니다",
                    code, streamed = true, truncated = true
                )
            }
            val finished = result.copy(
                model = model,
                engine = TranslationResult.ENGINE_GEMINI,
                elapsedMs = System.currentTimeMillis() - started
            )
            if (!ins.truncated) idempotency.put(finished, System.currentTimeMillis())
            return CallResult(finished, httpCode = code, streamed = true, truncated = ins.truncated)
        } catch (e: Exception) {
            // v1.7.1: 스트림 도중 연결이 끊겨 글자가 일부라도 왔으면 미완성 절단 — 바로 lean 으로
            if (acc.isNotBlank()) {
                Log.w(TAG, "스트리밍 미완성 절단(${e.javaClass.simpleName}) → lean 전환")
                return CallResult(
                    null, FallbackPolicy.KIND_EMPTY_RESPONSE, "스트리밍 응답이 잘렸습니다(연결 끊김)",
                    code, streamed = true, truncated = true
                )
            }
            Log.w(TAG, "스트리밍 실패(${e.javaClass.simpleName}) → 폴백")
            return null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    /** 비스트리밍 1건 실행 — 백오프 재시도 포함 */
    private fun execute(
        request: TranslationRequest,
        model: String,
        url: String,
        body: ByteArray,
        headers: Map<String, String>,
        attempts: Int,
        isCancelled: () -> Boolean = { false }
    ): CallResult {
        var attempt = 0
        var lastKind: String? = null
        var lastMessage = ""
        var lastCode = 0
        val budgetStart = System.currentTimeMillis()
        while (attempt < attempts) {
            if (isCancelled()) return CallResult(null, FallbackPolicy.KIND_CANCELLED, "취소됨", cancelled = true)
            if (NetLatencyPolicy.overBudget(budgetStart, System.currentTimeMillis())) {
                lastKind = FallbackPolicy.KIND_TIMEOUT
                lastMessage = "응답 시간 초과"
                break
            }
            val started = System.currentTimeMillis()
            try {
                val (code, responseText) = post(url, body, headers)
                if (code in 200..299) {
                    val ins = GeminiProtocol.inspectResponse(responseText, request)
                    val result = ins.result
                    if (result != null) {
                        val finished = result.copy(
                            model = model,
                            engine = TranslationResult.ENGINE_GEMINI,
                            elapsedMs = System.currentTimeMillis() - started
                        )
                        if (!ins.truncated) idempotency.put(finished, System.currentTimeMillis())
                        return CallResult(finished, httpCode = code, truncated = ins.truncated)
                    }
                    if (ins.blocked) {
                        // SAFETY 차단 — 재시도 금지, ML Kit 폴백 금지
                        Log.w(TAG, "Gemini 안전 차단: ${ins.blockReason}")
                        return CallResult(
                            null, FallbackPolicy.KIND_SAFETY,
                            "안전 정책으로 차단된 표현이 있습니다 — 원문을 그대로 보여 주니 다른 표현으로 다시 말해 주세요",
                            code
                        )
                    }
                    if (ins.truncated) {
                        // MAX_TOKENS 인데 JSON 이 아직 안 닫힘 — lean 재요청 몫으로 표시
                        return CallResult(null, FallbackPolicy.KIND_EMPTY_RESPONSE, "응답이 잘렸습니다 — 다시 요청합니다", code, truncated = true)
                    }
                    // HTTP 200 인데 JSON 해석 실패 — 같은 요청을 다시 보내지 않는다
                    Log.w(TAG, "Gemini 200 응답 해석 실패 — 재전송하지 않음")
                    return CallResult(null, FallbackPolicy.KIND_EMPTY_RESPONSE, "응답을 해석하지 못했습니다", code)
                } else {
                    lastCode = code
                    lastKind = when (code) {
                        401, 403 -> FallbackPolicy.KIND_AUTH
                        429 -> FallbackPolicy.KIND_RATE_LIMIT
                        in 500..599 -> FallbackPolicy.KIND_SERVER
                        else -> FallbackPolicy.KIND_BAD_REQUEST
                    }
                    lastMessage = GeminiSecurity.maskSecrets("HTTP $code: ${responseText.take(160)}", apiKey)
                }
            } catch (e: SocketTimeoutException) {
                lastKind = FallbackPolicy.KIND_TIMEOUT
                lastMessage = "응답 시간 초과"
            } catch (e: IOException) {
                lastKind = FallbackPolicy.KIND_NETWORK
                lastMessage = e.message ?: "네트워크 오류"
            } catch (e: Exception) {
                lastKind = FallbackPolicy.KIND_SERVER
                lastMessage = e.message ?: "요청 실패"
            }
            Log.w(TAG, "Gemini 시도 ${attempt + 1} 실패: $lastKind (HTTP $lastCode)")
            if (attempt + 1 >= attempts) break
            if (!BackoffPolicy.shouldRetry(attempt, lastCode)) break
            try {
                // v1.8 #9: 백오프 300/700/1200ms + 남은 예산 초과 시 재시도 중단
                val delay = NetLatencyPolicy.delayMs(attempt)
                if (NetLatencyPolicy.overBudget(budgetStart, System.currentTimeMillis() + delay)) break
                Thread.sleep(delay)
            } catch (_: InterruptedException) {
                break
            }
            attempt++
        }
        return CallResult(null, lastKind, GeminiSecurity.maskSecrets(lastMessage, apiKey), lastCode)
    }

    /** v1.3 텍스트 1콜(세션 요약 등) — 같은 헤더·키 규칙·타임아웃으로 보내고 원문 텍스트를 돌려준다 */
    data class RawResult(val ok: Boolean, val text: String = "", val errorKind: String? = null, val message: String = "", val httpCode: Int = 0, val cancelled: Boolean = false)

    fun callRaw(bodyJson: String, readTimeoutMs: Int = 15_000, isCancelled: () -> Boolean = { false }): RawResult {
        val key = apiKey.trim()
        if (key.isBlank()) return RawResult(false, errorKind = FallbackPolicy.KIND_NO_KEY, message = "API 키가 없습니다")
        val model = GeminiModelPolicy.normalize(modelId)
        val url = GeminiModelPolicy.endpoint(model)
        try {
            GeminiSecurity.assertSafeUrl(url, key)
        } catch (e: Exception) {
            return RawResult(false, errorKind = FallbackPolicy.KIND_BAD_REQUEST, message = e.message ?: "잘못된 엔드포인트")
        }
        if (isCancelled()) return RawResult(false, errorKind = FallbackPolicy.KIND_CANCELLED, message = "취소됨", cancelled = true)
        var attempt = 0
        var lastKind: String? = null
        var lastMessage = ""
        var lastCode = 0
        while (attempt < BackoffPolicy.MAX_ATTEMPTS) {
            if (isCancelled()) return RawResult(false, errorKind = FallbackPolicy.KIND_CANCELLED, message = "취소됨", cancelled = true)
            try {
                val (code, text) = post(url, bodyJson.toByteArray(Charsets.UTF_8), GeminiSecurity.headers(key), readTimeoutMs)
                if (code in 200..299) return RawResult(true, text, httpCode = code)
                lastCode = code
                lastKind = when (code) {
                    401, 403 -> FallbackPolicy.KIND_AUTH
                    429 -> FallbackPolicy.KIND_RATE_LIMIT
                    in 500..599 -> FallbackPolicy.KIND_SERVER
                    else -> FallbackPolicy.KIND_BAD_REQUEST
                }
                lastMessage = GeminiSecurity.maskSecrets("HTTP $code", key)
            } catch (e: SocketTimeoutException) {
                lastKind = FallbackPolicy.KIND_TIMEOUT; lastMessage = "응답 시간 초과"
            } catch (e: IOException) {
                lastKind = FallbackPolicy.KIND_NETWORK; lastMessage = e.message ?: "네트워크 오류"
            } catch (e: Exception) {
                lastKind = FallbackPolicy.KIND_SERVER; lastMessage = e.message ?: "요청 실패"
            }
            if (!BackoffPolicy.shouldRetry(attempt, lastCode)) break
            try { Thread.sleep(BackoffPolicy.delayMs(attempt)) } catch (_: InterruptedException) { break }
            attempt++
        }
        return RawResult(false, errorKind = lastKind, message = GeminiSecurity.maskSecrets(lastMessage, key), httpCode = lastCode)
    }

    private fun post(url: String, body: ByteArray, headers: Map<String, String>, readTimeoutMs: Int = READ_TIMEOUT_MS): Pair<Int, String> {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                doOutput = true
                instanceFollowRedirects = false
                for ((k, v) in headers) setRequestProperty(k, v)
                setRequestProperty("User-Agent", "BalniTranslator/${BuildConfig.VERSION_NAME}")
                setFixedLengthStreamingMode(body.size)
            }
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (out.size() < MAX_RESPONSE_BYTES) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, minOf(n, MAX_RESPONSE_BYTES - out.size()))
                }
                out.toString(Charsets.UTF_8.name())
            } ?: ""
            return code to text
        } finally {
            try { connection?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun quote(s: String): String = com.balni.translator.shared.MiniJson.quote(s)
}
