package com.balni.translator.shared.protocol

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.bool
import com.balni.translator.shared.num
import com.balni.translator.shared.str

/**
 * 폰 ↔ 로키드 안경 블루투스 SPP(JSON 한 줄, `\n` 구분) 프로토콜 — Balni 내비·유튜브영상번역과 같은 구조다.
 *
 * 폰 → 안경
 *  · `subtitle`  — 안경 HUD 한 건 (모드·본문 줄·원문·한글 발음·뱃지·글자 크기·줄 수·유지 시간·하단 키 스트립·턴/마이크 상태)
 *  · `status`    — 상태 한 줄 + 연결·배터리·마이크·턴·마이크 잠금 표시
 *  · `clear`     — 자막 지우기
 *  · `mic_req`   — 안경 앱 직접 녹음 시작/정지 요청 (마이크 경로 = 안경 직접 녹음일 때)
 *  · `apk_start` / `apk_chunk` / `apk_end` — 안경 앱 무선 펌업
 * 안경 → 폰
 *  · `hello`, `ack`, `tap`(되묻기·페이지·읽기 잠금 해제·확인), `longpress`(상대 말하기), `toggle`(턴 직접 전환)
 *  · `version_info` — 안경 앱 버전 보고 (폰이 펌업 여부 판단)
 *  · `apk_result`   — 안경 앱 수신·SHA-256 검증 결과
 *  · `mic_start` / `mic_chunk` / `mic_stop` — 안경 앱이 직접 녹음한 16kHz 모노 PCM(Base64) 전송
 */
object Protocol {
    const val TYPE = "t"
    const val ID = "id"
    const val MODE = "mode"
    const val MAIN = "main"
    const val ORIG = "orig"
    const val PRON = "pron"
    const val BADGE = "badge"
    const val FONT_SIZE = "fs"
    const val MAX_LINES = "lines"
    const val DURATION = "dur"
    const val STRIP = "strip"
    const val TURN = "turn"
    const val MIC = "mic"
    const val STATE = "state"
    const val URGENT = "urgent"
    const val PAGE = "page"
    const val PAGES = "pages"
    const val SENT_AT = "sentAt"
    /** v1.4 #13: 발음 강약·억양 안내 압축 JSON (`,PronunciationGuide.encode()`) */
    const val PRON_GUIDE = "pg"
    /** v1.4 #22: 배터리 절약 + 눈 피로 방지 모드 ON */
    const val ECO = "eco"
    /** v1.4 #22: 20분 연속 사용 휴식 배지 1회 */
    const val REST = "rest"
    /** v1.4 #21: 무음 자동 일시정지(대기) 중 */
    const val IDLE = "idle"
    /** v1.5: 상대 언어 표시 이름(예: English · 영어) */
    const val LANG_NAME = "lang"
    /** v1.5: 내 말의 한국어 원문(말풍선 작은 줄) */
    const val KO_SOURCE = "ko"
    /** v1.5: 야외·햇빛 프리셋 ON (밝기 1.0 · 슬립 30초) */
    const val OUTDOOR = "out"
    /** v1.5: 화자별 아바타 + 말풍선 렌더러 ON (기본 ON) */
    const val BUBBLE = "bub"
    /** v1.5: 조용한 곳 모드 ON */
    const val QUIET = "q"
    /** v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 통역 세션 진행 중 여부 — 안경이 세션 중 조기 clear 를 무시하는 가드에 쓴다 */
    const val SESSION_ACTIVE = "sa"
    /** v1.8.7 ④ GLASSES-GREEN-RECT-DEEP-DIFF-01: 안경 진단 모드(off/info/bitmap/dense) */
    const val DIAG = "diag"

    const val STATUS_TEXT = "text"
    const val CONNECTED = "conn"
    const val BATTERY = "bat"
    const val LOCKED = "lock"
    const val MIC_ON = "micOn"

    const val TAP_KIND = "kind"
    const val TAP_INDEX = "idx"
    const val REPLY_OPTIONS = "opts"
    const val REPLY_TEXT = "text"
    const val REPLY_PRON = "pron"
    const val REPLY_MEANING = "meaning"
    const val REPLY_SELECTED = "sel"
    /** v1.3: 항목 종류 — `reply`(추천 답변) / `custom`([직접 말하기]) */
    const val REPLY_KIND = "kind"
    /** v1.3: 선택 완료 표시 인덱스 (-1 = 없음) — 안경 `✓ 선택 완료`/`✓ 완료` 강조 */
    const val REPLY_PICKED = "picked"
    const val TONE = "tone"
    const val NIGHT = "night"
    const val AUTO_CONTINUE = "ac"
    const val EARBUD_TTS = "et"
    const val MIC_ON_ARG = "on"
    const val MIC_SEQ = "seq"
    const val MIC_RATE = "sr"
    const val MIC_DATA = "data"
    const val MIC_FINAL = "final"

    const val COUNT = "n"
    const val MESSAGE = "msg"

    const val VERSION = "ver"
    const val VERSION_NAME = "verName"
    const val APK_SIZE = "apkSize"
    const val APK_CHUNKS = "apkN"
    const val APK_INDEX = "apkIdx"
    const val APK_DATA = "apkData"
    const val APK_SHA = "apkSha"
    const val APK_TARGET = "target"
    const val OK = "ok"

    object MessageType {
        const val SUBTITLE = "subtitle"
        const val STATUS = "status"
        const val CLEAR = "clear"
        const val MIC_REQ = "mic_req"
        const val HELLO = "hello"
        const val ACK = "ack"
        const val TAP = "tap"
        const val LONG_PRESS = "longpress"
        const val TOGGLE = "toggle"
        const val REPLY = "reply"
        const val VERSION_INFO = "version_info"
        const val APK_START = "apk_start"
        const val APK_CHUNK = "apk_chunk"
        const val APK_END = "apk_end"
        const val APK_RESULT = "apk_result"
        const val MIC_START = "mic_start"
        const val MIC_CHUNK = "mic_chunk"
        const val MIC_STOP = "mic_stop"
        /** 안경 → 폰: 안경 자체 배터리 보고 (v1.2) */
        const val BATTERY = "battery"
    }
}

/** 안경 HUD 표시 모드 */
object HudMode {
    /** 상대 말 → 한국어 번역 (상대 말 차례) */
    const val OTHER_KO = "ko"
    /** 내 말(한국어) → 현지어 원문 + 한글 발음 (내가 읽는 중 · 마이크 잠금) */
    const val MY_PRON = "pron"
    /** 안내 한 줄 */
    const val NOTICE = "notice"
}

/** 폰 → 안경: 안경 HUD 에 띄울 한 건 */
data class SubtitleMessage(
    val id: String = "",
    val mode: String = HudMode.OTHER_KO,
    val main: String = "",
    val original: String = "",
    val pronunciation: String = "",
    val badge: String = "",
    /** v1.3: `auto`(탄력 기본) / `small` 24px·4줄 / `medium` 30px·3줄 / `large` 36px·2줄 */
    val fontSize: String = "auto",
    val maxLines: Int = 3,
    val durationMs: Long = 8000L,
    /** 하단 고정 스트립 — 숫자·금액·시간·게이트 (확인 전까지 사라지지 않는다) */
    val strip: String = "",
    /** 지금 차례 — `me` / `other` */
    val turn: String = "other",
    /** 마이크 경로 짧은 이름 — `폰` / `안경` / `HFP` */
    val mic: String = "폰",
    /** 상태 짧은 문구 — 예: `읽는 중 · 마이크 꺼짐` */
    val state: String = "",
    val urgent: Boolean = false,
    val page: Int = 1,
    val pages: Int = 1,
    val sentAtMillis: Long = 0L,
    /** v1.4 #13: 발음 강약·억양 안내 — 없으면 ""(기존 표시) */
    val pronGuide: String = "",
    /** v1.5: 대상 언어 표시 이름 (상대방 · 영어 / 나 · 실시간 옆) */
    val langName: String = "",
    /** v1.5: 내 말의 한국어 원문 — 말풍선 작은 줄 */
    val koSource: String = ""
)

/** 폰 → 안경: 상태 한 줄 + 하단 스트립 상태 */
data class StatusMessage(
    val text: String = "",
    /** v1.6-AUTO-TURN-HANDOFF-10S-01: 답장 대기 10→0 카운트(초). 0이면 표시하지 않는다 */
    val count: Int = 0,
    val message: String = "",
    val connected: Boolean = true,
    val batteryPercent: Int = -1,
    val micOn: Boolean = false,
    val turn: String = "other",
    val locked: Boolean = false,
    /** 현재 톤 모드 표시 — 예: `자동` / `격식` / `반말` / `친밀` */
    val tone: String = "",
    /** 안경 야간 저휘도 모드 */
    val night: Boolean = false,
    /** v1.2: 3초 자동 이어듣기 대기 중 */
    val autoContinue: Boolean = false,
    /** v1.2: 이어폰 TTS 켬 */
    val earbudTts: Boolean = false,
    /** v1.4 #22: 배터리 절약 + 눈 피로 방지 모드 ON */
    val eco: Boolean = false,
    /** v1.4 #22: 20분 연속 사용 휴식 배지 1회 표시 */
    val rest: Boolean = false,
    /** v1.4 #21: 무음 자동 일시정지(대기) 중 */
    val idlePaused: Boolean = false,
    /** v1.5: 야외 · 햇빛 프리셋(밝기 1.0 · 슬립 30초) */
    val outdoor: Boolean = false,
    /** v1.5: 화자별 아바타 + 꼬리 말풍선 렌더러 ON (기본 ON) */
    val bubble: Boolean = true,
    /** v1.5: 조용한 곳 모드 ON */
    val quiet: Boolean = false,
    /** v1.7.4: 통역 세션 진행 중 여부(구버전 폰 메시지에는 없는 키 — 없으면 true 로 본다) */
    val sessionActive: Boolean = true,
    /** v1.8.7: 안경 진단 모드 — `off`(기본) / `info` / `bitmap` / `dense` */
    val diagMode: String = "off"
)

/**
 * 안경 → 폰: 안경 터치 동작 — `resume`(읽기 잠금 해제·재개) / `next`(다음 페이지) / `confirm`(키 스트립 확인) /
 * `pick`(답장 제안 선택) / `toggle`(v1.3: 일반 번역 중 1탭 = 나 ↔ 상대 즉시 전환) / `me`(v1.3: 답장 표시 중 길게 = 내 턴 직접 말하기)
 */
data class TapMessage(val kind: String = TapMessage.KIND_RESUME, val index: Int = -1) {
    companion object {
        const val KIND_RESUME = "resume"
        const val KIND_NEXT = "next"
        const val KIND_CONFIRM = "confirm"
        const val KIND_PICK = "pick"
        const val KIND_TOGGLE = "toggle"
        const val KIND_ME = "me"
        const val KIND_OTHER = "other"
        /** v1.6-REPLY-SPEAKER-TTS-01: 답장 항목의 스피커 버튼 — 그 항목의 현지어 답변 TTS 재생 + 상대 차례 자동 전환 */
        const val KIND_SPEAK = "speak"
    }
}

/** 상황별 답장 제안 1개 — 현지어 문장 + 한글 발음 + 한국어 뜻 */
data class ReplyOption(
    val text: String = "",
    val pronunciation: String = "",
    val meaningKo: String = "",
    /** v1.3: `reply`(추천 답변) / `custom`([직접 말하기]) */
    val kind: String = KIND_REPLY
) {
    val isCustom: Boolean get() = kind == KIND_CUSTOM
    companion object {
        const val KIND_REPLY = "reply"
        const val KIND_CUSTOM = "custom"
    }
}

/** 폰 → 안경: 답장 제안 메시지 (`{"t":"reply"}`) — 추천 답변 최대 2개 + v1.3 `[직접 말하기]` 1개 */
data class ReplyMessage(
    val id: String = "",
    val options: List<ReplyOption> = emptyList(),
    val selected: Int = 0,
    val turn: String = "other",
    val sentAtMillis: Long = 0L,
    /** v1.3: 선택 완료된 항목 인덱스 (-1 = 없음). 안경에서 `✓ 선택 완료`/`✓ 완료` 로 강조 */
    val picked: Int = -1
) {
    val maxOptions: Int get() = 3
    val customOption: ReplyOption? get() = options.firstOrNull { it.isCustom }
    val recommendedOptions: List<ReplyOption> get() = options.filter { !it.isCustom }.take(2)
}

data class GlassesVersion(val versionCode: Int = 0, val versionName: String = "")

data class ApkStartInfo(
    val totalSize: Long = 0L,
    val totalChunks: Int = 0,
    val sha256: String = "",
    val versionCode: Int = 0,
    val versionName: String = "",
    val target: String = TARGET_GLASSES
) {
    companion object {
        const val TARGET_GLASSES = "glasses"
    }
}

data class ApkChunkInfo(val index: Int = 0, val data: String = "")
data class ApkResult(val ok: Boolean = false, val message: String = "")

/** 안경 앱이 직접 녹음한 16kHz 모노 PCM 조각 */
data class MicChunk(
    val seq: Int = 0,
    val sampleRate: Int = 16000,
    val data: String = "",
    val final: Boolean = false
)

object TranslatorCodec {

    fun encodeSubtitle(m: SubtitleMessage): String {
        val sb = StringBuilder(1024)
        sb.append('{')
        sb.append(q(Protocol.TYPE)).append(':').append(q(Protocol.MessageType.SUBTITLE)).append(',')
        sb.append(q(Protocol.ID)).append(':').append(q(m.id)).append(',')
        sb.append(q(Protocol.MODE)).append(':').append(q(m.mode)).append(',')
        sb.append(q(Protocol.MAIN)).append(':').append(q(m.main)).append(',')
        sb.append(q(Protocol.ORIG)).append(':').append(q(m.original)).append(',')
        sb.append(q(Protocol.PRON)).append(':').append(q(m.pronunciation)).append(',')
        sb.append(q(Protocol.BADGE)).append(':').append(q(m.badge)).append(',')
        sb.append(q(Protocol.FONT_SIZE)).append(':').append(q(m.fontSize)).append(',')
        sb.append(q(Protocol.MAX_LINES)).append(':').append(m.maxLines).append(',')
        sb.append(q(Protocol.DURATION)).append(':').append(m.durationMs).append(',')
        sb.append(q(Protocol.STRIP)).append(':').append(q(m.strip)).append(',')
        sb.append(q(Protocol.TURN)).append(':').append(q(m.turn)).append(',')
        sb.append(q(Protocol.MIC)).append(':').append(q(m.mic)).append(',')
        sb.append(q(Protocol.STATE)).append(':').append(q(m.state)).append(',')
        sb.append(q(Protocol.URGENT)).append(':').append(m.urgent).append(',')
        sb.append(q(Protocol.PAGE)).append(':').append(m.page).append(',')
        sb.append(q(Protocol.PAGES)).append(':').append(m.pages).append(',')
        sb.append(q(Protocol.SENT_AT)).append(':').append(m.sentAtMillis)
        if (m.pronGuide.isNotBlank()) sb.append(',').append(q(Protocol.PRON_GUIDE)).append(':').append(q(m.pronGuide))
        if (m.langName.isNotBlank()) sb.append(',').append(q(Protocol.LANG_NAME)).append(':').append(q(m.langName))
        if (m.koSource.isNotBlank()) sb.append(',').append(q(Protocol.KO_SOURCE)).append(':').append(q(m.koSource))
        sb.append('}')
        return sb.toString()
    }

    fun decodeSubtitle(line: String): SubtitleMessage? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.SUBTITLE) return null
        val main = map.str(Protocol.MAIN)
        val original = map.str(Protocol.ORIG)
        val koSource = map.str(Protocol.KO_SOURCE)
        // v1.7.2-BLANK-MAIN-PAGE-DROP-FIX-01: 오프라인 ML Kit ‘내 말’(발음="")·발음 없는 2페이지+ 안경 증발 방지 —
        //  main 이 비어도 koSource/original 이 있으면 버리지 않는다
        if (main.isBlank() && original.isBlank() && koSource.isBlank()) return null
        return SubtitleMessage(
            id = map.str(Protocol.ID),
            mode = map.str(Protocol.MODE).ifBlank { HudMode.OTHER_KO },
            main = main,
            original = original,
            pronunciation = map.str(Protocol.PRON),
            badge = map.str(Protocol.BADGE),
            fontSize = map.str(Protocol.FONT_SIZE).ifBlank { "auto" },
            maxLines = map.num(Protocol.MAX_LINES).toInt().takeIf { it in 1..4 } ?: 3,
            durationMs = map.num(Protocol.DURATION).toLong().takeIf { it > 0 } ?: 8000L,
            strip = map.str(Protocol.STRIP),
            turn = map.str(Protocol.TURN).ifBlank { "other" },
            mic = map.str(Protocol.MIC).ifBlank { "폰" },
            state = map.str(Protocol.STATE),
            urgent = map.bool(Protocol.URGENT),
            page = map.num(Protocol.PAGE).toInt().takeIf { it >= 1 } ?: 1,
            pages = map.num(Protocol.PAGES).toInt().takeIf { it >= 1 } ?: 1,
            sentAtMillis = map.num(Protocol.SENT_AT).toLong(),
            pronGuide = map.str(Protocol.PRON_GUIDE),
            langName = map.str(Protocol.LANG_NAME),
            koSource = map.str(Protocol.KO_SOURCE)
        )
    }

    fun encodeStatus(s: StatusMessage): String {
        val sb = StringBuilder(320)
        sb.append('{')
        sb.append(q(Protocol.TYPE)).append(':').append(q(Protocol.MessageType.STATUS)).append(',')
        sb.append(q(Protocol.STATUS_TEXT)).append(':').append(q(s.text)).append(',')
        sb.append(q(Protocol.COUNT)).append(':').append(s.count).append(',')
        sb.append(q(Protocol.MESSAGE)).append(':').append(q(s.message)).append(',')
        sb.append(q(Protocol.CONNECTED)).append(':').append(s.connected).append(',')
        sb.append(q(Protocol.BATTERY)).append(':').append(s.batteryPercent).append(',')
        sb.append(q(Protocol.MIC_ON)).append(':').append(s.micOn).append(',')
        sb.append(q(Protocol.TURN)).append(':').append(q(s.turn)).append(',')
        sb.append(q(Protocol.LOCKED)).append(':').append(s.locked).append(',')
        sb.append(q(Protocol.TONE)).append(':').append(q(s.tone)).append(',')
        sb.append(q(Protocol.NIGHT)).append(':').append(s.night).append(',')
        sb.append(q(Protocol.AUTO_CONTINUE)).append(':').append(s.autoContinue).append(',')
        sb.append(q(Protocol.EARBUD_TTS)).append(':').append(s.earbudTts).append(',')
        sb.append(q(Protocol.ECO)).append(':').append(s.eco).append(',')
        sb.append(q(Protocol.REST)).append(':').append(s.rest).append(',')
        sb.append(q(Protocol.IDLE)).append(':').append(s.idlePaused).append(',')
        sb.append(q(Protocol.OUTDOOR)).append(':').append(s.outdoor).append(',')
        sb.append(q(Protocol.BUBBLE)).append(':').append(s.bubble).append(',')
        sb.append(q(Protocol.QUIET)).append(':').append(s.quiet).append(',')
        sb.append(q(Protocol.SESSION_ACTIVE)).append(':').append(s.sessionActive)
        if (s.diagMode.isNotBlank() && s.diagMode != "off") sb.append(',').append(q(Protocol.DIAG)).append(':').append(q(s.diagMode))
        sb.append('}')
        return sb.toString()
    }

    fun decodeStatus(line: String): StatusMessage? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.STATUS) return null
        return StatusMessage(
            text = map.str(Protocol.STATUS_TEXT),
            count = map.num(Protocol.COUNT).toInt(),
            message = map.str(Protocol.MESSAGE),
            connected = map.bool(Protocol.CONNECTED),
            batteryPercent = map.num(Protocol.BATTERY).toInt().let { if (it == 0 && !map.containsKey(Protocol.BATTERY)) -1 else it },
            micOn = map.bool(Protocol.MIC_ON),
            turn = map.str(Protocol.TURN).ifBlank { "other" },
            locked = map.bool(Protocol.LOCKED),
            tone = map.str(Protocol.TONE),
            night = map.bool(Protocol.NIGHT),
            autoContinue = map.bool(Protocol.AUTO_CONTINUE),
            earbudTts = map.bool(Protocol.EARBUD_TTS),
            eco = map.bool(Protocol.ECO),
            rest = map.bool(Protocol.REST),
            idlePaused = map.bool(Protocol.IDLE),
            outdoor = map.bool(Protocol.OUTDOOR),
            bubble = if (map.containsKey(Protocol.BUBBLE)) map.bool(Protocol.BUBBLE) else true,
            quiet = map.bool(Protocol.QUIET),
            sessionActive = if (map.containsKey(Protocol.SESSION_ACTIVE)) map.bool(Protocol.SESSION_ACTIVE) else true,
            diagMode = map.str(Protocol.DIAG).ifBlank { "off" }
        )
    }

    /** 안경 → 폰: 안경 배터리 잔량(%) */
    fun encodeBattery(percent: Int): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.BATTERY) + "," + q(Protocol.BATTERY) + ":" + percent.coerceIn(0, 100) + "}"

    fun decodeBattery(line: String): Int? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.BATTERY) return null
        if (!map.containsKey(Protocol.BATTERY)) return null
        val pct = map.num(Protocol.BATTERY).toInt()
        return pct.takeIf { it in 0..100 }
    }

    fun encodeClear(): String = "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.CLEAR) + "}"

    fun encodeClearReply(): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.REPLY) + "," + q(Protocol.REPLY_OPTIONS) + ":[]}"

    fun encodeHello(): String = "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.HELLO) + "}"

    fun encodeAck(id: String): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.ACK) + "," + q(Protocol.ID) + ":" + q(id) + "}"

    fun encodeTap(kind: String = TapMessage.KIND_RESUME, index: Int = -1): String {
        val sb = StringBuilder(80)
        sb.append('{').append(q(Protocol.TYPE)).append(':').append(q(Protocol.MessageType.TAP)).append(',')
        sb.append(q(Protocol.TAP_KIND)).append(':').append(q(kind))
        if (index >= 0) sb.append(',').append(q(Protocol.TAP_INDEX)).append(':').append(index)
        sb.append('}')
        return sb.toString()
    }

    fun decodeTap(line: String): TapMessage? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.TAP) return null
        val kind = map.str(Protocol.TAP_KIND).ifBlank { TapMessage.KIND_RESUME }
        val idx = if (map.containsKey(Protocol.TAP_INDEX)) map.num(Protocol.TAP_INDEX).toInt() else -1
        return TapMessage(kind, idx)
    }

    // ── 2지선다 답장 제안 ────────────────────────────────────────────

    fun encodeReply(m: ReplyMessage): String {
        val sb = StringBuilder(768)
        sb.append('{').append(q(Protocol.TYPE)).append(':').append(q(Protocol.MessageType.REPLY)).append(',')
        sb.append(q(Protocol.ID)).append(':').append(q(m.id)).append(',')
        sb.append(q(Protocol.REPLY_SELECTED)).append(':').append(m.selected).append(',')
        if (m.picked >= 0) sb.append(q(Protocol.REPLY_PICKED)).append(':').append(m.picked).append(',')
        sb.append(q(Protocol.TURN)).append(':').append(q(m.turn)).append(',')
        sb.append(q(Protocol.SENT_AT)).append(':').append(m.sentAtMillis).append(',')
        sb.append(q(Protocol.REPLY_OPTIONS)).append(":[")
        for ((i, o) in m.options.take(3).withIndex()) {
            if (i > 0) sb.append(',')
            sb.append('{').append(q(Protocol.REPLY_TEXT)).append(':').append(q(o.text)).append(',')
            sb.append(q(Protocol.REPLY_PRON)).append(':').append(q(o.pronunciation)).append(',')
            sb.append(q(Protocol.REPLY_MEANING)).append(':').append(q(o.meaningKo))
            if (o.isCustom) sb.append(',').append(q(Protocol.REPLY_KIND)).append(':').append(q(ReplyOption.KIND_CUSTOM))
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun decodeReply(line: String): ReplyMessage? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.REPLY) return null
        val opts = ArrayList<ReplyOption>()
        for (node in map[Protocol.REPLY_OPTIONS].let { (it as? List<*>) ?: emptyList<Any?>() }) {
            val m = node as? Map<*, *> ?: continue
            val text = (m[Protocol.REPLY_TEXT] as? String).orEmpty().trim()
            val pron = (m[Protocol.REPLY_PRON] as? String).orEmpty().trim()
            val meaning = (m[Protocol.REPLY_MEANING] as? String).orEmpty().trim()
            if (text.isBlank() && pron.isBlank()) continue
            val kind = ((m[Protocol.REPLY_KIND] as? String).orEmpty()).ifBlank { ReplyOption.KIND_REPLY }
            opts.add(ReplyOption(text, pron, meaning, kind))
            if (opts.size == 3) break
        }
        if (opts.isEmpty()) return null
        return ReplyMessage(
            id = map.str(Protocol.ID),
            options = opts,
            selected = map.num(Protocol.REPLY_SELECTED).toInt().coerceIn(0, opts.size - 1),
            turn = map.str(Protocol.TURN).ifBlank { "other" },
            sentAtMillis = map.num(Protocol.SENT_AT).toLong(),
            picked = if (map.containsKey(Protocol.REPLY_PICKED)) map.num(Protocol.REPLY_PICKED).toInt().coerceIn(0, opts.size - 1) else -1
        )
    }

    fun encodeLongPress(): String = "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.LONG_PRESS) + "}"

    fun encodeToggle(): String = "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.TOGGLE) + "}"

    /** 안경 앱 직접 녹음 시작/정지 요청 */
    fun encodeMicRequest(on: Boolean): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.MIC_REQ) + "," + q(Protocol.MIC_ON_ARG) + ":" + on + "}"

    fun decodeMicRequest(line: String): Boolean? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.MIC_REQ) return null
        return map.bool(Protocol.MIC_ON_ARG)
    }

    fun encodeVersionInfo(version: GlassesVersion): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.VERSION_INFO) + "," +
            q(Protocol.VERSION) + ":" + version.versionCode + "," +
            q(Protocol.VERSION_NAME) + ":" + q(version.versionName) + "}"

    fun decodeVersionInfo(line: String): GlassesVersion? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.VERSION_INFO) return null
        return GlassesVersion(
            versionCode = map.num(Protocol.VERSION).toInt(),
            versionName = map.str(Protocol.VERSION_NAME)
        )
    }

    // ── 안경 앱 직접 녹음 (16kHz 모노 PCM) ─────────────────────────────

    fun encodeMicStart(sampleRate: Int = 16000): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.MIC_START) + "," + q(Protocol.MIC_RATE) + ":" + sampleRate + "}"

    fun decodeMicStart(line: String): Int? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.MIC_START) return null
        return map.num(Protocol.MIC_RATE).toInt().takeIf { it > 0 } ?: 16000
    }

    fun encodeMicChunk(chunk: MicChunk): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.MIC_CHUNK) + "," +
            q(Protocol.MIC_SEQ) + ":" + chunk.seq + "," +
            q(Protocol.MIC_RATE) + ":" + chunk.sampleRate + "," +
            q(Protocol.MIC_FINAL) + ":" + chunk.final + "," +
            q(Protocol.MIC_DATA) + ":" + q(chunk.data) + "}"

    fun decodeMicChunk(line: String): MicChunk? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.MIC_CHUNK) return null
        return MicChunk(
            seq = map.num(Protocol.MIC_SEQ).toInt(),
            sampleRate = map.num(Protocol.MIC_RATE).toInt().takeIf { it > 0 } ?: 16000,
            data = map.str(Protocol.MIC_DATA),
            final = map.bool(Protocol.MIC_FINAL)
        )
    }

    fun encodeMicStop(): String = "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.MIC_STOP) + "}"

    // ── 안경 앱 무선 펌업 ─────────────────────────────────────────────

    fun encodeApkStart(info: ApkStartInfo): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.APK_START) + "," +
            q(Protocol.APK_SIZE) + ":" + info.totalSize + "," +
            q(Protocol.APK_CHUNKS) + ":" + info.totalChunks + "," +
            q(Protocol.APK_SHA) + ":" + q(info.sha256) + "," +
            q(Protocol.VERSION) + ":" + info.versionCode + "," +
            q(Protocol.VERSION_NAME) + ":" + q(info.versionName) + "," +
            q(Protocol.APK_TARGET) + ":" + q(info.target) + "}"

    fun decodeApkStart(line: String): ApkStartInfo? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.APK_START) return null
        return ApkStartInfo(
            totalSize = map.num(Protocol.APK_SIZE).toLong(),
            totalChunks = map.num(Protocol.APK_CHUNKS).toInt(),
            sha256 = map.str(Protocol.APK_SHA),
            versionCode = map.num(Protocol.VERSION).toInt(),
            versionName = map.str(Protocol.VERSION_NAME),
            target = map.str(Protocol.APK_TARGET).ifBlank { ApkStartInfo.TARGET_GLASSES }
        )
    }

    fun encodeApkChunk(index: Int, base64: String): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.APK_CHUNK) + "," +
            q(Protocol.APK_INDEX) + ":" + index + "," +
            q(Protocol.APK_DATA) + ":" + q(base64) + "}"

    fun encodeApkChunk(info: ApkChunkInfo): String = encodeApkChunk(info.index, info.data)

    fun decodeApkChunk(line: String): ApkChunkInfo? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.APK_CHUNK) return null
        return ApkChunkInfo(
            index = map.num(Protocol.APK_INDEX).toInt(),
            data = map.str(Protocol.APK_DATA)
        )
    }

    fun encodeApkEnd(): String = "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.APK_END) + "}"

    fun encodeApkResult(result: ApkResult): String =
        "{" + q(Protocol.TYPE) + ":" + q(Protocol.MessageType.APK_RESULT) + "," +
            q(Protocol.OK) + ":" + result.ok + "," +
            q(Protocol.MESSAGE) + ":" + q(result.message) + "}"

    fun decodeApkResult(line: String): ApkResult? {
        val map = runCatching { MiniJson.parseObject(line) }.getOrNull() ?: return null
        if (map.str(Protocol.TYPE) != Protocol.MessageType.APK_RESULT) return null
        return ApkResult(ok = map.bool(Protocol.OK), message = map.str(Protocol.MESSAGE))
    }

    /** 수신 메시지 종류만 빠르게 — 큰 오디오 줄에서도 앞부분만 본다(패키지 miniJson 대신 가벼운 정규식). */
    fun typeOf(line: String): String =
        Regex("\\\"t\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"").find(line.take(256))?.groupValues?.get(1).orEmpty()

    private fun q(value: String): String = MiniJson.quote(value)
}
