package com.jarvis.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val Cyan = Color(0xFF00B7FF)
private val CyanSoft = Color(0xFF7FE3FF)
private val Bg = Color(0xFF03070F)
private val Panel = Color(0xFF0A1624)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkAssist(intent)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(primary = Cyan, background = Bg, surface = Panel, onSurface = Color.White)
            ) { JarvisScreen() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        checkAssist(intent)
    }

    private fun checkAssist(i: Intent?) {
        if (i?.action == Intent.ACTION_ASSIST || i?.action == Intent.ACTION_VOICE_COMMAND) Jarvis.autoListen.value = true
    }

    override fun onStart() { super.onStart(); Jarvis.appVisible = true }
    override fun onStop() { super.onStop(); Jarvis.appVisible = false }
}

@Composable
fun JarvisScreen() {
    val ctx = LocalContext.current
    val msgs by Jarvis.messages.collectAsState()
    val busy by Jarvis.busy.collectAsState()
    val listening by Jarvis.voice.listening.collectAsState()
    val speaking by Jarvis.voice.speaking.collectAsState()
    val status by Jarvis.status.collectAsState()
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var wake by remember { mutableStateOf(Jarvis.store.wakeEnabled) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val listState = rememberLazyListState()

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.RECORD_AUDIO] == true) pending?.invoke()
        else Jarvis.status.value = "माइक्रोफ़ोन अनुमति आवश्यक है"
        pending = null
    }

    fun withMic(then: () -> Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            then()
        } else {
            pending = then
            val p = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS)
            permLauncher.launch(p.toTypedArray())
        }
    }

    fun startWake() {
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, JarvisService::class.java))
        } catch (e: Exception) {
            wake = false
            Jarvis.store.wakeEnabled = false
            Jarvis.status.value = "वेक-वर्ड शुरू नहीं हो सका"
        }
    }

    var crash by remember {
        mutableStateOf(ctx.getSharedPreferences("jarvis", 0).getString("crash", null))
    }
    if (crash != null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("पिछली बार ऐप क्रैश हुआ") },
            text = { Text(crash!!, fontSize = 10.sp, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = {
                    ctx.getSharedPreferences("jarvis", 0).edit().remove("crash").apply(); crash = null
                }) { Text("ठीक है") }
            }
        )
    }

    fun send() {
        val t = input.trim()
        if (t.isEmpty()) return
        input = ""
        Jarvis.status.value = ""
        Jarvis.submit(t)
    }

    fun listenNow() {
        withMic {
            Jarvis.status.value = ""
            Jarvis.voice.listen(
                onPartial = { input = it },
                onFinal = { t ->
                    input = ""
                    if (t.isBlank()) Jarvis.status.value = Voice.errorText(7) else Jarvis.submit(t)
                },
                onError = { c -> Jarvis.status.value = Voice.errorText(c) }
            )
        }
    }

    val auto by Jarvis.autoListen.collectAsState()
    LaunchedEffect(auto) {
        if (auto) { Jarvis.autoListen.value = false; listenNow() }
    }

    // resume wake service state on launch
    LaunchedEffect(Unit) {
        if (wake) withMic { startWake() }
    }
    LaunchedEffect(msgs.size, busy) {
        if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size)
    }

    val state = when {
        listening -> 1; busy -> 2; speaking -> 3; else -> 0
    }
    val stateText = when (state) {
        1 -> "सुन रहा हूँ…"; 2 -> "सोच रहा हूँ…"; 3 -> "बोल रहा हूँ…"
        else -> if (status.isNotEmpty()) status else "तैयार"
    }

    Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().imePadding().padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("J.A.R.V.I.S v4", color = Cyan, fontSize = 20.sp, modifier = Modifier.weight(1f))
            Text("Hey Jarvis", color = CyanSoft, fontSize = 12.sp)
            Spacer(Modifier.width(6.dp))
            Switch(checked = wake, onCheckedChange = { on ->
                wake = on
                Jarvis.store.wakeEnabled = on
                if (on) withMic { startWake() } else ctx.stopService(Intent(ctx, JarvisService::class.java))
            })
            TextButton(onClick = { showSettings = true }) { Text("⚙", color = Cyan, fontSize = 22.sp) }
        }

        Orb(state, Modifier.fillMaxWidth().height(150.dp))
        Text(stateText, color = CyanSoft, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(6.dp))

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(msgs.size) { i ->
                val m = msgs[i]
                val mine = m.role == "user"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (mine) Color(0xFF0B2A44) else Panel,
                        border = BorderStroke(1.dp, Cyan.copy(alpha = 0.4f)),
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) { Text(m.text, color = Color.White, modifier = Modifier.padding(10.dp), fontSize = 15.sp) }
                }
            }
            if (busy) item { Text("JARVIS सोच रहा है…", color = CyanSoft, fontSize = 12.sp) }
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("संदेश लिखिए…") },
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() })
            )
            Spacer(Modifier.width(4.dp))
            // Listen
            FilledTonalButton(onClick = { if (listening) Jarvis.voice.stopListening() else listenNow() },
                contentPadding = PaddingValues(horizontal = 10.dp)) { Text(if (listening) "⏹" else "🎤") }
            Spacer(Modifier.width(2.dp))
            // Speak last reply / stop speaking
            FilledTonalButton(onClick = {
                if (speaking) Jarvis.voice.stopSpeaking()
                else msgs.lastOrNull { it.role == "assistant" }?.let { Jarvis.voice.speak(it.text) }
            }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(if (speaking) "🔇" else "🔊") }
            Spacer(Modifier.width(2.dp))
            Button(onClick = { send() }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("भेजें") }
        }
    }

    if (showSettings) SettingsDialog { showSettings = false }
}

@Composable
fun SettingsDialog(onClose: () -> Unit) {
    val s = Jarvis.store
    var provider by remember { mutableStateOf(s.provider) }
    var key by remember { mutableStateOf(s.apiKey) }
    var gkey by remember { mutableStateOf(s.geminiKey) }
    var model by remember { mutableStateOf(s.model) }
    var pkey by remember { mutableStateOf(s.picoKey) }
    var gmodel by remember { mutableStateOf(s.geminiModel) }
    var auto by remember { mutableStateOf(s.autoSpeak) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("सेटिंग्स") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (provider == "gemini") Button(onClick = {}) { Text("Gemini") }
                    else OutlinedButton(onClick = { provider = "gemini" }) { Text("Gemini") }
                    if (provider == "claude") Button(onClick = {}) { Text("Claude") }
                    else OutlinedButton(onClick = { provider = "claude" }) { Text("Claude") }
                }
                if (provider == "gemini") {
                    OutlinedTextField(gkey, { gkey = it }, label = { Text("Gemini API Key") },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true)
                } else {
                    OutlinedTextField(key, { key = it }, label = { Text("Claude API Key") },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }
                if (!s.secureAvailable) Text("सूचना: इस फ़ोन पर एन्क्रिप्टेड स्टोरेज नहीं चला, Key ऐप के निजी स्टोरेज में रखी जाएगी।", color = Color(0xFFFF8080), fontSize = 12.sp)
                if (provider == "gemini") OutlinedTextField(gmodel, { gmodel = it }, label = { Text("मॉडल") }, singleLine = true)
                else OutlinedTextField(model, { model = it }, label = { Text("मॉडल") }, singleLine = true)
                OutlinedTextField(pkey, { pkey = it }, label = { Text("Picovoice Key (Hey Jarvis के लिए)") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Text("वेक-वर्ड बदलने के बाद \"Hey Jarvis\" स्विच एक बार बंद करके फिर चालू कीजिए।", fontSize = 11.sp, color = CyanSoft)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("उत्तर अपने-आप बोलें", Modifier.weight(1f))
                    Switch(auto, { auto = it })
                }
                if (!Jarvis.voice.hindiVoiceOk)
                    Text("Hindi आवाज़ नहीं मिली। फ़ोन सेटिंग्स > Text-to-speech में Hindi डेटा इंस्टॉल कीजिए।", fontSize = 12.sp, color = CyanSoft)
                Text("सिखाए हुए उत्तर: ${s.learned().size} · याद रखी बातें: ${s.facts().size}", fontSize = 12.sp)
                Text("सिखाने के लिए: \"सीखो: सवाल => जवाब\" या \"याद रखो मेरा नाम ...\"", fontSize = 12.sp, color = CyanSoft)
                TextButton(onClick = { Jarvis.clearHistory(); note = "हिस्ट्री साफ़ हुई" }) { Text("चैट हिस्ट्री साफ़ करें") }
                TextButton(onClick = { s.clearMemory(); note = "मेमोरी साफ़ हुई" }) { Text("सीखी हुई मेमोरी साफ़ करें") }
                if (note.isNotEmpty()) Text(note, color = Cyan, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { s.provider = provider; s.picoKey = pkey; s.apiKey = key; s.geminiKey = gkey; s.model = model; s.geminiModel = gmodel; s.autoSpeak = auto; onClose() }) { Text("सेव") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("बंद") } }
    )
}

/** Animated JARVIS core: rotating dashed rings + pulsing glow. state: 0 idle, 1 listening, 2 thinking, 3 speaking. */
@Composable
fun Orb(state: Int, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "orb")
    val dur = when (state) { 2 -> 1500; 1 -> 3000; 3 -> 2500; else -> 8000 }
    val rot by t.animateFloat(0f, 360f, infiniteRepeatable(tween(dur, easing = LinearEasing)), label = "rot")
    val pulse by t.animateFloat(
        0.92f, if (state == 0) 1.03f else 1.12f,
        infiniteRepeatable(tween(if (state == 0) 2400 else 700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension / 2 * 0.9f
        drawCircle(Brush.radialGradient(listOf(Cyan.copy(alpha = 0.55f), Color.Transparent), c, r * pulse), r * pulse, c)
        drawCircle(CyanSoft, r * 0.22f * pulse, c)
        listOf(0.45f to 1f, 0.65f to -1.4f, 0.85f to 0.7f).forEach { (f, sp) ->
            val rr = r * f
            val dash = PathEffect.dashPathEffect(floatArrayOf(rr * 0.6f, rr * 0.25f))
            rotateTo(c, rot * sp) {
                drawArc(Cyan, 0f, 360f, false, Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2),
                    style = Stroke(width = 3f, pathEffect = dash))
            }
        }
    }
}

private fun DrawScope.rotateTo(c: Offset, deg: Float, block: DrawScope.() -> Unit) {
    rotate(degrees = deg, pivot = c, block = block)
}
