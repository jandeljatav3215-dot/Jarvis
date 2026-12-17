package com.jarvis.ai

import android.content.Intent
import android.provider.AlarmClock
import java.util.Calendar

/** Everyday abilities that work offline: tasks/notes, alarms, maths, number patterns, basic facts, small talk. */
object Skills {
    fun handle(raw: String, n: String, words: List<String>): Reply? {
        taskCmd(raw, n, words)?.let { return it }
        alarmCmd(raw, n)?.let { return it }
        mathCmd(raw, n, words)?.let { return it }
        seriesCmd(raw)?.let { return it }
        smallTalk(n)?.let { return Reply(it) }
        return null
    }

    /** Study material and basic facts. Runs AFTER commands so "open whatsapp" can never become a physics answer. */
    fun knowledge(n: String, fuzzy: Boolean): String? = Study.lookup(n, fuzzy) ?: kb(n, fuzzy)

    fun pendingNote(): String {
        val p = Jarvis.store.tasks().filter { !it.done }
        if (p.isEmpty()) return ""
        return " आपके ${p.size} टास्क बाकी हैं: " + p.take(5).joinToString("। ") { it.text }
    }

    // ---------------- time parsing ----------------
    private val clockRe = Regex(
        "(?:(सुबह|सवेरे|दोपहर|शाम|रात|morning|afternoon|evening|night)\\s*(?:के\\s*)?)?(\\d{1,2})(?:[:.](\\d{2}))?\\s*(बजे|बजकर|baje|am|pm)",
        RegexOption.IGNORE_CASE
    )
    private val clock2Re = Regex("(\\d{1,2}):(\\d{2})")
    private val relRe = Regex("(\\d+)\\s*(मिनट|घंटे|घंटा|minutes?|mins?|hours?)\\s*(?:में|बाद|later)", RegexOption.IGNORE_CASE)

    private fun parseClock(raw: String): Pair<Int, Int>? {
        val s = raw.lowercase()
        var h: Int; val min: Int; val per: String; val suf: String
        val m = clockRe.find(s)
        if (m != null) {
            per = m.groupValues[1]; h = m.groupValues[2].toInt()
            min = m.groupValues[3].toIntOrNull() ?: 0; suf = m.groupValues[4]
        } else {
            val m2 = clock2Re.find(s) ?: return null
            h = m2.groupValues[1].toInt(); min = m2.groupValues[2].toInt(); per = ""; suf = ""
        }
        if (h > 23 || min > 59) return null
        val night = per == "रात" || per == "night"
        val pm = suf == "pm" || night || per in listOf("शाम", "evening", "दोपहर", "afternoon")
        if (pm && h < 12 && !(night && h <= 5)) h += 12
        if (night && h == 12) h = 0
        if (!pm && h == 12 && (per in listOf("सुबह", "सवेरे", "morning") || suf == "am")) h = 0
        return h to min
    }

    private fun relSeconds(raw: String): Int? {
        val m = relRe.find(raw.lowercase()) ?: return null
        val v = m.groupValues[1].toInt()
        return if (m.groupValues[2].startsWith("min") || m.groupValues[2] == "मिनट") v * 60 else v * 3600
    }

    private fun fmt(h: Int, m: Int) = "%02d:%02d".format(h, m)

    private fun alarmIntent(h: Int, m: Int, label: String) = Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
        .putExtra(AlarmClock.EXTRA_MESSAGE, label)

    private fun timerIntent(secs: Int, label: String) = Intent(AlarmClock.ACTION_SET_TIMER)
        .putExtra(AlarmClock.EXTRA_LENGTH, secs).putExtra(AlarmClock.EXTRA_MESSAGE, label)

    // ---------------- alarms ----------------
    private fun alarmCmd(raw: String, n: String): Reply? {
        if (!(n.contains("अलार्म") || n.contains("alarm"))) return null
        if (listOf("बंद", "हटा", "मिटा", "cancel", "delete", "दिखा", "कौन से").any { n.contains(it) })
            return Reply("सर, अलार्म की सूची खोल रहा हूँ। उन्हें आप वहीं बंद या हटा सकते हैं।", Intent(AlarmClock.ACTION_SHOW_ALARMS), "अलार्म")
        parseClock(raw)?.let { (h, m) ->
            return Reply("ठीक है सर, ${fmt(h, m)} का अलार्म लगा रहा हूँ।", alarmIntent(h, m, "JARVIS"), "अलार्म")
        }
        relSeconds(raw)?.let { s ->
            val c = Calendar.getInstance().apply { add(Calendar.SECOND, s) }
            val h = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
            return Reply("ठीक है सर, ${fmt(h, m)} का अलार्म लगा रहा हूँ।", alarmIntent(h, m, "JARVIS"), "अलार्म")
        }
        return Reply("सर, किस समय का अलार्म लगाऊँ? जैसे \"सुबह 6 बजे का अलार्म लगाओ\"।")
    }

    // ---------------- tasks & notes ----------------
    private val opts = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val addRe = Regex(
        "^(?:नोट करो|नोट कर लो|नोट कर दो|note this|note|टास्क जोड़ो|टास्क जोड़ दो|टास्क जोड़|add task|task|मुझे याद दिलाओ|याद दिलाओ|याद दिलाना|remind me to|remind me|काम जोड़ो|काम जोड़ दो|नया काम|add work)\\s*[:\\-]?\\s*(?:कि|की|that|to)?\\s*(.+)$", opts)
    private val suffixRe = Regex("^(?:मुझे\\s+)?(.+?)\\s+(?:नोट करो|नोट कर लो|याद दिलाना|याद दिलाओ|याद दिला देना)$", opts)
    private val wakeWords = listOf("उठना है", "जागना है", "जगना है", "उठा देना", "जगा देना", "wake me", "जाना है")

    private fun taskCmd(raw: String, n: String, words: List<String>): Reply? {
        val st = Jarvis.store
        val r = raw.trim()

        val hasNum = n.any { it.isDigit() }
        val kaam = n.contains("काम") || n.contains("टास्क") || n.contains("task")
        val askStatus = n.contains("रिपोर्ट") || n.contains("report") || n.contains("हिसाब") || n.contains("कितने काम") || n.contains("क्या क्या हो") ||
            (n.contains("कौन") && listOf("बाकी", "हो गए", "हुए", "पूरे", "बचे").any { n.contains(it) }) || n.contains("क्या काम हुआ") || n.contains("काम बाकी")
        if (kaam && askStatus && !hasNum && words.size <= 10) {
            val t = st.tasks()
            if (t.isEmpty()) return Reply("सर, अभी कोई काम दर्ज नहीं है। बोलिए \"काम जोड़ो\" और काम का नाम।", forceSpeak = true)
            val done = t.filter { it.done }.map { it.text }
            val left = t.filter { !it.done }.map { it.text }
            val sb = StringBuilder("सर, कुल ${t.size} काम हैं। ${done.size} पूरे हुए, ${left.size} बाकी हैं।")
            if (done.isNotEmpty()) sb.append(" पूरे हुए: ").append(done.joinToString(", ")).append("।")
            if (left.isNotEmpty()) sb.append(" बाकी: ").append(left.joinToString(", ")).append("।")
            else sb.append(" सारे काम पूरे हैं, बहुत बढ़िया।")
            return Reply(sb.toString(), forceSpeak = true)
        }
        // "बिजली का बिल भरना हो गया" -> marks the matching pending task as done
        if (!hasNum && words.size in 2..9 && (n.contains("हो गया") || n.contains("कर लिया") || n.contains("पूरा हुआ") || n.contains("हो चुका"))) {
            val qt = words.filter { it.length >= 3 && it !in setOf("हो", "गया", "कर", "लिया", "पूरा", "हुआ", "चुका", "काम", "मेरा", "मैंने", "टास्क") }
            if (qt.isNotEmpty()) {
                val tasks = st.tasks()
                val hit = tasks.withIndex().filter { (_, x) -> !x.done && Store.norm(x.text).split(" ").any { w -> w.length >= 3 && qt.any { q -> q == w || Fuzzy.close(q, w) } } }
                if (hit.size == 1) {
                    st.setDone(hit[0].index)
                    return Reply("बहुत बढ़िया सर, \"${hit[0].value.text}\" पूरा हो गया, यह दर्ज कर लिया।" + Skills.pendingNote())
                }
            }
        }
        if (listOf("मेरे टास्क", "टास्क बताओ", "टास्क दिखाओ", "टास्क की सूची", "my tasks", "क्या टास्क", "मेरे नोट", "नोट्स दिखाओ", "क्या काम बाकी", "कौन से टास्क").any { n.contains(it) }) {
            val t = st.tasks()
            if (t.isEmpty()) return Reply("सर, अभी कोई टास्क नहीं है।")
            return Reply("सर, आपके टास्क: " + t.mapIndexed { i, x -> "${i + 1}) ${x.text}${if (x.done) " (पूरा)" else ""}" }.joinToString("। "))
        }
        Regex("(?:टास्क|task|काम)\\s*(\\d+)\\s*(?:पूरा|हो गया|हुआ|done|complete)").find(n)?.let {
            val i = it.groupValues[1].toInt() - 1
            return if (st.setDone(i)) Reply("बहुत बढ़िया सर, टास्क ${i + 1} पूरा हो गया।" + Skills.pendingNote()) else Reply("सर, इस नंबर का टास्क नहीं मिला।")
        }
        Regex("(?:टास्क|task)\\s*(\\d+)\\s*(?:हटाओ|मिटाओ|delete|remove)").find(n)?.let {
            val i = it.groupValues[1].toInt() - 1
            return if (st.delTask(i)) Reply("ठीक है सर, टास्क हटा दिया।") else Reply("सर, इस नंबर का टास्क नहीं मिला।")
        }
        if (n.contains("सारे टास्क") && listOf("हटा", "मिटा", "clear").any { n.contains(it) }) {
            st.clearTasks(); return Reply("ठीक है सर, सारे टास्क हटा दिए।")
        }

        var text: String? = (addRe.find(r) ?: suffixRe.find(r))?.groupValues?.get(1)?.trim()
        var auto = false
        if (text == null && words.size <= 12 && !n.contains("अलार्म") && wakeWords.any { raw.contains(it) } && parseClock(raw) != null) {
            text = raw.trim(); auto = true
        }
        if (text.isNullOrBlank()) return null

        st.addTask(text)
        val no = st.tasks().size
        val clock = parseClock(text)
        val rel = relSeconds(text)
        if (rel != null) {
            return Reply("नोट कर लिया सर (टास्क $no)। ${rel / 60} मिनट का टाइमर भी लगा रहा हूँ।", timerIntent(rel, text.take(40)), "टाइमर")
        }
        if (clock != null) {
            val now = Calendar.getInstance()
            val later = clock.first * 60 + clock.second > now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            if (text.contains("कल") && later) {
                return Reply("नोट कर लिया सर (टास्क $no)। \"कल\" का अलार्म सीधे तय नहीं हो पाता, इसलिए कल ऐप खोलते ही मैं याद दिलाऊँगा।")
            }
            return Reply((if (auto) "समझ गया सर। " else "") + "टास्क $no नोट कर लिया और ${fmt(clock.first, clock.second)} का अलार्म लगा रहा हूँ।",
                alarmIntent(clock.first, clock.second, text.take(40)), "अलार्म")
        }
        return Reply("नोट कर लिया सर, यह टास्क $no है।")
    }

    // ---------------- maths ----------------
    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] == ' ') i++ }
        fun parse(): Double { val v = expr(); ws(); if (i != s.length) throw IllegalArgumentException(); return v }
        fun expr(): Double {
            var v = term()
            while (true) {
                ws()
                if (i < s.length && (s[i] == '+' || s[i] == '-')) { val op = s[i++]; val r = term(); v = if (op == '+') v + r else v - r } else return v
            }
        }
        fun term(): Double {
            var v = pow()
            while (true) {
                ws()
                if (i < s.length && (s[i] == '*' || s[i] == '/')) {
                    val op = s[i++]; val r = pow()
                    if (op == '/') { if (r == 0.0) throw ArithmeticException(); v /= r } else v *= r
                } else return v
            }
        }
        fun pow(): Double { val b = unary(); ws(); if (i < s.length && s[i] == '^') { i++; return Math.pow(b, pow()) }; return b }
        fun unary(): Double {
            ws()
            if (i < s.length && s[i] == '-') { i++; return -unary() }
            if (i < s.length && s[i] == '+') { i++; return unary() }
            return atom()
        }
        fun atom(): Double {
            ws()
            if (i < s.length && s[i] == '(') {
                i++; val v = expr(); ws()
                if (i < s.length && s[i] == ')') i++ else throw IllegalArgumentException()
                return v
            }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (st == i) throw IllegalArgumentException()
            return s.substring(st, i).toDouble()
        }
    }

    private fun fmtNum(d: Double): String {
        if (d.isNaN() || d.isInfinite()) return "अपरिभाषित"
        val r = Math.round(d * 10000.0) / 10000.0
        return if (r == Math.floor(r) && Math.abs(r) < 1e15) r.toLong().toString() else r.toString()
    }

    private fun mathCmd(raw: String, n: String, words: List<String>): Reply? {
        val s = raw.lowercase().replace(",", "")
        if (!s.any { it.isDigit() } || words.size > 14 || n.contains("बजे")) return null
        val N = "(\\d+(?:\\.\\d+)?)"
        fun ans(d: Double) = Reply("सर, उत्तर ${fmtNum(d)} है।")
        try {
            Regex("$N\\s*(?:%|प्रतिशत|percent)\\s*(?:of|का)\\s*$N").find(s)?.let { return ans(it.groupValues[1].toDouble() * it.groupValues[2].toDouble() / 100) }
            Regex("$N\\s*का\\s*$N\\s*(?:%|प्रतिशत|percent)").find(s)?.let { return ans(it.groupValues[1].toDouble() * it.groupValues[2].toDouble() / 100) }
            Regex("(?:वर्गमूल|square root|√)\\s*(?:of|का)?\\s*$N").find(s)?.let { return ans(Math.sqrt(it.groupValues[1].toDouble())) }
            Regex("$N\\s*का\\s*(?:वर्गमूल|square root)").find(s)?.let { return ans(Math.sqrt(it.groupValues[1].toDouble())) }
            Regex("$N\\s*का\\s*(वर्ग|घन)").find(s)?.let {
                val a = it.groupValues[1].toDouble()
                return ans(if (it.groupValues[2] == "वर्ग") a * a else a * a * a)
            }
            Regex("$N\\s*में\\s*(?:से\\s*)?$N\\s*(जोड़ो|जोड़|जोड़ना|घटाओ|घटा|घटाना)").find(s)?.let {
                val a = it.groupValues[1].toDouble(); val b = it.groupValues[2].toDouble()
                return ans(if (it.groupValues[3].startsWith("जोड़")) a + b else a - b)
            }
            Regex("$N\\s*को\\s*$N\\s*से\\s*(गुणा|भाग)").find(s)?.let {
                val a = it.groupValues[1].toDouble(); val b = it.groupValues[2].toDouble()
                if (it.groupValues[3] == "भाग" && b == 0.0) throw ArithmeticException()
                return ans(if (it.groupValues[3] == "गुणा") a * b else a / b)
            }
            var e = s
            listOf("multiplied by" to "*", "divided by" to "/", "गुणा" to "*", "×" to "*", "times" to "*", "बटा" to "/", "भाग" to "/", "÷" to "/",
                "plus" to "+", "प्लस" to "+", "जोड़" to "+", "minus" to "-", "माइनस" to "-", "घटा" to "-").forEach { e = e.replace(it.first, it.second) }
            e = Regex("(?<=\\d)\\s*x\\s*(?=\\d)").replace(e, "*")
            val cleaned = e.filter { it.isDigit() || it in ".+-*/()^ " }.trim()
            if (!Regex("^[\\d\\s.+\\-*/()^]+$").matches(cleaned)) return null
            if (!Regex("\\d\\s*[+\\-*/^]\\s*[\\d(]").containsMatchIn(cleaned)) return null
            return ans(P(cleaned).parse())
        } catch (e: ArithmeticException) {
            return Reply("सर, शून्य से भाग संभव नहीं है।")
        } catch (e: Exception) {
            return null
        }
    }

    // ---------------- number patterns ----------------
    private fun seriesCmd(raw: String): Reply? {
        val nums = Regex("-?\\d+(?:\\.\\d+)?").findAll(raw).map { it.value.toDouble() }.toList()
        if (nums.size < 3 || nums.size > 10) return null
        val low = raw.lowercase()
        if (listOf("अगली", "अगला", "आगे", "next", "series", "श्रृंखला", "श्रेणी", "क्रम", "पैटर्न", "pattern", "?", "खाली", "कौन सी संख्या").none { low.contains(it) }) return null
        fun eq(a: Double, b: Double) = Math.abs(a - b) < 1e-9
        val d = nums.zipWithNext { a, b -> b - a }
        if (d.all { eq(it, d[0]) }) return Reply("सर, अगली संख्या ${fmtNum(nums.last() + d[0])} है। हर बार ${fmtNum(d[0])} जुड़ता है।")
        if (nums.all { it != 0.0 }) {
            val r = nums.zipWithNext { a, b -> b / a }
            if (r.all { eq(it, r[0]) }) return Reply("सर, अगली संख्या ${fmtNum(nums.last() * r[0])} है। हर संख्या पिछली की ${fmtNum(r[0])} गुना है।")
        }
        if (d.size >= 3) {
            val d2 = d.zipWithNext { a, b -> b - a }
            if (d2.all { eq(it, d2[0]) }) return Reply("सर, अगली संख्या ${fmtNum(nums.last() + d.last() + d2[0])} है। अंतर खुद ${fmtNum(d2[0])} से बढ़ता है।")
        }
        return null
    }

    // ---------------- small talk ----------------
    private val jokes = listOf(
        "टीचर ने पूछा: सबसे तेज़ चीज़ क्या है? बच्चा बोला: परीक्षा के दिन का समय, सर।",
        "मोबाइल बोला: चार्जिंग पर रखो वरना मैं बंद हो जाऊँगा। इंसान बोला: तुम भी मेरी तरह नखरे करते हो।",
        "पप्पू ने घड़ी देखकर कहा: समय बहुत खराब चल रहा है। दोस्त बोला: भाई, घड़ी बंद है।"
    )

    private fun smallTalk(n: String): String? {
        if (n.length > 70) return null
        return when {
            has(n, "कैसे हो", "कैसे हैं आप", "how are you", "क्या हाल") -> "मैं पूरी तरह ठीक हूँ सर। बताइए, क्या सेवा करूँ?"
            has(n, "धन्यवाद", "शुक्रिया", "thank") -> "आपका स्वागत है सर।"
            has(n, "गुड मॉर्निंग", "good morning", "सुप्रभात") -> "सुप्रभात सर! आज का दिन शुभ हो।" + pendingNote()
            has(n, "गुड नाइट", "good night", "शुभ रात्रि") -> "शुभ रात्रि सर। आराम कीजिए।"
            has(n, "गुड इवनिंग", "good evening", "शुभ संध्या") -> "शुभ संध्या सर।"
            has(n, "तुम्हारा नाम", "आपका नाम", "your name") -> "मेरा नाम JARVIS है सर।"
            has(n, "क्या कर सकते हो", "what can you do", "तुम क्या क्या", "क्या क्या कर सकते") ->
                "सर, मैं गणित, विज्ञान, कक्षा 12 की पढ़ाई और क्विज़, कॉल और संदेश, टास्क, डायरी, खर्च का हिसाब, अलार्म और टाइमर, ऐप खोलना, टॉर्च, बैकअप और फ़ोन की जानकारी संभालता हूँ। इंटरनेट पर मौसम, खबरें, अनुवाद और फ़ोटो से सवाल भी हल करता हूँ।"
            has(n, "फॉर्मूला सूची", "पढ़ाई", "पढ़ना है", "study") -> "सर, ऊपर 📚 बटन से कक्षा 12 की भौतिकी, रसायन और जीव विज्ञान की ऑफ़लाइन सामग्री खुलती है। किसी भी फॉर्मूले या अभिक्रिया का नाम बोलकर भी पूछ सकते हैं।"
            has(n, "चुटकुला", "joke", "जोक") -> jokes.random()
            else -> null
        }
    }

    private fun has(n: String, vararg k: String) = k.any { n.contains(it) }

    // ---------------- basic knowledge (facts that do not change) ----------------
    private val facts: List<Pair<Regex, String>> = listOf(
        "पानी.*(सूत्र|formula)|water.*formula|h2o" to "पानी का रासायनिक सूत्र H2O है सर, यानी दो हाइड्रोजन और एक ऑक्सीजन परमाणु।",
        "प्रकाश.*(गति|चाल|speed)|speed of light" to "निर्वात में प्रकाश की गति लगभग 3 लाख किलोमीटर प्रति सेकंड है।",
        "ध्वनि.*(गति|चाल)|speed of sound" to "हवा में ध्वनि की गति लगभग 343 मीटर प्रति सेकंड है।",
        "सबसे बड़ा.*ग्रह" to "सौरमंडल का सबसे बड़ा ग्रह बृहस्पति है।",
        "कितने ग्रह|ग्रह.*(कितने|संख्या)" to "सौरमंडल में 8 ग्रह हैं: बुध, शुक्र, पृथ्वी, मंगल, बृहस्पति, शनि, अरुण और वरुण।",
        "गुरुत्वाकर्षण.*(त्वरण|मान)|g का मान" to "पृथ्वी पर गुरुत्वीय त्वरण का मान लगभग 9.8 मीटर प्रति सेकंड वर्ग है।",
        "गुरुत्वाकर्षण" to "पृथ्वी हर वस्तु को अपनी ओर खींचती है, इसी बल को गुरुत्वाकर्षण कहते हैं।",
        "प्रकाश संश्लेषण|photosynthesis" to "पौधे सूर्य के प्रकाश, पानी और कार्बन डाइऑक्साइड से अपना भोजन ग्लूकोज़ बनाते हैं और ऑक्सीजन छोड़ते हैं। इसे प्रकाश संश्लेषण कहते हैं।",
        "हड्डिय.*(कितनी|संख्या)|कितनी हड्डिय" to "वयस्क मानव शरीर में 206 हड्डियाँ होती हैं।",
        "(दिल|हृदय).*(कक्ष|चैंबर)" to "मानव हृदय में चार कक्ष होते हैं: दो अलिंद और दो निलय।",
        "न्यूटन.*(नियम|law)" to "न्यूटन के तीन नियम हैं: जड़त्व का नियम, बल और त्वरण का नियम F बराबर m a, और क्रिया-प्रतिक्रिया का नियम।",
        "पृथ्वी.*(परिक्रमा|चक्कर).*(सूर्य|साल|समय)|सूर्य.*परिक्रमा" to "पृथ्वी सूर्य की एक परिक्रमा लगभग 365 दिन और 6 घंटे में पूरी करती है।",
        "पानी.*(उबल|क्वथनांक)|जल.*क्वथनांक" to "पानी समुद्र तल पर 100 डिग्री सेल्सियस पर उबलता है।",
        "पानी.*(जम|हिमांक)|जल.*हिमांक" to "पानी 0 डिग्री सेल्सियस पर जमता है।",
        "हवा.*(ऑक्सीजन|नाइट्रोजन)|वायु.*(ऑक्सीजन|नाइट्रोजन)" to "हवा में लगभग 78 प्रतिशत नाइट्रोजन और लगभग 21 प्रतिशत ऑक्सीजन होती है।",
        "पदार्थ.*अवस्था" to "पदार्थ की तीन मुख्य अवस्थाएँ हैं: ठोस, द्रव और गैस। चौथी अवस्था प्लाज़्मा मानी जाती है।",
        "भारत.*राजधानी|राजधानी.*भारत" to "भारत की राजधानी नई दिल्ली है।",
        "स्वतंत्रता दिवस|आज़ादी.*कब|आजादी.*कब" to "भारत 15 अगस्त 1947 को आज़ाद हुआ।",
        "गणतंत्र दिवस|संविधान.*लागू" to "भारत का संविधान 26 जनवरी 1950 को लागू हुआ।",
        "राष्ट्रीय पशु" to "भारत का राष्ट्रीय पशु बाघ है।",
        "राष्ट्रीय पक्षी" to "भारत का राष्ट्रीय पक्षी मोर है।",
        "राष्ट्रीय फूल|राष्ट्रीय पुष्प" to "भारत का राष्ट्रीय फूल कमल है।",
        "राष्ट्रीय गान" to "भारत का राष्ट्रीय गान जन गण मन है।",
        "राष्ट्रीय गीत" to "भारत का राष्ट्रीय गीत वंदे मातरम् है।",
        "भारत.*(राज्य|प्रदेश).*(कितने|संख्या)|कितने राज्य" to "भारत में 28 राज्य और 8 केंद्रशासित प्रदेश हैं।",
        "लोकसभा.*(सीट|सदस्य)" to "लोकसभा में 543 निर्वाचित सीटें हैं।",
        "पहले प्रधानमंत्री|प्रथम प्रधानमंत्री" to "भारत के पहले प्रधानमंत्री जवाहरलाल नेहरू थे।",
        "पहले राष्ट्रपति|प्रथम राष्ट्रपति" to "भारत के पहले राष्ट्रपति डॉ. राजेंद्र प्रसाद थे।",
        "गांधी.*जन्म|गाँधी.*जन्म" to "महात्मा गांधी का जन्म 2 अक्टूबर 1869 को पोरबंदर में हुआ था।",
        "संविधान.*(निर्माता|जनक|प्रारूप)|प्रारूप समिति" to "संविधान की प्रारूप समिति के अध्यक्ष डॉ. भीमराव अंबेडकर थे, और संविधान सभा के अध्यक्ष डॉ. राजेंद्र प्रसाद थे।",
        "मौलिक अधिकार.*(कितने|संख्या)" to "भारतीय संविधान में 6 मौलिक अधिकार हैं।",
        "मौलिक कर्तव्य.*(कितने|संख्या)" to "भारतीय संविधान में 11 मौलिक कर्तव्य हैं।",
        "भारत.*सबसे ऊँची.*(चोटी|पर्वत)|भारत.*सबसे ऊंची.*(चोटी|पर्वत)" to "भारत की सबसे ऊँची चोटी कंचनजंगा है, लगभग 8,586 मीटर।",
        "सबसे (ऊँची|ऊंची).*(चोटी|पर्वत)" to "दुनिया की सबसे ऊँची चोटी माउंट एवरेस्ट है, लगभग 8,849 मीटर।",
        "सबसे लंबी नदी.*भारत|भारत.*सबसे लंबी नदी" to "भारत में बहने वाली सबसे लंबी नदी गंगा मानी जाती है, लगभग 2,525 किलोमीटर।",
        "महाद्वीप.*(कितने|संख्या)|कितने महाद्वीप" to "दुनिया में 7 महाद्वीप हैं।",
        "महासागर.*(कितने|संख्या)|कितने महासागर" to "दुनिया में 5 महासागर हैं।",
        "सबसे बड़ा महासागर" to "सबसे बड़ा महासागर प्रशांत महासागर है।",
        "क्षेत्रफल.*सबसे बड़ा देश|सबसे बड़ा देश.*क्षेत्रफल" to "क्षेत्रफल में सबसे बड़ा देश रूस है।",
        "क्षेत्रफल.*सबसे बड़ा राज्य|सबसे बड़ा राज्य.*क्षेत्रफल" to "भारत का क्षेत्रफल में सबसे बड़ा राज्य राजस्थान है।",
        "ताजमहल.*(किसने|बनवाया)|ताज महल.*(किसने|बनवाया)" to "ताजमहल मुग़ल बादशाह शाहजहाँ ने अपनी पत्नी मुमताज़ महल की याद में बनवाया था।"
    ).map { Regex(it.first) to it.second }

    /** Turns a simple pattern like "पानी.*(सूत्र|formula)" into plain phrases ("पानी सूत्र", "पानी formula"). */
    private fun expand(p: String): List<String> {
        val out = ArrayList<String>()
        for (alt in splitTop(p)) {
            val m = Regex("\\(([^()]*)\\)").find(alt)
            if (m == null) out.add(alt) else m.groupValues[1].split("|").forEach { g ->
                out.addAll(expand(alt.replaceRange(m.range, g)))
            }
        }
        return out.map { it.replace(".*", " ").replace(Regex("[?+*\\\\^$.]"), " ").replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
    }

    private fun splitTop(p: String): List<String> {
        val parts = ArrayList<String>(); var depth = 0; val sb = StringBuilder()
        for (ch in p) {
            when {
                ch == '(' -> { depth++; sb.append(ch) }
                ch == ')' -> { depth--; sb.append(ch) }
                ch == '|' && depth == 0 -> { parts.add(sb.toString()); sb.setLength(0) }
                else -> sb.append(ch)
            }
        }
        parts.add(sb.toString())
        return parts
    }

    private val factIdx: Fuzzy.Idx<String> by lazy {
        Fuzzy.Idx(facts.flatMap { (re, ans) -> expand(re.pattern).map { it to ans } })
    }

    private fun kb(n: String, fuzzy: Boolean): String? =
        facts.firstOrNull { it.first.containsMatchIn(n) }?.second
            ?: (if (fuzzy && n.length <= 80) factIdx.best(n, 0.8) else null)
}
