package com.jarvis.ai

import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

/**
 * Web search with NO API key and NO AI call: DuckDuckGo (instant answer + result list), then Wikipedia.
 * Results are shown as they are found, with the source named. Nothing is invented.
 */
object Web {
    private const val UA = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    /** Always returns text for the user (a result, or an honest "nothing found"). */
    suspend fun search(q: String): String {
        if (!Jarvis.voice.online()) return "सर, वेब सर्च के लिए इंटरनेट चाहिए। अभी नेट बंद है।"
        return searchOrNull(q) ?: "सर, \"$q\" के बारे में मुझे वेब पर कुछ भरोसेमंद नहीं मिला। चाहें तो बोलिए \"ब्राउज़र में सर्च करो $q\"।"
    }

    /** Null when nothing useful was found (or the network failed). The reply is ONE short answer with its source, not a list. */
    suspend fun searchOrNull(q: String): String? = withContext(Dispatchers.IO) {
        val query = q.trim().take(150)
        if (query.isEmpty()) return@withContext null
        var text: String? = null

        // 1) DuckDuckGo instant answer (short, factual)
        try {
            val j = JSONObject(Net.get("https://api.duckduckgo.com/?q=${Net.enc(query)}&format=json&no_html=1&skip_disambig=1&t=jarvis"))
            val ans = j.optString("Answer").ifBlank { j.optString("AbstractText") }.ifBlank { j.optString("Definition") }
            val head = j.optString("Heading")
            if (ans.isNotBlank() && relevant(query, ans, head)) {
                val src = j.optString("AbstractSource").ifBlank { "DuckDuckGo" }
                text = "सर, " + shorten(query, head, ans) + "\n(स्रोत: $src)"
            }
        } catch (e: Exception) {
        }

        // 2) the best matching DuckDuckGo result, cut down to the one or two sentences that answer the question
        if (text == null) {
            val results = ddgResults(query).filter { relevant(query, it.title, it.snippet) }
            val best = results.withIndex().maxByOrNull { (i, r) -> score(query, r) * 10 - i }?.value
            if (best != null) {
                val snip = best.snippet.ifBlank { best.title }
                text = "सर, " + shorten(query, best.title, snip) + "\n(स्रोत: " + best.host.ifBlank { "DuckDuckGo" } + ")"
            }
        }

        // 3) Wikipedia as a last free source
        if (text == null) text = wiki(query)

        text?.let { try { Jarvis.store.rememberWeb(query, it) } catch (e: Exception) { } }
        text
    }

    private fun score(q: String, r: R): Int {
        val qt = tokens(q)
        val w = Store.norm(r.title + " " + r.snippet).split(" ")
        var sc = qt.count { t -> w.any { it == t || it.contains(t) } }
        val devQ = q.any { it in '\u0900'..'\u097F' }
        if (devQ && r.snippet.any { it in '\u0900'..'\u097F' }) sc += 2
        if (r.host.endsWith("wikipedia.org")) sc += 1
        return sc
    }

    private fun sentences(t: String): List<String> =
        t.replace("...", " ").replace("…", " ").split(Regex("(?<=[।.!?])\\s+")).map { it.trim() }.filter { it.length >= 8 }

    /** Keeps only the sentence that answers the question (plus the one before it if it starts with "इसकी / यह / it"). */
    private fun shorten(q: String, title: String, text: String, max: Int = 260): String {
        val ss = sentences(text)
        if (ss.isEmpty()) return text.take(max).trim()
        val titleToks = Store.norm(title).split(" ").toSet()
        val qt = tokens(q)
        val need = qt.filter { it !in titleToks }.ifEmpty { qt }
        fun sc(s: String): Int { val w = Store.norm(s).split(" "); return need.count { t -> w.any { it == t || it.contains(t) } } }
        val bi = ss.indices.maxByOrNull { sc(ss[it]) * 10 - it } ?: 0
        val sb = StringBuilder()
        if (bi > 0 && Regex("^(?:इस|इसकी|इसका|इसके|यह|ये|वह|वे|उसकी|उसका|it|its|this|they)(?:\\s|$)", RegexOption.IGNORE_CASE).containsMatchIn(ss[bi])) sb.append(ss[bi - 1]).append(' ')
        sb.append(ss[bi])
        return sb.toString().take(max).trim()
    }

    private class R(val title: String, val snippet: String, val host: String)

    private val STOP = setOf(
        "मेरी", "मेरा", "मेरे", "मुझे", "मदद", "करो", "कर", "करना", "करें", "बताओ", "बताइए", "बता", "दो", "में", "से", "का", "की", "के", "को", "है", "हैं", "क्या", "कैसे",
        "और", "या", "पर", "ये", "यह", "वो", "वह", "एक", "कोई", "जी", "please", "help", "me", "my", "the", "is", "of", "what", "how", "tell", "about", "for", "to", "a", "an", "in", "on",
        "ke", "ka", "ki", "hai", "kya", "mujhe", "batao", "karo", "mein", "me", "se", "par", "pe"
    )

    private fun tokens(s: String): List<String> = Store.norm(s).split(" ").filter { it.length >= 3 && it !in STOP }.distinct()

    /** A result counts only if it really talks about the question's own words; otherwise the web hit is just noise. */
    private fun relevant(q: String, vararg texts: String): Boolean {
        val qt = tokens(q)
        if (qt.isEmpty()) return false
        val words = Store.norm(texts.joinToString(" ")).split(" ").filter { it.isNotEmpty() }
        val hits = qt.count { t -> words.any { w -> w == t || w.contains(t) || (t.length >= 4 && Fuzzy.close(w, t)) } }
        return hits >= 1 && hits * 2 >= qt.size
    }

    private fun clean(html: String): String =
        Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    private fun ddgResults(q: String): List<R> = try {
        val page = Net.get("https://html.duckduckgo.com/html/?q=${Net.enc(q)}", ua = UA)
        val out = ArrayList<R>()
        for (part in page.split("class=\"result__a\"").drop(1)) {
            val href = Regex("href=\"([^\"]+)\"").find(part)?.groupValues?.get(1) ?: continue
            if (href.contains("y.js") || href.contains("ad_provider")) continue
            val title = Regex(">(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(part)?.groupValues?.get(1)?.let { clean(it) } ?: continue
            val snip = Regex("class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(part)?.groupValues?.get(1)?.let { clean(it) } ?: ""
            var link = href
            Regex("uddg=([^&]+)").find(href)?.let { link = URLDecoder.decode(it.groupValues[1], "UTF-8") }
            val host = try { URI(if (link.startsWith("//")) "https:$link" else link).host?.removePrefix("www.") ?: "" } catch (e: Exception) { "" }
            if (title.isNotBlank()) out.add(R(title, snip, host))
            if (out.size >= 4) break
        }
        out
    } catch (e: Exception) {
        emptyList()
    }

    private fun wiki(q: String): String? {
        for (lang in listOf("hi", "en")) {
            try {
                val s = JSONObject(Net.get("https://$lang.wikipedia.org/w/api.php?action=query&list=search&srsearch=${Net.enc(q)}&format=json&srlimit=1&utf8=1"))
                val arr = s.getJSONObject("query").getJSONArray("search")
                if (arr.length() == 0) continue
                val title = arr.getJSONObject(0).getString("title")
                val sum = JSONObject(Net.get("https://$lang.wikipedia.org/api/rest_v1/page/summary/" + Net.enc(title).replace("+", "%20")))
                val ex = sum.optString("extract")
                if (ex.isNotBlank() && relevant(q, title, ex.take(300))) return "सर, " + shorten(q, title, ex) + "\n(स्रोत: $lang.wikipedia.org)"
            } catch (e: Exception) {
            }
        }
        return null
    }
}
