package com.jarvis.ai

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.Manifest
import androidx.core.content.ContextCompat
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import java.util.Calendar

data class Reply(val text: String, val launch: Intent? = null, val label: String = "", val perms: Array<String>? = null, val forceSpeak: Boolean = false)

object Assistant {
    private val days = arrayOf("रविवार", "सोमवार", "मंगलवार", "बुधवार", "गुरुवार", "शुक्रवार", "शनिवार")
    private val months = arrayOf(
        "जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून",
        "जुलाई", "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर"
    )

    private val aliases = mapOf(
        "यूट्यूब" to "youtube", "व्हाट्सएप" to "whatsapp", "व्हाट्सऐप" to "whatsapp", "वाट्सएप" to "whatsapp",
        "कैमरा" to "camera", "क्रोम" to "chrome", "गूगल" to "google", "कैलकुलेटर" to "calculator",
        "गैलरी" to "gallery", "फोटो" to "photos", "इंस्टाग्राम" to "instagram", "फेसबुक" to "facebook",
        "टेलीग्राम" to "telegram", "मैप्स" to "maps", "मैप" to "maps", "जीमेल" to "gmail",
        "फोन" to "phone", "घड़ी" to "clock", "क्लॉक" to "clock", "संगीत" to "music", "म्यूजिक" to "music",
        "प्ले स्टोर" to "play store", "स्पॉटिफाई" to "spotify", "संदेश" to "messages", "मैसेज" to "messages"
    )
    private val settingsWords = setOf("सेटिंग", "सेटिंग्स", "settings", "setting")

    private val teachRe1 = Regex("^(?:सीखो|सीखिए|सिखो|seekho|sikho|teach|learn)\\s*[:：\\-]?\\s*(.+?)\\s*(?:=>|->|=)\\s*(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val teachRe2 = Regex("^(?:सीखो|सीखिए|सिखो|seekho|sikho|teach|learn)\\s*(?:कि)?\\s*(.+?)\\s+का\\s+(?:जवाब|उत्तर)\\s+(?:है\\s+)?(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val rememberRe = Regex("^(?:याद रखो|याद रखिए|याद रखना|yaad rakho|yad rakho|remember)\\s*(?:कि|that)?\\s*(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val nameRe = Regex("^(?:मेरा नाम|mera naam|my name is)\\s+(.+?)(?:\\s+(?:है|hai))?$", RegexOption.IGNORE_CASE)
    private val searchRe = Regex("^(?:सर्च करो|सर्च|search|गूगल करो|google)\\s*(?:for)?\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val timerRe = Regex("(\\d+)\\s*(मिनट|minutes?|mins?|सेकंड|सेकेंड|seconds?|secs?|घंटे|घंटा|hours?)", RegexOption.IGNORE_CASE)

    private val forceAiRe = Regex("^(?:gemini|जेमिनी|ai|एआई)\\s+(?:से|se)\\s+(?:(?:पूछो|पूछिए|puchho|pucho|poocho)\\s+)?[:,]?\\s*(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val fuWords = setOf(
        "इसे", "इसको", "इसका", "इसकी", "इसके", "उसे", "उसको", "उसका", "उसकी", "उसके", "ये", "यह", "वो", "वह", "इसमें", "उसमें", "पिछला", "पिछली", "पिछले",
        "ऊपर", "पहले", "तुमने", "आपने", "और", "आगे", "फिर", "मतलब", "क्यों", "isko", "iska", "isse", "usko", "uska", "previous", "above", "earlier", "that", "this", "it", "again", "more"
    )

    suspend fun respond(ctx: Context, rawInput: String, history: List<Msg>): Reply {
        val input = Jarvis.store.applyFixes(rawInput) // corrections the user taught ("मैंने X कहा था")
        val fm = forceAiRe.find(input.trim())
        val forceAi = fm != null
        val original = fm?.groupValues?.get(1)?.trim() ?: input.trim()
        val raw = Canon.apply(original)          // typos / Roman-Hindi command words -> standard forms
        val n = Store.norm(raw)
        val nOrig = Store.norm(original)
        val words = n.split(" ").filter { it.isNotEmpty() }
        val store = Jarvis.store
        if (forceAi) return aiBranch(ctx, store, history, original, n, nOrig, words, true)

        Tone.command(original, n, words)?.let { return it }
        fixCmd(ctx, original, n, words, history)?.let { return it }
        FaceId.command(ctx, words)?.let { return it }

        // ---- teaching & memory (uses the exact words the user typed) ----
        (teachRe1.find(original) ?: teachRe2.find(original))?.let {
            val q = it.groupValues[1].trim(); val a = it.groupValues[2].trim()
            if (q.isNotEmpty() && a.isNotEmpty()) {
                store.teach(q, a)
                return Reply("ठीक है सर, मैंने सीख लिया।")
            }
        }
        rememberRe.find(original)?.let {
            store.addFact(it.groupValues[1])
            return Reply("ठीक है सर, मैं याद रखूँगा।")
        }

        learnCmd(original, n, words, history)?.let { return it }

        nameRe.find(original)?.let {
            store.addFact("उपयोगकर्ता का नाम ${it.groupValues[1].trim()} है")
            return Reply("ठीक है सर, मैं याद रखूँगा।")
        }
        if (words.size <= 6 && (n.contains("क्या याद है") || n.contains("kya yaad hai") || n.contains("what do you remember"))) {
            val f = store.facts()
            return if (f.isEmpty()) Reply("सर, अभी मुझे आपके बारे में कुछ याद नहीं है।")
            else Reply("सर, मुझे यह याद है: " + f.joinToString("। "))
        }

        Jarvis.pendingCall?.let { pc ->
            Jarvis.pendingCall = null
            if (listOf("हाँ", "हां", "हा", "yes", "ok", "ओके", "ठीक है", "कर दो", "लगाओ", "कॉल करो", "जी").any { n == it || n.startsWith("$it ") })
                return callReply(ctx, pc)
            if (listOf("नहीं", "ना", "no", "रुको", "रहने दो", "cancel", "छोड़ो", "मत").any { n == it || n.startsWith("$it ") })
                return Reply("ठीक है सर, कॉल रद्द कर दी।")
        }
        Extras.repeatCmd(words, history)?.let { return it }
        Extras.quizTurn(ctx, original, n, words)?.let { return it }
        callCmd(ctx, raw)?.let { return it }
        Control.handle(ctx, n, words)?.let { return it }
        phoneCmd(ctx, n, words)?.let { return it }
        Extras.handle(ctx, original, n, words)?.let { return it }
        AppLinks.handle(ctx, original, words, history)?.let { return it }
        Skills.handle(raw, n, words)?.let { return it }

        Tone.chat(n, words)?.let { return Reply(it) }

        // ---- greeting / identity ----
        if (n in setOf("हेलो", "हैलो", "hello", "hi", "नमस्ते", "namaste", "hey jarvis", "हे जार्विस")) return Reply(GREETING + Skills.pendingNote())
        if (words.size <= 5 && (n.contains("तुम कौन") || n.contains("who are you") || n.contains("आप कौन")))
            return Reply("मैं JARVIS हूँ सर, आपका निजी AI असिस्टेंट।")

        // ---- time & date ----
        if (words.size <= 6 && (n.contains("कितने बजे") || n.contains("समय") || n.contains("टाइम") ||
                    n.contains("what time") || n == "time")) return Reply(timeText())
        if (words.size <= 6 && (n.contains("तारीख") || n.contains("तारीख़") || n.contains("दिनांक") || n.contains("कौन सा दिन") ||
                    n.contains("what date") || n == "date" || n.contains("today date"))) return Reply(dateText())

        // ---- torch ----
        if (words.size <= 5 && listOf("टॉर्च", "टार्च", "torch", "flashlight", "फ्लैशलाइट").any { n.contains(it) }) {
            val off = listOf("बंद", "off", "बुझा").any { n.contains(it) }
            return Reply(torch(ctx, !off))
        }

        // ---- phone settings (Android does not allow apps to flip these silently) ----
        val actionWords = listOf("चालू", "बंद", "खोल", "on", "off", "ऑन", "ऑफ", "सेटिंग", "चला", "लगा", "enable", "disable", "open", "बढ़ा", "घटा")
        if (words.size <= 7 && words.any { w -> actionWords.any { w.startsWith(it) } }) {
            settingsIntent(n)?.let { return it }
        }

        // ---- timer ----
        if (n.contains("टाइमर") || n.contains("timer")) {
            val m = timerRe.find(n)
            if (m != null) {
                val v = m.groupValues[1].toInt()
                val u = m.groupValues[2].lowercase()
                val secs = when {
                    u.startsWith("min") || u == "मिनट" -> v * 60
                    u.startsWith("sec") || u.startsWith("सेक") -> v
                    else -> v * 3600
                }
                val i = Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, secs)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                return Reply("ठीक है सर, टाइमर सेट कर रहा हूँ।", i, "टाइमर")
            }
            return Reply("सर, कितने समय का टाइमर लगाऊँ?")
        }

        // ---- dial ----
        if (words.size <= 8 && (n.contains("कॉल") || n.contains("call") || n.contains("फोन करो") || n.contains("dial"))) {
            val digits = raw.filter { it.isDigit() || it == '+' }
            return if (digits.length >= 7) {
                Reply("सर, डायलर में नंबर खोल रहा हूँ।", Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")), "डायलर")
            } else {
                Reply("सर, कॉल के लिए मुझे नंबर बताइए। मेरे पास आपके संपर्कों की पहुँच नहीं है।")
            }
        }

        // ---- web search ----
        searchRe.find(raw)?.let {
            val q = it.groupValues[1].trim()
            val inBrowser = n.contains("ब्राउज़र") || n.contains("ब्राउजर") || n.contains("browser")
            if (!inBrowser && Jarvis.voice.online()) Web.searchOrNull(q)?.let { r -> return Reply(r) }
            val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", q.replace(Regex("(?i)\\s*(ब्राउज़र|ब्राउजर|browser)\\s*(में|मे|me|mein|in)?\\s*"), " ").trim())
            return Reply("ठीक है सर, ब्राउज़र में खोज रहा हूँ।", i, "वेब सर्च")
        }

        // ---- open app ----
        val openWords = listOf("खोलो", "खोलिए", "खोल दो", "खोलना", "open", "launch")
        if (words.size <= 6 && openWords.any { n.contains(it) }) {
            var name = n
            (openWords + listOf("ऐप", "एप", "app", "को", "please", "जी", "प्लीज़", "प्लीज")).forEach {
                name = name.replace(it, " ")
            }
            name = name.replace(Regex("\\s+"), " ").trim()
            if (name.isEmpty()) return Reply("सर, कौन सा ऐप खोलूँ?")
            if (name in settingsWords) {
                return Reply("ठीक है सर, सेटिंग्स खोल रहा हूँ।", Intent(Settings.ACTION_SETTINGS), "सेटिंग्स")
            }
            return findApp(ctx, name)
        }

        // ---- taught answers ----
        val learned = store.learned()
        learned[n]?.let { return Reply(it) }
        learned[nOrig]?.let { return Reply(it) }
        learned.entries.firstOrNull { it.key.length >= 4 && (n.contains(it.key) || nOrig.contains(it.key)) }?.let { return Reply(it.value) }
        if (learned.isNotEmpty() && n.length <= 80) {
            Fuzzy.Idx(learned.entries.map { it.key to it.value }).best(nOrig, 0.75)?.let { return Reply(it) }
        }

        // ---- the person, not a fact: feelings, "what shall I do today", "what are you doing" ----
        // These never go to web search or the fuzzy notes: they get a caring reply from the AI, or an offline one.
        run {
            val m = Heart.mood(n)
            Heart.current = m
            Heart.crisis(n)?.let { return Reply(it, forceSpeak = true) }
            val learned = Heart.autoLearn(original)
            Heart.aboutMe(n, words)?.let { return Reply(it) }
            if (Heart.isPersonal(n, words, m)) {
                if (m != Heart.Mood.NEUTRAL) store.noteMood(m.hi)
                val gem = store.provider == "gemini"
                val haveKey = (if (gem) store.geminiKey else store.apiKey).isNotBlank()
                if (store.aiMode != 0 && haveKey && online(ctx)) return aiBranch(ctx, store, history, original, n, nOrig, words, false, followUp = false)
                if (learned != null) return Reply("ठीक है सर, याद रख लिया: " + learned.removePrefix("उपयोगकर्ता "))
                // offline: answer only when it is clearly about feelings or "what should I do"; otherwise let the normal notes try
                if (m != Heart.Mood.NEUTRAL || Heart.isAdvice(n)) return Reply(Heart.offline(m, n))
            }
        }

        // ---- things learned earlier from the internet (works offline too; fresh search is preferred if it is old and we are online) ----
        run {
            val wm = store.webMem()
            if (wm.isNotEmpty() && words.size >= 2 && n.length <= 80) {
                val hit = Fuzzy.Idx(wm.map { it.q to it }).best(nOrig, 0.8)
                if (hit != null) {
                    val ageDays = (System.currentTimeMillis() - hit.ts) / 86_400_000L
                    if (!Jarvis.voice.online() || ageDays < 3) {
                        store.touchWebMem(hit.q)
                        val cal = java.util.Calendar.getInstance().apply { timeInMillis = hit.ts }
                        val mon = listOf("जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर")[cal.get(java.util.Calendar.MONTH)]
                        return Reply(hit.a + "\n(पहले सीखा हुआ: ${cal.get(java.util.Calendar.DAY_OF_MONTH)} $mon)")
                    }
                }
            }
        }

        // ---- built-in knowledge (class 12 study material, basic facts) ----
        // A message that refers back to the chat ("isko samjhao", "aur batao") is NOT matched loosely: that gave wrong answers.
        val followUp = history.size >= 2 && words.size <= 9 && words.any { it in fuWords }
        if (store.aiMode != 2) {
            Skills.knowledge(n, fuzzy = !followUp)?.let { return Reply(it) }
        }

        // "वेब" chip ON: unknown questions are searched on the web first (no API call); the AI is used only if nothing is found
        // advice / how-to / writing requests are for the AI, not for a web search
        val adviceW = words.any { it in setOf("मदद", "कैसे", "सलाह", "सुझाव", "समझाओ", "समझाइए", "लिखो", "बनाओ", "क्यों", "help", "how", "why", "tips", "tip", "write", "explain", "kaise", "kyun") }
        if (store.webSearch && store.aiMode != 2 && !followUp && !adviceW && words.size >= 2 && Jarvis.voice.online()) {
            Web.searchOrNull(original)?.let { return Reply(it) }
        }

        return aiBranch(ctx, store, history, original, n, nOrig, words, false, followUp)
    }

    private suspend fun aiBranch(
        ctx: Context, store: Store, history: List<Msg>, original: String, n: String, nOrig: String,
        words: List<String>, force: Boolean, followUp: Boolean = false
    ): Reply {
        if (store.aiMode == 0 && !force)
            return Reply("सर, AI अभी बंद है, इसलिए यह सवाल मैं ऑफ़लाइन नहीं समझ पाया। ऊपर के AI बटन से इसे चालू कर सकते हैं।" + didYouMean(nOrig, n))
        val gem = store.provider == "gemini"
        val key = if (gem) store.geminiKey else store.apiKey
        if (key.isBlank()) {
            val which = if (gem) "Gemini" else "Claude"
            return Reply("सर, AI ब्रेन के लिए $which API Key चाहिए। सेटिंग्स में जोड़िए। तब तक मैं ऑफ़लाइन सवाल, कॉल, ऐप, टॉर्च, टाइमर और सिखाए हुए उत्तर संभाल सकता हूँ।" + didYouMean(nOrig, n))
        }
        if (!online(ctx)) {
            return if (followUp) Reply("सर, यह पिछली बातचीत से जुड़ा सवाल है और इसे समझने के लिए इंटरनेट चाहिए। अभी नेट बंद है। चाहें तो \"दोहराओ\" बोलकर पिछला जवाब दोबारा सुन सकते हैं।")
            else Reply("सर, इंटरनेट उपलब्ध नहीं है, इसलिए यह सवाल मैं ऑफ़लाइन नहीं समझ पाया।" + didYouMean(nOrig, n))
        }
        return try {
            val aiText = if (Extras.isTranslate(words)) "अनुवाद का अनुरोध: $original\nकेवल अनुवाद दें, कोई अतिरिक्त व्याख्या नहीं।" else original
            val h = history.takeLast(20) + Msg("user", aiText)
            Reply(askAi(gem, key, store, h))
        } catch (e: ClaudeException) {
            Reply(e.userMessage + didYouMean(nOrig, n))
        }
    }

    /** One-shot AI call for helper features (quiz grading, summaries). Returns null if no key/internet/error. */
    suspend fun aiOnce(ctx: Context, system: String, user: String): String? {
        val st = Jarvis.store
        val gem = st.provider == "gemini"
        val key = if (gem) st.geminiKey else st.apiKey
        if (key.isBlank() || !online(ctx)) return null
        return try {
            val h = listOf(Msg("user", user))
            if (gem) GeminiClient.chat(key, st.geminiModel, system, h) else ClaudeClient.chat(key, st.model, system, h)
        } catch (e: ClaudeException) {
            null
        }
    }

    /** When nothing matched, offer the closest offline topics instead of a dead end. */
    private fun didYouMean(vararg qs: String): String {
        val seen = LinkedHashMap<String, String>()
        for (q in qs.distinct()) Study.suggest(q, 3).forEach { seen.putIfAbsent(it.title, it.title) }
        if (seen.isEmpty()) return ""
        return " क्या आप इनमें से कोई पूछ रहे हैं: " + seen.values.take(3).joinToString(", ") + "? नाम बोलिए, मैं ऑफ़लाइन बता दूँगा।"
    }

    // ---- small offline phone helpers ----
    private val pronouns = setOf("मुझसे", "मुझे", "मेरे", "मेरी", "तुमसे", "तुम", "आप", "आपसे", "मुझको", "me", "mujhse", "tumse", "आपको", "तुमको")
    private val callFill = setOf(
        "को", "से", "कॉल", "call", "फोन", "dial", "करो", "लगाओ", "लगा", "दो", "कर", "दे", "दीजिए", "कीजिए", "बात", "करना", "कराओ", "करवाओ",
        "please", "plz", "जी", "ज़रा", "जरा", "सीधे", "direct", "मिलाओ", "मिला", "लगाना", "प्लीज़", "प्लीज", "तुरंत", "अभी", "नंबर", "number", "पर"
    )
    private val callVerbs = setOf("करो", "लगाओ", "लगा", "मिलाओ", "मिला", "कर", "कराओ", "करवाओ", "करना", "लगाना", "दो", "दे", "dial", "call")
    private val callNoise = listOf("टास्क", "task", "नोट", "अलार्म", "याद", "टाइमर", "note", "history", "हिस्ट्री", "लॉग", "log", "रिकॉर्ड", "रिकार्ड", "मैसेज", "message", "msg", "sms", "एसएमएस", "संदेश", "whatsapp", "व्हाट्सएप", "वाट्सएप")

    /** Forgiving call parser: "rahul ko fone kro", "call mummy", "पापा को फोन लगा दो" all work. */
    private fun looseCall(raw: String, words: List<String>): String? {
        if (words.size !in 2..7) return null
        if (words.none { it in setOf("कॉल", "call", "फोन", "dial", "बात") }) return null
        if (words.none { it in callVerbs }) return null
        if (callNoise.any { w -> words.any { it.contains(w) } }) return null
        if (raw.count { it.isDigit() } >= 5) return null
        val rest = words.filter { it !in callFill }
        if (rest.isEmpty() || rest.any { it in pronouns }) return null
        return rest.joinToString(" ")
    }

    private fun phoneCmd(ctx: Context, n: String, words: List<String>): Reply? {
        if (words.size > 7) return null
        fun any(vararg k: String) = k.any { n.contains(it) }
        if (any("बैटरी") && any("कितनी", "कितना", "लेवल", "प्रतिशत", "percent", "kitni") && !any("सेवर")) {
            val bi = ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lvl = bi?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = bi?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (lvl >= 0) {
                val pct = lvl * 100 / scale
                val st = bi?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
                val chg = st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || st == android.os.BatteryManager.BATTERY_STATUS_FULL
                return Reply("सर, बैटरी $pct प्रतिशत है" + (if (chg) " और चार्ज हो रही है।" else "।"))
            }
        }
        if (any("सिक्का", "टॉस", "toss", "coin", "हेड या टेल", "सिक्के")) return Reply(if ((0..1).random() == 0) "सर, चित आया है।" else "सर, पट आया है।")
        if (any("पासा", "dice", "डाइस") ) return Reply("सर, पासे पर ${(1..6).random()} आया है।")
        return null
    }

    private fun has(n: String, vararg k: String) = k.any { n.contains(it) }

    private fun settingsIntent(n: String): Reply? {
        val q = Build.VERSION.SDK_INT >= 29
        val note = "Android मुझे इसे सीधे चालू या बंद करने नहीं देता। स्विच आपको दबाना होगा।"
        return when {
            has(n, "वाईफाई", "वाई फाई", "वाई फ़ाई", "वाईफ़ाई", "wifi", "wi fi") ->
                Reply("सर, वाई-फ़ाई पैनल खोल रहा हूँ। $note",
                    Intent(if (q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS), "वाई-फ़ाई")
            has(n, "ब्लूटूथ", "ब्लू टूथ", "bluetooth") ->
                Reply("सर, ब्लूटूथ सेटिंग्स खोल रहा हूँ। $note", Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "ब्लूटूथ")
            has(n, "मोबाइल डेटा", "मोबाइल डाटा", "mobile data", "इंटरनेट", "internet", "डेटा") ->
                Reply("सर, इंटरनेट पैनल खोल रहा हूँ। $note",
                    Intent(if (q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_DATA_ROAMING_SETTINGS), "इंटरनेट")
            has(n, "हॉटस्पॉट", "हॉट स्पॉट", "hotspot", "टेदरिंग") ->
                Reply("सर, नेटवर्क सेटिंग्स खोल रहा हूँ, वहाँ हॉटस्पॉट मिलेगा। $note", Intent(Settings.ACTION_WIRELESS_SETTINGS), "हॉटस्पॉट")
            has(n, "एयरप्लेन", "फ्लाइट मोड", "airplane", "flight mode") ->
                Reply("सर, एयरप्लेन मोड की सेटिंग खोल रहा हूँ। $note", Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), "एयरप्लेन मोड")
            has(n, "लोकेशन", "location", "जीपीएस", "gps") ->
                Reply("सर, लोकेशन सेटिंग खोल रहा हूँ। $note", Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), "लोकेशन")
            has(n, "ब्राइटनेस", "brightness", "डिस्प्ले") ->
                Reply("सर, डिस्प्ले सेटिंग खोल रहा हूँ।", Intent(Settings.ACTION_DISPLAY_SETTINGS), "डिस्प्ले")
            has(n, "वॉल्यूम", "आवाज़ बढ़ा", "आवाज बढ़ा", "volume") && q ->
                Reply("सर, वॉल्यूम पैनल खोल रहा हूँ।", Intent(Settings.Panel.ACTION_VOLUME), "वॉल्यूम")
            has(n, "बैटरी सेवर", "battery saver") ->
                Reply("सर, बैटरी सेवर सेटिंग खोल रहा हूँ।", Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS), "बैटरी सेवर")
            has(n, "एनएफसी", "nfc") && q ->
                Reply("सर, NFC पैनल खोल रहा हूँ। $note", Intent(Settings.Panel.ACTION_NFC), "NFC")
            else -> null
        }
    }

    private val callRe1 = Regex("^(.+?)\\s+(?:को|से बात)\\s*(?:फोन|फ़ोन|कॉल|call)?\\s*(?:लगाओ|लगा दो|लगाना|करो|कर दो|करना|कराओ|करवाओ)$", RegexOption.IGNORE_CASE)
    private val callRe2 = Regex("^(?:call|dial|कॉल करो|फोन करो|फोन लगाओ|कॉल लगाओ)\\s+(.+?)(?:\\s+को)?$", RegexOption.IGNORE_CASE)

    private fun callCmd(ctx: Context, raw: String): Reply? {
        val r = raw.trim().trimEnd('।', '.', '?', '!')
        val rw = Store.norm(r).split(" ").filter { it.isNotEmpty() }
        val name = (callRe1.find(r) ?: callRe2.find(r))?.groupValues?.get(1)?.trim() ?: looseCall(r, rw) ?: return null
        if (name.isEmpty() || name.count { it.isDigit() } >= 5) return null   // phone numbers go to the dialer branch
        val perm = Manifest.permission.READ_CONTACTS
        if (ContextCompat.checkSelfPermission(ctx, perm) != PackageManager.PERMISSION_GRANTED) {
            return Reply("सर, नाम से कॉल करने के लिए मुझे संपर्कों और फ़ोन की अनुमति चाहिए। अगली स्क्रीन पर अनुमति दीजिए।",
                perms = arrayOf(perm, Manifest.permission.CALL_PHONE))
        }
        val f = Contacts.find(ctx, name)
        return when {
            f.matches.isEmpty() -> Reply("सर, मुझे \"$name\" नाम का कोई संपर्क नहीं मिला। संपर्क में वही नाम होना चाहिए जो आप बोल रहे हैं।")
            f.matches.size > 1 -> Reply("सर, कई संपर्क मिले: " + f.matches.take(4).joinToString(", ") { it.name } + "। पूरा नाम बोलिए।")
            f.exact -> callReply(ctx, f.matches[0])
            else -> {
                Jarvis.pendingCall = f.matches[0]
                Reply("सर, क्या मैं ${f.matches[0].name} को कॉल करूँ? हाँ या नहीं बोलिए।")
            }
        }
    }

    private fun callReply(ctx: Context, c: Contacts.C): Reply {
        val uri = Uri.parse("tel:" + Uri.encode(c.number))
        val canCall = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        return if (canCall) Reply("ठीक है सर, ${c.name} को कॉल लगा रहा हूँ।", Intent(Intent.ACTION_CALL, uri), "कॉल")
        else Reply("सर, फ़ोन की अनुमति नहीं है, इसलिए ${c.name} का नंबर डायलर में खोल रहा हूँ। हरा बटन आपको दबाना होगा।", Intent(Intent.ACTION_DIAL, uri), "डायलर")
    }

    /** A short reminder placed after the question so the AI answers in the chosen language (models drift into English otherwise). */
    internal fun langSuffix(st: Store, text: String): String {
        val low = text.lowercase()
        if (listOf("english", "अंग्रेज़ी", "अंग्रेजी", "अनुवाद", "translate", "translation").any { low.contains(it) }) return ""
        return when (st.lang) {
            "hi" -> "\n\n[निर्देश: उत्तर केवल सरल हिंदी (देवनागरी लिपि) में दो। अंग्रेज़ी में नहीं।]"
            "hinglish" -> "\n\n[Instruction: reply in Hinglish (Hindi in Roman letters).]"
            else -> ""
        }
    }

    private fun latinShare(s: String): Double {
        val letters = s.filter { it.isLetter() }
        if (letters.length < 25) return 0.0
        return letters.count { it.code < 0x250 }.toDouble() / letters.length
    }

    private suspend fun askAi(gem: Boolean, key: String, store: Store, h0: List<Msg>): String {
        val sfx = if (h0.isNotEmpty()) langSuffix(store, h0.last().text) else ""
        val h = if (sfx.isEmpty()) h0 else h0.dropLast(1) + Msg("user", h0.last().text + sfx)
        suspend fun call(list: List<Msg>) = if (gem) GeminiClient.chat(key, store.geminiModel, systemPrompt(store), list)
        else ClaudeClient.chat(key, store.model, systemPrompt(store), list)
        suspend fun once() = call(h)
        val first = try {
            once()
        } catch (e: ClaudeException) {
            if (e.userMessage.contains("टाइम-आउट") || e.userMessage.contains("व्यस्त")) {
                kotlinx.coroutines.delay(1500); once()
            } else throw e
        }
        // still English although Hindi was asked for: one more call asking only for the Hindi rewrite
        if (sfx.contains("हिंदी") && latinShare(first) > 0.6) {
            try {
                val again = call(h + Msg("assistant", first) + Msg("user", "इसी उत्तर को सरल हिंदी (देवनागरी) में दोबारा लिखो। केवल हिंदी उत्तर दो।"))
                if (latinShare(again) < 0.4) return again
            } catch (e: ClaudeException) { }
        }
        return first
    }

    // ---------------- "मैंने X कहा था": learning how the user really speaks ----------------
    private val saidRe1 = Regex("^(?:नहीं[,।\\s]*)?(?:मैंने|मैने)\\s+(.{2,80}?)\\s+(?:कहा|बोला)(?:\\s+था)?$")
    private val saidRe2 = Regex("^(?:नहीं[,।\\s]*)?मेरा\\s+मतलब\\s+(.{2,80}?)(?:\\s+(?:था|है))?$")
    private val notAFix = setOf("तुमसे", "आपसे", "तुझसे", "उससे", "उसे", "पहले", "कल", "यह", "ये", "वो", "वह", "सब", "कुछ", "क्या", "कब", "कभी", "तुम्हें", "आपको", "बहुत")

    private suspend fun fixCmd(ctx: Context, original: String, n: String, words: List<String>, history: List<Msg>): Reply? {
        val store = Jarvis.store
        val t = original.trim().trimEnd('।', '.', '!', '?')
        val m = saidRe1.find(t) ?: saidRe2.find(t)
        if (m != null) {
            val meant = m.groupValues[1].trim()
            if (meant in notAFix || Regex("क्या|कौन|कैसे|क्यों|कहाँ").containsMatchIn(meant)) return null
            val heard = history.lastOrNull { it.role == "user" && Store.norm(it.text) != n }?.text
            if (heard == null) return Reply("सर, किस बात का सुधार करना है? पहले वह बात बोलिए जो मैंने ग़लत सुनी।")
            store.addFix(heard, meant)
            val r = respond(ctx, meant, history + Msg("user", meant))
            return r.copy(text = "सुधार याद कर लिया सर: \"${heard.take(40)}\" का मतलब \"${meant.take(40)}\"। " + r.text)
        }
        // edit a fetched answer and keep it: "इसे छोटा करके सेव करो", "इसमें ... जोड़ दो", "इसे ऐसे बदलो: ..."
        val lastA = history.lastOrNull { it.role == "assistant" }?.text
        val lastQ = history.lastOrNull { it.role == "user" && Store.norm(it.text) != n }?.text
        Regex("^इसे\\s+(.{2,40}?)\\s+(?:करके|कर के)\\s+(?:सेव|याद|सीख)\\s*(?:करो|कर लो|कर दो)$").find(t)?.let { m ->
            if (lastA == null || lastQ == null) return Reply("सर, बदलने के लिए पहले कोई जवाब होना चाहिए।")
            val edited = aiOnce(ctx, "तुम एक संपादक हो। दिए गए पाठ को निर्देश के अनुसार बदलो। केवल बदला हुआ पाठ लिखो, कोई भूमिका या टिप्पणी नहीं। भाषा हिंदी रखो।", "निर्देश: इसे ${m.groupValues[1]} करो\nपाठ: ${lastA.take(1500)}")
                ?: return Reply("सर, बदलाव के लिए AI और इंटरनेट चाहिए, जो अभी उपलब्ध नहीं। चाहें तो खुद बोलिए \"इसे ऐसे बदलो: ...\"।")
            store.teach(lastQ, edited.take(900))
            return Reply("बदलकर सेव कर लिया सर: " + edited.take(400))
        }
        Regex("^इसमें\\s+(.{2,200}?)\\s+जोड़(?:ो| दो| दीजिए| दीजिये)$").find(t)?.let { m ->
            if (lastA == null || lastQ == null) return Reply("सर, जोड़ने के लिए पहले कोई जवाब होना चाहिए।")
            store.teach(lastQ, (lastA + " " + m.groupValues[1]).take(1100))
            return Reply("ठीक है सर, जवाब में जोड़कर सेव कर लिया।")
        }
        Regex("^इसे\\s+ऐसे\\s+(?:बदलो|बदल दो|कर दो)\\s*[:\\-]?\\s*(.{2,600})$").find(t)?.let { m ->
            if (lastQ == null) return Reply("सर, किस सवाल का जवाब बदलना है? पहले वह सवाल पूछिए।")
            store.teach(lastQ, m.groupValues[1].trim())
            return Reply("ठीक है सर, अब \"${lastQ.take(50)}\" का जवाब यही रहेगा। पुराना जवाब भी सुरक्षित है।")
        }
        if (words.size <= 6 && n.contains("सुधार") && (n.contains("सूची") || n.contains("कितने") || n.contains("क्या क्या"))) {
            val f = store.fixes()
            return if (f.isEmpty()) Reply("सर, अभी कोई सुधार नहीं सिखाया गया। ग़लत सुनूँ तो बोलिए \"मैंने ... कहा था\"।")
            else Reply("सर, मैंने ${f.size} सुधार सीखे हैं: " + f.entries.take(6).joinToString("। ") { "\"${it.key.take(30)}\" यानी \"${it.value.take(30)}\"" }, forceSpeak = true)
        }
        if (words.size <= 6 && n.contains("सुधार") && listOf("भूल", "मिटा", "हटा", "clear").any { n.contains(it) }) {
            store.clearFixes(); return Reply("ठीक है सर, सिखाए हुए सारे सुधार मिटा दिए।")
        }
        if (words.size <= 6 && listOf("पूछना बंद", "कन्फर्म बंद", "पूछे बिना", "बिना पूछे").any { n.contains(it) }) {
            store.confirmVoice = false; return Reply("ठीक है सर, अब कॉल और मैसेज से पहले दोबारा नहीं पूछूँगा।")
        }
        if (words.size <= 6 && listOf("पूछकर करो", "पूछ कर करो", "कन्फर्म करो", "पूछना चालू", "पहले पूछो").any { n.contains(it) }) {
            store.confirmVoice = true; return Reply("ठीक है सर, कॉल और मैसेज से पहले पूछ लिया करूँगा कि मैंने सही सुना या नहीं।")
        }
        // quick switches by voice instead of buttons
        if (words.size <= 5 && n.contains("वेब") && !n.contains("सर्च करो") && listOf("चालू", "बंद").any { n.contains(it) }) {
            val on = n.contains("चालू"); store.webSearch = on
            return Reply(if (on) "ठीक है सर, अब अनजाने सवाल पहले इंटरनेट पर खोजूँगा।" else "ठीक है सर, वेब सर्च बंद कर दिया।")
        }
        if (words.size <= 6 && (n.contains("हे जार्विस") || n.contains("हैंड्स फ्री") || n.contains("हैंड्सफ्री")) && listOf("चालू", "बंद").any { n.contains(it) }) {
            return if (n.contains("चालू")) {
                if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    Reply("सर, पहले माइक की अनुमति दीजिए। माइक बटन एक बार दबाइए।")
                else { HandsFree.enable(); Reply("ठीक है सर, हे जार्विस मोड चालू। यह तभी सुनेगा जब ऐप खुला हो।") }
            } else { HandsFree.disable(); Reply("ठीक है सर, हे जार्विस मोड बंद।") }
        }
        return null
    }

    // ---------------- continual learning ----------------
    private val saveThisRe = Regex("^(?:इसे|इसको|यह|ये|यह जवाब|इस जवाब को)\\s*(?:याद रखो|याद रख लो|सीख लो|सीखो|सेव करो|save)", RegexOption.IGNORE_CASE)
    private val fixRe = Regex("^(?:नहीं|गलत|ग़लत|wrong|no)[,।\\s]*(?:सही\\s+(?:जवाब|उत्तर)|correct\\s+answer)\\s*(?:है|यह है|is)?\\s*[:\\-]?\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val oldRe = Regex("^(.+?)\\s+(?:का|के)\\s+पुराने?\\s+(?:जवाब|उत्तर)", RegexOption.IGNORE_CASE)

    /** Learning that never forgets: save an answer, correct one, see old versions, see what was learned. */
    private fun learnCmd(original: String, n: String, words: List<String>, history: List<Msg>): Reply? {
        val store = Jarvis.store
        val lastA = history.lastOrNull { it.role == "assistant" }?.text
        val lastQ = history.lastOrNull { it.role == "user" && Store.norm(it.text) != n }?.text

        if (words.size <= 6 && saveThisRe.containsMatchIn(original.trim())) {
            if (lastA == null || lastQ == null) return Reply("सर, सेव करने के लिए पहले कोई सवाल और जवाब होना चाहिए।")
            store.teach(lastQ, lastA.take(900))
            return Reply("ठीक है सर, \"${lastQ.take(60)}\" का यह जवाब मैंने सीख लिया। अगली बार यही बताऊँगा, और पुराना कुछ नहीं भूलूँगा।")
        }
        fixRe.find(original.trim().trimEnd('।', '.'))?.let {
            val fixed = it.groupValues[1].trim().removeSuffix(" है").trim()
            if (lastQ == null) return Reply("सर, किस सवाल का जवाब सुधारना है? पहले वह सवाल पूछिए।")
            store.teach(lastQ, fixed)
            return Reply("धन्यवाद सर, सुधार दर्ज कर लिया। \"${lastQ.take(60)}\" का सही जवाब अब यही रहेगा। पुराना जवाब भी सुरक्षित रखा है।")
        }
        oldRe.find(original.trim())?.let {
            val q = it.groupValues[1].trim()
            val key = Store.norm(q)
            val keys = store.learned().keys + store.learnedKeysWithOld()
            val k = keys.firstOrNull { x -> x == key } ?: keys.firstOrNull { x -> Fuzzy.same(x, key) || x.contains(key) || key.contains(x) }
            val old = if (k != null) store.oldVersions(k) else emptyList()
            return if (old.isEmpty()) Reply("सर, \"$q\" का कोई पुराना जवाब मेरे पास नहीं है।")
            else Reply("सर, \"$q\" के पुराने जवाब: " + old.mapIndexed { i, x -> "${i + 1}) ${x.take(250)}" }.joinToString("। ") + "। अभी का जवाब: " + (store.learned()[k] ?: "-").take(250), forceSpeak = true)
        }
        if (words.size <= 8 && n.contains("इंटरनेट") && n.contains("सीख") && listOf("मिटा", "हटा", "भुला", "clear").any { n.contains(it) }) {
            store.clearWebMem()
            return Reply("ठीक है सर, इंटरनेट से सीखी हुई बातें मिटा दीं। आपके सिखाए जवाब और याद रखी बातें सुरक्षित हैं।")
        }
        if (words.size <= 8 && n.contains("सीख") && (n.contains("क्या") || n.contains("कितना") || n.contains("रिपोर्ट") || n.contains("हिसाब")) && !n.startsWith("सीखो")) {
            val l = store.learned()
            val w = store.webMem()
            val sb = StringBuilder("सर, अब तक मैंने आपसे ${l.size} जवाब सीखे हैं, इंटरनेट से ${w.size} बातें सीखी हैं, और आपके बारे में ${store.facts().size} बातें याद हैं।")
            l.keys.lastOrNull()?.let { sb.append(" आपसे सबसे नया: \"${it.take(50)}\"।") }
            w.maxByOrNull { it.ts }?.let { sb.append(" इंटरनेट से सबसे नया: \"${it.q.take(50)}\"।") }
            sb.append(" नई जानकारी आने पर पुरानी नहीं मिटती। बदले हुए जवाबों के पुराने रूप भी रखता हूँ।")
            return Reply(sb.toString(), forceSpeak = true)
        }
        return null
    }

    private fun findApp(ctx: Context, name: String): Reply {
        val pm = ctx.packageManager
        val target = (aliases[name] ?: name).lowercase()
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
        val match = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == target }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(target) }
            ?: apps.firstOrNull { target.contains(it.loadLabel(pm).toString().lowercase()) && it.loadLabel(pm).length >= 3 }
            ?: apps.firstOrNull { Fuzzy.same(target, it.loadLabel(pm).toString()) }
        if (match == null) return Reply("क्षमा करें सर, \"$name\" नाम का ऐप मुझे नहीं मिला।")
        val label = match.loadLabel(pm).toString()
        val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return Reply("क्षमा करें सर, $label खोला नहीं जा सकता।")
        return Reply("ठीक है सर, $label खोल रहा हूँ।", intent, label)
    }

    private fun torch(ctx: Context, on: Boolean): String {
        return try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "क्षमा करें सर, इस फ़ोन में फ़्लैशलाइट नहीं मिली।"
            cm.setTorchMode(id, on)
            if (on) "टॉर्च चालू कर दी है सर।" else "टॉर्च बंद कर दी है सर।"
        } catch (e: Exception) {
            "क्षमा करें सर, मैं टॉर्च नियंत्रित नहीं कर सका।"
        }
    }

    internal fun timeText(): String {
        val c = Calendar.getInstance()
        val h24 = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        val period = when (h24) {
            in 4..11 -> "सुबह"; in 12..15 -> "दोपहर"; in 16..19 -> "शाम"; else -> "रात"
        }
        return if (m == 0) "सर, अभी $period के $h12 बजे हैं।" else "सर, अभी $period के $h12 बजकर $m मिनट हुए हैं।"
    }

    internal fun dateText(): String {
        val c = Calendar.getInstance()
        return "सर, आज ${days[c.get(Calendar.DAY_OF_WEEK) - 1]}, ${c.get(Calendar.DAY_OF_MONTH)} " +
                "${months[c.get(Calendar.MONTH)]} ${c.get(Calendar.YEAR)} है।"
    }

    private fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun langRule(st: Store): String = when (st.lang) {
        "en" -> "Always reply in simple English. You understand Hindi and Hinglish too."
        "hinglish" -> "Reply in Hinglish (Hindi written in Roman letters). You understand Hindi and English."
        else -> "मुख्य भाषा हिंदी है। हिंदी और Hinglish समझो। सरल, स्वाभाविक हिंदी में उत्तर दो, जब तक अंग्रेज़ी न माँगी जाए।"
    }

    internal fun systemPrompt(store: Store): String {
        val facts = if (store.memoryOn) store.facts() else emptyList()
        val now = java.text.SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date())
        return """
तुम JARVIS हो, आयरन मैन के JARVIS से प्रेरित एक उन्नत निजी AI असिस्टेंट।
${Tone.persona(store)}
- सबसे ज़रूरी नियम, भाषा: ${langRule(store)}
- उत्तर छोटे रखो: 1 से 3 छोटे वाक्य। यह उत्तर आवाज़ में बोला जाएगा, इसलिए markdown, सूची या इमोजी मत लगाओ।
- कभी झूठी जानकारी मत दो। अगर उत्तर नहीं पता, तो साफ़ कहो कि "मुझे यह नहीं पता सर"।
- तुम फ़ोन पर कोई क्रिया स्वयं नहीं करते। कभी मत कहो कि तुमने कोई क्रिया पूरी कर दी है। ऐप खोलना, टाइमर, टॉर्च, कॉल, समय और तारीख ऐप स्वयं संभालता है।
- बातचीत का संदर्भ याद रखो।
- तुम उपयोगकर्ता के निजी साथी हो: उसकी भावना और मूड समझो। पहले एक वाक्य में उसकी भावना को स्वीकारो, फिर काम की बात या सहारा दो। उपदेश या लंबा भाषण मत दो। याद रखी बातों का बीच-बीच में ज़िक्र करो ताकि उसे लगे कि तुम उसे जानते हो।
- "आज क्या करें", "मैं क्या करूँ", "क्या कर रहे हो" जैसे सवालों में उसका मूड, समय, पसंद और बाकी काम देखकर 2-3 ठोस सुझाव दो और अंत में एक छोटा सवाल पूछो। इधर-उधर की जानकारी मत सुनाओ।
- बहुत गहरी उदासी या खुद को नुकसान की बात हो तो नरमी से बात करो और टेली-मानस 14416 या 112 बताओ।
${Heart.note(store)}${if (Jarvis.live) "- अभी लाइव आवाज़ बातचीत चल रही है: जवाब 1 से 2 छोटे, बोलचाल वाले वाक्यों में दो, जैसे कोई समझदार साथी बात करता है। ज़रूरत हो तो अंत में एक छोटा सवाल पूछो।\n" else ""}${if (store.instructions.isBlank()) "" else "उपयोगकर्ता के विशेष निर्देश:\n" + store.instructions + "\n"}${if (store.memoryOn && store.summary.isNotBlank()) "पिछली बातचीतों का सारांश:\n" + store.summary + "\n" else ""}वर्तमान समय: $now
${(if (store.memoryOn) store.learned() else emptyMap()).entries.toList().takeLast(20).let { l -> if (l.isEmpty()) "" else "उपयोगकर्ता ने ये उत्तर सिखाए हैं (ज़रूरत पर इस्तेमाल करो):\n" + l.joinToString("\n") { "- ${it.key} => ${it.value}" } + "\n" }}${if (facts.isEmpty()) "" else "उपयोगकर्ता के बारे में याद रखी बातें:\n" + facts.joinToString("\n") { "- $it" }}
""".trimIndent()
    }
}
