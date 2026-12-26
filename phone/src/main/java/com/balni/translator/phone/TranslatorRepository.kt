package com.balni.translator.phone

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import android.util.Base64
import android.util.Log
import com.balni.translator.shared.audio.DataSaverPolicy
import com.balni.translator.shared.audio.NetInfo
import com.balni.translator.shared.audio.PcmAudio
import com.balni.translator.shared.engine.ContextTurn
import com.balni.translator.shared.engine.Direction
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.engine.GeminiProtocol
import com.balni.translator.shared.engine.IdempotencyStore
import com.balni.translator.shared.engine.TranslationRequest
import com.balni.translator.shared.engine.TranslationResult
import com.balni.translator.shared.fallback.FallbackPolicy
import com.balni.translator.shared.fallback.TranslationLane
import com.balni.translator.shared.lang.LangRegistry
import com.balni.translator.shared.usage.UsageMeter
import com.balni.translator.shared.usage.UsageTracker
import java.util.concurrent.atomic.AtomicInteger

/**
 * 번역 파이프라인 — 1차 온라인 Gemini(오디오/텍스트) → 실패 시 2차 오프라인 ML Kit 폴백.
 *
 * · API 키 공란 / 오프라인 / 캡티브 포털 / 무료 한도 소진 / 429·503·타임아웃·키 오류 → [FallbackPolicy] 가 ML Kit 로 내린다.
 * · **Gemini SAFETY 차단**은 ML Kit 으로 폴백하지 않고 전용 안내만 돌려준다(v1.1).
 * · **온디바이스 전용(Prefs.onDeviceOnly)** 이면 Gemini 를 부르지 않고 ML Kit 만 쓴다.
 * · v1.5-NET-VALIDATED-02: `NET_CAPABILITY_VALIDATED == false` 만으로 캡티브 포털이라 단정하지 않는다 —
 *   `NET_CAPABILITY_INTERNET` 이 있으면 Gemini 를 먼저 시도하고, 타임아웃·네트워크 오류로 실패했을 때만 차단망·VPN 안내를 붙인다.
 * · v1.5-AUTO-DETECT-02: 자동 감지 모드에서 감지된 언어([autoDetectedLang])로 내 말(ko→target) 번역·TTS 를 보낸다.
 * · v1.5-DATA-SAVER-01: 데이터 절약 모드면 온디바이스 STT 로 받아쓴 **글자만** 보내고(가능할 때), 같은 WAV 재전송을 막는다(1회 시도).
 * · ML Kit 은 텍스트 번역만 한다 — 음성이면 [OfflineSpeechRecognizer] 로 먼저 글자를 얻고 번역한다(실기기 미확인).
 * · 성공한 Gemini 요청은 [UsageTracker] 에 횟수·토큰 합계를 기록한다(원문·음성은 저장하지 않음).
 */
class TranslatorRepository(
    private val context: Context,
    private val prefs: Prefs,
    private val usage: UsageTracker,
    private val idempotency: IdempotencyStore
) {
    private val seq = AtomicInteger(0)

    data class Outcome(
        val result: TranslationResult?,
        val lane: TranslationLane,
        /** 사용자에게 보여 줄 안내(폴백·오프라인 고지) */
        val notice: String = "",
        val errorKind: String? = null,
        val fromCache: Boolean = false
    )

    private data class NetState(
        val online: Boolean,
        val captivePortal: Boolean,
        val validated: Boolean,
        val metered: Boolean,
        val roaming: Boolean
    )

    private fun netState(): NetState = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val network = cm?.activeNetwork ?: return NetState(false, false, true, true, false)
        val caps = cm.getNetworkCapabilities(network) ?: return NetState(false, false, true, true, false)
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val notMetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val roaming = try {
            (context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)?.isNetworkRoaming == true
        } catch (_: Exception) { false }
        // v1.5: INTERNET 이 있으면 VALIDATED=false 여도 시도한다 — 캡티브 포털은 실제 포털 캡처로만 판정
        NetState(
            online = FallbackPolicy.shouldAttemptGemini(hasInternet, validated),
            captivePortal = false,
            validated = validated,
            metered = !notMetered,
            roaming = roaming
        )
    } catch (_: Exception) {
        NetState(false, false, true, true, false)
    }

    /** 데이터 절약 제안용 현재 망 정보 */
    fun netInfo(): NetInfo {
        val n = netState()
        return NetInfo(hasInternet = n.online, validated = n.validated, metered = n.metered, roaming = n.roaming)
    }

    /** 인터넷이 있는가(INTERNET 기준 — VALIDATED=false 여도 시도한다) */
    fun isOnline(): Boolean = netState().online

    fun isCaptivePortal(): Boolean = netState().captivePortal

    fun shouldSuggestDataSaver(): Boolean = DataSaverPolicy.shouldSuggest(netInfo())

    fun dataSaverSuggestion(): String = DataSaverPolicy.suggestionText(netInfo())

    /**
     * @param directionKey `ko_to_target`(내 말) 또는 `target_to_ko`(상대 말)
     * @param audioPcm 16kHz 모노 16bit PCM (음성 입력) — 텍스트 입력이면 null
     * @param textInput 직접 입력한 문장 — 있으면 텍스트 모드
     * @param contextTurns 최근 12턴까지의 텍스트 문맥(음성 재전송 없음)
     */
    fun translate(
        directionKey: String,
        audioPcm: ByteArray? = null,
        audioSec: Double = 0.0,
        textInput: String? = null,
        contextTurns: List<ContextTurn> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        /** v1.4 #18: 자동 언어 감지 모드 — 상대 턴이면 target=auto 로 보낸다(추가 호출 0) */
        autoLang: Boolean = false,
        /** v1.5-AUTO-DETECT-02: 자동 감지 모드에서 감지된 언어 — 내 말(ko→target) 번역·TTS 에 쓴다 */
        autoDetectedLang: String = "",
        /** v1.4 #17: 준비 메모(문맥에만 사용, 저장 안 함) */
        prepNote: String = "",
        /** v1.5: 오프라인 필수 문장 팩이 이 언어로 준비되어 있는가(안내 문구용) */
        offlinePackReady: Boolean = false,
        /** v1.7-FAST-SPEECH-STREAM-CHUNK-01: 스트리밍 중간 결과(글자가 나오는 대로) — 백그라운드 스레드에서 불린다 */
        onPartial: ((TranslationResult) -> Unit)? = null,
        onDone: (Outcome) -> Unit
    ) {
        val direction = if (directionKey == Direction.KO_TO_TARGET.key) Direction.KO_TO_TARGET else Direction.TARGET_TO_KO
        val targetLang = prefs.targetLang
        val requestTargetLang = when {
            autoLang && direction == Direction.TARGET_TO_KO -> "auto"
            autoLang && direction == Direction.KO_TO_TARGET && autoDetectedLang.isNotBlank() -> autoDetectedLang
            else -> targetLang
        }
        val model = prefs.modelId
        val apiKey = prefs.geminiApiKey
        val net = netState()
        val online = net.online
        val exhausted = usage.isExhausted(nowMs, model)
        val requestId = IdempotencyStore.newRequestId(nowMs, seq.incrementAndGet(), direction)
        val dataSaver = prefs.dataSaverOn

        // 0) 온디바이스 전용 모드 — Gemini 로 보내지 않는다
        if (prefs.onDeviceOnly) {
            fallbackToMlKit(
                direction, targetLang, audioPcm, textInput,
                message = "온디바이스 전용 모드 — 기기 안 ML Kit 번역으로 진행합니다",
                supported = FallbackPolicy.supportsMlKit(targetLang),
                reason = "ON_DEVICE_ONLY", onDone = onDone
            )
            return
        }

        // 1) 보내기 전 사다리 판단 — 키 공란·오프라인·한도 소진이면 곧바로 ML Kit
        val preDecision = FallbackPolicy.decide(
            errorKind = null,
            apiKeyBlank = apiKey.isBlank(),
            exhausted = exhausted,
            online = online,
            captivePortal = net.captivePortal,
            targetLang = targetLang,
            modelLabel = model,
            rpdLimit = GeminiModelPolicy.freeRpdLimit(model),
            notValidated = !net.validated,
            offlinePackReady = offlinePackReady
        )
        if (preDecision.lane == TranslationLane.MLKIT) {
            fallbackToMlKit(direction, targetLang, audioPcm, textInput, preDecision.userMessage, preDecision.supported, preDecision.reason, onDone)
            return
        }

        // 2) 데이터 절약: 온디바이스 STT 로 글자를 얻으면 텍스트만 보낸다(음성 WAV ≈1MB 대신 ≈1KB)
        if (dataSaver && audioPcm != null && audioPcm.isNotEmpty()) {
            val sttLang = if (direction == Direction.KO_TO_TARGET) "ko" else LangRegistry.baseCode(targetLang)
            OfflineSpeechRecognizer.recognize(context, sttLang) { heard, _ ->
                val clean = heard?.trim().orEmpty()
                if (clean.isNotBlank()) {
                    sendGemini(direction, targetLang, requestTargetLang, model, apiKey, net, exhausted, requestId, contextTurns, textInput = clean, audioPcm = null, audioSec = 0.0, prepNote = prepNote, dataSaver = true, nowMs = nowMs, offlinePackReady = offlinePackReady, onPartial = null, onDone = onDone)
                } else {
                    sendGemini(direction, targetLang, requestTargetLang, model, apiKey, net, exhausted, requestId, contextTurns, textInput = textInput, audioPcm = audioPcm, audioSec = audioSec, prepNote = prepNote, dataSaver = true, nowMs = nowMs, offlinePackReady = offlinePackReady, onPartial = null, onDone = onDone)
                }
            }
            return
        }
        sendGemini(direction, targetLang, requestTargetLang, model, apiKey, net, exhausted, requestId, contextTurns, textInput, audioPcm, audioSec, prepNote, dataSaver, nowMs, offlinePackReady, onPartial, onDone)
    }

    private fun sendGemini(
        direction: Direction,
        targetLang: String,
        requestTargetLang: String,
        model: String,
        apiKey: String,
        net: NetState,
        exhausted: Boolean,
        requestId: String,
        contextTurns: List<ContextTurn>,
        textInput: String?,
        audioPcm: ByteArray?,
        audioSec: Double,
        prepNote: String,
        dataSaver: Boolean,
        nowMs: Long,
        offlinePackReady: Boolean,
        onPartial: ((TranslationResult) -> Unit)?,
        onDone: (Outcome) -> Unit
    ) {
        val contextTextLen = contextTurns.sumOf { it.text.length }
        val audioWav = audioPcm?.let { Base64.encodeToString(PcmAudio.wav(it), Base64.NO_WRAP) }
        val typedText = if (audioWav == null) textInput?.trim().orEmpty().ifBlank { null } else null
        val request = TranslationRequest(
            requestId = requestId,
            direction = direction,
            targetLang = requestTargetLang,
            audioWavBase64 = audioWav,
            text = typedText,
            context = contextTurns.takeLast(GeminiProtocol.MAX_CONTEXT_TURNS),
            model = model,
            toneMode = prefs.toneMode,
            partnerName = prefs.partnerName,
            partnerRelation = prefs.partnerRelation,
            glossary = prefs.glossary,
            prepNote = prepNote
        )
        // v1.5-DATA-SAVER-01: 데이터 절약 중에는 타임아웃·네트워크 실패 때 같은 WAV 를 다시 보내지 않는다(1회)
        val attempts = if (dataSaver && audioWav != null) 1 else com.balni.translator.shared.engine.BackoffPolicy.MAX_ATTEMPTS
        Thread {
            val client = GeminiClient(apiKey, model, idempotency)
            val call = client.call(request, nowMs, maxAttempts = attempts, onPartial = onPartial)
            if (call.result != null) {
                val result = call.result
                val inputTokens = UsageMeter.estimateInputTokens(audioSec, 0, contextTextLen)
                val outputTokens = UsageMeter.estimateOutputTokens(
                    result.translationKo + result.targetText + result.pronunciationHangul + result.meaningNote +
                        result.replySuggestions.joinToString("") { it.text + it.meaningKo }
                )
                if (!call.fromCache) usage.record(System.currentTimeMillis(), model, inputTokens, outputTokens)
                prefs.saveUsage(usage.usage)
                val saverNotice = if (dataSaver) {
                    DataSaverPolicy.estimateLine(audioSec, textFirst = audioWav == null, textLen = typedText?.length ?: 0)
                } else ""
                onDone(Outcome(result, TranslationLane.GEMINI, notice = saverNotice))
                return@Thread
            }
            val decision = FallbackPolicy.decide(
                errorKind = call.errorKind,
                apiKeyBlank = false,
                exhausted = false,
                online = true,
                targetLang = targetLang,
                modelLabel = model,
                rpdLimit = GeminiModelPolicy.freeRpdLimit(model),
                notValidated = !net.validated,
                offlinePackReady = offlinePackReady
            )
            if (call.errorKind == FallbackPolicy.KIND_SAFETY || decision.safetyBlock) {
                // SAFETY 차단 — ML Kit 으로 조용히 넘어가지 않고 전용 안내
                onDone(Outcome(null, TranslationLane.GEMINI, decision.userMessage, FallbackPolicy.KIND_SAFETY))
                return@Thread
            }
            Log.w(TAG, "Gemini 실패(${call.errorKind}) → ${decision.lane}")
            fallbackToMlKit(direction, targetLang, audioPcm, textInput, decision.userMessage, decision.supported, call.errorKind ?: "UNKNOWN", onDone)
        }.start()
    }

    private fun fallbackToMlKit(
        direction: Direction,
        targetLang: String,
        audioPcm: ByteArray?,
        textInput: String?,
        message: String,
        supported: Boolean,
        reason: String,
        onDone: (Outcome) -> Unit
    ) {
        if (!supported) {
            onDone(Outcome(null, TranslationLane.MLKIT, message, reason))
            return
        }
        val notice = message + " · " + FallbackPolicy.mlKitNotice(targetLang, direction)
        val sourceLang = if (direction == Direction.KO_TO_TARGET) "ko" else LangRegistry.baseCode(targetLang)
        val destLang = if (direction == Direction.KO_TO_TARGET) LangRegistry.baseCode(targetLang) else "ko"

        fun doMlKit(text: String, recognizedForeign: Boolean) {
            MlKitTranslator.translate(text, sourceLang, destLang) { r ->
                if (r.text == null) {
                    onDone(Outcome(null, TranslationLane.MLKIT, "$message · ${r.error ?: "오프라인 번역 실패"}", reason))
                    return@translate
                }
                val result = if (direction == Direction.KO_TO_TARGET) {
                    TranslationResult(
                        requestId = IdempotencyStore.newRequestId(System.currentTimeMillis(), seq.incrementAndGet(), direction),
                        direction = direction,
                        translationKo = text,
                        targetText = r.text,
                        pronunciationHangul = "",
                        detectedLang = "KO",
                        confidence = 0.7,
                        model = "mlkit",
                        engine = TranslationResult.ENGINE_MLKIT
                    )
                } else {
                    TranslationResult(
                        requestId = IdempotencyStore.newRequestId(System.currentTimeMillis(), seq.incrementAndGet(), direction),
                        direction = direction,
                        translationKo = r.text,
                        targetText = text,
                        pronunciationHangul = "",
                        detectedLang = targetLang.uppercase(java.util.Locale.ROOT),
                        confidence = 0.7,
                        model = "mlkit",
                        engine = TranslationResult.ENGINE_MLKIT
                    )
                }
                onDone(Outcome(result, TranslationLane.MLKIT, notice, reason))
            }
        }

        val typed = textInput?.trim().orEmpty()
        if (typed.isNotBlank()) {
            doMlKit(typed, recognizedForeign = false)
            return
        }
        if (audioPcm == null || audioPcm.isEmpty()) {
            onDone(Outcome(null, TranslationLane.MLKIT, "$message · 번역할 소리도 글자도 없습니다", reason))
            return
        }
        // 오디오 → 기기 음성인식(오프라인 선호) → ML Kit
        OfflineSpeechRecognizer.recognize(context, sourceLang) { text, error ->
            if (text.isNullOrBlank()) {
                onDone(Outcome(null, TranslationLane.MLKIT, "$message · ${error ?: "오프라인 음성인식 실패"}", reason))
            } else {
                doMlKit(text, recognizedForeign = direction == Direction.TARGET_TO_KO)
            }
        }
    }

    companion object {
        private const val TAG = "TranslatorRepository"
    }
}
