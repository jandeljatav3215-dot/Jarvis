package com.jarvis.ai

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent

/**
 * Phone control through Android's OFFICIAL, permission-based routes only: volume, media keys, brightness, ringer mode,
 * do-not-disturb and auto-rotate. Nothing here reads the screen or taps other apps. Where Android asks the user to allow
 * something once (brightness, do-not-disturb), the matching settings page is opened and the command works after that.
 */
object Control {
    private fun has(n: String, vararg k: String) = k.any { n.contains(it) }

    fun handle(ctx: Context, n: String, words: List<String>): Reply? {
        if (words.size > 9) return null
        volume(ctx, n)?.let { return it }
        media(ctx, n, words)?.let { return it }
        brightness(ctx, n)?.let { return it }
        ringer(ctx, n)?.let { return it }
        rotate(ctx, n)?.let { return it }
        if (has(n, "स्क्रीनशॉट", "screenshot", "स्क्रीन शॉट"))
            return Reply("सर, स्क्रीनशॉट मैं नहीं ले सकता, इसके लिए एक्सेसिबिलिटी जैसी बड़ी अनुमति चाहिए जो मैंने आपकी सुरक्षा के लिए नहीं जोड़ी। पावर और वॉल्यूम-डाउन बटन एक साथ दबाइए।")
        if (has(n, "फोन लॉक", "फ़ोन लॉक", "स्क्रीन लॉक", "स्क्रीन बंद", "लॉक करो"))
            return Reply("सर, फ़ोन लॉक करना या स्क्रीन बंद करना मेरे बस में नहीं है, Android सिर्फ़ विशेष अनुमति वाले ऐप को यह देता है। पावर बटन दबाइए।")
        return null
    }

    // ------------------------------------------------------------ volume
    private fun volume(ctx: Context, n: String): Reply? {
        if (!has(n, "आवाज़", "आवाज", "वॉल्यूम", "volume", "साउंड")) return null
        val up = has(n, "बढ़ा", "ज़्यादा", "ज्यादा", "तेज़", "तेज", "ऊँची", "ऊंची", "up")
        val down = has(n, "घटा", "कम", "धीमी", "धीमा", "धीरे", "नीचे", "down")
        val full = has(n, "फुल", "full", "मैक्स", "max", "पूरी")
        val mute = has(n, "म्यूट", "mute", "बंद")
        val pct = Regex("(\\d{1,3})").find(n)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 && has(n, "प्रतिशत", "percent", "%", "सेट", "करो", "कर दो") }
        if (!up && !down && !full && !mute && pct == null) return null
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val step = maxOf(1, max / 5)
        val target = when {
            pct != null -> Math.round(max * pct / 100f)
            full -> max
            mute -> 0
            up -> cur + step
            else -> cur - step
        }.coerceIn(0, max)
        return try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
            val now = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val p = Math.round(now * 100f / max)
            if (now == target) Reply("ठीक है सर, मीडिया की आवाज़ अब $p% है।")
            else Reply("सर, आवाज़ $p% तक ही हो पाई। फ़ोन ने इससे आगे बदलने नहीं दिया।")
        } catch (e: Exception) {
            Reply("सर, आवाज़ बदलने में दिक्कत आई, वॉल्यूम बटन इस्तेमाल कीजिए।")
        }
    }

    // ------------------------------------------------------------ music keys (play / pause / next / previous)
    private fun media(ctx: Context, n: String, words: List<String>): Reply? {
        if (words.size > 5 || !has(n, "गाना", "गाने", "संगीत", "म्यूजिक", "music", "song", "मीडिया", "वीडियो")) return null
        val (code, said) = when {
            has(n, "अगला", "next", "स्किप", "skip") -> KeyEvent.KEYCODE_MEDIA_NEXT to "अगला गाना"
            has(n, "पिछला", "previous", "पीछे वाला") -> KeyEvent.KEYCODE_MEDIA_PREVIOUS to "पिछला गाना"
            has(n, "रोको", "रोक दो", "पॉज", "pause", "बंद करो", "बंद कर दो", "स्टॉप", "stop") -> KeyEvent.KEYCODE_MEDIA_PAUSE to "रोकने"
            has(n, "फिर से चालू", "फिर चालू", "आगे बढ़ाओ", "resume", "जारी") || (words.size <= 3 && has(n, "चालू करो", "चला दो")) -> KeyEvent.KEYCODE_MEDIA_PLAY to "चालू करने"
            else -> return null
        }
        return try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            Reply("सर, चल रहे संगीत ऐप को $said का आदेश भेज दिया। ऐप ने माना या नहीं, यह मैं देख नहीं सकता।")
        } catch (e: Exception) {
            Reply("सर, संगीत ऐप तक आदेश नहीं पहुँचा।")
        }
    }

    // ------------------------------------------------------------ brightness (needs a one-time "modify system settings" permission)
    private fun brightness(ctx: Context, n: String): Reply? {
        if (!has(n, "ब्राइटनेस", "brightness", "स्क्रीन की चमक", "चमक")) return null
        val up = has(n, "बढ़ा", "ज़्यादा", "ज्यादा", "तेज़", "तेज")
        val down = has(n, "घटा", "कम", "धीमी")
        val full = has(n, "फुल", "full", "मैक्स", "max", "पूरी")
        val pct = Regex("(\\d{1,3})").find(n)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 && has(n, "प्रतिशत", "percent", "%", "सेट", "करो") }
        if (!up && !down && !full && pct == null) return null
        if (!Settings.System.canWrite(ctx)) {
            val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName))
            return Reply("सर, चमक बदलने के लिए Android एक बार आपकी इजाज़त माँगता है। अगली स्क्रीन में JARVIS के आगे स्विच चालू कीजिए, फिर वापस आकर यही आदेश दोहराइए।", i, "चमक की अनुमति")
        }
        return try {
            val cur = Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            val target = when {
                pct != null -> pct * 255 / 100
                full -> 255
                up -> cur + 51
                else -> cur - 51
            }.coerceIn(5, 255)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, target)
            Reply("ठीक है सर, चमक अब लगभग ${target * 100 / 255}% है।")
        } catch (e: Exception) {
            Reply("सर, चमक बदलने में दिक्कत आई। डिस्प्ले सेटिंग से बदल लीजिए।", Intent(Settings.ACTION_DISPLAY_SETTINGS), "डिस्प्ले")
        }
    }

    // ------------------------------------------------------------ ringer mode and do-not-disturb
    private fun ringer(ctx: Context, n: String): Reply? {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val policyOk = nm.isNotificationPolicyAccessGranted
        val askPolicy = Reply("सर, साइलेंट या डू-नॉट-डिस्टर्ब के लिए Android एक बार इजाज़त माँगता है। अगली स्क्रीन में JARVIS के आगे स्विच चालू कीजिए, फिर यही आदेश दोहराइए।",
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), "डू-नॉट-डिस्टर्ब की अनुमति")

        if (has(n, "डू नॉट डिस्टर्ब", "डीएनडी", "dnd", "do not disturb", "परेशान मत")) {
            val on = has(n, "चालू", "लगाओ", "on", "कर दो")
            val off = has(n, "बंद", "हटाओ", "off")
            if (!on && !off) return null
            if (!policyOk) return askPolicy
            nm.setInterruptionFilter(if (on && !off) NotificationManager.INTERRUPTION_FILTER_NONE else NotificationManager.INTERRUPTION_FILTER_ALL)
            return Reply(if (on && !off) "ठीक है सर, डू-नॉट-डिस्टर्ब चालू कर दिया।" else "ठीक है सर, डू-नॉट-डिस्टर्ब बंद कर दिया।")
        }
        val silent = has(n, "साइलेंट", "silent")
        val vib = has(n, "वाइब्रेट", "vibrate", "कंपन")
        val normal = has(n, "नॉर्मल मोड", "रिंग मोड", "रिंगर चालू", "घंटी चालू", "रिंग चालू")
        if (!silent && !vib && !normal) return null
        if (!has(n, "मोड", "करो", "कर दो", "चालू", "लगाओ", "पर")) return null
        return try {
            when {
                vib -> { am.ringerMode = AudioManager.RINGER_MODE_VIBRATE; Reply("ठीक है सर, फ़ोन अब वाइब्रेट मोड पर है।") }
                silent -> { if (!policyOk) askPolicy else { am.ringerMode = AudioManager.RINGER_MODE_SILENT; Reply("ठीक है सर, फ़ोन अब साइलेंट है।") } }
                else -> { am.ringerMode = AudioManager.RINGER_MODE_NORMAL; Reply("ठीक है सर, घंटी चालू कर दी।") }
            }
        } catch (e: Exception) {
            askPolicy
        }
    }

    // ------------------------------------------------------------ auto-rotate
    private fun rotate(ctx: Context, n: String): Reply? {
        if (!has(n, "ऑटो रोटेट", "ऑटो रोटेशन", "auto rotate", "स्क्रीन घूम", "रोटेट")) return null
        val on = has(n, "चालू", "on", "खोलो")
        val off = has(n, "बंद", "off", "लॉक")
        if (!on && !off) return null
        if (!Settings.System.canWrite(ctx)) {
            return Reply("सर, इसके लिए Android एक बार इजाज़त माँगता है। अगली स्क्रीन में JARVIS के आगे स्विच चालू कीजिए, फिर यही आदेश दोहराइए।",
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)), "अनुमति")
        }
        return try {
            Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on && !off) 1 else 0)
            Reply(if (on && !off) "ठीक है सर, ऑटो-रोटेट चालू।" else "ठीक है सर, ऑटो-रोटेट बंद।")
        } catch (e: Exception) {
            Reply("सर, ऑटो-रोटेट बदलने में दिक्कत आई।")
        }
    }
}
