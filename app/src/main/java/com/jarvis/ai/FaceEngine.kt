package com.jarvis.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Face finding and face "fingerprints" (embeddings), fully on the phone. No internet, nothing leaves the device.
 *  - ML Kit finds faces and eye positions.
 *  - Each face is levelled by its eyes, cropped and resized to 160x160.
 *  - FaceNet-512 turns it into 512 numbers; the face and its mirror image are averaged (test-time augmentation).
 */
object FaceEngine {
    const val DIM = 512
    private const val SIZE = 160
    private var interp: Interpreter? = null

    /** One face found in a photo: where it is, the levelled 160x160 crop, and its fingerprint. */
    class Found(val box: Rect, val crop: Bitmap, val emb: FloatArray) {
        val width: Int get() = box.width()
    }

    private fun interpreter(ctx: Context): Interpreter = synchronized(this) {
        interp ?: run {
            val fd = ctx.assets.openFd("facenet_512.tflite")
            try {
                val map = FileInputStream(fd.fileDescriptor).channel.use {
                    it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
                Interpreter(map, Interpreter.Options().apply { setNumThreads(4) }).also { interp = it }
            } finally {
                try { fd.close() } catch (_: Exception) { }
            }
        }
    }

    /** Opens a photo upright and no larger than [maxSide] pixels. */
    suspend fun load(ctx: Context, uri: Uri, maxSide: Int = 1800): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val cr = ctx.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                ?: return@withContext null
            val deg = try {
                cr.openInputStream(uri)?.use {
                    when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90; 3 -> 180; 8 -> 270; else -> 0 }
                } ?: 0
            } catch (_: Exception) { 0 }
            if (deg != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun detect(bmp: Bitmap): List<Face> {
        val opts = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.04f)
            .build()
        val det = FaceDetection.getClient(opts)
        return try {
            suspendCancellableCoroutine<List<Face>> { c ->
                det.process(InputImage.fromBitmap(bmp, 0))
                    .addOnSuccessListener { c.resume(it) }
                    .addOnFailureListener { c.resume(emptyList()) }
            }
        } finally {
            det.close()
        }
    }

    /** Levels the face by its eyes and crops a square around it. */
    private fun align(src: Bitmap, f: Face): Bitmap {
        val box = f.boundingBox
        val le = f.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val re = f.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        var cx = box.exactCenterX()
        var cy = box.exactCenterY()
        var ang = 0.0
        if (le != null && re != null) {
            val a = if (le.x <= re.x) le else re
            val b = if (le.x <= re.x) re else le
            ang = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble()))
            cx = (a.x + b.x) / 2f
            cy = (a.y + b.y) / 2f + box.height() * 0.12f
        }
        val s = max(box.width(), box.height()) * 1.25f
        val m = Matrix()
        m.postTranslate(-cx, -cy)
        m.postRotate((-ang).toFloat())
        m.postScale(SIZE / s, SIZE / s)
        m.postTranslate(SIZE / 2f, SIZE / 2f)
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun run(ip: Interpreter, bmp: Bitmap): FloatArray {
        val px = IntArray(SIZE * SIZE)
        bmp.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        val n = SIZE * SIZE * 3
        val f = FloatArray(n)
        var j = 0
        var sum = 0.0
        for (p in px) {
            val r = ((p shr 16) and 255).toFloat(); val g = ((p shr 8) and 255).toFloat(); val b = (p and 255).toFloat()
            f[j++] = r; f[j++] = g; f[j++] = b
            sum += r + g + b
        }
        val mean = (sum / n).toFloat()
        var v = 0.0
        for (x in f) { val d = x - mean; v += d * d }
        var std = sqrt(v / n).toFloat()
        std = max(std, 1f / sqrt(n.toFloat()))
        val buf = ByteBuffer.allocateDirect(4 * n).order(ByteOrder.nativeOrder())
        for (x in f) buf.putFloat((x - mean) / std)
        buf.rewind()
        val out = Array(1) { FloatArray(DIM) }
        ip.run(buf, out)
        return out[0]
    }

    private fun l2(v: FloatArray): FloatArray {
        var s = 0.0
        for (x in v) s += x * x
        val d = sqrt(s).toFloat().coerceAtLeast(1e-9f)
        return FloatArray(v.size) { v[it] / d }
    }

    fun embed(ctx: Context, aligned: Bitmap): FloatArray = synchronized(this) {
        val ip = interpreter(ctx)
        val a = run(ip, aligned)
        val flipped = Bitmap.createBitmap(aligned, 0, 0, aligned.width, aligned.height, Matrix().apply { postScale(-1f, 1f) }, false)
        val b = run(ip, flipped)
        l2(FloatArray(DIM) { a[it] + b[it] })
    }

    /** Up to [maxFaces] of the biggest faces, listed from left to right. */
    suspend fun faces(ctx: Context, bmp: Bitmap, maxFaces: Int = 8): List<Found> = withContext(Dispatchers.Default) {
        val found = detect(bmp).sortedByDescending { it.boundingBox.width() * it.boundingBox.height() }.take(maxFaces)
        found.sortedBy { it.boundingBox.left }.mapNotNull { f ->
            try {
                val crop = align(bmp, f)
                Found(f.boundingBox, crop, embed(ctx, crop))
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }
}
