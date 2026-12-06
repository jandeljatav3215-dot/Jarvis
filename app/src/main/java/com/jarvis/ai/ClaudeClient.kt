package com.jarvis.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

class ClaudeException(val userMessage: String) : Exception(userMessage)

object ClaudeClient {
    private const val URL_API = "https://api.anthropic.com/v1/messages"

    suspend fun chat(apiKey: String, model: String, system: String, history: List<Msg>): String =
        withContext(Dispatchers.IO) {
            // API needs alternating roles starting with "user": merge consecutive same-role messages.
            val merged = ArrayList<Pair<String, String>>()
            for (m in history) {
                if (merged.isNotEmpty() && merged.last().first == m.role) {
                    merged[merged.lastIndex] = m.role to (merged.last().second + "\n" + m.text)
                } else merged.add(m.role to m.text)
            }
            while (merged.isNotEmpty() && merged.first().first != "user") merged.removeAt(0)

            val msgs = JSONArray()
            merged.forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
            val body = JSONObject()
                .put("model", model)
                .put("max_tokens", 400)
                .put("system", system)
                .put("messages", msgs)

            var conn: HttpURLConnection? = null
            try {
                conn = (URL(URL_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 45000
                    doOutput = true
                    setRequestProperty("content-type", "application/json")
                    setRequestProperty("x-api-key", apiKey)
                    setRequestProperty("anthropic-version", "2023-06-01")
                }
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                when {
                    code in 200..299 -> {
                        val content = JSONObject(text).getJSONArray("content")
                        val sb = StringBuilder()
                        for (i in 0 until content.length()) {
                            val c = content.getJSONObject(i)
                            if (c.optString("type") == "text") sb.append(c.getString("text"))
                        }
                        sb.toString().trim().ifEmpty { throw ClaudeException("सर, मुझे कोई उत्तर प्राप्त नहीं हुआ।") }
                    }
                    code == 401 -> throw ClaudeException("सर, API Key अमान्य है। कृपया सेटिंग्स में जाँचिए।")
                    code == 403 -> throw ClaudeException("सर, इस API Key को अनुमति नहीं है।")
                    code == 404 -> throw ClaudeException("सर, चुना हुआ मॉडल उपलब्ध नहीं है। सेटिंग्स में मॉडल का नाम जाँचिए।")
                    code == 429 -> throw ClaudeException("सर, अभी बहुत अनुरोध हो गए हैं। थोड़ी देर बाद प्रयास कीजिए।")
                    code >= 500 -> throw ClaudeException("सर, AI सर्वर अभी व्यस्त है। कुछ देर बाद प्रयास कीजिए।")
                    else -> throw ClaudeException("सर, AI से त्रुटि मिली (कोड $code)।")
                }
            } catch (e: ClaudeException) {
                throw e
            } catch (e: UnknownHostException) {
                throw ClaudeException("सर, इंटरनेट कनेक्शन उपलब्ध नहीं है।")
            } catch (e: SocketTimeoutException) {
                throw ClaudeException("सर, कनेक्शन टाइम-आउट हो गया। फिर से प्रयास कीजिए।")
            } catch (e: Exception) {
                throw ClaudeException("सर, AI से संपर्क नहीं हो सका।")
            } finally {
                conn?.disconnect()
            }
        }
}
