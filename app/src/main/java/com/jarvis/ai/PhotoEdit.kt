package com.jarvis.ai

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

/** Everything the user can change about a photo. */
data class EditState(
    val rot: Int = 0,               // quarter turns clockwise
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val crop: Int = 0,              // 0 none, 1 = 1:1, 2 = 4:5, 3 = 16:9, 4 = 9:16
    val bright: Float = 0f,         // -100..100
    val contrast: Float = 1f,       // 0.5..2
    val sat: Float = 1f,            // 0..2
    val filter: Int = 0,            // 0 none, 1 B&W, 2 sepia, 3 warm, 4 cool, 5 negative, 6 vivid
    val text: String = "",
    val textPos: Int = 2,           // 0 top, 1 middle, 2 bottom
    val textColor: Int = Color.WHITE
)

/**
 * Offline photo editor engine. No AI and no internet: filters, light and colour, rotate, flip, crop and caption.
 * (Generative edits like "change the background" need a paid image-AI, which this app does not have.)
 */
object PhotoEdit {
    val filterNames = listOf("मूल", "ब्लैक-व्हाइट", "सेपिया", "गर्म", "ठंडा", "नेगेटिव", "विविड")
    val cropNames = listOf("मूल", "1:1", "4:5", "16:9", "9:16")

    fun decode(ctx: Context, uri: Uri, maxSide: Int): Bitmap? {
        return try {
            val cr = ctx.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (longest / sample > maxSide * 2) sample *= 2
            var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
            val deg = try {
                cr.openInputStream(uri)?.use {
                    when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90; 3 -> 180; 8 -> 270; else -> 0 }
                } ?: 0
            } catch (e: Exception) {
                0
            }
            if (deg != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
            scale(bmp, maxSide)
        } catch (e: Throwable) {
            null
        }
    }

    fun scale(b: Bitmap, maxSide: Int): Bitmap {
        val big = maxOf(b.width, b.height)
        if (big <= maxSide) return b
        val f = maxSide.toFloat() / big
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    }

    private fun colorMatrix(s: EditState): ColorMatrix {
        val cm = ColorMatrix()
        when (s.filter) {
            1 -> cm.setSaturation(0f)
            2 -> cm.set(floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            3 -> cm.set(floatArrayOf(1.10f, 0f, 0f, 0f, 8f, 0f, 1.0f, 0f, 0f, 0f, 0f, 0f, 0.88f, 0f, -6f, 0f, 0f, 0f, 1f, 0f))
            4 -> cm.set(floatArrayOf(0.90f, 0f, 0f, 0f, -4f, 0f, 1.0f, 0f, 0f, 0f, 0f, 0f, 1.12f, 0f, 8f, 0f, 0f, 0f, 1f, 0f))
            5 -> cm.set(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
            6 -> cm.setSaturation(1.5f)
        }
        cm.postConcat(ColorMatrix().apply { setSaturation(s.sat) })
        val t = (-0.5f * s.contrast + 0.5f) * 255f + s.bright * 2.55f
        val c = s.contrast
        cm.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        return cm
    }

    fun render(src: Bitmap, s: EditState): Bitmap {
        var b = src
        val m = Matrix()
        if (s.rot % 4 != 0) m.postRotate(90f * (s.rot % 4))
        if (s.flipH) m.postScale(-1f, 1f)
        if (s.flipV) m.postScale(1f, -1f)
        if (!m.isIdentity) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)

        val ratio = when (s.crop) { 1 -> 1f; 2 -> 4f / 5f; 3 -> 16f / 9f; 4 -> 9f / 16f; else -> 0f }
        if (ratio > 0f) {
            val cur = b.width.toFloat() / b.height
            var w = b.width
            var h = b.height
            if (cur > ratio) w = (b.height * ratio).toInt() else h = (b.width / ratio).toInt()
            w = w.coerceIn(1, b.width)
            h = h.coerceIn(1, b.height)
            b = Bitmap.createBitmap(b, (b.width - w) / 2, (b.height - h) / 2, w, h)
        }

        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        p.colorFilter = ColorMatrixColorFilter(colorMatrix(s))
        c.drawBitmap(b, 0f, 0f, p)

        if (s.text.isNotBlank()) {
            val tp = Paint(Paint.ANTI_ALIAS_FLAG)
            tp.color = s.textColor
            tp.typeface = Typeface.DEFAULT_BOLD
            tp.textAlign = Paint.Align.CENTER
            tp.setShadowLayer(out.width * 0.006f + 1f, 0f, 0f, Color.BLACK)
            var size = out.width * 0.08f
            tp.textSize = size
            while (tp.measureText(s.text) > out.width * 0.92f && size > 12f) {
                size *= 0.9f
                tp.textSize = size
            }
            val y = when (s.textPos) { 0 -> size * 1.4f; 1 -> out.height / 2f + size / 3f; else -> out.height - size * 0.8f }
            c.drawText(s.text, out.width / 2f, y, tp)
        }
        return out
    }

    // ------------------------------------------------------------------ typed / spoken commands
    private val textRe = Regex("(?:टेक्स्ट|text|लिखो|likho|write|caption|कैप्शन)\\s*(?:में|लगाओ|add|डालो|करो)?\\s*[:,\\-]?\\s*[\"“]?(.+?)[\"”]?\\s*$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** Understands simple Hindi/Hinglish/English edit requests. Returns the new state and what was done ("SAVE"/"SHARE" are actions). */
    fun parse(cmdRaw: String, st: EditState): Pair<EditState, List<String>> {
        var s = st
        val done = ArrayList<String>()
        var c = cmdRaw.trim().lowercase()
        fun has(vararg k: String) = k.any { c.contains(it) }

        if (has("ओरिजिनल", "original", "रीसेट", "reset", "सब हटा", "पहले जैसा")) return Pair(EditState(), listOf("सब बदलाव हटा दिए"))

        // caption first, so its words (colour names, "black") are not mistaken for edits
        if (has("टेक्स्ट हटा", "text hata", "text remove", "कैप्शन हटा")) {
            s = s.copy(text = ""); done.add("टेक्स्ट हटाया")
        } else {
            val m = textRe.find(cmdRaw.trim())
            if (m != null && m.groupValues[1].isNotBlank()) {
                val prefix = cmdRaw.substring(0, m.range.first).lowercase()
                var pos = s.textPos
                if (prefix.contains("ऊपर") || prefix.contains("top")) pos = 0
                else if (prefix.contains("बीच") || prefix.contains("center") || prefix.contains("middle")) pos = 1
                else if (prefix.contains("नीचे") || prefix.contains("bottom")) pos = 2
                var col = s.textColor
                if (prefix.contains("पीला") || prefix.contains("पीले") || prefix.contains("yellow")) col = Color.YELLOW
                else if (prefix.contains("लाल") || prefix.contains("red")) col = Color.RED
                else if (prefix.contains("काला") || prefix.contains("काले") || prefix.contains("black")) col = Color.BLACK
                else if (prefix.contains("सफेद") || prefix.contains("सफ़ेद") || prefix.contains("white")) col = Color.WHITE
                else if (prefix.contains("नीला") || prefix.contains("नीले") || prefix.contains("blue")) col = Color.CYAN
                else if (prefix.contains("हरा") || prefix.contains("हरे") || prefix.contains("green")) col = Color.GREEN
                s = s.copy(text = m.groupValues[1].trim(), textPos = pos, textColor = col)
                done.add("टेक्स्ट जोड़ा")
                c = prefix
            }
        }

        val more = has("बढ़ा", "ज्यादा", "ज़्यादा", "zyada", "jyada", "increase", "more", "तेज", "high", "badha", "बढा")
        val less = has("घटा", "कम", "kam", "less", "decrease", "low", "ghata")

        // filters
        if (has("ब्लैक", "black", "बी एंड डब्ल्यू", "bw", "b&w", "श्वेत", "सफेद काला", "सफ़ेद काला", "grey", "gray", "ग्रे")) { s = s.copy(filter = 1); done.add("ब्लैक एंड व्हाइट") }
        else if (has("सेपिया", "sepia", "पुराना", "पुरानी")) { s = s.copy(filter = 2); done.add("सेपिया") }
        else if (has("गर्म", "warm", "garam")) { s = s.copy(filter = 3); done.add("गर्म टोन") }
        else if (has("ठंडा", "ठंडी", "cool", "thanda")) { s = s.copy(filter = 4); done.add("ठंडा टोन") }
        else if (has("नेगेटिव", "negative", "invert")) { s = s.copy(filter = 5); done.add("नेगेटिव") }
        else if (has("विविड", "vivid", "रंगीन", "colorful", "colourful")) { s = s.copy(filter = 6); done.add("विविड रंग") }

        // light and colour
        var lightDone = false
        if (has("ब्राइटनेस", "brightness", "चमक", "roshni", "रोशनी")) {
            s = s.copy(bright = (s.bright + if (less) -20f else 20f).coerceIn(-100f, 100f)); done.add(if (less) "चमक घटाई" else "चमक बढ़ाई"); lightDone = true
        }
        if (!lightDone && has("उजला", "उजाला", "bright", "brighter", "ujala")) { s = s.copy(bright = (s.bright + 25f).coerceIn(-100f, 100f)); done.add("फ़ोटो उजली की"); lightDone = true }
        if (!lightDone && has("अंधेरा", "अँधेरा", "dark", "dim", "andhera", "गहरा")) { s = s.copy(bright = (s.bright - 25f).coerceIn(-100f, 100f)); done.add("फ़ोटो गहरी की") }
        if (has("कंट्रास्ट", "contrast")) {
            s = s.copy(contrast = (s.contrast + if (less) -0.15f else 0.15f).coerceIn(0.5f, 2f)); done.add(if (less) "कंट्रास्ट घटाया" else "कंट्रास्ट बढ़ाया")
        }
        if (has("सैचुरेशन", "saturation", "रंग गहरे", "रंग हल्के")) {
            val down = less || c.contains("हल्के")
            s = s.copy(sat = (s.sat + if (down) -0.25f else 0.25f).coerceIn(0f, 2f)); done.add(if (down) "रंग हल्के किए" else "रंग गहरे किए")
        }

        // geometry
        if (has("घुमा", "rotate", "रोटेट", "ghuma")) {
            val left = has("बाएं", "बायें", "बाईं", "left", "anticlockwise")
            s = s.copy(rot = ((s.rot + if (left) 3 else 1) % 4)); done.add("फ़ोटो घुमाई")
        }
        if (has("पलट", "flip", "mirror", "मिरर", "उल्टा")) {
            s = if (has("ऊपर नीचे", "vertical")) s.copy(flipV = !s.flipV) else s.copy(flipH = !s.flipH)
            done.add("फ़ोटो पलटी")
        }
        if (has("क्रॉप", "crop", "काट", "kat")) {
            val type = when {
                has("16:9", "16 9", "वाइड", "wide") -> 3
                has("9:16", "9 16", "स्टोरी", "story") -> 4
                has("4:5", "4 5") -> 2
                else -> 1
            }
            s = s.copy(crop = type); done.add("क्रॉप " + cropNames[type])
        }

        if (has("सेव", "save", "गैलरी में")) done.add("SAVE")
        if (has("शेयर", "share", "भेजो")) done.add("SHARE")
        return Pair(s, done)
    }

    // ------------------------------------------------------------------ output
    /** Saves to Pictures/JARVIS (Android 10+, no permission needed). Returns false on older phones or failure. */
    fun saveToGallery(ctx: Context, bmp: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val v = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "JARVIS_" + System.currentTimeMillis() + ".jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/JARVIS")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
            ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) } ?: return false
            true
        } catch (e: Throwable) {
            false
        }
    }

    fun shareIntent(ctx: Context, bmp: Bitmap): Intent? {
        return try {
            val dir = File(ctx.cacheDir, "images").apply { mkdirs() }
            val f = File(dir, "edit_" + System.currentTimeMillis() + ".jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fp", f)
            val i = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            Intent.createChooser(i, "फ़ोटो कहाँ भेजें")
        } catch (e: Throwable) {
            null
        }
    }
}
