package com.balni.translator.shared.text

import com.balni.translator.shared.lang.LangRegistry

/**
 * v1.4 #20 — `통역 중` 상대 안내 카드 문구 (14개 언어 정적 문구, 0원·API 0회).
 *
 *  · 통역 시작 때 상대 언어로 한 번 보여 주는 카드. 180° 회전 카드(기존 `상대에게 보여주기`)를 재사용한다.
 *  · 옵트인 세션 기록이 켜진 세션이면 "대화 기록이 이 기기에 저장됩니다" 문구로 분기해 실제 동작과 맞춘다.
 *  · 지원하지 않는 언어는 영어로 폴백한다.
 */
object PartnerNotice {

    const val TITLE_KO = "상대에게 보여주는 안내"
    const val SHOW_BUTTON = "상대에게 보여주기"
    const val DISMISS_BUTTON = "확인 — 다시 보지 않기"
    const val ROTATE_BUTTON = "🔄 180° 회전"

    private val NORMAL: Map<String, String> = mapOf(
        "en" to "This conversation is being interpreted by a translation app. Nothing is saved on this device.",
        "ja" to "この会話は翻訳アプリで通訳しています。内容はこの端末に保存されません。",
        "zh" to "本次对话由翻译应用进行口译。内容不会保存在此设备上。",
        "zh-tw" to "本對話由翻譯應用程式進行口譯。內容不會儲存在這台裝置上。",
        "th" to "บทสนทนานี้ถูกแปลโดยแอปแปลภาษา เนื้อหาจะไม่ถูกบันทึกไว้ในอุปกรณ์นี้",
        "vi" to "Cuộc trò chuyện này được phiên dịch bằng ứng dụng dịch. Nội dung không được lưu trên thiết bị này.",
        "id" to "Percakapan ini diterjemahkan oleh aplikasi penerjemah. Isinya tidak disimpan di perangkat ini.",
        "fr" to "Cette conversation est interprétée par une application de traduction. Le contenu n'est pas enregistré sur cet appareil.",
        "de" to "Dieses Gespräch wird von einer Übersetzungs-App gedolmetscht. Der Inhalt wird nicht auf diesem Gerät gespeichert.",
        "es" to "Esta conversación se está interpretando con una aplicación de traducción. El contenido no se guarda en este dispositivo.",
        "it" to "Questa conversazione è interpretata da un'app di traduzione. Il contenuto non viene salvato su questo dispositivo.",
        "pt" to "Esta conversa está sendo interpretada por um aplicativo de tradução. O conteúdo não é salvo neste dispositivo.",
        "ru" to "Этот разговор переводится приложением-переводчиком. Содержимое не сохраняется на этом устройстве.",
        "hi" to "यह बातचीत एक अनुवाद ऐप से समझाई जा रही है। सामग्री इस डिवाइस पर सेव नहीं होती।",
        "nl" to "Dit gesprek wordt vertaald door een vertaalapp. Er wordt niets op dit apparaat opgeslagen.",
        "ms" to "Perbualan ini diterjemahkan oleh aplikasi terjemahan. Tiada kandungan disimpan pada peranti ini.",
        "yue" to "呢個對話由翻譯程式進行傳譯。內容唔會儲存在呢部裝置上。",
        "ar" to "تتم ترجمة هذه المحادثة بواسطة تطبيق ترجمة. لا يتم حفظ المحتوى على هذا الجهاز."
    )

    private val LOGGED: Map<String, String> = mapOf(
        "en" to "This conversation is being interpreted by a translation app. The conversation log is saved on this device.",
        "ja" to "この会話は翻訳アプリで通訳しています。会話の記録はこの端末に保存されます。",
        "zh" to "本次对话由翻译应用进行口译。对话记录会保存在此设备上。",
        "zh-tw" to "本對話由翻譯應用程式進行口譯。對話紀錄會儲存在這台裝置上。",
        "th" to "บทสนทนานี้ถูกแปลโดยแอปแปลภาษา บันทึกการสนทนาจะถูกบันทึกไว้ในอุปกรณ์นี้",
        "vi" to "Cuộc trò chuyện này được phiên dịch bằng ứng dụng dịch. Nhật ký cuộc trò chuyện được lưu trên thiết bị này.",
        "id" to "Percakapan ini diterjemahkan oleh aplikasi penerjemah. Catatan percakapan disimpan di perangkat ini.",
        "fr" to "Cette conversation est interprétée par une application de traduction. L'historique est enregistré sur cet appareil.",
        "de" to "Dieses Gespräch wird von einer Übersetzungs-App gedolmetscht. Das Gesprächsprotokoll wird auf diesem Gerät gespeichert.",
        "es" to "Esta conversación se está interpretando con una aplicación de traducción. El registro se guarda en este dispositivo.",
        "it" to "Questa conversazione è interpretata da un'app di traduzione. Il registro viene salvato su questo dispositivo.",
        "pt" to "Esta conversa está sendo interpretada por um aplicativo de tradução. O registro é salvo neste dispositivo.",
        "ru" to "Этот разговор переводится приложением-переводчиком. Журнал разговора сохраняется на этом устройстве.",
        "hi" to "यह बातचीत एक अनुवाद ऐप से समझाई जा रही है। बातचीत का रिकॉर्ड इस डिवाइस पर सेव होता है।",
        "nl" to "Dit gesprek wordt vertaald door een vertaalapp. Het gesprekslogboek wordt op dit apparaat opgeslagen.",
        "ms" to "Perbualan ini diterjemahkan oleh aplikasi terjemahan. Log perbualan disimpan pada peranti ini.",
        "yue" to "呢個對話由翻譯程式進行傳譯。對話紀錄會儲存在呢部裝置上。",
        "ar" to "تتم ترجمة هذه المحادثة بواسطة تطبيق ترجمة. يتم حفظ سجل المحادثة على هذا الجهاز."
    )

    /** v1.5: 지원 18개 언어 — [LangRegistry] 파생 */
    val LANGS: List<String> = LangRegistry.SUPPORTED_CODES

    /** 상대 언어 문구 — 기록 ON/OFF 에 맞춰 실제 동작과 일치시킨다. 모르는 언어는 영어 폴백. */
    fun text(targetLang: String, sessionLogOn: Boolean): String {
        val key = normalize(targetLang)
        val map = if (sessionLogOn) LOGGED else NORMAL
        return map[key] ?: map.getValue("en")
    }

    fun normalize(targetLang: String): String {
        val raw = targetLang.trim().lowercase(java.util.Locale.ROOT).replace('_', '-')
        if (raw == "zh-tw" || raw == "zh-hant" || raw.startsWith("zh-tw-") || raw.startsWith("zh-hant")) return "zh-tw"
        if (raw == "zh-hk" || raw == "zh-mo" || raw == "yue" || raw.startsWith("yue-")) return "yue"
        val c = raw.substringBefore('-')
        val base = LangRegistry.baseCode(c)
        return if (NORMAL.containsKey(base)) base else "en"
    }
}
