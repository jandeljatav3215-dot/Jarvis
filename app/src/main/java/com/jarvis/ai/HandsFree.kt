package com.jarvis.ai

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Continuous listening while JARVIS is open on the screen. Two modes:
 *  - "हे जार्विस" (wake): only sentences that contain the wake word are acted on.
 *  - Live: a full-screen conversation, every sentence is a message, replies are spoken, then it listens again.
 * No background service, no notification: it stops when the app leaves the screen and switches itself off after 10 quiet minutes.
 */
object HandsFree {
    val active = MutableStateFlow(false)
    val live = MutableStateFlow(false)
    val partial = MutableStateFlow("")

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
    private val liveStop = listOf("लाइव बंद", "लाइव मोड बंद", "बातचीत बंद", "बस करो", "अलविदा", "bye", "stop live", "exit live", "लाइव ख़त्म", "लाइव खत्म")

    private fun now() = SystemClock.elapsedRealtime()
    private fun running() = active.value || live.value

    private fun micGranted() =
        ContextCompat.checkSelfPermission(Jarvis.app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    // ------------------------------------------------------------ wake-word mode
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
        if (!live.value) { main.removeCallbacks(tick); scheduled = false; Jarvis.voice.stopListening() }
        Jarvis.status.value = msg ?: "हैंड्स-फ़्री बंद"
    }

    // ------------------------------------------------------------ live mode
    fun startLive() {
        Jarvis.live = true
        live.value = true
        awaiting = false
        errStreak = 0
        partial.value = ""
        lastActive = now()
        holdUntil = now() + 2600
        Jarvis.voice.speak("लाइव मोड चालू है सर। बोलिए, मैं सुन रहा हूँ।")
        schedule(500)
    }

    fun stopLive(msg: String? = null) {
        Jarvis.live = false
        live.value = false
        partial.value = ""
        if (!active.value) { main.removeCallbacks(tick); scheduled = false }
        Jarvis.voice.stopListening()
        Jarvis.voice.stopSpeaking()
        if (msg != null) Jarvis.status.value = msg
    }

    /** Tap on the orb: stop talking, or listen right now. */
    fun nudge() {
        if (Jarvis.voice.speaking.value) { Jarvis.voice.stopSpeaking(); holdUntil = now() + 300 }
        else if (!Jarvis.voice.listening.value) { holdUntil = 0; lastActive = now(); startListen() }
    }

    // ------------------------------------------------------------ lifecycle
    fun onVisible() {
        if (live.value && micGranted()) { lastActive = now(); errStreak = 0; schedule(800); return }
        if (Jarvis.store.handsFree && micGranted()) {
            active.value = true
            lastActive = now()
            errStreak = 0
            schedule(800)
        } else if (Jarvis.store.handsFree) {
            active.value = false
        }
    }

    fun onHidden() {
        main.removeCallbacks(tick)
        scheduled = false
        awaiting = false
        if (running()) Jarvis.voice.stopListening()
    }

    fun manualStart() { manual = true }
    fun manualEnd() { manual = false; holdUntil = now() + 800; lastActive = now() }

    // ------------------------------------------------------------ loop
    private fun schedule(delay: Long = 1000) {
        if (scheduled) return
        scheduled = true
        main.postDelayed(tick, delay)
    }

    private val tick = object : Runnable {
        override fun run() {
            scheduled = false
            if (!running() || !Jarvis.appVisible) return
            val v = Jarvis.voice
            val t = now()
            if (v.speaking.value || Jarvis.busy.value || manual) { holdUntil = maxOf(holdUntil, t + 500); lastActive = t }
            if (t - lastActive > IDLE_LIMIT) {
                if (live.value) stopLive("लाइव मोड बंद हुआ (10 मिनट कोई आवाज़ नहीं आई)")
                if (active.value) disable("हैंड्स-फ़्री अपने-आप बंद हुआ (10 मिनट कोई आवाज़ नहीं आई)। फिर चालू करने के लिए बटन दबाइए")
                return
            }
            if (awaiting && t - awaitingSince > 9000) awaiting = false
            if (!v.listening.value && t >= holdUntil) startListen()
            schedule(900)
        }
    }

    private fun canListenNow(): Boolean =
        running() && Jarvis.appVisible && !manual && !Jarvis.voice.listening.value && !Jarvis.voice.speaking.value && !Jarvis.busy.value && now() >= holdUntil

    /** Re-open the microphone almost at once, so nothing said between two listening rounds is lost. */
    private fun listenAgainSoon() {
        main.postDelayed({ if (canListenNow()) startListen() }, 150)
    }

    private fun startListen() {
        Jarvis.voice.listen(
            onPartial = { if (live.value) partial.value = it },
            onFinal = { partial.value = ""; onHeard(it) },
            onError = { partial.value = ""; onErr(it) }
        )
    }

    private fun onErr(code: Int) {
        when (code) {
            9 -> { disable("हैंड्स-फ़्री बंद: माइक्रोफ़ोन अनुमति चाहिए"); if (live.value) stopLive("लाइव बंद: माइक्रोफ़ोन अनुमति चाहिए") }
            -1 -> { disable("बंद: इस फ़ोन पर स्पीच रिकग्निशन उपलब्ध नहीं है"); if (live.value) stopLive("लाइव बंद: इस फ़ोन पर स्पीच रिकग्निशन उपलब्ध नहीं है") }
            8, 5 -> holdUntil = now() + 1500
            1, 2, 3, 4, 11, 12, 13 -> {
                errStreak++
                if (errStreak >= 4) {
                    val m = Voice.errorText(code)
                    if (active.value) disable("हैंड्स-फ़्री बंद: $m")
                    if (live.value) stopLive("लाइव बंद: $m")
                } else holdUntil = now() + 2500
            }
            6, 7 -> listenAgainSoon() // nothing heard: just listen again
            else -> holdUntil = now() + 1500 // unknown error: wait a moment, never spin
        }
    }

    private fun isEd1(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0; var j = 0; var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
            if (++edits > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> { i++; j++ }
            }
        }
        return edits + (a.length - i) + (b.length - j) <= 1
    }

    private fun wakeSkeleton(sk: String, prev: String?): Boolean {
        if (sk == "jrvs" || sk == "jrvj" || sk == "jrvz") return true
        if (sk.length in 3..5 && sk[0] in "jzgc" && isEd1(sk, "jrvs")) return true
        if (sk == "srvs" && prev != null && prev.lowercase() in fillers) return true // "हे सर्विस"
        return false
    }

    /** Returns how many tokens the wake word spans at position i (0 = not a wake word). */
    private fun wakeSpan(tokens: List<String>, i: Int): Int {
        val w = tokens[i].trim(',', '.', '।', '!', '?', '"')
        if (w.isEmpty()) return 0
        val prev = tokens.getOrNull(i - 1)
        if (wakeSkeleton(Contacts.skeleton(w), prev)) return 1
        if (w.length >= 4 && Fuzzy.close(w, "जार्विस")) return 1
        // "जार विस" heard as two words
        tokens.getOrNull(i + 1)?.let { nx ->
            val j = Contacts.skeleton(w + nx.trim(',', '.', '।', '!', '?', '"'))
            if (j == "jrvs") return 2
        }
        return 0
    }

    private fun onHeard(text: String) {
        val t = text.trim()
        if (t.isEmpty()) { listenAgainSoon(); return }
        errStreak = 0
        val n = Store.norm(t)

        if (live.value) {
            if (liveStop.any { n.contains(Store.norm(it)) }) { Jarvis.voice.speak("ठीक है सर, लाइव मोड बंद कर रहा हूँ।"); stopLiveSoon(); return }
            // a leading "हे जार्विस" is allowed but not needed
            val tokens = t.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val idx = tokens.indices.firstOrNull { wakeSpan(tokens, it) > 0 } ?: -1
            val cmd = if (idx in 0..1) tokens.drop(idx + wakeSpan(tokens, idx)).joinToString(" ").trim() else t
            if (cmd.length >= 2) runCommand(cmd) else listenAgainSoon()
            return
        }

        val tokens = t.split(Regex("\\s+")).filter { it.isNotEmpty() }
        var idx = -1; var span = 0
        for (i in tokens.indices) { val s = wakeSpan(tokens, i); if (s > 0) { idx = i; span = s; break } }

        if (idx < 0) {
            if (awaiting) { awaiting = false; runCommand(t) } else listenAgainSoon()
            return
        }
        val after = tokens.drop(idx + span).joinToString(" ").trim()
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

    private fun stopLiveSoon() {
        // let the goodbye be spoken, then close the Live screen's loop
        main.postDelayed({ stopLive("लाइव मोड बंद"); closeRequests.value = closeRequests.value + 1 }, 2200)
    }

    /** The Live screen watches this counter and closes itself when it changes. */
    val closeRequests = MutableStateFlow(0)

    private fun runCommand(cmd: String) {
        lastActive = now()
        holdUntil = now() + 1200
        Jarvis.submit(cmd, fromBackground = true, viaVoice = true)
    }
}
