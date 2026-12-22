package com.jarvis.ai

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale
import java.util.UUID

/** Speech-to-text (hi-IN) and text-to-speech (deep male Hindi voice when the device has one). */
class Voice(private val app: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var rec: SpeechRecognizer? = null

    val speaking = MutableStateFlow(false)
    val listening = MutableStateFlow(false)
    @Volatile var hindiVoiceOk = false

    init {
        tts = TextToSpeech(app) { status ->
            if (status == TextToSpeech.SUCCESS) setupTts()
        }
    }

    private fun setupTts() {
        val t = tts ?: return
        val r = t.setLanguage(Locale("hi", "IN"))
        hindiVoiceOk = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        try {
            val hindi = t.voices?.filter { it.locale.language == "hi" } ?: emptyList()
            val male = hindi.firstOrNull {
                it.name.contains("male", true) && !it.name.contains("female", true)
            } ?: hindi.firstOrNull { it.name.contains("hid") || it.name.contains("hic") }
            if (male != null) t.voice = male
        } catch (_: Exception) {
        }
        t.setPitch(0.55f)        // deeper voice
        t.setSpeechRate(0.92f)   // calm, measured
        ttsReady = true
    }

    fun speak(text: String, onDone: () -> Unit = {}) {
        val doneCb = onDone
        val t = tts
        val clean = text.replace(Regex("[*#`_>]"), "").take(3500)
        if (!ttsReady || t == null || clean.isBlank()) {
            main.post { doneCb() }; return
        }
        stopListening()
        t.setPitch(Jarvis.store.pitch)
        t.setSpeechRate(Jarvis.store.rate)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                speaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                speaking.value = false
                main.post { doneCb() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                speaking.value = false
                main.post { doneCb() }
            }
        })
        t.speak(clean, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }

    fun stopSpeaking() {
        tts?.stop()
        speaking.value = false
    }

    fun stopListening() {
        main.post {
            try {
                rec?.destroy()
            } catch (_: Exception) {
            }
            rec = null
            listening.value = false
        }
    }

    fun listen(
        onPartial: (String) -> Unit = {},
        onFinal: (String) -> Unit,
        onError: (Int) -> Unit
    ) {
        val partialCb = onPartial
        val finalCb = onFinal
        val errorCb = onError
        main.post {
            try {
                rec?.destroy()
            } catch (_: Exception) {
            }
            rec = null
            if (!SpeechRecognizer.isRecognitionAvailable(app)) {
                listening.value = false
                errorCb(-1); return@post
            }
            stopSpeaking()
            val r = SpeechRecognizer.createSpeechRecognizer(app)
            rec = r
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.let { partialCb(it) }
                }

                override fun onError(error: Int) {
                    finish(r)
                    errorCb(error)
                }

                override fun onResults(results: Bundle?) {
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val conf = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                    val text = try { pick(list, conf) } catch (_: Exception) { list.firstOrNull().orEmpty() }
                    finish(r)
                    finalCb(text)
                }
            })
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                // wait a little longer before deciding the sentence is over, so slow speakers are not cut off
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1700L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                // tell the recogniser which words to expect (JARVIS, app names, command words)
                if (Build.VERSION.SDK_INT >= 33) {
                    try { putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(biasList())) } catch (_: Exception) { }
                }
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
                // No internet: ask for the on-device (offline) recogniser; needs the Hindi offline pack from the Google app.
                if (!online()) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            listening.value = true
            r.startListening(i)
        }
    }

    // ---- hearing helpers ----
    private val baseWords = listOf(
        "जार्विस", "हे जार्विस", "खोलो", "चलाओ", "बजाओ", "बंद करो", "चालू करो", "कॉल करो", "फोन लगाओ", "मौसम", "खबर", "समय", "तारीख", "अलार्म", "टाइमर", "टॉर्च", "गाना",
        "यूट्यूब", "व्हाट्सएप", "सर्च करो", "नोट करो", "याद रखो", "काम जोड़ो", "टास्क", "बताओ", "सुनाओ", "रास्ता", "नक्शा", "संदेश भेजो", "फोटो", "बैटरी", "वाईफाई", "ब्लूटूथ",
        "लाइव मोड", "दोहराओ", "अगला सवाल", "क्विज़"
    )
    @Volatile private var appWords: List<String>? = null

    private fun appLabels(): List<String> {
        appWords?.let { return it }
        val l = try {
            val pm = app.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.loadLabel(pm).toString() }.filter { it.length in 3..20 }.distinct().take(60)
        } catch (_: Exception) { emptyList() }
        appWords = l
        return l
    }

    private fun biasList(): List<String> = baseWords + try { Jarvis.store.fixes().values.take(30) } catch (_: Exception) { emptyList() } + appLabels().take(40)

    private val vocab: Set<String> by lazy {
        (baseWords + appLabels()).flatMap { Store.norm(it).split(" ") }.filter { it.length >= 3 }.toSet()
    }

    /** The speech engine gives several guesses: take the one that is confident AND uses words JARVIS actually knows. */
    private fun pick(list: List<String>, conf: FloatArray?): String {
        if (list.size <= 1) return list.firstOrNull().orEmpty()
        val v = vocab
        var best = list[0]; var bestScore = -1.0
        list.forEachIndexed { i, c ->
            val words = Store.norm(c).split(" ").filter { it.isNotEmpty() }
            if (words.isEmpty()) return@forEachIndexed
            val base = if (conf != null && i < conf.size && conf[i] >= 0f) conf[i].toDouble() else 1.0 - i * 0.12
            val known = words.count { it in v || (it.length >= 4 && v.any { x -> Fuzzy.close(it, x) }) }.toDouble() / words.size
            val score = base + 0.25 * known
            if (score > bestScore) { bestScore = score; best = c }
        }
        return best
    }

    fun online(): Boolean = try {
        val cm = app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (_: Exception) {
        true
    }

    private fun finish(r: SpeechRecognizer) {
        listening.value = false
        main.post {
            try {
                r.destroy()
            } catch (_: Exception) {
            }
            if (rec === r) rec = null
        }
    }

    companion object {
        fun errorText(code: Int): String = when (code) {
            -1 -> "इस फ़ोन पर स्पीच रिकग्निशन उपलब्ध नहीं है"
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "कुछ सुनाई नहीं दिया, फिर बोलिए"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "माइक्रोफ़ोन अनुमति आवश्यक है"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER -> "इंटरनेट नहीं है और ऑफ़लाइन Hindi पैक नहीं मिला। Google ऐप > सेटिंग्स > वॉइस > ऑफ़लाइन स्पीच रिकग्निशन से Hindi डाउनलोड करें, या सवाल टाइप करें"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "रिकग्नाइज़र व्यस्त है, फिर प्रयास करें"
            12, 13 -> "ऑफ़लाइन Hindi पैक नहीं है। Google ऐप > सेटिंग्स > वॉइस > ऑफ़लाइन स्पीच रिकग्निशन से Hindi डाउनलोड करें"
            11 -> "स्पीच सेवा बंद हो गई, फिर प्रयास करें"
            else -> "आवाज़ पहचान में त्रुटि ($code)"
        }
    }
}
