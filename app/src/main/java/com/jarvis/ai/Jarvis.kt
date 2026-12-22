package com.jarvis.ai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Process-wide state shared by the UI and the wake-word service. */
object Jarvis {
    lateinit var app: Application
    lateinit var store: Store
    lateinit var voice: Voice

    val messages = MutableStateFlow<List<Msg>>(emptyList())
    val busy = MutableStateFlow(false)
    val openEditor = MutableStateFlow(false)
    val openFace = MutableStateFlow(false)
    val status = MutableStateFlow("")
    val autoListen = MutableStateFlow(false)
    val permRequest = MutableStateFlow<Array<String>?>(null)
    var permRetry: String? = null
    var pendingCall: Contacts.C? = null

    @Volatile var appVisible = false
    /** True while the full-screen Live conversation is open (replies become shorter and chattier). */
    @Volatile var live = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    const val CH_SERVICE = "jarvis_service"
    const val CH_ACTION = "jarvis_action"

    fun init(a: Application) {
        app = a
        store = Store(a)
        voice = Voice(a)
        messages.value = store.loadMessages()
        if (messages.value.isEmpty()) add(Msg("assistant", GREETING))
        val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
        val pending = store.tasks().filter { !it.done }
        if (pending.isNotEmpty() && store.nagDay != day) {
            store.nagDay = day
            add(Msg("assistant", "सर, आपके ${pending.size} टास्क बाकी हैं: " + pending.take(5).joinToString("। ") { it.text } + "। पूरा होने पर बोलिए \"टास्क 1 पूरा हुआ\"।"))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = a.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "JARVIS सुन रहा है", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_ACTION, "JARVIS क्रियाएँ", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    private fun add(m: Msg) {
        messages.value = (messages.value + m).takeLast(200)
        store.saveMessages(messages.value)
    }

    fun clearHistory() {
        store.clearHistory()
        messages.value = emptyList()
        add(Msg("assistant", GREETING))
    }

    // ---- "क्या आपने ... कहा?" safety question for risky voice commands, and learning from "नहीं" ----
    private var pendingConfirm: String? = null
    private var awaitFix: String? = null
    private val riskyRe = Regex("कॉल|call|फोन लगा|फ़ोन लगा|फोन कर|फ़ोन कर|बात करा|मैसेज|संदेश|message|sms|एसएमएस|व्हाट्सएप|व्हाट्सऐप|whatsapp|ईमेल|email|भेजो|डिलीट|delete|हटाओ|मिटाओ|रीसेट|reset", RegexOption.IGNORE_CASE)
    private val yesW = setOf("हाँ", "हां", "हा", "जी", "जी हाँ", "जी हां", "ठीक है", "सही", "सही है", "yes", "yeah", "ok", "ओके", "कर दो", "करो", "बिल्कुल", "बिलकुल")
    private val noW = setOf("नहीं", "नही", "ना", "no", "गलत", "ग़लत", "नहीं नहीं", "नही नही")

    private fun say(text: String, fromBackground: Boolean, onDone: () -> Unit) {
        val out = Tone.apply(text)
        add(Msg("assistant", out))
        busy.value = false
        voice.speak(out, onDone)
    }

    fun submit(text: String, fromBackground: Boolean = false, showUser: Boolean = true, onDone: () -> Unit = {}, viaVoice: Boolean = false) {
        val t = text.trim()
        if (t.isEmpty()) { onDone(); return }
        var skipConfirm = false

        pendingConfirm?.let { pc ->
            pendingConfirm = null
            val nn = Store.norm(t)
            add(Msg("user", t))
            when {
                nn in yesW.map { Store.norm(it) } -> { submit(pc, fromBackground, showUser = false, onDone = onDone, viaVoice = false); return }
                nn in noW.map { Store.norm(it) } -> {
                    awaitFix = pc
                    say("ठीक है सर, फिर से बोलिए। इस बार जो कहेंगे उससे मैं सुनना सीख लूँगा।", fromBackground, onDone); return
                }
                else -> { awaitFix = pc } // the user simply said it again, differently: learn from that
            }
        }
        awaitFix?.let { heard ->
            awaitFix = null
            skipConfirm = true
            if (Store.norm(t) != Store.norm(heard) && t.length < 90) store.addFix(heard, t)
        }
        if (viaVoice && !skipConfirm && store.confirmVoice && riskyRe.containsMatchIn(t) && Store.norm(t).split(" ").size <= 14) {
            pendingConfirm = t
            if (showUser) add(Msg("user", t))
            say("सर, क्या आपने कहा: \"$t\"? हाँ या नहीं बोलिए।", fromBackground, onDone)
            return
        }
        val history = messages.value
        if (showUser) {
            add(Msg("user", t))
            store.noteUsage()
            store.sumCount = store.sumCount + 1
        }
        busy.value = true
        scope.launch {
            val reply = try {
                Assistant.respond(app, t, history)
            } catch (e: Exception) {
                Reply("क्षमा करें सर, एक त्रुटि हुई।")
            }
            var out = reply.text
            if (reply.perms != null) { permRetry = t; permRequest.value = reply.perms }
            reply.launch?.let { out = launch(it, reply, fromBackground) }
            out = Tone.apply(out)
            add(Msg("assistant", out))
            busy.value = false
            if (store.autoSpeak || fromBackground || reply.forceSpeak) voice.speak(out, onDone) else onDone()
            maybeSummarize()
        }
    }

    /** About every 25 messages, quietly refresh the long-term summary (one small AI call, only if online and a key exists). */
    private fun maybeSummarize() {
        if (!store.memoryOn || store.sumCount < 25) return
        store.sumCount = 0
        scope.launch { try { Extras.updateSummary(app) } catch (_: Exception) {} }
    }

    /** Photo from camera or gallery plus an optional question. */
    fun submitImage(uri: Uri, question: String) {
        val q = question.trim()
        add(Msg("user", "📷 चित्र" + if (q.isNotEmpty()) ": $q" else ""))
        store.noteUsage()
        busy.value = true
        scope.launch {
            val out = try {
                val gem = store.provider == "gemini"
                val key = if (gem) store.geminiKey else store.apiKey
                when {
                    FaceId.isFaceQuestion(q) -> try {
                        FaceId.checkUri(app, uri)
                    } catch (e: Throwable) {
                        "क्षमा करें सर, चेहरा-जाँच में त्रुटि हुई।"
                    }
                    key.isBlank() -> "सर, चित्र समझने के लिए AI Key चाहिए। सेटिंग्स में जोड़िए।"
                    !voice.online() -> "सर, चित्र समझने के लिए इंटरनेट चाहिए।"
                    else -> {
                        val b64 = Vision.encode(app, uri)
                        if (b64 == null) "सर, चित्र खोला नहीं जा सका।"
                        else Vision.ask(store, Assistant.systemPrompt(store), q.ifEmpty { Vision.DEFAULT_Q }, b64)
                    }
                }
            } catch (e: ClaudeException) {
                e.userMessage
            } catch (e: Exception) {
                "क्षमा करें सर, चित्र में एक त्रुटि हुई।"
            }
            add(Msg("assistant", out))
            busy.value = false
            if (store.autoSpeak) voice.speak(out)
        }
    }

    /** Only reports success if the intent was really started; from background asks for a tap instead. */
    private fun launch(intent: Intent, r: Reply, fromBackground: Boolean): String {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (fromBackground && !appVisible) {
            val pi = PendingIntent.getActivity(app, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = NotificationCompat.Builder(app, CH_ACTION)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("JARVIS")
                .setContentText("${r.label} खोलने के लिए टैप करें")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            return try {
                (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(2, n)
                "सर, ${r.label} खोलने के लिए नोटिफिकेशन पर टैप कीजिए।"
            } catch (e: Exception) {
                "क्षमा करें सर, ${r.label} नहीं खुल सका।"
            }
        }
        return try {
            app.startActivity(intent)
            r.text
        } catch (e: Exception) {
            "क्षमा करें सर, ${r.label} नहीं खुल सका।"
        }
    }
}
