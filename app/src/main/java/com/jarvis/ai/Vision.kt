package com.jarvis.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** Sends a photo (camera or gallery) to Gemini or Claude and returns the answer. Needs internet and an API key. */
object Vision {
    const val DEFAULT_Q = "इस चित्र में क्या है? अगर इसमें कोई सवाल, सूत्र या हल करने लायक प्रश्न हो तो उसे चरणों में हल करके हिंदी में समझाइए। जवाब थोड़ा विस्तार से दे सकते हैं।"

    /** Small preview picture for the "photo attached" strip. */
    fun thumb(path: String): Bitmap? {
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / s > 200) s *= 2
            var b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
            val deg = when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90; 3 -> 180; 8 -> 270; else -> 0 }
            if (deg != 0) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
            b
        } catch (e: Throwable) {
            null
        }
    }

    /** Decodes, rotates and shrinks the picture (max 1280 px) and returns base64 JPEG, or null on failure. */
    suspend fun encode(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val cr = ctx.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (longest / sample > 2000) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@withContext null
            val deg = try {
                cr.openInputStream(uri)?.use {
                    when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                        6 -> 90
                        3 -> 180
                        8 -> 270
                        else -> 0
                    }
                } ?: 0
            } catch (e: Exception) {
                0
            }
            if (deg != 0) {
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
            }
            val big = maxOf(bmp.width, bmp.height)
            if (big > 1280) {
                val f = 1280f / big
                bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
            }
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Throwable) {
            null
        }
    }

    private fun fail(code: Int, gem: Boolean): Nothing = throw ClaudeException(
        when {
            code == 400 -> "सर, यह चित्र या अनुरोध AI स्वीकार नहीं कर सका। दूसरा चित्र आज़माइए।"
            code == 401 || code == 403 -> "सर, ${if (gem) "Gemini" else "Claude"} API Key अमान्य है या अनुमति नहीं है। सेटिंग्स में जाँचिए।"
            code == 404 -> "सर, चुना हुआ मॉडल उपलब्ध नहीं है। सेटिंग्स में मॉडल का नाम जाँचिए।"
            code == 413 -> "सर, चित्र बहुत बड़ा है।"
            code == 429 -> "सर, अभी सीमा पूरी हो गई है। थोड़ी देर बाद प्रयास कीजिए।"
            code >= 500 -> "सर, AI सर्वर अभी व्यस्त है। कुछ देर बाद प्रयास कीजिए।"
            else -> "सर, AI से त्रुटि मिली (कोड $code)।"
        }
    )

    suspend fun ask(st: Store, system: String, prompt0: String, b64: String): String = withContext(Dispatchers.IO) {
        val prompt = prompt0 + Assistant.langSuffix(st, prompt0)
        val gem = st.provider == "gemini"
        val key = if (gem) st.geminiKey else st.apiKey
        val url: String
        val body: JSONObject
        if (gem) {
            url = "https://generativelanguage.googleapis.com/v1beta/models/${st.geminiModel}:generateContent"
            val parts = JSONArray()
                .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64)))
                .put(JSONObject().put("text", prompt))
            body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                .put("generationConfig", JSONObject().put("maxOutputTokens", 1500))
        } else {
            url = "https://api.anthropic.com/v1/messages"
            val content = JSONArray()
                .put(JSONObject().put("type", "image").put("source",
                    JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", b64)))
                .put(JSONObject().put("type", "text").put("text", prompt))
            body = JSONObject().put("model", st.model).put("max_tokens", 900).put("system", system)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 90000
                doOutput = true
                setRequestProperty("content-type", "application/json")
                if (gem) setRequestProperty("x-goog-api-key", key)
                else { setRequestProperty("x-api-key", key); setRequestProperty("anthropic-version", "2023-06-01") }
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) fail(code, gem)
            val sb = StringBuilder()
            if (gem) {
                val parts = JSONObject(text).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
            } else {
                val c = JSONObject(text).getJSONArray("content")
                for (i in 0 until c.length()) {
                    val o = c.getJSONObject(i)
                    if (o.optString("type") == "text") sb.append(o.getString("text"))
                }
            }
            sb.toString().trim().ifEmpty { throw ClaudeException("सर, चित्र से मुझे कोई उत्तर नहीं मिला।") }
        } catch (e: ClaudeException) {
            throw e
        } catch (e: UnknownHostException) {
            throw ClaudeException("सर, इंटरनेट कनेक्शन उपलब्ध नहीं है।")
        } catch (e: SocketTimeoutException) {
            throw ClaudeException("सर, कनेक्शन टाइम-आउट हो गया। फिर से प्रयास कीजिए।")
        } catch (e: Exception) {
            throw ClaudeException("सर, चित्र AI तक नहीं पहुँच सका।")
        } finally {
            conn?.disconnect()
        }
    }
}
