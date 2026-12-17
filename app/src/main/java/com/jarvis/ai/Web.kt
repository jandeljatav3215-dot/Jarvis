package com.jarvis.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** "इंटरनेट पर खोजो ...": live Google Search through Gemini when the key allows it, otherwise free Wikipedia. */
object Web {
    private const val SYSTEM = "तुम JARVIS हो। वेब पर खोजकर नवीनतम और सही जानकारी दो। हिंदी में, अधिकतम 5 छोटे वाक्य। जो न मिले उसे साफ़ बताओ, अंदाज़ा मत लगाओ।"

    suspend fun search(q: String): String {
        val st = Jarvis.store
        if (!Jarvis.voice.online()) return "सर, वेब सर्च के लिए इंटरनेट चाहिए। अभी नेट बंद है।"
        var plain: String? = null
        if (st.provider == "gemini" && st.geminiKey.isNotBlank()) {
            try {
                val (text, grounded) = GeminiClient.chatFull(st.geminiKey, st.geminiModel, SYSTEM, listOf(Msg("user", q)), true)
                if (grounded) return text
                plain = text
            } catch (e: ClaudeException) {
                // fall through to Wikipedia
            }
        }
        wiki(q)?.let { return it }
        return if (plain != null) plain + "\n(सर, यह उत्तर वेब से जाँचा हुआ नहीं है।)"
        else "सर, \"$q\" के बारे में मुझे वेब पर कुछ भरोसेमंद नहीं मिला।"
    }

    private suspend fun wiki(q: String): String? = withContext(Dispatchers.IO) {
        for (lang in listOf("hi", "en")) {
            try {
                val s = JSONObject(Net.get("https://$lang.wikipedia.org/w/api.php?action=query&list=search&srsearch=${Net.enc(q)}&format=json&srlimit=1&utf8=1"))
                val arr = s.getJSONObject("query").getJSONArray("search")
                if (arr.length() == 0) continue
                val title = arr.getJSONObject(0).getString("title")
                val sum = JSONObject(Net.get("https://$lang.wikipedia.org/api/rest_v1/page/summary/" + Net.enc(title).replace("+", "%20")))
                val ex = sum.optString("extract")
                if (ex.isNotBlank()) return@withContext "सर, $title: " + ex.take(700) + "\n(स्रोत: Wikipedia, $lang)"
            } catch (e: Exception) {
            }
        }
        null
    }
}
