package com.jarvis.ai

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.MediaStore
import java.util.Calendar
import java.util.Locale

/**
 * Hands work to other apps through normal Android intents: Maps, YouTube, music, Calendar, e-mail and sharing.
 * JARVIS only prepares things; the other app opens and the final tap (save / send / play) stays with the user.
 */
object AppLinks {
    private fun installed(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getLaunchIntentForPackage(pkg) != null
    } catch (e: Exception) {
        false
    }

    private fun hw(words: List<String>, vararg t: String): Boolean = Extras.hw(words, *t)

    private fun tokens(original: String): List<String> =
        original.trim().trimEnd('।', '.', '?', '!').split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun clean(t: String) = t.lowercase().trim(',', '.', ':', '"', '“', '”', '।')

    private fun rest(original: String, fill: Set<String>): String =
        tokens(original).filter { clean(it) !in fill }.joinToString(" ").trim()

    suspend fun handle(ctx: Context, original: String, words: List<String>, history: List<Msg>): Reply? {
        if (words.size > 18) return null
        val low = tokens(original).map { clean(it) }

        // ---------------- Web search ----------------
        val netW = hw(words, "वेब", "web", "इंटरनेट", "internet", "नेट", "net", "ऑनलाइन", "online")
        val findW = hw(words, "खोजो", "सर्च", "search", "ढूंढो", "ढूँढो", "dhundo", "देखो", "पता", "khojo", "dekho")
        if (netW && findW && words.size <= 14 && !hw(words, "गाना", "गाने", "song", "songs", "music", "म्यूजिक", "चलाओ", "play")) {
            val q = rest(original, setOf(
                "वेब", "web", "इंटरनेट", "internet", "नेट", "net", "ऑनलाइन", "online", "पर", "पे", "par", "pe", "में", "खोजो", "सर्च", "search", "ढूंढो", "ढूँढो", "dhundo", "देखो",
                "पता", "करो", "karo", "कर", "के", "बारे", "bare", "में", "से", "मुझे", "mujhe", "khojo", "dekho", "for", "on", "about", "का", "की", "ka", "ki", "है", "hai", "kya", "क्या"
            ))
            if (q.isEmpty()) return Reply("सर, इंटरनेट पर क्या खोजूँ?")
            return Reply(Web.search(q))
        }

        // ---------------- Photo editor ----------------
        if (words.size <= 8 && hw(words, "फोटो", "फ़ोटो", "photo", "image", "चित्र", "तस्वीर", "पिक्चर", "picture") &&
            hw(words, "एडिट", "edit", "एडिटर", "editor", "सुधारो", "बदलो", "filter", "फिल्टर", "फ़िल्टर") &&
            !hw(words, "पूछो", "बताओ", "क्या")) {
            Jarvis.openEditor.value = true
            return Reply("सर, फ़ोटो एडिटर खोल रहा हूँ।")
        }

        // ---------------- YouTube ----------------
        val ytW = hw(words, "youtube", "यूट्यूब", "यूटयूब", "yutub", "utube")
        val playW = hw(words, "चलाओ", "play", "सर्च", "search", "खोजो", "ढूंढो", "ढूँढो", "dhundo", "देखना", "देखूँगा", "सुनाओ", "लगाओ", "बजाओ", "chalao", "लगा")
        if (ytW && playW) {
            val q = rest(original, setOf(
                "youtube", "यूट्यूब", "यूटयूब", "yutub", "utube", "पर", "पे", "par", "pe", "में", "से", "चलाओ", "play", "सर्च", "search", "करो", "खोजो", "ढूंढो", "ढूँढो",
                "dhundo", "वीडियो", "video", "देखना", "सुनाओ", "लगाओ", "लगा", "बजाओ", "chalao", "karo", "को", "ko", "दो", "do", "मुझे", "mujhe", "एक", "ek", "on", "for", "me"
            ))
            if (q.isEmpty()) return Reply("सर, YouTube पर क्या खोजूँ या चलाऊँ?")
            return youtube(ctx, q)
        }

        // ---------------- Music ----------------
        val musicW = hw(words, "गाना", "गाने", "song", "songs", "gaana", "gana", "म्यूजिक", "music", "संगीत", "सॉन्ग")
        val spotifyW = hw(words, "spotify", "स्पॉटिफाई", "स्पोटिफाई")
        val musicVerb = hw(words, "चलाओ", "play", "सुनाओ", "बजाओ", "लगाओ", "सुनना", "सुनूँगा", "bajao", "chalao", "लगा")
        if ((musicW || spotifyW) && musicVerb) {
            val q = rest(original, setOf(
                "गाना", "गाने", "song", "songs", "gaana", "gana", "म्यूजिक", "music", "संगीत", "सॉन्ग", "चलाओ", "play", "सुनाओ", "बजाओ", "लगाओ", "सुनना", "सुनूँगा",
                "bajao", "chalao", "spotify", "स्पॉटिफाई", "स्पोटिफाई", "पर", "पे", "par", "pe", "का", "की", "के", "ka", "ki", "ke", "एक", "ek", "कोई", "koi", "मुझे", "mujhe",
                "वाला", "वाली", "wala", "wali", "है", "hai", "लगा", "करो", "karo", "दो", "do", "on"
            ))
            return music(ctx, q, spotifyW)
        }

        // ---------------- Maps ----------------
        val routeW = hw(words, "रास्ता", "रास्ते", "route", "navigate", "नेविगेट", "directions", "नेविगेशन", "navigation", "rasta", "raasta") ||
            original.contains("ले चलो") || original.contains("लेकर चलो")
        val nearW = Regex("पास\\s+(?:का|की|के|में|वाला|वाली)|nearby|near\\s+me|नज़दीक|नजदीक|आसपास|paas\\s+(?:ka|ki|ke)", RegexOption.IGNORE_CASE).containsMatchIn(original)
        val mapFill = setOf(
            "का", "की", "के", "ka", "ki", "ke", "रास्ता", "रास्ते", "route", "navigate", "नेविगेट", "directions", "नेविगेशन", "navigation", "rasta", "raasta",
            "बताओ", "बताइए", "batao", "bata", "दिखाओ", "dikhao", "चलो", "ले", "लेकर", "तक", "to", "मुझे", "mujhe", "map", "maps", "मैप", "मैप्स", "नक्शा", "पर", "में",
            "जाना", "है", "hai", "करो", "karo", "me", "mein", "google", "गूगल", "खोजो", "खोलो", "ढूंढो", "ढूँढो", "पास", "nearby", "near", "नज़दीक", "नजदीक", "आसपास", "paas", "najdik", "स्थित", "कहाँ", "कहां", "kahan"
        )
        if (words.size <= 9 && (routeW || nearW)) {
            val place = rest(original, mapFill)
            if (place.isEmpty()) return Reply(if (nearW) "सर, पास में क्या खोजूँ? जैसे \"पास का पेट्रोल पंप\"।" else "सर, किस जगह का रास्ता बताऊँ?")
            val maps = "com.google.android.apps.maps"
            return if (nearW && !routeW) {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place)))
                if (installed(ctx, maps)) i.setPackage(maps)
                Reply("सर, पास के \"$place\" Maps में खोल रहा हूँ।", i, "Maps")
            } else {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(place)))
                if (installed(ctx, maps)) i.setPackage(maps)
                Reply("सर, \"$place\" का रास्ता Maps में खोल रहा हूँ। चलना शुरू करने का बटन आपको दबाना होगा।", i, "Maps")
            }
        }

        // ---------------- Calendar ----------------
        val calW = hw(words, "कैलेंडर", "calendar", "इवेंट", "event", "kailendar")
        val addW = hw(words, "बनाओ", "जोड़ो", "जोड़", "add", "लगाओ", "डालो", "सेट", "schedule", "create", "banao", "jodo", "लिखो", "दर्ज")
        if (calW && addW) return calendar(original)

        // ---------------- E-mail ----------------
        val mailW = hw(words, "ईमेल", "email", "मेल", "mail", "gmail", "जीमेल", "imail")
        val mailVerb = hw(words, "भेजो", "लिखो", "send", "compose", "बनाओ", "करो", "bhejo", "likho", "भेजना", "लिखना", "लिख")
        if (mailW && mailVerb && !hw(words, "पढ़ो", "खोलो", "open", "दिखाओ", "आया", "inbox")) return email(ctx, original)

        // ---------------- Share to Telegram / Instagram / ... ----------------
        val apps = mapOf(
            "telegram" to "org.telegram.messenger", "टेलीग्राम" to "org.telegram.messenger",
            "instagram" to "com.instagram.android", "इंस्टाग्राम" to "com.instagram.android",
            "facebook" to "com.facebook.katana", "फेसबुक" to "com.facebook.katana",
            "messenger" to "com.facebook.orca", "मैसेंजर" to "com.facebook.orca",
            "snapchat" to "com.snapchat.android", "स्नैपचैट" to "com.snapchat.android",
            "signal" to "org.thoughtcrime.securesms", "सिग्नल" to "org.thoughtcrime.securesms",
            "twitter" to "com.twitter.android", "ट्विटर" to "com.twitter.android",
            "linkedin" to "com.linkedin.android", "लिंक्डइन" to "com.linkedin.android"
        )
        val appKey = low.firstOrNull { it in apps }
        val shareVerb = hw(words, "भेजो", "शेयर", "share", "भेज", "post", "bhejo", "send", "डालो", "करो")
        val plainShare = hw(words, "शेयर", "share") && hw(words, "करो", "karo", "kar", "do", "दो", "कर") && appKey == null &&
            !hw(words, "market", "मार्केट", "price", "भाव", "बाजार", "बाज़ार")
        if ((appKey != null && shareVerb) || plainShare) {
            val fill = apps.keys + setOf(
                "को", "ko", "पर", "पे", "par", "pe", "भेजो", "शेयर", "share", "भेज", "post", "bhejo", "send", "डालो", "करो", "karo", "कि", "ki", "that", "मैसेज", "message",
                "में", "से", "on", "via", "to", "दो", "do", "कर", "kar", "के", "ke", "द्वारा"
            )
            val m = low.indexOfFirst { it == "कि" || it == "ki" || it == "that" }
            var body = if (m >= 0 && m + 1 < low.size) tokens(original).drop(m + 1).joinToString(" ") else rest(original, fill)
            val refersLast = low.any { it in setOf("यह", "ये", "इसे", "isko", "yeh", "ye", "इसको", "जवाब", "answer", "उत्तर") }
            if ((body.isEmpty() || (refersLast && body.split(" ").size <= 2))) {
                body = history.lastOrNull { it.role == "assistant" }?.text.orEmpty()
            }
            if (body.isEmpty()) return Reply("सर, क्या भेजना है? जैसे \"टेलीग्राम पर भेजो कि मैं पहुँच गया\"।")
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
            val pkg = appKey?.let { apps[it] }
            return if (pkg != null && installed(ctx, pkg)) {
                i.setPackage(pkg)
                Reply("सर, संदेश तैयार है। खुलने वाले ऐप में संपर्क चुनकर भेज दीजिए।", i, appKey ?: "शेयर")
            } else {
                val note = if (pkg != null) "वह ऐप नहीं मिला, इसलिए शेयर सूची खोल रहा हूँ।" else "शेयर सूची खोल रहा हूँ।"
                Reply("सर, $note", Intent.createChooser(i, "कहाँ भेजें"), "शेयर")
            }
        }
        return null
    }

    // ------------------------------------------------------------------ pieces
    private fun youtube(ctx: Context, q: String): Reply {
        val yt = "com.google.android.youtube"
        return if (installed(ctx, yt)) {
            val i = Intent(Intent.ACTION_SEARCH).setPackage(yt).putExtra(SearchManager.QUERY, q)
            Reply("सर, YouTube पर \"$q\" खोज रहा हूँ। चलाने के लिए वीडियो आपको चुनना होगा।", i, "YouTube")
        } else {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q)))
            Reply("सर, YouTube ऐप नहीं मिला, ब्राउज़र में \"$q\" खोल रहा हूँ।", i, "YouTube")
        }
    }

    private fun music(ctx: Context, q: String, spotify: Boolean): Reply {
        if (q.isEmpty()) return Reply("सर, कौन सा गाना चलाऊँ?")
        val play = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .putExtra(SearchManager.QUERY, q)
        val sp = "com.spotify.music"
        if (spotify && installed(ctx, sp)) {
            play.setPackage(sp)
            return Reply("सर, Spotify में \"$q\" चलाने की कोशिश कर रहा हूँ।", play, "Spotify")
        }
        val handlers = try { ctx.packageManager.queryIntentActivities(play, 0) } catch (e: Exception) { emptyList() }
        if (handlers.isNotEmpty()) return Reply("सर, \"$q\" म्यूज़िक ऐप में चलाने की कोशिश कर रहा हूँ।", play, "म्यूज़िक")
        return youtube(ctx, "$q song")
    }

    private val clockRe = Regex(
        "(?:(सुबह|सवेरे|दोपहर|शाम|रात|morning|afternoon|evening|night)\\s*(?:के\\s*)?)?(\\d{1,2})(?::(\\d{2}))?\\s*(बजे|बजकर|baje|am|pm)",
        RegexOption.IGNORE_CASE
    )
    private val clock24Re = Regex("\\b(\\d{1,2}):(\\d{2})\\b")
    private val weekdays = mapOf(
        "रविवार" to Calendar.SUNDAY, "सोमवार" to Calendar.MONDAY, "मंगलवार" to Calendar.TUESDAY, "बुधवार" to Calendar.WEDNESDAY,
        "गुरुवार" to Calendar.THURSDAY, "शुक्रवार" to Calendar.FRIDAY, "शनिवार" to Calendar.SATURDAY,
        "sunday" to Calendar.SUNDAY, "monday" to Calendar.MONDAY, "tuesday" to Calendar.TUESDAY, "wednesday" to Calendar.WEDNESDAY,
        "thursday" to Calendar.THURSDAY, "friday" to Calendar.FRIDAY, "saturday" to Calendar.SATURDAY
    )

    private fun calendar(original: String): Reply {
        var text = original
        val cal = Calendar.getInstance()
        var hour = -1
        var minute = 0
        var explicitDay = false
        var dayShift = 0

        clockRe.find(text)?.let { m ->
            val per = m.groupValues[1].lowercase()
            var h = m.groupValues[2].toInt()
            minute = m.groupValues[3].toIntOrNull() ?: 0
            val suf = m.groupValues[4].lowercase()
            when {
                suf == "pm" -> if (h < 12) h += 12
                suf == "am" -> if (h == 12) h = 0
                per == "रात" || per == "night" -> if (h == 12) { h = 0; dayShift += 1 } else if (h in 6..11) h += 12
                per == "शाम" || per == "evening" -> if (h < 12) h += 12
                per == "दोपहर" || per == "afternoon" -> if (h in 1..6) h += 12
                per.isNotEmpty() -> {}
                h in 1..6 -> h += 12
            }
            hour = h.coerceIn(0, 23)
            text = text.replace(m.value, " ")
        } ?: clock24Re.find(text)?.let { m ->
            hour = m.groupValues[1].toInt().coerceIn(0, 23)
            minute = m.groupValues[2].toInt().coerceIn(0, 59)
            text = text.replace(m.value, " ")
        }

        val lowTokens = tokens(text).map { clean(it) }
        for (t in lowTokens) {
            when {
                t == "कल" || t == "kal" || t == "tomorrow" -> { dayShift += 1; explicitDay = true }
                t == "परसों" || t == "parso" -> { dayShift += 2; explicitDay = true }
                t == "आज" || t == "aaj" || t == "today" -> explicitDay = true
                t in weekdays -> {
                    val target = weekdays.getValue(t)
                    var diff = (target - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                    if (diff == 0) diff = 7
                    dayShift += diff; explicitDay = true
                }
            }
        }
        cal.add(Calendar.DAY_OF_YEAR, dayShift)
        if (hour >= 0) {
            cal.set(Calendar.HOUR_OF_DAY, hour); cal.set(Calendar.MINUTE, minute); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            if (!explicitDay && cal.timeInMillis < System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
        } else {
            cal.set(Calendar.HOUR_OF_DAY, 9); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        }

        val fill = weekdays.keys + setOf(
            "कैलेंडर", "calendar", "इवेंट", "event", "kailendar", "में", "को", "पर", "का", "की", "के", "एक", "नया", "नई", "बनाओ", "जोड़ो", "जोड़", "add", "लगाओ", "डालो", "सेट",
            "schedule", "create", "banao", "jodo", "लिखो", "दर्ज", "करो", "कर", "दो", "for", "at", "on", "to", "the", "a", "कल", "kal", "tomorrow", "परसों", "parso", "आज", "aaj",
            "today", "बजे", "baje", "me", "mein", "ka", "ki", "ke", "ko", "सुबह", "शाम", "रात", "दोपहर", "सवेरे", "के", "लिए"
        )
        val title = tokens(text).filter { clean(it) !in fill }.joinToString(" ").trim().ifEmpty { "इवेंट" }

        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, cal.timeInMillis)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, cal.timeInMillis + 3_600_000L)
        val whenText = java.text.SimpleDateFormat("d MMM, HH:mm", Locale("hi", "IN")).format(cal.time)
        val tail = if (hour >= 0) "$whenText के लिए" else "तारीख ${java.text.SimpleDateFormat("d MMM", Locale("hi", "IN")).format(cal.time)}, समय कैलेंडर में चुन लीजिए,"
        return Reply("सर, कैलेंडर में \"$title\" $tail तैयार है। सेव का बटन आपको दबाना होगा।", i, "कैलेंडर")
    }

    private val addrRe = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

    private suspend fun email(ctx: Context, original: String): Reply {
        val addr = addrRe.find(original)?.value
        var t = if (addr != null) original.replace(addr, " ") else original
        t = t.trim().trimEnd('।', '.', '?', '!')
        val toks = tokens(t)
        val m = toks.indexOfFirst { clean(it) in setOf("कि", "ki", "that", "विषय", "subject") }
        val fill = setOf(
            "ईमेल", "email", "मेल", "mail", "gmail", "जीमेल", "imail", "भेजो", "लिखो", "send", "compose", "बनाओ", "करो", "bhejo", "likho", "भेजना", "लिखना", "लिख", "को", "ko",
            "पर", "पे", "में", "से", "to", "एक", "ek", "दो", "do", "कर", "kar", "के", "लिए", "ke", "liye", "ka", "का", "की", "ki", "कि", "that"
        )
        var body = if (m >= 0 && m + 1 < toks.size) toks.drop(m + 1).joinToString(" ") else ""
        val topic = if (body.isEmpty()) toks.filter { clean(it) !in fill }.joinToString(" ").trim() else ""
        var subject = ""
        if (body.isEmpty() && topic.isNotEmpty()) {
            val draft = Assistant.aiOnce(
                ctx,
                "तुम ईमेल लिखने वाले सहायक हो। उपयोगकर्ता के विषय पर छोटा, विनम्र ईमेल लिखो, उसी भाषा में जिसमें विषय दिया गया है (हिंदी हो तो हिंदी)। उत्तर ठीक इस रूप में दो:\nSUBJECT: <एक पंक्ति>\nBODY: <ईमेल का मुख्य भाग, अभिवादन और अंत में नाम का स्थान छोड़कर>",
                topic
            )
            if (draft != null) {
                val sj = Regex("SUBJECT:\\s*(.+)").find(draft)?.groupValues?.get(1)?.trim()
                val bd = Regex("BODY:\\s*(.*)", RegexOption.DOT_MATCHES_ALL).find(draft)?.groupValues?.get(1)?.trim()
                if (!sj.isNullOrEmpty()) subject = sj
                if (!bd.isNullOrEmpty()) body = bd
            }
            if (body.isEmpty()) body = topic
        }
        if (subject.isEmpty() && body.isNotEmpty()) subject = body.split(" ").take(6).joinToString(" ")
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        if (addr != null) i.putExtra(Intent.EXTRA_EMAIL, arrayOf(addr))
        if (subject.isNotEmpty()) i.putExtra(Intent.EXTRA_SUBJECT, subject)
        if (body.isNotEmpty()) i.putExtra(Intent.EXTRA_TEXT, body)
        val who = addr?.let { " ($it के लिए)" } ?: " (पता आप भर दीजिए)"
        return Reply("सर, ईमेल का मसौदा तैयार है$who। भेजने का बटन आपको दबाना होगा।", i, "ईमेल")
    }
}
