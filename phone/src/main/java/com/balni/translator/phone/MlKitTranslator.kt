package com.balni.translator.phone

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.ConcurrentHashMap

/**
 * 2차 오프라인 폴백 — **Google ML Kit Translation**(온디바이스 번역, 한국어↔영/일/중).
 *
 * · 첫 사용 때 언어 모델(약 30MB/언어)을 Wi-Fi 에서 내려받고, 이후에는 인터넷 없이 0.2~0.5초에 번역한다.
 * · ML Kit 은 번역만 한다 — **한글 발음 표기는 없다**(온라인 Gemini 에서만). 음성→텍스트는 기기 음성인식이 필요하다.
 * · 실패·미지원 언어는 [onDone] 의 두 번째 인자(error)로 안내한다. 앱을 죽이지 않는다.
 */
object MlKitTranslator {

    private const val TAG = "MlKitTranslator"
    private val main = Handler(Looper.getMainLooper())
    private val translators = ConcurrentHashMap<String, Translator>()

    data class Result(val text: String?, val error: String? = null)

    private fun langOf(code: String): String? = when (code.lowercase().substringBefore('-')) {
        "ko" -> TranslateLanguage.KOREAN
        "en" -> TranslateLanguage.ENGLISH
        "ja" -> TranslateLanguage.JAPANESE
        "zh" -> TranslateLanguage.CHINESE
        else -> null
    }

    private fun translatorFor(source: String, target: String): Translator? {
        val s = langOf(source) ?: return null
        val t = langOf(target) ?: return null
        val key = "$s-$t"
        return translators.getOrPut(key) {
            val options = TranslatorOptions.Builder().setSourceLanguage(s).setTargetLanguage(t).build()
            Translation.getClient(options)
        }
    }

    /** 모델이 이미 있으면 바로, 없으면 내려받은 뒤 번역한다 */
    fun translate(text: String, sourceLang: String, targetLang: String, onDone: (Result) -> Unit) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            onDone(Result(null, "번역할 문장이 비어 있습니다"))
            return
        }
        val translator = translatorFor(sourceLang, targetLang)
        if (translator == null) {
            onDone(Result(null, "오프라인 번역(ML Kit)은 한국어↔영어/일본어/중국어만 지원합니다"))
            return
        }
        try {
            val conditions = DownloadConditions.Builder().build()
            translator.downloadModelIfNeeded(conditions)
                .addOnSuccessListener {
                    translator.translate(clean)
                        .addOnSuccessListener { translated -> main.post { onDone(Result(translated)) } }
                        .addOnFailureListener { e -> main.post { onDone(Result(null, friendly(e))) } }
                }
                .addOnFailureListener { e ->
                    main.post { onDone(Result(null, "ML Kit 모델을 내려받지 못했습니다 — 인터넷에 한 번 연결해 주세요 (${friendly(e)})")) }
                }
        } catch (e: Exception) {
            Log.w(TAG, "ML Kit 번역 오류: ${e.javaClass.simpleName}")
            main.post { onDone(Result(null, friendly(e))) }
        }
    }

    /** 앱 종료 시 모델·클라이언트 정리 */
    fun closeAll() {
        translators.values.forEach { try { it.close() } catch (_: Exception) {} }
        translators.clear()
    }

    private fun friendly(e: Exception): String = when (e.javaClass.simpleName) {
        "NoNetworkException" -> "인터넷에 연결되면 모델을 처음 한 번 내려받아 주세요"
        "NotSupportedException" -> "지원하지 않는 언어쌍입니다"
        else -> e.message?.take(80) ?: e.javaClass.simpleName
    }
}
