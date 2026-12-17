package com.jarvis.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal object Net {
    fun get(url: String, timeout: Int = 12000, ua: String = "Mozilla/5.0 JARVIS"): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.setRequestProperty("User-Agent", ua)
        c.setRequestProperty("Accept-Language", "hi-IN,hi;q=0.9,en;q=0.8")
        try {
            if (c.responseCode !in 200..299) throw java.io.IOException("http ${c.responseCode}")
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}

/** Weather (Open-Meteo, no key needed) and headlines (Google News RSS). Both need internet. */
object Online {
    private fun wmo(code: Int): String = when (code) {
        0 -> "साफ़ आसमान"
        1, 2 -> "आंशिक बादल"
        3 -> "बादल छाए हैं"
        45, 48 -> "कोहरा"
        in 51..57 -> "बूंदाबांदी"
        in 61..67 -> "बारिश"
        in 71..77 -> "बर्फ़बारी"
        in 80..82 -> "तेज़ बौछारें"
        in 95..99 -> "आंधी-तूफ़ान और बिजली"
        else -> "मिला-जुला मौसम"
    }

    /** One short Hindi weather report. `tomorrow` gives the next day's forecast. */
    suspend fun weather(city: String, tomorrow: Boolean): String = withContext(Dispatchers.IO) {
        try {
            val g = JSONObject(Net.get("https://geocoding-api.open-meteo.com/v1/search?name=${Net.enc(city)}&count=1&language=hi&format=json"))
            val res = g.optJSONArray("results")
            if (res == null || res.length() == 0) {
                "सर, \"$city\" नाम का शहर मुझे नहीं मिला। शहर का नाम फिर से बताइए।"
            } else {
                val r = res.getJSONObject(0)
                val lat = r.getDouble("latitude")
                val lon = r.getDouble("longitude")
                val place = r.optString("name", city)
                val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m" +
                    "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code" +
                    "&timezone=auto&forecast_days=2"
                val f = JSONObject(Net.get(url))
                val d = f.getJSONObject("daily")
                if (tomorrow) {
                    val mx = d.getJSONArray("temperature_2m_max").getDouble(1).toInt()
                    val mn = d.getJSONArray("temperature_2m_min").getDouble(1).toInt()
                    val rain = d.getJSONArray("precipitation_probability_max").optInt(1, 0)
                    val code = d.getJSONArray("weather_code").getInt(1)
                    "सर, $place में कल ${wmo(code)} रहेगा। तापमान $mn से $mx डिग्री सेल्सियस, बारिश की संभावना लगभग $rain प्रतिशत।"
                } else {
                    val c = f.getJSONObject("current")
                    val t = c.getDouble("temperature_2m").toInt()
                    val h = c.getDouble("relative_humidity_2m").toInt()
                    val code = c.getInt("weather_code")
                    val mx = d.getJSONArray("temperature_2m_max").getDouble(0).toInt()
                    val mn = d.getJSONArray("temperature_2m_min").getDouble(0).toInt()
                    val rain = d.getJSONArray("precipitation_probability_max").optInt(0, 0)
                    "सर, $place में अभी ${wmo(code)} है। तापमान $t डिग्री सेल्सियस, नमी $h प्रतिशत। आज $mn से $mx डिग्री रहेगा, बारिश की संभावना लगभग $rain प्रतिशत।"
                }
            }
        } catch (e: Exception) {
            "सर, अभी मौसम की जानकारी नहीं मिल सकी। इंटरनेट जाँचिए और फिर प्रयास कीजिए।"
        }
    }

    private fun unescape(s: String): String = s
        .replace("<![CDATA[", "").replace("]]>", "")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .trim()

    /** Top headlines, optionally for a topic. */
    suspend fun news(topic: String): String = withContext(Dispatchers.IO) {
        try {
            val url = if (topic.isBlank()) "https://news.google.com/rss?hl=hi&gl=IN&ceid=IN:hi"
            else "https://news.google.com/rss/search?q=${Net.enc(topic)}&hl=hi&gl=IN&ceid=IN:hi"
            val xml = Net.get(url)
            val titles = Regex("<item>\\s*<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
                .map { unescape(it.groupValues[1]).substringBeforeLast(" - ") }
                .filter { it.isNotBlank() }
                .take(5).toList()
            if (titles.isEmpty()) "सर, इस विषय पर कोई ताज़ा खबर नहीं मिली।"
            else "सर, ताज़ा सुर्खियाँ (Google News के अनुसार):\n" + titles.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n")
        } catch (e: Exception) {
            "सर, अभी खबरें नहीं मिल सकीं। इंटरनेट जाँचिए और फिर प्रयास कीजिए।"
        }
    }
}
