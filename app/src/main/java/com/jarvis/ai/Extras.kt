package com.jarvis.ai

import android.Manifest
import android.app.ActivityManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Extra assistant abilities: morning brief, weather, news, quiz, diary, expenses, SMS/WhatsApp drafts,
 * read clipboard aloud, phone info, backup and long-term summary. Nothing here touches system settings.
 */
object Extras {
    var quiz: StudyEntry? = null
    private var lastQuizSubject: String? = null

    /** Word match that also forgives small spelling slips for longer words. */
    /** Exact words that mean "play / open": they block the weather, news, quiz and brief shortcuts. */
    private val PLAY_WORDS = setOf(
        "चलाओ", "चलाइए", "चला", "बजाओ", "बजाइए", "बजा", "लगाओ", "play", "गाना", "गाने", "गीत", "song", "songs", "सॉन्ग", "music", "म्यूजिक", "संगीत",
        "gaana", "gana", "chalao", "bajao", "खोलो", "खोल", "open", "यूट्यूब", "youtube", "spotify", "स्पॉटिफाई"
    )

    internal fun hw(words: List<String>, vararg t: String): Boolean = words.any { w ->
        t.any { x -> w == x || (w.length >= 4 && x.length >= 4 && Fuzzy.close(w, x)) }
    }

    private fun rupee(v: Double): String = if (v == Math.floor(v)) "₹${v.toLong()}" else "₹" + String.format(Locale.US, "%.2f", v)

    /** "दोहराओ" / "फिर से बोलो": says the last answer again. */
    fun repeatCmd(words: List<String>, history: List<Msg>): Reply? {
        if (words.size > 4) return null
        if (!hw(words, "दोहराओ", "दोहराइए", "repeat", "दोबारा", "dohrao", "dobara") && !(words.size <= 3 && words.contains("फिर") && hw(words, "बोलो", "सुनाओ", "बताओ"))) return null
        val last = history.lastOrNull { it.role == "assistant" } ?: return Reply("सर, दोहराने के लिए अभी कुछ नहीं है।")
        return Reply(last.text.take(3500), forceSpeak = true)
    }

    fun isTranslate(words: List<String>): Boolean =
        words.size >= 2 && hw(words, "अनुवाद", "translate", "ट्रांसलेट", "tarjuma", "तर्जुमा", "translation", "ट्रांसलेशन")

    private fun battery(ctx: Context): Pair<Int, Boolean>? {
        val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (lvl < 0 || scale <= 0) return null
        val st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val chg = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        return Pair(lvl * 100 / scale, chg)
    }

    // ------------------------------------------------------------------ quiz
    private fun subjectOf(words: List<String>): String? = when {
        hw(words, "भौतिकी", "फिजिक्स", "फ़िज़िक्स", "फिज़िक्स", "physics", "phisics", "fizix", "भौतिक", "bhautiki") -> "phy"
        hw(words, "रसायन", "केमिस्ट्री", "chemistry", "kemistry", "रसायनशास्त्र", "rasayan") -> "chem"
        hw(words, "जीव", "बायोलॉजी", "biology", "बायोलोजी", "जीवविज्ञान", "bio", "baiyolaji") -> "bio"
        else -> null
    }

    private fun nextQuestion(subject: String?): Reply {
        val pool = Study.entries.filter { subject == null || it.subject == subject }.filter { it !== quiz }
        if (pool.isEmpty()) return Reply("सर, इस विषय में अभी सवाल नहीं हैं।")
        val en = pool.random()
        quiz = en
        lastQuizSubject = subject
        return Reply("सर, प्रश्न (${Study.subjectName(en.subject)}): \"${en.title}\" के बारे में मुख्य सूत्र या मुख्य बिंदु बताइए। न पता हो तो \"पता नहीं\" बोलिए, बंद करने के लिए \"रुको\"।")
    }

    /** Called first for every message: if a quiz question is waiting, the message is the answer. */
    suspend fun quizTurn(ctx: Context, original: String, n: String, words: List<String>): Reply? {
        pendingTurn(ctx, n)?.let { return it }
        val en = quiz ?: return null
        quiz = null
        if (hw(words, "रुको", "बंद", "stop", "छोड़ो", "exit", "cancel", "quit", "ruko", "band")) return Reply("ठीक है सर, क्विज़ बंद कर दिया।")
        val dunno = n.contains("पता नहीं") || n.contains("pata nahi") || n.contains("पता नही") || n.contains("skip") || n.contains("dont know") || n.contains("don t know")
        val head = "(${Study.subjectName(en.subject)}) ${en.title}\nसही उत्तर: ${en.body}"
        val tail = "\nअगला सवाल चाहिए तो बोलिए \"अगला\"।"
        if (dunno) return Reply(head + tail)
        val ai = Assistant.aiOnce(
            ctx,
            "तुम एक कक्षा 12 के शिक्षक हो। छात्र का उत्तर जाँचो। हिंदी में केवल 2 छोटे वाक्य लिखो: उत्तर सही, आंशिक या गलत है, और क्या छूटा। कोई सूची या markdown मत लगाओ।",
            "प्रश्न विषय: ${en.title}\nसही उत्तर: ${en.body}\nछात्र का उत्तर: $original"
        )
        if (ai != null) return Reply("$ai\n$head$tail")
        val bodyToks = Store.norm(en.body).split(" ").filter { it.length >= 3 }.distinct().take(40)
        val ansToks = n.split(" ").filter { it.length >= 3 }
        val note = if (bodyToks.size >= 3) {
            val hit = bodyToks.count { b -> ansToks.any { a -> a == b || Fuzzy.same(a, b) } }
            "आपके उत्तर में लगभग ${hit * 100 / bodyToks.size} प्रतिशत मुख्य शब्द मिले (मोटा अंदाज़ा, इंटरनेट के बिना)।\n"
        } else ""
        return Reply(note + head + tail)
    }

    // ------------------------------------------------------------------ main dispatcher
    suspend fun handle(ctx: Context, original: String, n: String, words: List<String>): Reply? {
        val st = Jarvis.store
        if (words.isEmpty()) return null

        // "मेरा शहर दिल्ली है"
        Regex("^(?:मेरा\\s+शहर|mera\\s+(?:shahar|sheher|city)|my\\s+city\\s+is)\\s+(.+?)(?:\\s+(?:है|hai))?$", RegexOption.IGNORE_CASE)
            .find(original.trim().trimEnd('।', '.'))?.let {
                val c = it.groupValues[1].trim()
                st.city = c
                st.addFact("उपयोगकर्ता का शहर $c है")
                return Reply("ठीक है सर, आपका शहर $c दर्ज कर लिया। अब मौसम बिना शहर बताए पूछ सकते हैं।")
            }

        backupCmd(ctx, n, words)?.let { return it }
        diaryCmd(original, n, words)?.let { return it }
        expenseCmd(original, n, words)?.let { return it }
        messageCmd(ctx, original, words)?.let { return it }
        summaryCmd(ctx, words)?.let { return it }

        // A command to play a song or open something is never a weather / news / quiz question,
        // even when the song name contains words like "बारिश" or "मौसम".
        val playOrOpen = words.any { it in PLAY_WORDS }

        // morning brief
        if (!playOrOpen && words.size <= 5 && (n.contains("good morning") || n.contains("गुड मॉर्निंग") || n.contains("गुड मॉर्निंग") ||
                    n.contains("सुप्रभात") || hw(words, "ब्रीफिंग", "briefing", "brief") || n.contains("दिन की शुरुआत") || n.contains("आज का दिन")))
            return brief(ctx)

        // weather
        val rainOnly = !hw(words, "मौसम", "weather", "तापमान", "temperature")
        val rainAsk = words.any { it in setOf("होगी", "होगा", "क्या", "आज", "कल", "today", "tomorrow", "rain", "रहेगी", "आएगी", "kya", "aaj", "kal") }
        if (!playOrOpen && words.size <= 9 && hw(words, "मौसम", "weather", "तापमान", "temperature", "बारिश", "बरसात") && (!rainOnly || rainAsk)) {
            val fill = setOf(
                "मौसम", "weather", "तापमान", "temperature", "बारिश", "बरसात", "का", "की", "के", "कैसा", "कैसी", "है", "हैं", "आज", "कल", "today", "tomorrow",
                "में", "in", "बताओ", "बताइए", "बता", "क्या", "कितना", "कितनी", "होगा", "होगी", "रहेगा", "रहेगी", "kya", "hai", "kaisa", "abhi", "अभी", "now",
                "what", "is", "the", "of", "how", "मुझे", "please", "जी", "ज़रा", "जरा", "देखो", "दो", "मे", "mein", "me", "सुनाओ", "होगा", "रहने"
            )
            val leftover = words.filter { it !in fill }
            // more than three unknown words is not a city name: it is some other sentence, so do not guess
            val city = if (leftover.size > 3) null else leftover.joinToString(" ").ifBlank { st.city }
            if (city != null) {
                if (city.isBlank()) return Reply("सर, किस शहर का मौसम बताऊँ? एक बार बोल दीजिए \"मेरा शहर दिल्ली है\", फिर हर बार नहीं पूछूँगा।")
                if (!Jarvis.voice.online()) return Reply("सर, मौसम के लिए इंटरनेट चाहिए। अभी नेट बंद है।")
                val tomorrow = hw(words, "कल", "tomorrow")
                return Reply(Online.weather(city, tomorrow))
            }
        }

        // news
        if (!playOrOpen && words.size <= 8 && hw(words, "खबर", "खबरें", "ख़बर", "ख़बरें", "समाचार", "न्यूज़", "न्यूज", "news", "सुर्खियाँ", "सुर्खियां", "headlines")) {
            val fill = setOf(
                "खबर", "खबरें", "ख़बर", "ख़बरें", "समाचार", "न्यूज़", "न्यूज", "news", "सुर्खियाँ", "सुर्खियां", "headlines", "सुनाओ", "बताओ", "बताइए", "आज", "की", "का",
                "के", "ताज़ा", "ताजा", "latest", "top", "पढ़ो", "दो", "क्या", "है", "हैं", "में", "about", "बारे", "मुझे", "please", "सुनाइए", "kya", "hai", "sunao", "ki", "ka", "ke"
            )
            val topic = words.filter { it !in fill }.joinToString(" ")
            if (!Jarvis.voice.online()) return Reply("सर, खबरों के लिए इंटरनेट चाहिए। अभी नेट बंद है।")
            return Reply(Online.news(topic), forceSpeak = false)
        }

        // quiz / formula of the day
        if (n.contains("आज का फॉर्मूला") || n.contains("आज का फार्मूला") || n.contains("formula of the day") || n.contains("आज का सूत्र")) {
            val pool = Study.entries
            val day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
            val en = pool[(day * 7) % pool.size]
            return Reply("सर, आज का विषय: (${Study.subjectName(en.subject)}) ${en.title}\n${en.body}")
        }
        val askWords = hw(words, "सवाल", "प्रश्न", "question", "sawal", "prashn")
        val doWords = hw(words, "पूछो", "पूछिए", "puchho", "ask", "दो", "लो", "करो", "शुरू")
        if (!playOrOpen && words.size <= 8 && (hw(words, "क्विज़", "क्विज", "quiz", "quiz", "टेस्ट") || (askWords && doWords)) && !n.contains("क्या है")) {
            return nextQuestion(subjectOf(words))
        }
        if (words.size <= 3 && hw(words, "अगला", "next", "agla") && lastQuizSubject != null || (words.size <= 3 && n == "अगला")) {
            return nextQuestion(lastQuizSubject)
        }

        // read clipboard aloud
        val readW = hw(words, "पढ़ो", "पढ़", "पढ़कर", "सुनाओ", "सुनाइए", "padho", "sunao", "read")
        val clipW = hw(words, "क्लिपबोर्ड", "clipboard", "कॉपी", "copy", "copied", "कापी")
        if (!playOrOpen && words.size <= 6 && readW && clipW) {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val t = try {
                cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
            } catch (e: Exception) { "" }
            return if (t.isEmpty()) Reply("सर, क्लिपबोर्ड खाली है। पहले कोई लेख कॉपी कीजिए।")
            else Reply(t.take(3500), forceSpeak = true)
        }

        // phone info
        val infoW = hw(words, "कितना", "कितनी", "कितने", "खाली", "बचा", "बची", "free", "जानकारी", "info", "स्टेटस", "status", "स्थिति", "हाल", "usage")
        if (words.size <= 7 && !hw(words, "करो", "लगाओ") &&
            ((hw(words, "स्टोरेज", "storage", "रैम", "ram") && infoW) ||
                    (hw(words, "फोन", "phone", "फ़ोन") && infoW))) return phoneInfo(ctx)

        return null
    }

    // ------------------------------------------------------------------ brief
    private suspend fun brief(ctx: Context): Reply {
        val st = Jarvis.store
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val hello = when (h) { in 4..11 -> "सुप्रभात सर।"; in 12..16 -> "नमस्कार सर।"; in 17..20 -> "शुभ संध्या सर।"; else -> "नमस्ते सर।" }
        val sb = StringBuilder(hello).append(' ').append(Assistant.dateText().removePrefix("सर, "))
        battery(ctx)?.let { sb.append(" बैटरी ${it.first} प्रतिशत").append(if (it.second) " है और चार्ज हो रही है।" else " है।") }
        val pend = st.tasks().filter { !it.done }
        if (pend.isNotEmpty()) sb.append(" आपके ${pend.size} टास्क बाकी हैं: ").append(pend.take(3).joinToString("। ") { it.text }).append("।")
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val spent = st.expenses().filter { SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(it.ts)) == today }.sumOf { it.amount }
        if (spent > 0) sb.append(" आज अब तक ${rupee(spent)} खर्च हुआ है।")
        if (st.city.isNotBlank() && Jarvis.voice.online()) sb.append("\n").append(Online.weather(st.city, false).removePrefix("सर, "))
        return Reply(sb.toString())
    }

    // ------------------------------------------------------------------ diary
    private val diaryWriteRe = Regex(
        "(?:डायरी|diary|dairy|dayri|dayari)\\s*(?:में|me|mein|mai)?\\s*(?:लिखो|लिखना|लिख\\s*दो|लिख|likho|likh\\s*do|likh|add\\s*karo|add|नोट\\s*करो|note\\s*karo|जोड़ो|jodo)\\s*[:,\\-]?\\s*(?:कि|ki|that)?\\s*(.+)",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val diaryColonRe = Regex("(?:आज\\s*की\\s*)?(?:डायरी|diary)\\s*[:：]\\s*(.+)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private fun diaryCmd(original: String, n: String, words: List<String>): Reply? {
        if (!hw(words, "डायरी", "diary", "dairy", "dayri", "dayari")) return null
        val st = Jarvis.store
        val o = original.trim()
        (diaryWriteRe.find(o) ?: diaryColonRe.find(o))?.let {
            val t = it.groupValues[1].trim()
            if (t.isNotEmpty()) { st.addDiary(t); return Reply("ठीक है सर, डायरी में लिख लिया।") }
        }
        if (words.size <= 6 && hw(words, "हटाओ", "साफ़", "साफ", "clear", "delete", "मिटाओ") && hw(words, "सारी", "पूरी", "सब", "all", "सारा", "पूरा"))
            { st.clearDiary(); return Reply("सर, पूरी डायरी साफ़ कर दी।") }
        if (words.size <= 7 && hw(words, "पढ़ो", "सुनाओ", "दिखाओ", "बताओ", "read", "show", "padho", "sunao", "लिखा")) {
            val l = st.diary().takeLast(5)
            if (l.isEmpty()) return Reply("सर, डायरी अभी खाली है।")
            val f = SimpleDateFormat("d MMM, HH:mm", Locale("hi", "IN"))
            return Reply("सर, डायरी की आखिरी प्रविष्टियाँ:\n" + l.joinToString("\n") { "${f.format(Date(it.ts))}: ${it.text}" })
        }
        return Reply("सर, डायरी में लिखने के लिए बोलिए \"डायरी में लिखो ...\"। पढ़ने के लिए \"डायरी पढ़ो\"।")
    }

    // ------------------------------------------------------------------ expenses
    private val numRe = Regex("\\d+(?:\\.\\d+)?")
    private val spendFill = setOf(
        "रुपये", "रुपए", "रुपया", "rs", "rupees", "rupee", "rupaye", "₹", "खर्च", "खर्चा", "खर्चे", "kharch", "spent", "expense", "किए", "किया", "हुए", "हुआ", "हुई",
        "आज", "पर", "में", "का", "के", "की", "लिए", "ka", "ke", "ko", "on", "for", "add", "नोट", "करो", "लिखो", "जोड़ो", "दर्ज", "कर", "दो", "मैंने", "maine", "today", "को", "से"
    )

    private fun expenseCmd(original: String, n: String, words: List<String>): Reply? {
        if (!hw(words, "खर्च", "खर्चा", "खर्चे", "kharch", "kharcha", "spent", "expense", "expenses")) return null
        val st = Jarvis.store
        val queryW = hw(words, "कुल", "total", "कितना", "कितने", "कितनी", "सूची", "list", "दिखाओ", "बताओ", "हिसाब", "report", "summary", "सुनाओ")
        val del = hw(words, "हटाओ", "delete", "remove", "मिटाओ")
        if (del && hw(words, "आखिरी", "last", "पिछला", "अंतिम")) {
            val e = st.delLastExpense() ?: return Reply("सर, कोई खर्च दर्ज नहीं है।")
            return Reply("ठीक है सर, आखिरी खर्च ${rupee(e.amount)} (${e.note.ifBlank { "अन्य" }}) हटा दिया।")
        }
        if ((del || hw(words, "साफ़", "साफ", "clear", "reset")) && hw(words, "सारा", "सब", "all", "पूरा", "साफ़", "साफ", "clear", "reset")) {
            st.clearExpenses(); return Reply("सर, सारा खर्च का हिसाब साफ़ कर दिया।")
        }
        val m = numRe.find(original)
        if (m != null && !queryW && !del) {
            val amt = m.value.toDoubleOrNull() ?: return null
            if (amt <= 0) return null
            val note = original.replace(m.value, " ").split(Regex("\\s+"))
                .map { it.trim(',', '.', '?', '!', '।', ':', '-') }
                .filter { it.isNotEmpty() && it.lowercase() !in spendFill }
                .joinToString(" ").ifBlank { "अन्य" }
            st.addExpense(amt, note)
            return Reply("ठीक है सर, ${rupee(amt)} खर्च दर्ज किया: $note।")
        }
        val all = st.expenses()
        if (all.isEmpty()) return Reply("सर, अभी कोई खर्च दर्ज नहीं है। बोलिए \"200 रुपये चाय पर खर्च\"।")
        val dayF = SimpleDateFormat("yyyyMMdd", Locale.US)
        val monF = SimpleDateFormat("yyyyMM", Locale.US)
        val now = Date()
        val today = all.filter { dayF.format(Date(it.ts)) == dayF.format(now) }.sumOf { it.amount }
        val month = all.filter { monF.format(Date(it.ts)) == monF.format(now) }.sumOf { it.amount }
        val last = all.takeLast(3).reversed().joinToString("; ") { "${rupee(it.amount)} ${it.note}" }
        return Reply("सर, आज का खर्च ${rupee(today)}, इस महीने का ${rupee(month)} है। कुल ${all.size} प्रविष्टियाँ। हाल की: $last।")
    }

    // ------------------------------------------------------------------ SMS / WhatsApp
    private val msgWords = setOf("message", "messege", "msg", "mesage", "मैसेज", "मेसेज", "sms", "एसएमएस", "संदेश", "text", "टेक्स्ट")
    private val waWords = setOf("whatsapp", "watsapp", "व्हाट्सएप", "वाट्सएप", "व्हाट्सऐप", "whatsap", "वॉट्सएप", "व्हॉट्सएप", "वाट्सऐप", "whats")
    private val sendVerbs = setOf("भेजो", "bhejo", "भेज", "bhej", "करो", "karo", "कर", "kar", "दो", "do", "दे", "de", "लिखो", "likho", "send", "कीजिए", "भेजिए", "bhejiye", "भेजना", "करना", "दीजिए", "dijiye", "भेजें")
    private val leadVerbs = setOf("भेजो", "bhejo", "करो", "karo", "लिखो", "likho", "send", "भेजें")
    private val appFill = setOf("पे", "पर", "pe", "par", "on", "via", "से", "se", "में", "me", "mein")
    private val marker = setOf("कि", "ki", "that")

    /** pending "send this?" question for a loosely matched contact */
    private var pendingMsg: Triple<Contacts.C, String, Boolean>? = null

    private fun waPackage(ctx: Context): String? =
        listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { ctx.packageManager.getLaunchIntentForPackage(it) != null }

    private fun prepared(ctx: Context, shown: String, number: String, body: String, isWa: Boolean): Reply {
        if (!isWa) {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))).putExtra("sms_body", body)
            return Reply("सर, $shown के लिए संदेश तैयार है। भेजने का बटन आपको दबाना होगा।", i, "संदेश")
        }
        var num = number.filter { it.isDigit() }
        if (num.length == 10) num = "91$num"
        val url = "https://wa.me/$num" + if (body.isNotEmpty()) "?text=" + Uri.encode(body) else ""
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        val pkg = waPackage(ctx)
        if (pkg != null) i.setPackage(pkg)
        return Reply("सर, $shown के लिए WhatsApp संदेश तैयार है। भेजने का हरा बटन आपको दबाना होगा।", i, "WhatsApp")
    }

    private fun pendingTurn(ctx: Context, n: String): Reply? {
        val p = pendingMsg ?: return null
        pendingMsg = null
        if (listOf("हाँ", "हां", "हा", "yes", "ok", "ओके", "ठीक है", "भेजो", "जी", "कर दो").any { n == it || n.startsWith("$it ") })
            return prepared(ctx, p.first.name, p.first.number, p.second, p.third)
        if (listOf("नहीं", "ना", "no", "रुको", "रहने दो", "cancel", "छोड़ो", "मत").any { n == it || n.startsWith("$it ") })
            return Reply("ठीक है सर, संदेश रद्द कर दिया।")
        return null
    }

    private fun messageCmd(ctx: Context, original: String, words: List<String>): Reply? {
        val toks = original.trim().trimEnd('।', '.', '?', '!').split(Regex("\\s+")).filter { it.isNotEmpty() }
        val low = toks.map { it.lowercase().trim(',', '.', ':', '"') }
        val isWa = low.any { it in waWords }
        if (!isWa && low.none { it in msgWords }) return null
        if (hw(words, "पढ़ो", "सुनाओ", "दिखाओ", "आया", "आए", "inbox", "read", "खोलो", "open") && !hw(words, "भेजो", "bhejo", "करो")) return null
        if (isWa && hw(words, "ऑटो", "auto", "एक्सेसिबिलिटी", "accessibility", "सेटअप", "setup"))
            return Reply("सर, अपने-आप भेजने वाली सुविधा मैंने हटा दी है, क्योंकि Google Play Protect ऐसे ऐप को ब्लॉक कर देता है। अब संदेश तैयार होकर WhatsApp में खुलता है और भेजने का बटन आपको दबाना होता है।")

        var name: String? = null
        var body = ""
        val sep = low.indexOfFirst { it == "को" || it == "ko" }
        if (sep > 0) {
            val skipLead = waWords + msgWords + leadVerbs + appFill
            name = toks.subList(0, sep).filterIndexed { i, _ -> low[i] !in skipLead }.joinToString(" ").trim()
            var rest = toks.subList(sep + 1, toks.size)
            var rl = low.subList(sep + 1, low.size)
            var k = 0
            while (k < rest.size && (rl[k] in waWords || rl[k] in msgWords || rl[k] in appFill)) k++
            rest = rest.drop(k); rl = rl.drop(k)
            val m = rl.indexOfFirst { it in marker }
            if (m in 0..2 && rest.size > m + 1) {
                body = rest.drop(m + 1).joinToString(" ")
            } else {
                var s = 0
                while (s < rest.size && rl[s] in leadVerbs) s++
                var e = rest.size
                while (e > s && (rl[e - 1] in sendVerbs || rl[e - 1] in waWords || rl[e - 1] in msgWords || rl[e - 1] in appFill)) e--
                body = rest.subList(s, e).joinToString(" ")
            }
        } else {
            msgRe2.find(original.trim())?.let { name = it.groupValues[1].trim(); body = it.groupValues[2].trim() }
        }
        body = body.trim().trim('"', '“', '”')
        val nm = name?.trim().orEmpty()
        if (nm.isEmpty() || nm.split(" ").size > 3) return null

        val perm = Manifest.permission.READ_CONTACTS
        val digits = nm.filter { it.isDigit() || it == '+' }
        if (digits.length >= 7) return prepared(ctx, digits, digits, body, isWa)
        if (ContextCompat.checkSelfPermission(ctx, perm) != PackageManager.PERMISSION_GRANTED)
            return Reply("सर, नाम से संदेश भेजने के लिए मुझे संपर्कों की अनुमति चाहिए। अगली स्क्रीन पर अनुमति दीजिए।", perms = arrayOf(perm))
        val f = Contacts.find(ctx, nm)
        if (f.matches.isEmpty()) return Reply("सर, मुझे \"$nm\" नाम का कोई संपर्क नहीं मिला।")
        if (f.matches.size > 1) return Reply("सर, कई संपर्क मिले: " + f.matches.take(4).joinToString(", ") { it.name } + "। पूरा नाम बोलिए।")
        val c = f.matches[0]
        return prepared(ctx, c.name, c.number, body, isWa)
    }

    private val msgRe2 = Regex(
        "^(?:send\\s+)?(?:message|msg|sms|text|whatsapp)\\s+(?:to\\s+)?(\\S+)\\s*(?:that|:)?\\s*(.*)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    // ------------------------------------------------------------------ phone info
    private fun phoneInfo(ctx: Context): Reply {
        val gb = 1024.0 * 1024.0 * 1024.0
        val sb = StringBuilder("सर, फ़ोन: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}।")
        try {
            val s = StatFs(Environment.getDataDirectory().path)
            sb.append(String.format(Locale.US, " स्टोरेज: %.1f GB खाली, कुल %.1f GB।", s.availableBytes / gb, s.totalBytes / gb))
        } catch (e: Exception) {
        }
        try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            sb.append(String.format(Locale.US, " RAM: %.1f GB खाली, कुल %.1f GB।", mi.availMem / gb, mi.totalMem / gb))
        } catch (e: Exception) {
        }
        battery(ctx)?.let { sb.append(" बैटरी ${it.first} प्रतिशत").append(if (it.second) ", चार्ज हो रही है।" else "।") }
        return Reply(sb.toString())
    }

    // ------------------------------------------------------------------ backup / restore
    private fun backupCmd(ctx: Context, n: String, words: List<String>): Reply? {
        if (words.size > 7 || !hw(words, "बैकअप", "backup", "बैक")) return null
        if (hw(words, "बहाल", "रिस्टोर", "restore", "वापस", "import")) {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val t = try {
                cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
            } catch (e: Exception) { "" }
            return if (Jarvis.store.importJson(t)) Reply("सर, बैकअप बहाल हो गया। याददाश्त, टास्क, डायरी और खर्च वापस आ गए।")
            else Reply("सर, क्लिपबोर्ड में JARVIS का बैकअप नहीं मिला। बैकअप संदेश पूरा कॉपी कीजिए, फिर बोलिए \"बैकअप बहाल करो\"।")
        }
        val i = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "JARVIS बैकअप")
            .putExtra(Intent.EXTRA_TEXT, Jarvis.store.exportJson())
        return Reply("सर, बैकअप तैयार है। इसे Drive, WhatsApp या Notes में अपने-आप को भेज दीजिए। सुरक्षा के लिए इसमें API Key शामिल नहीं है।",
            Intent.createChooser(i, "बैकअप कहाँ भेजें"), "बैकअप")
    }

    // ------------------------------------------------------------------ long-term summary
    suspend fun updateSummary(ctx: Context): String? {
        val st = Jarvis.store
        val msgs = Jarvis.messages.value.filter { it.text != GREETING }.takeLast(40)
        if (msgs.size < 4) return null
        val convo = msgs.joinToString("\n") { (if (it.role == "user") "उपयोगकर्ता: " else "JARVIS: ") + it.text.take(300) }
        val out = Assistant.aiOnce(
            ctx,
            "तुम बातचीत का सारांश बनाने वाले हो। केवल हिंदी में अधिकतम 6 छोटे बिंदु लिखो: उपयोगकर्ता की पसंद, लक्ष्य, पढ़ाई या परीक्षा, चल रहे काम और अधूरे काम। कोई अनुमान या झूठी बात मत जोड़ो।",
            "पुराना सारांश:\n${st.summary.ifBlank { "(कोई नहीं)" }}\n\nनई बातचीत:\n$convo\n\nनया संयुक्त सारांश लिखो।"
        ) ?: return null
        st.summary = out.take(1200)
        return st.summary
    }

    private suspend fun summaryCmd(ctx: Context, words: List<String>): Reply? {
        if (words.size > 7 || !hw(words, "सारांश", "summary")) return null
        if (!hw(words, "बातचीत", "याददाश्त", "याद", "memory", "conversation", "चैट", "chat", "मेरा", "मेरे")) return null
        if (hw(words, "बनाओ", "अपडेट", "update", "तैयार", "बना", "नया")) {
            val s = updateSummary(ctx) ?: return Reply("सर, सारांश बनाने के लिए इंटरनेट, AI Key और थोड़ी बातचीत चाहिए।")
            return Reply("सर, सारांश अपडेट हो गया:\n$s")
        }
        val s = Jarvis.store.summary
        return if (s.isBlank()) Reply("सर, अभी कोई सारांश नहीं है। बातचीत बढ़ने पर मैं अपने-आप बना लूँगा, या बोलिए \"बातचीत का सारांश बनाओ\"।")
        else Reply("सर, मुझे आपके बारे में यह याद है:\n$s")
    }
}
