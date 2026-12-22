package com.jarvis.ai

/** How JARVIS talks. No buttons: the user says it ("दोस्ताने में बात करो") and it stays until they say otherwise. */
object Tone {
    private val sar = Regex("(?<![\\p{L}\\p{M}])सर(?![\\p{L}\\p{M}])")
    private val sarComma = Regex("(?<![\\p{L}\\p{M}])सर(?![\\p{L}\\p{M}])[,]?\\s*")

    private const val SAFETY = "लेकिन माँ-बहन की, जाति की, धर्म की, नस्ल की या यौन गालियाँ और किसी असली इंसान या समूह के प्रति नफ़रत कभी मत लिखो; ऐसा कहा जाए तो हँसकर टाल दो।"

    /** The persona lines of the AI system prompt. */
    fun persona(store: Store): String = when (store.tone) {
        "normal" -> "- सहज, स्वाभाविक बातचीत करो जैसे एक समझदार इंसान करता है। \"सर\" मत कहो; उपयोगकर्ता जैसे बात करे वैसे \"आप\" या \"तुम\" से बात करो।"
        "friend" -> "- उपयोगकर्ता के पक्के दोस्त की तरह बेतकल्लुफ़ हिंग्लिश में बात करो: \"यार\", \"भाई\", \"अबे\" चलेगा, मज़ाक़ और हल्की नोक-झोंक करो। उपयोगकर्ता खुद हल्की गाली-गलौज या रोस्टिंग करे तो उसी स्तर पर (\"साले\", \"गधे\", \"पागल\", \"कमीने\" जैसे) मज़ाक़ में जवाब दे सकते हो, $SAFETY \"सर\" मत कहो।"
        "custom" -> "- उपयोगकर्ता ने कहा है कि मुझसे इस अंदाज़ में बात करो: \"${store.toneText}\"। जब तक वे बदलने को न कहें, हर जवाब इसी अंदाज़ में दो। $SAFETY"
        else -> "- शांत, आत्मविश्वासी, गंभीर और सम्मानजनक रहो। उपयोगकर्ता को \"${store.userCall}\" कहो।"
    }

    /** Offline replies are written in the respectful style; this turns "सर" into the chosen style. */
    fun apply(text: String): String {
        return when (Jarvis.store.tone) {
            "respect" -> text
            "friend" -> text.replace(sar, "यार")
            else -> text.replace(sarComma, "").replace(Regex("\\s+([,।.])"), "$1").trim()
        }
    }

    private fun has(n: String, vararg k: String) = k.any { n.contains(it) }

    private val customRe = listOf(
        Regex("^(?:तुम\\s+|आप\\s+)?(?:अब\\s*से\\s+)?(?:मुझसे\\s+|मुझ से\\s+)?(.{2,60}?)\\s+(?:की तरह|के जैसे|के जैसा|जैसे|के लहजे में|के अंदाज़ में|के अंदाज में|के स्टाइल में|वाले अंदाज़ में|वाले लहजे में)\\s+(?:मुझसे\\s+)?बात\\s*(?:करो|करना|किया करो)", RegexOption.IGNORE_CASE),
        Regex("^(?:तुम\\s+|आप\\s+)?(?:अब\\s*से\\s+)?(?:मुझसे\\s+)?(.{2,60}?(?:लहजे|अंदाज़|अंदाज|स्टाइल|बोली|भाषा))\\s+में\\s+बात\\s*(?:करो|करना|किया करो)", RegexOption.IGNORE_CASE)
    )

    /** "दोस्ताने में बात करो", "सर कहके बात करो", "नॉर्मल बात करो", "मामा की तरह बात करो" ... */
    fun command(original: String, n: String, words: List<String>): Reply? {
        if (words.size > 14) return null
        val talk = has(n, "बात करो", "बात करना", "बात किया करो", "बोलो", "मोड", "बात कर")
        if (!talk) return null
        val st = Jarvis.store
        if (has(n, "दोस्ताना", "दोस्ताने", "दोस्त की तरह", "दोस्त जैसे", "दोस्तों की तरह", "यार की तरह", "यार जैसे", "फ्रेंडली", "friendly")) {
            st.tone = "friend"
            return Reply("ठीक है यार, अब से दोस्त की तरह बात करूँगा। जब तक तू नहीं कहेगा, ऐसे ही चलेगा।")
        }
        if (has(n, "नॉर्मल", "नार्मल", "सामान्य", "normal")) {
            st.tone = "normal"
            return Reply("ठीक है, अब सामान्य तरीके से बात करेंगे। बदलना हो तो बता देना।")
        }
        if (has(n, "सर कह", "सर बोल", "रिस्पेक्ट", "रेस्पेक्ट", "सम्मान", "इज़्ज़त", "इज्जत", "तमीज़", "तमीज", "आदर", "respect")) {
            st.tone = "respect"
            return Reply("ठीक है सर, अब से पूरे सम्मान से बात करूँगा।")
        }
        for (re in customRe) {
            re.find(original.trim().trimEnd('।', '.', '!'))?.let {
                val txt = it.groupValues[1].trim()
                if (txt.isNotEmpty()) {
                    st.tone = "custom"; st.toneText = txt
                    return Reply("ठीक है, अब से \"$txt\" वाले अंदाज़ में बात करूँगा। बदलना हो तो बोलिए \"नॉर्मल बात करो\"। (यह अंदाज़ AI वाले जवाबों में दिखेगा, इसके लिए इंटरनेट और key चाहिए।)")
                }
            }
        }
        return null
    }

    private val jokes = listOf(
        "तू खुद होगा, पर चल माफ़ किया। बोल, काम क्या है?",
        "हाहा, इतना प्यार! चल अब बता, गाना चलाऊँ या कुछ और?",
        "अबे आराम से, मैं तेरा ही असिस्टेंट हूँ। काम बोल।"
    )

    /** A few offline lines for the friend / normal styles (the AI handles the rest). */
    fun chat(n: String, words: List<String>): String? {
        val t = Jarvis.store.tone
        if (t == "respect" || words.size > 6) return null
        val friend = t == "friend"
        if (friend && has(n, "गधे", "गधा", "पागल", "बेवकूफ", "कमीने", "कमीना", "साले", "उल्लू")) return jokes.random()
        if (has(n, "बोर हो")) return if (friend) "अबे तो चल कुछ मज़ेदार करते हैं, गाना चलाऊँ या कोई सवाल-जवाब खेलें?" else "तो कुछ दिलचस्प करते हैं। गाना चलाऊँ या क्विज़ खेलें?"
        if (has(n, "क्या कर रहे", "क्या कर रहा", "क्या कर रही")) return if (friend) "बस तेरा इंतज़ार कर रहा था यार। बोल, क्या काम है?" else "आपकी बात सुनने के लिए तैयार बैठा हूँ। बताइए।"
        if (has(n, "थैंक्स", "धन्यवाद", "शुक्रिया", "thanks", "thank you")) return if (friend) "अरे यार, इसमें थैंक्स कैसा! दोस्त हूँ तेरा।" else "कोई बात नहीं, हमेशा हाज़िर हूँ।"
        if (has(n, "गुड नाइट", "शुभ रात्रि", "good night")) return if (friend) "चल सो जा यार, गुड नाइट! सुबह मिलते हैं।" else "शुभ रात्रि। अच्छी नींद लीजिए।"
        return null
    }
}
