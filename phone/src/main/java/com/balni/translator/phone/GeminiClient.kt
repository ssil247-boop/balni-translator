package com.balni.translator.phone

import android.util.Log
import com.balni.translator.shared.engine.BackoffPolicy
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.GeminiSecurity
import com.balni.translator.shared.engine.IdempotencyStore
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.engine.TranslationResult
import com.balni.translator.shared.fallback.FallbackPolicy
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Gemini 번역 호출 클라이언트.
 *
 * · URL: `…/v1beta/models/{model}:generateContent` — **키는 URL 에 넣지 않고 `x-goog-api-key` 헤더로만** 보낸다.
 * · v1.1 타임아웃 단축 — 연결 5초 · 응답 12초 (v1.0 최악 ~136초 → 약 50초 이내), 지수 백오프(0.5s → 1s → 2s, 최대 3회).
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
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 12_000
        private const val MAX_RESPONSE_BYTES = 512 * 1024
    }

    data class CallResult(
        val result: TranslationResult?,
        val errorKind: String? = null,
        val message: String = "",
        val httpCode: Int = 0,
        val fromCache: Boolean = false
    )

    fun call(request: TranslationRequest, nowMs: Long = System.currentTimeMillis(), maxAttempts: Int = BackoffPolicy.MAX_ATTEMPTS): CallResult {
        val key = apiKey.trim()
        if (key.isBlank()) return CallResult(null, FallbackPolicy.KIND_NO_KEY, "API 키가 없습니다")
        val attempts = maxAttempts.coerceIn(1, BackoffPolicy.MAX_ATTEMPTS)

        idempotency.get(request.requestId, nowMs)?.let { cached ->
            return CallResult(cached.copy(elapsedMs = 0L), fromCache = true)
        }

        val model = GeminiModelPolicy.normalize(request.model.ifBlank { modelId })
        val url = GeminiModelPolicy.endpoint(model)
        try {
            GeminiSecurity.assertSafeUrl(url, key)
        } catch (e: Exception) {
            return CallResult(null, FallbackPolicy.KIND_BAD_REQUEST, e.message ?: "잘못된 엔드포인트")
        }
        val safeRequest = request.copy(model = model)
        val body = GeminiProtocol.buildBody(safeRequest).toByteArray(Charsets.UTF_8)
        val headers = GeminiSecurity.headers(key)

        var attempt = 0
        var lastKind: String? = null
        var lastMessage = ""
        var lastCode = 0
        while (attempt < attempts) {
            val started = System.currentTimeMillis()
            try {
                val (code, responseText) = post(url, body, headers)
                if (code in 200..299) {
                    val ins = GeminiProtocol.inspectResponse(responseText, safeRequest)
                    val result = ins.result
                    if (result != null) {
                        val finished = result.copy(
                            model = model,
                            engine = TranslationResult.ENGINE_GEMINI,
                            elapsedMs = System.currentTimeMillis() - started
                        )
                        idempotency.put(finished, System.currentTimeMillis())
                        return CallResult(finished)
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
                    lastMessage = GeminiSecurity.maskSecrets("HTTP $code: ${responseText.take(160)}", key)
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
                Thread.sleep(BackoffPolicy.delayMs(attempt))
            } catch (_: InterruptedException) {
                break
            }
            attempt++
        }
        return CallResult(null, lastKind, GeminiSecurity.maskSecrets(lastMessage, key), lastCode)
    }

    /** v1.3 텍스트 1콜(세션 요약 등) — 같은 헤더·키 규칙·타임아웃으로 보내고 원문 텍스트를 돌려준다 */
    data class RawResult(val ok: Boolean, val text: String = "", val errorKind: String? = null, val message: String = "", val httpCode: Int = 0)

    fun callRaw(bodyJson: String, readTimeoutMs: Int = 15_000): RawResult {
        val key = apiKey.trim()
        if (key.isBlank()) return RawResult(false, errorKind = FallbackPolicy.KIND_NO_KEY, message = "API 키가 없습니다")
        val model = GeminiModelPolicy.normalize(modelId)
        val url = GeminiModelPolicy.endpoint(model)
        try {
            GeminiSecurity.assertSafeUrl(url, key)
        } catch (e: Exception) {
            return RawResult(false, errorKind = FallbackPolicy.KIND_BAD_REQUEST, message = e.message ?: "잘못된 엔드포인트")
        }
        var attempt = 0
        var lastKind: String? = null
        var lastMessage = ""
        var lastCode = 0
        while (attempt < BackoffPolicy.MAX_ATTEMPTS) {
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
}
