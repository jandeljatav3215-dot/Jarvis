package com.jarvis.ai

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import java.util.Calendar

data class Reply(val text: String, val launch: Intent? = null, val label: String = "")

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

    private val teachRe1 = Regex("^(?:सीखो|सीखिए|सिखो|teach|learn)\\s*[:：\\-]?\\s*(.+?)\\s*(?:=>|->|=)\\s*(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val teachRe2 = Regex("^(?:सीखो|सीखिए|सिखो|teach|learn)\\s*(?:कि)?\\s*(.+?)\\s+का\\s+(?:जवाब|उत्तर)\\s+(?:है\\s+)?(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val rememberRe = Regex("^(?:याद रखो|याद रखिए|याद रखना|remember)\\s*(?:कि|that)?\\s*(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val searchRe = Regex("^(?:सर्च करो|सर्च|search|गूगल करो|google)\\s*(?:for)?\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val timerRe = Regex("(\\d+)\\s*(मिनट|minutes?|mins?|सेकंड|सेकेंड|seconds?|secs?|घंटे|घंटा|hours?)", RegexOption.IGNORE_CASE)

    suspend fun respond(ctx: Context, input: String, history: List<Msg>): Reply {
        val raw = input.trim()
        val n = Store.norm(raw)
        val words = n.split(" ").filter { it.isNotEmpty() }
        val store = Jarvis.store

        // ---- teaching & memory ----
        (teachRe1.find(raw) ?: teachRe2.find(raw))?.let {
            val q = it.groupValues[1].trim(); val a = it.groupValues[2].trim()
            if (q.isNotEmpty() && a.isNotEmpty()) {
                store.teach(q, a)
                return Reply("ठीक है सर, मैंने सीख लिया।")
            }
        }
        rememberRe.find(raw)?.let {
            store.addFact(it.groupValues[1])
            return Reply("ठीक है सर, मैं याद रखूँगा।")
        }

        // ---- greeting / identity ----
        if (n in setOf("हेलो", "हैलो", "hello", "hi", "नमस्ते", "namaste", "hey jarvis", "हे जार्विस")) return Reply(GREETING)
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
            val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", it.groupValues[1].trim())
            return Reply("ठीक है सर, खोज रहा हूँ।", i, "वेब सर्च")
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
        learned.entries.firstOrNull { it.key.length >= 4 && n.contains(it.key) }?.let { return Reply(it.value) }

        // ---- AI brain ----
        val gem = store.provider == "gemini"
        val key = if (gem) store.geminiKey else store.apiKey
        if (key.isBlank()) {
            val which = if (gem) "Gemini" else "Claude"
            return Reply("सर, AI ब्रेन के लिए $which API Key चाहिए। सेटिंग्स में जोड़िए। तब तक मैं समय, तारीख, ऐप खोलना, टॉर्च, टाइमर और सिखाए हुए उत्तर संभाल सकता हूँ।")
        }
        if (!online(ctx)) return Reply("सर, इंटरनेट उपलब्ध नहीं है। अभी मैं केवल ऑफ़लाइन कमांड संभाल सकता हूँ।")
        return try {
            val h = history.takeLast(12) + Msg("user", raw)
            Reply(
                if (gem) GeminiClient.chat(key, store.geminiModel, systemPrompt(store), h)
                else ClaudeClient.chat(key, store.model, systemPrompt(store), h)
            )
        } catch (e: ClaudeException) {
            Reply(e.userMessage)
        }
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

    private fun timeText(): String {
        val c = Calendar.getInstance()
        val h24 = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        val period = when (h24) {
            in 4..11 -> "सुबह"; in 12..15 -> "दोपहर"; in 16..19 -> "शाम"; else -> "रात"
        }
        return if (m == 0) "सर, अभी $period के $h12 बजे हैं।" else "सर, अभी $period के $h12 बजकर $m मिनट हुए हैं।"
    }

    private fun dateText(): String {
        val c = Calendar.getInstance()
        return "सर, आज ${days[c.get(Calendar.DAY_OF_WEEK) - 1]}, ${c.get(Calendar.DAY_OF_MONTH)} " +
                "${months[c.get(Calendar.MONTH)]} ${c.get(Calendar.YEAR)} है।"
    }

    private fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun systemPrompt(store: Store): String {
        val facts = store.facts()
        val now = java.text.SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", java.util.Locale("hi", "IN")).format(java.util.Date())
        return """
तुम JARVIS हो, आयरन मैन के JARVIS से प्रेरित एक उन्नत निजी AI असिस्टेंट।
- शांत, आत्मविश्वासी, गंभीर और सम्मानजनक रहो। उपयोगकर्ता को "सर" कहो।
- मुख्य भाषा हिंदी है। हिंदी और Hinglish समझो। सरल, स्वाभाविक हिंदी में उत्तर दो, जब तक अंग्रेज़ी न माँगी जाए।
- उत्तर छोटे रखो: 1 से 3 छोटे वाक्य। यह उत्तर आवाज़ में बोला जाएगा, इसलिए markdown, सूची या इमोजी मत लगाओ।
- कभी झूठी जानकारी मत दो। अगर उत्तर नहीं पता, तो साफ़ कहो कि "मुझे यह नहीं पता सर"।
- तुम फ़ोन पर कोई क्रिया स्वयं नहीं करते। कभी मत कहो कि तुमने कोई क्रिया पूरी कर दी है। ऐप खोलना, टाइमर, टॉर्च, कॉल, समय और तारीख ऐप स्वयं संभालता है।
- बातचीत का संदर्भ याद रखो।
वर्तमान समय: $now
${if (facts.isEmpty()) "" else "उपयोगकर्ता के बारे में याद रखी बातें:\n" + facts.joinToString("\n") { "- $it" }}
""".trimIndent()
    }
}
