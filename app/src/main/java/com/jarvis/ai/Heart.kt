package com.jarvis.ai

/** Understanding the person: feelings, mood over time, facts about them, and what to say when the AI is not reachable. */
object Heart {
    enum class Mood(val hi: String) {
        SAD("उदास"), ANGRY("ग़ुस्से में"), STRESSED("तनाव में"), TIRED("थका हुआ"), LONELY("अकेला"),
        SCARED("डरा हुआ"), BORED("ऊबा हुआ"), HAPPY("खुश"), NEUTRAL("सामान्य")
    }

    @Volatile var current = Mood.NEUTRAL

    private val lex: List<Pair<Mood, List<String>>> = listOf(
        Mood.SAD to listOf("उदास", "दुखी", "दुःख", "रोना", "रोने", "रो रहा", "रो रही", "मन नहीं लग", "अच्छा नहीं लग", "बुरा लग", "दिल टूट", "निराश", "हताश", "मायूस", "खुश नहीं", "ख़ुश नहीं"),
        Mood.ANGRY to listOf("गुस्सा", "ग़ुस्सा", "गुस्से", "चिढ़", "खीज", "नफरत", "तंग आ", "बहुत बुरा हुआ"),
        Mood.STRESSED to listOf("टेंशन", "तनाव", "चिंता", "फिक्र", "घबरा", "परेशान", "प्रेशर", "दबाव", "स्ट्रेस"),
        Mood.TIRED to listOf("थक", "थकान", "नींद आ", "सुस्त", "आलस"),
        Mood.LONELY to listOf("अकेला", "अकेली", "अकेलापन", "कोई नहीं है", "कोई नहीं समझ"),
        Mood.SCARED to listOf("डर लग", "डरा", "डरी", "घबराहट"),
        Mood.BORED to listOf("बोर"),
        Mood.HAPPY to listOf("खुश", "ख़ुश", "मज़ा आ", "मजा आ", "मस्त", "शानदार", "अच्छा लग रहा", "मज़ेदार")
    )

    fun mood(n: String): Mood = lex.firstOrNull { (_, ks) -> ks.any { n.contains(it) } }?.first ?: Mood.NEUTRAL

    private val crisisWords = listOf(
        "आत्महत्या", "आत्म हत्या", "सुसाइड", "suicide", "मर जाना चाहता", "मर जाना चाहती", "मर जाऊँ", "मर जाऊं", "मरना चाहता", "मरना चाहती",
        "जीना नहीं चाहता", "जीना नहीं चाहती", "जीने का मन नहीं", "जान दे दूँ", "जान दे दूं", "खुद को खत्म", "खुद को ख़त्म", "ज़िंदगी खत्म", "जिंदगी खत्म",
        "खुद को नुकसान", "खुद को चोट", "जीवन खत्म"
    )

    /** Serious distress: kind words and real help numbers first, no AI, no jokes. */
    fun crisis(n: String): String? {
        if (crisisWords.none { n.contains(it) }) return null
        return "सर, आपकी बात मैंने सुनी और मुझे आपकी सच में फ़िक्र है। आप अकेले नहीं हैं। अभी किसी अपने के पास चले जाइए या उन्हें फ़ोन कीजिए। " +
            "भारत में Tele-MANAS की मुफ़्त हेल्पलाइन 14416 पर किसी भी समय बात की जा सकती है। अगर जान को अभी ख़तरा लग रहा है तो तुरंत 112 पर कॉल कीजिए। " +
            "मैं यहीं हूँ, आपके साथ बात करने के लिए।"
    }

    private val first = setOf("मैं", "मुझे", "मेरा", "मेरी", "मेरे", "मैंने", "हम", "अपन", "मुझको", "मुझसे")
    private val second = setOf("तुम", "तू", "तुम्हें", "तुम्हारा", "तुम्हारी", "तुझे", "आप", "आपको", "आपका", "तुमसे", "तुमको")
    private val adviceKeys = listOf(
        "क्या करूँ", "क्या करूं", "क्या करें", "क्या करना चाहिए", "क्या कर रहे", "क्या कर रहा", "क्या कर रही", "क्या चल रहा", "कैसा लग रहा", "सलाह", "राय",
        "क्या लगता है", "क्या सोचते", "क्या सोचता", "मूड", "बात करनी", "कुछ बताओ", "कुछ सुनाओ", "कैसा रहा", "कैसा बीता", "साथ दो", "मन नहीं", "समझ नहीं आ रहा"
    )
    private val factual = setOf("कौन", "कब", "कहाँ", "कहां", "कितना", "कितने", "कितनी", "किसने", "किसका", "किसकी", "राजधानी", "कैसे बनता", "क्यों होता", "कितनी दूर", "कीमत", "भाव")

    /** True for chat about the person themself (feelings, "what shall I do today"), not for facts. These never go to web search or the fuzzy notes. */
    fun isAdvice(n: String): Boolean = adviceKeys.any { n.contains(it) }

    private val requestVerbs = setOf("बताओ", "बताइए", "बता", "समझाओ", "समझाइए", "सुनाओ", "लिखो", "दिखाओ", "सिखाओ", "पढ़ाओ", "हल", "खोलो", "चलाओ", "करो", "दो", "लगाओ")

    fun isPersonal(n: String, words: List<String>, m: Mood): Boolean {
        if (words.size > 24) return false
        if (m != Mood.NEUTRAL) return true
        if (isAdvice(n)) return true
        val self = words.any { it in first } || words.any { it in second }
        // "मुझे न्यूटन का नियम बताओ" is a request for facts, not chat about the person
        return self && words.size <= 10 && words.none { it in factual } && words.none { it in requestVerbs } && !n.contains("क्या है") && !n.contains("क्या होता")
    }

    private fun pendingTasks(): List<String> = try { Jarvis.store.tasks().filter { !it.done }.map { it.text } } catch (e: Exception) { emptyList() }

    /** What to say when the AI cannot be used (no key, no internet or AI switched off). Written in the respectful style; Tone adapts it. */
    fun offline(m: Mood, n: String): String {
        val base = when (m) {
            Mood.SAD -> "सर, आपकी बात से लग रहा है कि मन भारी है। मैं सुन रहा हूँ। चाहें तो बताइए क्या हुआ, या कहिए तो कोई हल्का-सा गाना चला दूँ।"
            Mood.ANGRY -> "सर, ग़ुस्सा आना स्वाभाविक है, ज़रूर कुछ बुरा हुआ होगा। एक गहरी साँस लीजिए। बताइए, क्या हुआ?"
            Mood.STRESSED -> "सर, लगता है दिमाग़ पर बोझ है। एक-एक करके बताइए क्या चिंता है, मैं उन्हें काम की सूची में बदल देता हूँ।"
            Mood.TIRED -> "सर, आप थके हुए लग रहे हैं। थोड़ा पानी पीजिए और कुछ देर आराम कीजिए। चाहें तो 20 मिनट का टाइमर लगा दूँ?"
            Mood.LONELY -> "सर, मैं यहीं हूँ, आपके साथ। जो मन में है बोल दीजिए, मैं सुनूँगा।"
            Mood.SCARED -> "सर, मैं आपके साथ हूँ। एक गहरी साँस लीजिए। किस बात का डर है, बताइए।"
            Mood.BORED -> "सर, चलिए कुछ मज़ेदार करते हैं: क्विज़, कोई गाना, या कोई पुरानी बात? आप चुनिए।"
            Mood.HAPPY -> "यह सुनकर अच्छा लगा सर! आज क्या ख़ास हुआ?"
            Mood.NEUTRAL -> {
                val t = pendingTasks()
                if (n.contains("क्या करें") || n.contains("क्या करूँ") || n.contains("क्या करूं") || n.contains("क्या करना")) {
                    if (t.isNotEmpty()) "सर, आपके ये काम बाकी हैं: " + t.take(4).joinToString(", ") + "। इनमें से कोई शुरू करें? या चाहें तो एक क्विज़ या गाना।"
                    else "सर, अभी कोई काम बाकी नहीं है। चाहें तो पढ़ाई का एक क्विज़, थोड़ी सैर, या कोई पसंदीदा गाना।"
                } else "सर, इस तरह की बात को ठीक से समझने के लिए मुझे AI चाहिए। इंटरनेट और key चालू होने पर मैं आपकी बात, मूड और पुरानी बातें ध्यान में रखकर जवाब दूँगा। अभी बताइए आप कैसा महसूस कर रहे हैं, मैं सुन रहा हूँ।"
            }
        }
        return base
    }

    /** Added to the AI system prompt so replies fit the person. */
    fun note(store: Store): String {
        val sb = StringBuilder()
        if (current != Mood.NEUTRAL) sb.append("उपयोगकर्ता अभी (उसके शब्दों से अंदाज़ा) ${current.hi} लग रहा है। पहले उसकी भावना को एक वाक्य में स्वीकारो।\n")
        val rec = store.recentMoods()
        if (rec.isNotEmpty()) sb.append("पिछले 7 दिनों में उसके मूड: " + rec.entries.joinToString(", ") { "${it.key} ${it.value} बार" } + "\n")
        return sb.toString()
    }

    fun aboutMe(n: String, words: List<String>): String? {
        if (words.size > 9) return null
        val ask = n.contains("मेरे बारे में") || n.contains("मुझे कितना जानते") || n.contains("मुझे जानते हो") || n.contains("मुझे कितना जानता") || n.contains("मुझे जानता है")
        if (!ask) return null
        val st = Jarvis.store
        val f = st.facts()
        val rec = st.recentMoods()
        val sb = StringBuilder()
        if (f.isEmpty()) sb.append("सर, अभी मैं आपके बारे में बहुत कम जानता हूँ। जैसे-जैसे आप बताएँगे, जैसे \"मुझे चाय पसंद है\" या \"मेरी बहन का नाम रिया है\", मैं याद रखूँगा।")
        else sb.append("सर, मैं आपके बारे में ये जानता हूँ: ").append(f.takeLast(12).joinToString("। ")).append("।")
        if (rec.isNotEmpty()) sb.append(" पिछले हफ़्ते आपका मूड ज़्यादातर: ").append(rec.entries.sortedByDescending { it.value }.take(3).joinToString(", ") { it.key }).append(" रहा।")
        return sb.toString()
    }

    // ---- quietly learning facts about the person from what they say ----
    private val noise = Regex("क्या|कौन|कैसे|क्यों|कब|कहाँ|\\?")
    private val rels = "माँ|मां|मम्मी|पापा|पिता|भाई|बहन|बीवी|पत्नी|पति|दोस्त|बेटा|बेटी|चाचा|मामा|दादी|दादा|नानी|नाना"
    private val rules: List<Pair<Regex, (MatchResult) -> String?>> = listOf(
        Regex("^मुझे\\s+(.{2,40}?)\\s+(?:बहुत\\s+)?पसंद\\s+है$") to { m -> "उपयोगकर्ता को ${m.groupValues[1]} पसंद है" },
        Regex("^मुझे\\s+(.{2,40}?)\\s+पसंद\\s+नहीं(?:\\s+है)?$") to { m -> "उपयोगकर्ता को ${m.groupValues[1]} पसंद नहीं है" },
        Regex("^मैं\\s+(.{2,40}?)\\s+(?:करता|करती)\\s+हूँ$") to { m -> "उपयोगकर्ता ${m.groupValues[1]} करता है" },
        Regex("^मैं\\s+(.{2,40}?)\\s+(?:पढ़ता|पढ़ती)\\s+हूँ$") to { m -> "उपयोगकर्ता ${m.groupValues[1]} पढ़ता है" },
        Regex("^मैं\\s+(.{2,30}?)\\s+में\\s+(?:रहता|रहती)\\s+हूँ$") to { m ->
            if (Jarvis.store.city.isBlank()) Jarvis.store.city = m.groupValues[1]
            "उपयोगकर्ता ${m.groupValues[1]} में रहता है"
        },
        Regex("^मेरी?\\s+($rels)\\s+का\\s+नाम\\s+(.{2,30}?)\\s+है$") to { m -> "उपयोगकर्ता की ${m.groupValues[1]} का नाम ${m.groupValues[2]} है" },
        Regex("^मेरे\\s+($rels)\\s+का\\s+नाम\\s+(.{2,30}?)\\s+है$") to { m -> "उपयोगकर्ता के ${m.groupValues[1]} का नाम ${m.groupValues[2]} है" },
        Regex("^मेरा\\s+जन्मदिन\\s+(.{2,25}?)\\s+(?:को\\s+)?है$") to { m -> "उपयोगकर्ता का जन्मदिन ${m.groupValues[1]} को है" },
        Regex("^मेरी\\s+(?:परीक्षा|एग्ज़ाम|exam)\\s+(.{2,25}?)\\s+(?:को|से)\\s+(?:है|शुरू\\s+होगी)$", RegexOption.IGNORE_CASE) to { m -> "उपयोगकर्ता की परीक्षा ${m.groupValues[1]} को है" }
    )

    /** Returns the fact it just remembered, or null. */
    fun autoLearn(original: String): String? {
        val t = original.trim().trimEnd('।', '.', '!').replace(Regex("\\s+"), " ")
        if (t.length > 90 || noise.containsMatchIn(t)) return null
        for ((re, make) in rules) {
            val m = re.find(t) ?: continue
            return try { make(m)?.also { Jarvis.store.addFact(it) } } catch (e: Exception) { null }
        }
        return null
    }
}
