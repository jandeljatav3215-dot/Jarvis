package com.jarvis.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.core.content.FileProvider
import java.io.File

internal val Cyan = Color(0xFF00B7FF)
internal val CyanSoft = Color(0xFF7FE3FF)
internal val Bg = Color(0xFF03070F)
internal val Panel = Color(0xFF0A1624)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(primary = Cyan, background = Bg, surface = Panel, onSurface = Color.White)
            ) { JarvisScreen() }
        }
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
    var showStudy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val listState = rememberLazyListState()

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.RECORD_AUDIO] == true) pending?.invoke()
        else Jarvis.status.value = "माइक्रोफ़ोन अनुमति आवश्यक है"
        pending = null
    }

    val permReq by Jarvis.permRequest.collectAsState()
    val contactsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val retry = Jarvis.permRetry
        Jarvis.permRequest.value = null
        Jarvis.permRetry = null
        if (retry != null && res[Manifest.permission.READ_CONTACTS] == true) Jarvis.submit(retry, showUser = false)
        else Jarvis.status.value = "संपर्कों की अनुमति नहीं मिली"
    }
    LaunchedEffect(permReq) { permReq?.let { contactsLauncher.launch(it) } }

    var camFile by remember { mutableStateOf<File?>(null) }
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = camFile
        if (ok && f != null) { val q = input; input = ""; Jarvis.submitImage(Uri.fromFile(f), q) }
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { val q = input; input = ""; Jarvis.submitImage(uri, q) }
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

    if (showSettings) { SettingsScreen { showSettings = false } } else if (showStudy) { StudyScreen { showStudy = false } } else Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().imePadding().padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("J.A.R.V.I.S v10", color = Cyan, fontSize = 20.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { showStudy = true }) { Text("📚", fontSize = 20.sp) }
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
            FilledTonalButton(onClick = {
                try {
                    val dir = File(ctx.cacheDir, "images").apply { mkdirs() }
                    val f = File(dir, "cap.jpg")
                    camFile = f
                    camLauncher.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".fp", f))
                } catch (e: Exception) {
                    Jarvis.status.value = "कैमरा नहीं खुल सका"
                }
            }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("📷 फ़ोटो से पूछो", fontSize = 12.sp) }
            Spacer(Modifier.width(6.dp))
            FilledTonalButton(onClick = {
                try { galleryLauncher.launch("image/*") } catch (e: Exception) { Jarvis.status.value = "गैलरी नहीं खुल सकी" }
            }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("🖼 गैलरी", fontSize = 12.sp) }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("संदेश लिखिए या फ़ोटो का सवाल…") },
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
