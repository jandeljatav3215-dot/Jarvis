package com.jarvis.ai

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * "हे जार्विस" hands-free mode. It listens ONLY while JARVIS is open on the screen: no background service, no notification,
 * nothing runs after the app is closed or the screen is off. It switches itself off after 10 quiet minutes to save battery and data.
 */
object HandsFree {
    val active = MutableStateFlow(false)

    private val main = Handler(Looper.getMainLooper())
    private var scheduled = false
    private var awaiting = false
    private var awaitingSince = 0L
    private var manual = false
    private var holdUntil = 0L
    private var lastActive = 0L
    private var errStreak = 0

    private const val IDLE_LIMIT = 10 * 60_000L
    private val fillers = setOf("हे", "hey", "हेलो", "हैलो", "hello", "ओके", "ok", "okay", "अरे", "सुनो")

    private fun now() = SystemClock.elapsedRealtime()

    private fun micGranted() =
        ContextCompat.checkSelfPermission(Jarvis.app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Called after the microphone permission is granted. */
    fun enable() {
        Jarvis.store.handsFree = true
        active.value = true
        awaiting = false
        errStreak = 0
        lastActive = now()
        Jarvis.status.value = "हैंड्स-फ़्री चालू: बोलिए \"हे जार्विस\" और फिर अपना काम"
        schedule(300)
    }

    fun disable(msg: String? = null) {
        Jarvis.store.handsFree = false
        active.value = false
        awaiting = false
        main.removeCallbacks(tick)
        scheduled = false
        Jarvis.voice.stopListening()
        Jarvis.status.value = msg ?: "हैंड्स-फ़्री बंद"
    }

    /** Screen comes back: resume if the user had it on. */
    fun onVisible() {
        if (Jarvis.store.handsFree && micGranted()) {
            active.value = true
            lastActive = now()
            errStreak = 0
            schedule(800)
        } else if (Jarvis.store.handsFree) {
            active.value = false
        }
    }

    /** App left the screen: stop listening at once (the setting itself is kept). */
    fun onHidden() {
        main.removeCallbacks(tick)
        scheduled = false
        awaiting = false
        if (active.value) Jarvis.voice.stopListening()
    }

    /** The mic button was pressed by hand: do not fight with it. */
    fun manualStart() { manual = true }
    fun manualEnd() { manual = false; holdUntil = now() + 800; lastActive = now() }

    private fun schedule(delay: Long = 1000) {
        if (scheduled) return
        scheduled = true
        main.postDelayed(tick, delay)
    }

    private val tick = object : Runnable {
        override fun run() {
            scheduled = false
            if (!active.value || !Jarvis.appVisible) return
            val v = Jarvis.voice
            val t = now()
            if (v.speaking.value || Jarvis.busy.value || manual) { holdUntil = maxOf(holdUntil, t + 700); lastActive = t }
            if (t - lastActive > IDLE_LIMIT) {
                disable("हैंड्स-फ़्री अपने-आप बंद हुआ (10 मिनट कोई आवाज़ नहीं आई)। फिर चालू करने के लिए बटन दबाइए")
                return
            }
            if (awaiting && t - awaitingSince > 9000) awaiting = false
            if (!v.listening.value && t >= holdUntil) startListen()
            schedule(1000)
        }
    }

    private fun startListen() {
        Jarvis.voice.listen(
            onPartial = {},
            onFinal = { onHeard(it) },
            onError = { onErr(it) }
        )
    }

    private fun onErr(code: Int) {
        when (code) {
            9 -> disable("हैंड्स-फ़्री बंद: माइक्रोफ़ोन अनुमति चाहिए")
            -1 -> disable("हैंड्स-फ़्री बंद: इस फ़ोन पर स्पीच रिकग्निशन उपलब्ध नहीं है")
            8, 5 -> holdUntil = now() + 1500
            1, 2, 3, 4, 11, 12, 13 -> {
                errStreak++
                if (errStreak >= 4) disable("हैंड्स-फ़्री बंद: " + Voice.errorText(code))
                else holdUntil = now() + 2500
            }
            else -> {} // no speech / timeout: normal, listen again
        }
    }

    private fun isWake(raw: String, prev: String?): Boolean {
        val w = raw.trim(',', '.', '।', '!', '?', '"')
        if (w.isEmpty()) return false
        val sk = Contacts.skeleton(w)
        if (sk == "jrvs" || sk == "jrvj" || sk == "jrvz") return true
        if (w.length >= 4 && Fuzzy.close(w, "जार्विस")) return true
        // speech engines often hear "जार्विस" as "सर्विस" right after "हे"
        if (sk == "srvs" && prev != null && prev.lowercase() in fillers) return true
        return false
    }

    private fun onHeard(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        errStreak = 0
        val tokens = t.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val idx = tokens.indices.firstOrNull { isWake(tokens[it], tokens.getOrNull(it - 1)) } ?: -1

        if (idx < 0) {
            // no wake word: only accepted right after "जी सर?"
            if (awaiting) {
                awaiting = false
                runCommand(t)
            }
            return
        }
        val after = tokens.drop(idx + 1).joinToString(" ").trim()
        val before = tokens.take(idx).filter { it.lowercase() !in fillers }.joinToString(" ").trim()
        val cmd = after.ifBlank { before }
        awaiting = false
        if (cmd.length >= 2) {
            runCommand(cmd)
        } else {
            awaiting = true
            awaitingSince = now()
            lastActive = now()
            holdUntil = now() + 1500
            Jarvis.voice.speak("जी सर?")
        }
    }

    private fun runCommand(cmd: String) {
        lastActive = now()
        holdUntil = now() + 1500
        Jarvis.submit(cmd, fromBackground = true)
    }
}
