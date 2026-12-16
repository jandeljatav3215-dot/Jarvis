package com.jarvis.ai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
    val status = MutableStateFlow("")
    val autoListen = MutableStateFlow(false)
    val permRequest = MutableStateFlow<Array<String>?>(null)
    var permRetry: String? = null
    var pendingCall: Contacts.C? = null

    @Volatile var appVisible = false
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

    fun submit(text: String, fromBackground: Boolean = false, showUser: Boolean = true, onDone: () -> Unit = {}) {
        val t = text.trim()
        if (t.isEmpty()) { onDone(); return }
        val history = messages.value
        if (showUser) {
            add(Msg("user", t))
            store.noteUsage()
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
            add(Msg("assistant", out))
            busy.value = false
            if (store.autoSpeak || fromBackground) voice.speak(out, onDone) else onDone()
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
