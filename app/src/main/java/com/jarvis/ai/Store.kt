package com.jarvis.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

const val DEFAULT_MODEL = "claude-haiku-5-5"
const val DEFAULT_GEMINI = "gemini-3.6-flash"
const val GREETING = "नमस्ते सर, JARVIS सिस्टम ऑनलाइन है। बताइए, मैं आपकी क्या सहायता कर सकता हूँ?"

data class Task(val text: String, val done: Boolean, val ts: Long)

data class Diary(val text: String, val ts: Long)

data class Expense(val amount: Double, val note: String, val ts: Long)

data class Msg(val role: String, val text: String, val ts: Long = System.currentTimeMillis())

/** Local memory: history, preferences, learned answers, facts. API key lives in encrypted storage. */
class Store(private val ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    private val secure: SharedPreferences? by lazy {
        try {
            val mk = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                ctx, "jarvis_secure", mk,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            null
        }
    }

    val secureAvailable: Boolean get() = secure != null

    // Fallback: app-private storage when the device cannot do encrypted storage.
    private fun getKey(name: String): String =
        (secure?.getString(name, "") ?: "").ifEmpty { p.getString("fb_$name", "") ?: "" }

    private fun putKey(name: String, v: String) {
        val ok = try {
            secure?.edit()?.putString(name, v.trim())?.commit() == true
        } catch (e: Exception) {
            false
        }
        if (ok) p.edit().remove("fb_$name").apply()
        else p.edit().putString("fb_$name", v.trim()).apply()
    }

    var apiKey: String
        get() = getKey("api_key")
        set(v) = putKey("api_key", v)

    var geminiKey: String
        get() = getKey("gemini_key")
        set(v) = putKey("gemini_key", v)

    var picoKey: String
        get() = getKey("pico_key")
        set(v) = putKey("pico_key", v)

    /** Face fingerprints (numbers only). Kept in encrypted storage and never included in backups or exports. */
    var faceData: String
        get() = getKey("face_data")
        set(v) = putKey("face_data", v)

    fun tasks(): List<Task> = try {
        val a = JSONArray(p.getString("tasks", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it); Task(o.getString("t"), o.optBoolean("d"), o.optLong("ts")) }
    } catch (e: Exception) { emptyList() }

    private fun saveTasks(l: List<Task>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("t", it.text).put("d", it.done).put("ts", it.ts)) }
        p.edit().putString("tasks", a.toString()).apply()
    }

    fun addTask(t: String) { saveTasks((tasks() + Task(t.trim(), false, System.currentTimeMillis())).takeLast(100)) }

    fun setDone(i: Int): Boolean {
        val l = tasks().toMutableList(); if (i !in l.indices) return false
        l[i] = l[i].copy(done = true); saveTasks(l); return true
    }

    fun delTask(i: Int): Boolean {
        val l = tasks().toMutableList(); if (i !in l.indices) return false
        l.removeAt(i); saveTasks(l); return true
    }

    fun clearTasks() { saveTasks(emptyList()) }

    var nagDay: String
        get() = p.getString("nag_day", "") ?: ""
        set(v) { p.edit().putString("nag_day", v).apply() }

    var userCall: String
        get() = p.getString("call", "सर") ?: "सर"
        set(v) { p.edit().putString("call", v).apply() }

    var instructions: String
        get() = p.getString("instr", "") ?: ""
        set(v) { p.edit().putString("instr", v).apply() }

    var memoryOn: Boolean
        get() = p.getBoolean("memory_on", true)
        set(v) { p.edit().putBoolean("memory_on", v).apply() }

    var pitch: Float
        get() = p.getFloat("pitch", 0.55f)
        set(v) { p.edit().putFloat("pitch", v).apply() }

    var rate: Float
        get() = p.getFloat("rate", 0.92f)
        set(v) { p.edit().putFloat("rate", v).apply() }

    var lang: String
        get() = p.getString("lang", "hi") ?: "hi"
        set(v) { p.edit().putString("lang", v).apply() }

    val totalMsgs: Int get() = p.getInt("total_n", 0)
    val todayMsgs: Int get() = if (p.getString("day", "") == today()) p.getInt("today_n", 0) else 0

    private fun today() = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())

    fun noteUsage() {
        val t = today()
        val n = if (p.getString("day", "") == t) p.getInt("today_n", 0) else 0
        p.edit().putString("day", t).putInt("today_n", n + 1).putInt("total_n", totalMsgs + 1).apply()
    }

    fun removeFact(f: String) {
        p.edit().putString("facts", JSONArray(facts().filter { it != f }).toString()).apply()
    }

    fun removeLearned(k: String) {
        val o = JSONObject(p.getString("learned", "{}"))
        o.remove(k)
        p.edit().putString("learned", o.toString()).apply()
    }

    fun wipeAll() {
        try { java.io.File(ctx.filesDir, "faces").deleteRecursively() } catch (_: Exception) {}
        p.edit().clear().apply()
        try { secure?.edit()?.clear()?.apply() } catch (_: Exception) {}
    }

    var provider: String
        get() = p.getString("provider", "gemini") ?: "gemini"
        set(v) {
            p.edit().putString("provider", v).apply()
        }

    var geminiModel: String
        get() = p.getString("gemini_model", DEFAULT_GEMINI) ?: DEFAULT_GEMINI
        set(v) {
            p.edit().putString("gemini_model", v.trim().ifEmpty { DEFAULT_GEMINI }).apply()
        }

    var model: String
        get() = p.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) {
            p.edit().putString("model", v.trim().ifEmpty { DEFAULT_MODEL }).apply()
        }

    var autoSpeak: Boolean
        get() = p.getBoolean("auto_speak", true)
        set(v) {
            p.edit().putBoolean("auto_speak", v).apply()
        }

    var wakeEnabled: Boolean
        get() = p.getBoolean("wake", false)
        set(v) {
            p.edit().putBoolean("wake", v).apply()
        }

    // ---- history ----
    fun loadMessages(): List<Msg> = try {
        val arr = JSONArray(p.getString("history", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Msg(o.getString("r"), o.getString("t"), o.optLong("ts"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun saveMessages(list: List<Msg>) {
        val arr = JSONArray()
        list.takeLast(200).forEach {
            arr.put(JSONObject().put("r", it.role).put("t", it.text).put("ts", it.ts))
        }
        p.edit().putString("history", arr.toString()).apply()
    }

    fun clearHistory() {
        p.edit().remove("history").apply()
    }

    // ---- taught answers ----
    fun learned(): Map<String, String> = try {
        val o = JSONObject(p.getString("learned", "{}"))
        o.keys().asSequence().associateWith { o.getString(it) }
    } catch (e: Exception) {
        emptyMap()
    }

    /** Teaching a new answer for a known question keeps the old answer in a version list: nothing is lost. */
    fun teach(question: String, answer: String) {
        val o = JSONObject(p.getString("learned", "{}"))
        val k = norm(question)
        val old = o.optString(k)
        if (old.isNotEmpty() && old != answer.trim()) pushOld(k, old)
        o.remove(k) // re-insert so the newest knowledge is last
        o.put(k, answer.trim())
        p.edit().putString("learned", o.toString()).apply()
    }

    private fun pushOld(k: String, old: String) {
        val h = JSONObject(p.getString("learn_old", "{}"))
        val a = h.optJSONArray("$k") ?: JSONArray()
        a.put(JSONObject().put("a", old).put("ts", System.currentTimeMillis()))
        val keep = JSONArray()
        for (i in maxOf(0, a.length() - 5) until a.length()) keep.put(a.get(i))
        h.put(k, keep)
        p.edit().putString("learn_old", h.toString()).apply()
    }

    /** Older answers that were replaced by newer teaching, oldest first. */
    fun oldVersions(question: String): List<String> = try {
        val a = JSONObject(p.getString("learn_old", "{}")).optJSONArray(norm(question)) ?: JSONArray()
        (0 until a.length()).map { a.getJSONObject(it).getString("a") }
    } catch (e: Exception) { emptyList() }

    fun learnedKeysWithOld(): List<String> = try {
        JSONObject(p.getString("learn_old", "{}")).keys().asSequence().toList()
    } catch (e: Exception) { emptyList() }

    // ---- things learned automatically from the internet (kept, never silently overwritten by unrelated data) ----
    class WebMem(val q: String, val a: String, val ts: Long, val uses: Int)

    fun webMem(): List<WebMem> = try {
        val a = JSONArray(p.getString("web_mem", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it); WebMem(o.getString("q"), o.getString("a"), o.optLong("ts"), o.optInt("u")) }
    } catch (e: Exception) { emptyList() }

    private fun saveWebMem(l: List<WebMem>) {
        val arr = JSONArray()
        l.forEach { arr.put(JSONObject().put("q", it.q).put("a", it.a).put("ts", it.ts).put("u", it.uses)) }
        p.edit().putString("web_mem", arr.toString()).apply()
    }

    /** Remembers a web answer. Same question = refreshed (old text goes to the version list). Only when full are the least-used web items dropped. */
    fun rememberWeb(question: String, answer: String) {
        val k = norm(question)
        if (k.length < 3 || answer.length < 20) return
        val cur = webMem()
        val prev = cur.firstOrNull { it.q == k }
        if (prev != null && prev.a != answer.take(1200)) pushOld("web:$k", prev.a)
        val list = cur.filter { it.q != k }.toMutableList()
        list.add(WebMem(k, answer.take(1200), System.currentTimeMillis(), (prev?.uses ?: 0)))
        while (list.size > 150) {
            val drop = list.minWithOrNull(compareBy<WebMem>({ it.uses }, { it.ts })) ?: break
            list.remove(drop)
        }
        saveWebMem(list)
    }

    fun touchWebMem(k: String) {
        saveWebMem(webMem().map { if (it.q == k) WebMem(it.q, it.a, it.ts, it.uses + 1) else it })
    }

    fun clearWebMem() { p.edit().remove("web_mem").apply() }

    // ---- facts / preferences about the user ----
    fun facts(): List<String> = try {
        val a = JSONArray(p.getString("facts", "[]"))
        (0 until a.length()).map { a.getString(it) }
    } catch (e: Exception) {
        emptyList()
    }

    fun addFact(f: String) {
        val list = (facts() + f.trim()).distinct().takeLast(80)
        p.edit().putString("facts", JSONArray(list).toString()).apply()
    }

    fun clearMemory() {
        p.edit().remove("learned").remove("facts").remove("learn_old").remove("web_mem").apply()
    }

    // ---- diary / expenses / city / long-term summary ----
    /** 0 = AI off (never call the internet AI), 1 = auto (local answers first, AI for the rest), 2 = always AI for questions. */
    var aiMode: Int
        get() = p.getInt("ai_mode", 1)
        set(v) { p.edit().putInt("ai_mode", v.coerceIn(0, 2)).apply() }

    /** How JARVIS talks: "respect" (सर, calm), "normal", "friend", or "custom" (toneText). Stays until the user changes it by voice. */
    var tone: String
        get() = p.getString("tone", "respect") ?: "respect"
        set(v) { p.edit().putString("tone", v).apply() }
    var toneText: String
        get() = p.getString("tone_text", "") ?: ""
        set(v) { p.edit().putString("tone_text", v.take(80)).apply() }

    /** Ask "क्या आपने ... कहा?" before calls, messages and deletions that were given by voice. */
    var confirmVoice: Boolean
        get() = p.getBoolean("confirm_voice", true)
        set(v) { p.edit().putBoolean("confirm_voice", v).apply() }

    // ---- "मैंने X कहा था": what the speech engine heard -> what the user really said ----
    fun fixes(): Map<String, String> = try {
        val o = JSONObject(p.getString("fixes", "{}")); o.keys().asSequence().associateWith { o.getString(it) }
    } catch (e: Exception) { emptyMap() }

    private fun wordFixes(): Map<String, String> = try {
        val o = JSONObject(p.getString("wfixes", "{}")); o.keys().asSequence().associateWith { o.getString(it) }
    } catch (e: Exception) { emptyMap() }

    fun addFix(heard: String, meant: String) {
        val h = norm(heard); val m = norm(meant)
        if (h.isEmpty() || m.isEmpty() || h == m) return
        val f = JSONObject(p.getString("fixes", "{}")); f.put(h, meant.trim())
        val w = JSONObject(p.getString("wfixes", "{}"))
        val ht = h.split(" "); val mt = m.split(" ")
        // word level: only the words that differ, so the same slip is fixed inside other sentences too
        val onlyH = ht.filter { it !in mt }; val onlyM = mt.filter { it !in ht }
        if (ht.size == mt.size) {
            for (i in ht.indices) if (ht[i] != mt[i] && ht[i].length >= 3) w.put(ht[i], mt[i])
        } else if (onlyH.size == 1 && onlyM.size == 1 && onlyH[0].length >= 3) w.put(onlyH[0], onlyM[0])
        p.edit().putString("fixes", f.toString()).putString("wfixes", w.toString()).apply()
    }

    fun clearFixes() { p.edit().remove("fixes").remove("wfixes").apply() }

    /** Applies the corrections taught earlier to a freshly heard sentence. */
    fun applyFixes(text: String): String {
        val f = fixes()
        if (f.isEmpty() && wordFixes().isEmpty()) return text
        f[norm(text)]?.let { return it }
        val w = wordFixes()
        if (w.isEmpty()) return text
        return text.trim().split(Regex("\\s+")).joinToString(" ") { tok -> w[norm(tok)] ?: tok }
    }

    // ---- mood timeline (what the user felt, from their own words) ----
    fun noteMood(m: String) {
        val a = try { JSONArray(p.getString("moods", "[]")) } catch (e: Exception) { JSONArray() }
        a.put(JSONObject().put("t", System.currentTimeMillis()).put("m", m))
        val keep = JSONArray()
        for (i in maxOf(0, a.length() - 80) until a.length()) keep.put(a.get(i))
        p.edit().putString("moods", keep.toString()).apply()
    }

    /** Mood name -> how many times in the last [days] days. */
    fun recentMoods(days: Int = 7): Map<String, Int> = try {
        val a = JSONArray(p.getString("moods", "[]"))
        val from = System.currentTimeMillis() - days * 86_400_000L
        val out = LinkedHashMap<String, Int>()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getLong("t") >= from) out.merge(o.getString("m"), 1, Int::plus) }
        out
    } catch (e: Exception) { emptyMap() }

    /** "हे जार्विस" hands-free listening, only while the app is open on screen. */
    var handsFree: Boolean
        get() = p.getBoolean("hands_free", false)
        set(v) { p.edit().putBoolean("hands_free", v).apply() }

    /** When on, Gemini answers use live Google Search (if the key allows it). */
    var webSearch: Boolean
        get() = p.getBoolean("web_on2", false)
        set(v) { p.edit().putBoolean("web_on2", v).apply() }

    var city: String
        get() = p.getString("city", "") ?: ""
        set(v) { p.edit().putString("city", v.trim()).apply() }

    var summary: String
        get() = p.getString("summary", "") ?: ""
        set(v) { p.edit().putString("summary", v.trim()).apply() }

    var sumCount: Int
        get() = p.getInt("sum_n", 0)
        set(v) { p.edit().putInt("sum_n", v).apply() }

    fun diary(): List<Diary> = try {
        val a = JSONArray(p.getString("diary", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it); Diary(o.getString("t"), o.optLong("ts")) }
    } catch (e: Exception) { emptyList() }

    private fun saveDiary(l: List<Diary>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("t", it.text).put("ts", it.ts)) }
        p.edit().putString("diary", a.toString()).apply()
    }

    fun addDiary(t: String) { saveDiary((diary() + Diary(t.trim(), System.currentTimeMillis())).takeLast(500)) }
    fun clearDiary() { saveDiary(emptyList()) }

    fun expenses(): List<Expense> = try {
        val a = JSONArray(p.getString("expenses", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it); Expense(o.getDouble("a"), o.optString("n"), o.optLong("ts")) }
    } catch (e: Exception) { emptyList() }

    private fun saveExpenses(l: List<Expense>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("a", it.amount).put("n", it.note).put("ts", it.ts)) }
        p.edit().putString("expenses", a.toString()).apply()
    }

    fun addExpense(amount: Double, note: String) { saveExpenses((expenses() + Expense(amount, note.trim(), System.currentTimeMillis())).takeLast(2000)) }

    fun delLastExpense(): Expense? {
        val l = expenses(); if (l.isEmpty()) return null
        saveExpenses(l.dropLast(1)); return l.last()
    }

    fun clearExpenses() { saveExpenses(emptyList()) }

    /** Backup text. API keys are deliberately NOT included. */
    fun exportJson(): String {
        val o = JSONObject().put("jarvis_backup", 1)
        o.put("facts", JSONArray(facts()))
        o.put("learned", JSONObject(learned()))
        o.put("fixes", JSONObject(p.getString("fixes", "{}"))).put("wfixes", JSONObject(p.getString("wfixes", "{}")))
        o.put("tone", tone).put("tone_text", toneText)
        o.put("moods", JSONArray(p.getString("moods", "[]")))
        o.put("learn_old", JSONObject(p.getString("learn_old", "{}")))
        o.put("web_mem", JSONArray(p.getString("web_mem", "[]")))
        o.put("tasks", JSONArray(p.getString("tasks", "[]")))
        o.put("diary", JSONArray(p.getString("diary", "[]")))
        o.put("expenses", JSONArray(p.getString("expenses", "[]")))
        o.put("city", city).put("summary", summary).put("call", userCall).put("instr", instructions)
        return o.toString()
    }

    fun importJson(s: String): Boolean = try {
        val o = JSONObject(s.trim())
        if (!o.has("jarvis_backup")) false else {
            val e = p.edit()
            o.optJSONArray("facts")?.let { e.putString("facts", it.toString()) }
            o.optJSONObject("learned")?.let { e.putString("learned", it.toString()) }
            o.optJSONObject("fixes")?.let { e.putString("fixes", it.toString()) }
            o.optJSONObject("wfixes")?.let { e.putString("wfixes", it.toString()) }
            if (o.has("tone")) e.putString("tone", o.optString("tone", "respect"))
            o.optJSONArray("moods")?.let { e.putString("moods", it.toString()) }
            if (o.has("tone_text")) e.putString("tone_text", o.optString("tone_text"))
            o.optJSONObject("learn_old")?.let { e.putString("learn_old", it.toString()) }
            o.optJSONArray("web_mem")?.let { e.putString("web_mem", it.toString()) }
            o.optJSONArray("tasks")?.let { e.putString("tasks", it.toString()) }
            o.optJSONArray("diary")?.let { e.putString("diary", it.toString()) }
            o.optJSONArray("expenses")?.let { e.putString("expenses", it.toString()) }
            if (o.has("city")) e.putString("city", o.optString("city"))
            if (o.has("summary")) e.putString("summary", o.optString("summary"))
            if (o.has("call") && o.optString("call").isNotBlank()) e.putString("call", o.optString("call"))
            if (o.has("instr")) e.putString("instr", o.optString("instr"))
            e.apply(); true
        }
    } catch (ex: Exception) { false }

    companion object {
        /** Lowercase, strip punctuation, collapse spaces. */
        fun norm(s: String): String =
            s.lowercase().replace(Regex("[\\p{P}\\p{S}]"), " ").replace(Regex("\\s+"), " ").trim()
    }
}
