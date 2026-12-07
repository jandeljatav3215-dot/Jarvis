package com.jarvis.ai

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import ai.picovoice.porcupine.Porcupine
import ai.picovoice.porcupine.PorcupineManager
import ai.picovoice.porcupine.PorcupineManagerCallback
import androidx.core.app.NotificationCompat

/** Foreground service: listens for "Hey Jarvis", then takes one voice command. Uses the mic continuously, so it is opt-in. */
class JarvisService : Service() {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var porcupine: PorcupineManager? = null
    private val wakeRe = Regex(
        "(j[aeu]r+v[iey]+[sz]h?|ज़?ा?र्?व[िी]?[सशज़])",
        RegexOption.IGNORE_CASE
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, Jarvis.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("JARVIS सक्रिय")
            .setContentText("\"Hey Jarvis\" बोलिए")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(1, n)
        } catch (e: Exception) {
            Jarvis.store.wakeEnabled = false
            Jarvis.status.value = "वेक-वर्ड शुरू नहीं हो सका"
            stopSelf(); return START_NOT_STICKY
        }
        if (!running) {
            running = true
            val k = Jarvis.store.picoKey
            if (k.isNotBlank() && startPorcupine(k)) {
                Jarvis.status.value = "वेक-वर्ड चालू है, \"Jarvis\" बोलिए"
            } else {
                if (k.isBlank()) Jarvis.status.value = "Picovoice Key नहीं है, साधारण मोड चालू है"
                loop()
            }
        }
        return START_STICKY
    }

    private fun startPorcupine(key: String): Boolean = try {
        porcupine = PorcupineManager.Builder()
            .setAccessKey(key)
            .setKeyword(Porcupine.BuiltInKeyword.JARVIS)
            .setSensitivity(0.7f)
            .build(applicationContext, PorcupineManagerCallback { _ -> main.post { onWake() } })
        porcupine?.start()
        true
    } catch (e: Exception) {
        porcupine = null
        Jarvis.status.value = "Picovoice त्रुटि: ${e.message}"
        false
    }

    private fun onWake() {
        if (!running) return
        try { porcupine?.stop() } catch (_: Exception) {}
        Jarvis.voice.speak("जी सर?") { listenCommand() }
    }

    private fun resumePorcupine() {
        if (!running) return
        if (Jarvis.voice.speaking.value || Jarvis.busy.value) {
            main.postDelayed({ resumePorcupine() }, 800); return
        }
        try { porcupine?.start() } catch (e: Exception) { Jarvis.status.value = "Picovoice त्रुटि: ${e.message}" }
    }

    private fun again(delay: Long = 600) {
        if (running) main.postDelayed({ if (porcupine != null) resumePorcupine() else loop() }, delay)
    }

    private fun loop() {
        if (!running) return
        if (Jarvis.voice.speaking.value || Jarvis.busy.value || Jarvis.voice.listening.value) {
            again(800); return
        }
        Jarvis.voice.listen(
            onFinal = { heard -> onHeard(heard) },
            onError = { code ->
                if (code != 7 && code != 6) Jarvis.status.value = "वेक-वर्ड: " + Voice.errorText(code)
                again(if (code == 8 || code == -1) 3000 else 700)
            }
        )
    }

    private fun onHeard(heard: String) {
        if (heard.isNotBlank()) Jarvis.status.value = "सुना: $heard"
        val m = wakeRe.find(heard)
        if (m == null) { again(); return }
        val rest = heard.substring(m.range.last + 1).trim(' ', ',', '।', '.')
        if (rest.length > 2) {
            Jarvis.submit(rest, fromBackground = true) { again() }
        } else {
            Jarvis.voice.speak("जी सर?") { listenCommand() }
        }
    }

    private fun listenCommand() {
        if (!running) return
        Jarvis.voice.listen(
            onFinal = { t ->
                if (t.isBlank()) again() else Jarvis.submit(t, fromBackground = true) { again() }
            },
            onError = { again() }
        )
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        try { porcupine?.stop(); porcupine?.delete() } catch (_: Exception) {}
        porcupine = null
        Jarvis.voice.stopListening()
        super.onDestroy()
    }
}
