package com.jarvis.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Owner's face memory. Works only for the owner's own face, only on this phone, with no internet.
 * It is a convenience ("is this photo me?"), never a lock or a security check.
 *
 * How it copes with age differences: the owner adds photos from different ages (childhood, teen, young, recent),
 * each is stored as a separate template. A new photo is compared with every template AND with the average of each age group,
 * and the best match counts. Photos the owner confirms ("हाँ, यह मैं हूँ") are added as new templates, so the memory grows.
 */
object FaceId {
    val TAGS = listOf("बचपन", "किशोर", "जवानी", "हाल की")
    private const val CONFIRMED = "पुष्ट"
    private const val MAX_TEMPLATES = 60
    private const val MIN_FACE_PX = 70
    private const val DUPLICATE = 0.97f

    // Untuned starting points; the score is always shown so they can be adjusted from real results.
    private const val SURE = 0.62f
    private const val SURE_WITH_SUPPORT = 0.50f
    private const val SUPPORT = 0.38f
    private const val MAYBE = 0.40f

    class Tpl(val id: String, val tag: String, val ts: Long, val emb: FloatArray)

    private var cache: List<Tpl>? = null

    // The face most recently checked, kept only in memory so the owner can confirm it.
    private var lastEmb: FloatArray? = null
    private var lastCrop: Bitmap? = null
    private var lastTs = 0L

    private fun enc(v: FloatArray): String {
        val b = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (x in v) b.putFloat(x)
        return Base64.encodeToString(b.array(), Base64.NO_WRAP)
    }

    private fun dec(s: String): FloatArray? = try {
        val b = ByteBuffer.wrap(Base64.decode(s, Base64.NO_WRAP)).order(ByteOrder.LITTLE_ENDIAN)
        if (b.remaining() != FaceEngine.DIM * 4) null else FloatArray(FaceEngine.DIM) { b.getFloat() }
    } catch (_: Exception) {
        null
    }

    @Synchronized
    fun templates(): List<Tpl> {
        cache?.let { return it }
        val out = ArrayList<Tpl>()
        try {
            val raw = Jarvis.store.faceData
            if (raw.isNotEmpty()) {
                val a = JSONObject(raw).getJSONArray("t")
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val e = dec(o.getString("e")) ?: continue
                    out.add(Tpl(o.getString("id"), o.optString("tag"), o.optLong("ts"), e))
                }
            }
        } catch (_: Exception) {
        }
        cache = out
        return out
    }

    @Synchronized
    private fun save(list: List<Tpl>) {
        val a = JSONArray()
        for (t in list) a.put(JSONObject().put("id", t.id).put("tag", t.tag).put("ts", t.ts).put("e", enc(t.emb)))
        Jarvis.store.faceData = JSONObject().put("v", 1).put("t", a).toString()
        cache = list
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "faces").apply { mkdirs() }

    fun thumb(ctx: Context, id: String): Bitmap? = try {
        BitmapFactory.decodeFile(File(dir(ctx), "$id.jpg").path)
    } catch (_: Throwable) {
        null
    }

    fun counts(): Map<String, Int> = templates().groupingBy { it.tag }.eachCount()

    fun summary(): String {
        val t = templates()
        if (t.isEmpty()) return "सर, मेरे पास आपके चेहरे का कोई नमूना नहीं है। \"मेरा चेहरा जोड़ो\" कहिए।"
        val c = counts()
        val parts = (TAGS + CONFIRMED).filter { (c[it] ?: 0) > 0 }.joinToString(", ") { "$it ${c[it]}" }
        return "सर, मेरे पास आपके चेहरे के ${t.size} नमूने हैं ($parts)। अलग-अलग उम्र की फ़ोटो जोड़ने से पहचान बेहतर होती है।"
    }

    /** Adds a template. Returns a Hindi message and whether it was stored. */
    @Synchronized
    fun add(ctx: Context, tag: String, f: FaceEngine.Found): Pair<Boolean, String> {
        if (f.width < MIN_FACE_PX) return false to "चेहरा बहुत छोटा है। पास से या बड़ी फ़ोटो लीजिए।"
        val cur = templates()
        val best = cur.maxOfOrNull { FaceEngine.cosine(it.emb, f.emb) } ?: 0f
        if (best >= DUPLICATE) return false to "यह फ़ोटो पहले जैसी ही है, इसलिए दोबारा नहीं जोड़ी।"
        var list: List<Tpl> = cur
        if (list.size >= MAX_TEMPLATES) {
            // Drop the most repetitive one (the confirmed photos first), so the variety is kept.
            val pool = list.filter { it.tag == CONFIRMED }.ifEmpty { list }
            val victim = pool.maxByOrNull { t -> list.filter { it !== t }.maxOfOrNull { FaceEngine.cosine(it.emb, t.emb) } ?: 0f }
            if (victim != null) {
                try { File(dir(ctx), "${victim.id}.jpg").delete() } catch (_: Exception) {}
                list = list.filter { it !== victim }
            }
        }
        val id = java.lang.Long.toHexString(System.currentTimeMillis()) + java.lang.Integer.toHexString((Math.random() * 65535).toInt())
        try {
            val small = Bitmap.createScaledBitmap(f.crop, 112, 112, true)
            File(dir(ctx), "$id.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        } catch (_: Throwable) {
        }
        save(list + Tpl(id, tag, System.currentTimeMillis(), f.emb))
        return true to "चेहरा जुड़ गया ($tag)।"
    }

    @Synchronized
    fun remove(ctx: Context, id: String) {
        try { File(dir(ctx), "$id.jpg").delete() } catch (_: Exception) {}
        save(templates().filter { it.id != id })
    }

    @Synchronized
    fun clearAll(ctx: Context): Int {
        val n = templates().size
        try { dir(ctx).deleteRecursively() } catch (_: Exception) {}
        Jarvis.store.faceData = ""
        cache = emptyList()
        lastEmb = null; lastCrop = null
        return n
    }

    // ---------------------------------------------------------------- matching

    class Verdict(val level: Int, val best: Float, val second: Float)

    private fun centroids(t: List<Tpl>): List<FloatArray> =
        t.groupBy { it.tag }.values.filter { it.size >= 2 }.map { g ->
            val s = FloatArray(FaceEngine.DIM)
            for (x in g) for (i in s.indices) s[i] += x.emb[i]
            var n = 0.0
            for (v in s) n += v * v
            val d = Math.sqrt(n).toFloat().coerceAtLeast(1e-9f)
            FloatArray(s.size) { s[it] / d }
        }

    fun judge(emb: FloatArray): Verdict {
        val t = templates()
        if (t.isEmpty()) return Verdict(0, 0f, 0f)
        val sims = t.map { FaceEngine.cosine(it.emb, emb) }.sortedDescending()
        val cen = centroids(t).maxOfOrNull { FaceEngine.cosine(it, emb) } ?: 0f
        val best = maxOf(sims[0], cen)
        val second = if (sims.size > 1) sims[1] else 0f
        val level = when {
            best >= SURE -> 2
            best >= SURE_WITH_SUPPORT && second >= SUPPORT -> 2
            best >= MAYBE -> 1
            else -> 0
        }
        return Verdict(level, best, second)
    }

    private fun score(v: Float) = String.format(Locale.US, "%d", Math.round(v.coerceIn(0f, 1f) * 100))

    fun hasLast(): Boolean = lastEmb != null && System.currentTimeMillis() - lastTs < 10 * 60 * 1000L

    /** Checks every face in the photo against the owner's templates. */
    suspend fun check(ctx: Context, bmp: Bitmap): String {
        if (templates().isEmpty()) return "सर, पहले अपना चेहरा जोड़ना होगा। \"मेरा चेहरा जोड़ो\" कहिए।"
        val faces = FaceEngine.faces(ctx, bmp)
        lastEmb = null; lastCrop = null
        if (faces.isEmpty()) return "सर, इस फ़ोटो में मुझे कोई चेहरा नहीं मिला।"
        val sb = StringBuilder()
        var bestIdx = -1
        var bestScore = -1f
        faces.forEachIndexed { i, f ->
            val v = judge(f.emb)
            val small = f.width < MIN_FACE_PX
            val head = if (faces.size > 1) "चेहरा ${i + 1} (बाएँ से): " else ""
            val line = when (v.level) {
                2 -> "✅ यह आप ही लगते हैं"
                1 -> "🤔 शायद आप हैं, पक्का नहीं"
                else -> "❌ यह आप नहीं लगते"
            }
            sb.append(head).append(line).append(" (मिलान ${score(v.best)}/100)")
            if (small) sb.append(" — चेहरा छोटा है, भरोसा कम")
            sb.append('\n')
            if (v.best > bestScore && !small) { bestScore = v.best; bestIdx = i }
        }
        if (bestIdx >= 0) {
            val f = faces[bestIdx]
            lastEmb = f.emb; lastCrop = f.crop; lastTs = System.currentTimeMillis()
            sb.append("\nअगर ")
            sb.append(if (faces.size > 1) "चेहरा ${bestIdx + 1}" else "यह")
            sb.append(" आप ही हैं, तो \"हाँ यह मैं हूँ\" कहिए। मैं इसे याद कर लूँगा, अगली बार पहचान बेहतर होगी।")
        }
        sb.append("\n(मिलान संख्या संभावना नहीं है। यह सुविधा सिर्फ़ मदद के लिए है, ताले या सुरक्षा के लिए नहीं।)")
        return sb.toString().trim()
    }

    suspend fun checkUri(ctx: Context, uri: Uri): String {
        val bmp = FaceEngine.load(ctx, uri) ?: return "सर, फ़ोटो खोली नहीं जा सकी।"
        return check(ctx, bmp)
    }

    /** The owner confirmed the last checked face is them: it is learned. */
    fun confirmLast(ctx: Context): String {
        val e = lastEmb; val c = lastCrop
        if (e == null || c == null || !hasLast()) return "सर, पुष्टि के लिए पहले कोई फ़ोटो जँचवाइए: फ़ोटो भेजकर पूछिए \"क्या इसमें मैं हूँ?\""
        val (ok, msg) = add(ctx, CONFIRMED, FaceEngine.Found(android.graphics.Rect(0, 0, MIN_FACE_PX, MIN_FACE_PX), c, e))
        lastEmb = null; lastCrop = null
        return if (ok) "ठीक है सर, यह चेहरा याद कर लिया। कुल ${templates().size} नमूने।" else "सर, $msg"
    }

    fun denyLast(): String {
        lastEmb = null; lastCrop = null
        return "ठीक है सर, इसे याद नहीं किया।"
    }

    /** Voice/text commands about the face memory. Returns null when the sentence is about something else. */
    fun command(ctx: Context, words: List<String>): Reply? {
        if (words.size > 8) return null
        val faceW = Extras.hw(words, "चेहरा", "चेहरे", "चेहरों")
        if (faceW) {
            when {
                Extras.hw(words, "मिटाओ", "हटाओ", "डिलीट", "delete", "clear", "मिटा", "हटा") -> {
                    val n = clearAll(ctx)
                    return Reply(if (n > 0) "सर, आपके चेहरे के $n नमूने मिटा दिए।" else "सर, मिटाने के लिए कोई चेहरा नहीं था।")
                }
                Extras.hw(words, "जानकारी", "स्थिति", "कितने", "कितना", "status") -> return Reply(summary())
                Extras.hw(words, "जोड़ो", "जोड़ें", "जोड़िए", "सेट", "सिखाओ", "add", "register", "दर्ज", "सेव", "पहचान", "पहचानो", "खोलो", "खोलिए", "open", "जाँचो", "जांचो") -> {
                    Jarvis.openFace.value = true
                    return Reply("सर, चेहरा पहचान स्क्रीन खोल रहा हूँ।")
                }
            }
        }
        // "हाँ, यह मैं हूँ" / "यह मैं नहीं हूँ" right after a photo check.
        if (hasLast() && words.size <= 7) {
            val me = words.any { it == "मैं" || it == "मै" || it == "main" }
            val am = words.any { it.startsWith("हू") || it == "hoon" || it == "hun" }
            val ref = words.any { it in setOf("यह", "ये", "इसमें", "हाँ", "हां", "हा", "जी", "yes", "ही", "this", "yeh") }
            val ask = words.any { it in setOf("कौन", "क्या", "kaun", "kya", "कौनसा") }
            if (me && am && ref && !ask) {
                val no = words.any { it in setOf("नहीं", "नही", "nahi", "no", "नहि") }
                return Reply(if (no) denyLast() else confirmLast(ctx))
            }
        }
        return null
    }

    private val askRe = Regex(
        "मैं (ही )?(हूँ|हूं|हु)|मुझे पहचान|मेरा चेहरा|मेरी (ही )?(फोटो|तस्वीर|फ़ोटो)|मेरा फोटो|is this me|am i (in|the one)|recogni[sz]e me|face (check|match)|चेहरा (जाँच|जांच|पहचान|मिला)",
        RegexOption.IGNORE_CASE
    )

    fun isFaceQuestion(q: String): Boolean = q.isNotBlank() && askRe.containsMatchIn(q.replace("\u093C", ""))
}
