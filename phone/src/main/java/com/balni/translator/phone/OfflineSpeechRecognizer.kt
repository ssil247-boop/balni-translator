package com.balni.translator.phone

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * 오프라인 폴백용 기기 음성인식 — Gemini 오디오 번역이 실패했을 때 **기기 안에서** 말을 글로 옮긴 뒤
 * ML Kit 번역으로 넘긴다(한국어·영어·일본어·중국어 언어팩이 기기에 있으면 오프라인 동작).
 *
 * · `EXTRA_PREFER_OFFLINE = true` 로 요청한다. 기기에 언어팩이 없거나 서비스가 없으면 실패 안내를 돌려준다.
 * · 실기기 미확인: 로키드 안경/폰의 오프라인 음성인식팩 유무에 따라 동작이 달라진다. 실패해도 앱은 죽지 않고
 *   "텍스트로 입력해 주세요" 안내로 끝난다.
 * · 반드시 메인 스레드에서 호출한다(내부에서 메인 핸들러로 맞춘다).
 */
object OfflineSpeechRecognizer {

    private const val TAG = "OfflineStt"
    private const val TIMEOUT_MS = 15_000L
    private val main = Handler(Looper.getMainLooper())

    fun isAvailable(context: Context): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(context)
    } catch (_: Exception) {
        false
    }

    /**
     * @param language BCP-47 언어 코드("ko", "en", "ja", "zh")
     * @param timeoutMs 인식 제한 시간 — v1.7: 답장 대기 남은 시간에 맞춘다(기본 15초)
     * @param onDone (인식된 문장 또는 null, 오류 안내 또는 null)
     */
    fun recognize(context: Context, language: String, timeoutMs: Long = TIMEOUT_MS, onDone: (String?, String?) -> Unit) {
        val limit = timeoutMs.coerceIn(1_000L, 60_000L)
        val app = context.applicationContext
        main.post {
            if (!isAvailable(app)) {
                onDone(null, "이 기기에는 음성인식 서비스가 없습니다 — 텍스트로 직접 입력해 주세요")
                return@post
            }
            var recognizer: SpeechRecognizer? = null
            var finished = false
            val timeout = Runnable {
                if (!finished) {
                    finished = true
                    try { recognizer?.destroy() } catch (_: Exception) {}
                    onDone(null, "오프라인 음성인식 시간 초과 — 텍스트로 직접 입력해 주세요")
                }
            }
            fun finish(text: String?, error: String?) {
                if (finished) return
                finished = true
                main.removeCallbacks(timeout)
                try { recognizer?.destroy() } catch (_: Exception) {}
                onDone(text, error)
            }
            try {
                recognizer = SpeechRecognizer.createSpeechRecognizer(app)
                recognizer.setRecognitionListener(object : android.speech.RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "말을 알아듣지 못했습니다 — 텍스트로 직접 입력해 주세요"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "말소리가 들리지 않았습니다 — 텍스트로 직접 입력해 주세요"
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "오프라인 음성인식을 쓸 수 없습니다 — 텍스트로 직접 입력해 주세요"
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                                "이 언어의 음성인식 언어팩이 기기에 없습니다 — 텍스트로 직접 입력해 주세요"
                            else -> "오프라인 음성인식 실패($error) — 텍스트로 직접 입력해 주세요"
                        }
                        finish(null, msg)
                    }
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val best = list?.firstOrNull()?.trim()
                        if (best.isNullOrBlank()) finish(null, "인식된 문장이 없습니다 — 텍스트로 직접 입력해 주세요")
                        else finish(best, null)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }
                main.postDelayed(timeout, limit)
                recognizer.startListening(intent)
            } catch (e: Exception) {
                Log.w(TAG, "음성인식 시작 실패: ${e.javaClass.simpleName}")
                finish(null, "오프라인 음성인식을 시작하지 못했습니다 — 텍스트로 직접 입력해 주세요")
            }
        }
    }
}
