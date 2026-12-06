package com.jarvis.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

object GeminiClient {
    suspend fun chat(apiKey: String, model: String, system: String, history: List<Msg>): String =
        withContext(Dispatchers.IO) {
            val merged = ArrayList<Pair<String, String>>()
            for (m in history) {
                val role = if (m.role == "user") "user" else "model"
                if (merged.isNotEmpty() && merged.last().first == role) {
                    merged[merged.lastIndex] = role to (merged.last().second + "\n" + m.text)
                } else merged.add(role to m.text)
            }
            while (merged.isNotEmpty() && merged.first().first != "user") merged.removeAt(0)

            val contents = JSONArray()
            merged.forEach {
                contents.put(JSONObject().put("role", it.first)
                    .put("parts", JSONArray().put(JSONObject().put("text", it.second))))
            }
            val body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .put("generationConfig", JSONObject().put("maxOutputTokens", 1024))

            var conn: HttpURLConnection? = null
            try {
                conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 45000
                    doOutput = true
                    setRequestProperty("content-type", "application/json")
                    setRequestProperty("x-goog-api-key", apiKey)
                }
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                when {
                    code in 200..299 -> {
                        val parts = JSONObject(text).getJSONArray("candidates").getJSONObject(0)
                            .getJSONObject("content").getJSONArray("parts")
                        val sb = StringBuilder()
                        for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
                        sb.toString().trim().ifEmpty { throw ClaudeException("सर, मुझे कोई उत्तर प्राप्त नहीं हुआ।") }
                    }
                    code == 400 || code == 401 || code == 403 -> throw ClaudeException("सर, Gemini API Key अमान्य है या अनुमति नहीं है। सेटिंग्स में जाँचिए।")
                    code == 404 -> throw ClaudeException("सर, चुना हुआ मॉडल उपलब्ध नहीं है। सेटिंग्स में मॉडल का नाम जाँचिए।")
                    code == 429 -> throw ClaudeException("सर, मुफ़्त सीमा पूरी हो गई है। थोड़ी देर बाद प्रयास कीजिए।")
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
