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
 * · 타임아웃(연결 10초 · 응답 35초)과 지수 백오프(0.5s → 1s → 2s, 최대 3회). 429 는 재시도하지 않고 즉시 오프라인 폴백.
 * · 같은 `requestId` 가 [IdempotencyStore] 에 있으면 **네트워크를 타지 않고 저장된 결과**를 돌려준다(중복 과금·중복 표시 방지).
 * · 오류 메시지는 [GeminiSecurity.maskSecrets] 로 키를 가린 뒤 돌려준다. 원문·음성은 로그에 남기지 않는다.
 */
class GeminiClient(
    private val apiKey: String,
    private val modelId: String,
    private val idempotency: IdempotencyStore
) {
    companion object {
        private const val TAG = "GeminiClient"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 35_000
        private const val MAX_RESPONSE_BYTES = 512 * 1024
    }

    data class CallResult(
        val result: TranslationResult?,
        val errorKind: String? = null,
        val message: String = "",
        val httpCode: Int = 0,
        val fromCache: Boolean = false
    )

    fun call(request: TranslationRequest, nowMs: Long = System.currentTimeMillis()): CallResult {
        val key = apiKey.trim()
        if (key.isBlank()) return CallResult(null, FallbackPolicy.KIND_NO_KEY, "API 키가 없습니다")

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
        while (attempt < BackoffPolicy.MAX_ATTEMPTS) {
            val started = System.currentTimeMillis()
            try {
                val (code, responseText) = post(url, body, headers)
                if (code in 200..299) {
                    val result = GeminiProtocol.parseResult(responseText, safeRequest)
                    if (result != null) {
                        val finished = result.copy(
                            model = model,
                            engine = TranslationResult.ENGINE_GEMINI,
                            elapsedMs = System.currentTimeMillis() - started
                        )
                        idempotency.put(finished, System.currentTimeMillis())
                        return CallResult(finished)
                    }
                    lastKind = FallbackPolicy.KIND_EMPTY_RESPONSE
                    lastMessage = "응답을 해석하지 못했습니다"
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

    private fun post(url: String, body: ByteArray, headers: Map<String, String>): Pair<Int, String> {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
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
