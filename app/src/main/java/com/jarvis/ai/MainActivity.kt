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
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin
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
            ) {
                var splash by rememberSaveable { mutableStateOf(true) }
                Box(Modifier.fillMaxSize()) {
                    JarvisScreen()
                    if (splash) Splash { splash = false }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); Jarvis.appVisible = true; HandsFree.onVisible() }
    override fun onStop() { super.onStop(); Jarvis.appVisible = false; HandsFree.onHidden() }
}

@Composable
fun JarvisScreen() {
    val ctx = LocalContext.current
    val msgs by Jarvis.messages.collectAsState()
    val busy by Jarvis.busy.collectAsState()
    val listening by Jarvis.voice.listening.collectAsState()
    val speaking by Jarvis.voice.speaking.collectAsState()
    val status by Jarvis.status.collectAsState()
    val handsFree by HandsFree.active.collectAsState()
    DisposableEffect(handsFree) {
        val w = (ctx as? android.app.Activity)?.window
        if (handsFree) w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var showStudy by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var showLive by remember { mutableStateOf(false) }
    val openEditor by Jarvis.openEditor.collectAsState()
    LaunchedEffect(openEditor) { if (openEditor) { showEditor = true; Jarvis.openEditor.value = false } }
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
    var pendingImage by remember { mutableStateOf<Uri?>(null) }
    var showAll by remember { mutableStateOf(false) }
    var aiMode by remember { mutableIntStateOf(Jarvis.store.aiMode) }
    var webOn by remember { mutableStateOf(Jarvis.store.webSearch) }
    val scope = rememberCoroutineScope()
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = camFile
        if (ok && f != null && f.exists()) pendingImage = Uri.fromFile(f)
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val f = withContext(Dispatchers.IO) {
                    try {
                        val dir = File(ctx.cacheDir, "images").apply { mkdirs() }
                        dir.listFiles()?.forEach { it.delete() }
                        val out = File(dir, "pick_${System.currentTimeMillis()}.jpg")
                        ctx.contentResolver.openInputStream(uri)?.use { ins -> out.outputStream().use { ins.copyTo(it) } }
                        if (out.length() > 0) out else null
                    } catch (e: Exception) {
                        null
                    }
                }
                if (f != null) pendingImage = Uri.fromFile(f) else Jarvis.status.value = "चित्र खोला नहीं जा सका"
            }
        }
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
        val img = pendingImage
        val t = input.trim()
        if (img != null) {
            input = ""; pendingImage = null
            Jarvis.status.value = ""
            Jarvis.submitImage(img, t)
            return
        }
        if (t.isEmpty()) return
        input = ""
        Jarvis.status.value = ""
        Jarvis.submit(t)
    }

    fun listenNow() {
        withMic {
            Jarvis.status.value = ""
            HandsFree.manualStart()
            Jarvis.voice.listen(
                onPartial = { input = it },
                onFinal = { t ->
                    HandsFree.manualEnd()
                    input = ""
                    val img = pendingImage
                    if (t.isBlank()) Jarvis.status.value = Voice.errorText(7)
                    else if (img != null) { pendingImage = null; Jarvis.submitImage(img, t) }
                    else Jarvis.submit(t)
                },
                onError = { c -> HandsFree.manualEnd(); Jarvis.status.value = Voice.errorText(c) }
            )
        }
    }

    // Only the current exchange and a little context stay visible; older chat is hidden (clock icon shows everything).
    val shown = if (showAll) msgs else msgs.takeLast(4)
    LaunchedEffect(shown.size, busy, showAll) {
        val last = shown.size - 1 + (if (busy) 1 else 0)
        if (last >= 0) listState.animateScrollToItem(last)
    }

    val state = when {
        listening -> 1; busy -> 2; speaking -> 3; else -> 0
    }
    val stateText = when (state) {
        1 -> "सुन रहा हूँ…"; 2 -> "सोच रहा हूँ…"; 3 -> "बोल रहा हूँ…"
        else -> if (status.isNotEmpty()) status else if (handsFree) "हैंड्स-फ़्री: \"हे जार्विस\" बोलिए" else "तैयार · v22"
    }

    if (showLive) { LiveScreen { showLive = false } } else if (showSettings) { SettingsScreen { showSettings = false } } else if (showStudy) { StudyScreen { showStudy = false } } else if (showEditor) { EditorScreen(pendingImage) { showEditor = false } } else Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("J.A.R.V.I.S", color = Cyan, fontSize = 16.sp, letterSpacing = 1.sp, maxLines = 1, modifier = Modifier.weight(1f))
            // AI switch: बंद = never use the internet AI, ऑटो = offline first then AI, सदा = every question goes to AI
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (aiMode == 0) Panel else Cyan.copy(alpha = 0.18f))
                    .border(1.dp, if (aiMode == 0) Color.Gray else Cyan, RoundedCornerShape(50))
                    .clickable {
                        aiMode = (aiMode + 1) % 3
                        Jarvis.store.aiMode = aiMode
                        Jarvis.status.value = when (aiMode) {
                            0 -> "AI बंद: सब कुछ ऑफ़लाइन चलेगा"
                            1 -> "AI ऑटो: पहले ऑफ़लाइन, बाकी सवाल AI से"
                            else -> "AI सदा: हर सवाल सीधे AI से (कमांड ऑफ़लाइन)"
                        }
                    }
            ) {
                Text(
                    when (aiMode) { 0 -> "AI बंद"; 1 -> "AI ऑटो"; else -> "AI सदा" },
                    color = if (aiMode == 0) Color.Gray else CyanSoft, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (webOn) Cyan.copy(alpha = 0.18f) else Panel)
                    .border(1.dp, if (webOn) Cyan else Color.Gray, RoundedCornerShape(50))
                    .clickable {
                        webOn = !webOn
                        Jarvis.store.webSearch = webOn
                        Jarvis.status.value = if (webOn) "वेब चालू: अनजाने सवाल पहले इंटरनेट पर खोजे जाएँगे (API खर्च नहीं)" else "वेब सर्च बंद"
                    }
            ) {
                Text("वेब", color = if (webOn) CyanSoft else Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp))
            }
            IconButton(modifier = Modifier.size(34.dp), onClick = {
                if (speaking) Jarvis.voice.stopSpeaking()
                else msgs.lastOrNull { it.role == "assistant" }?.let { Jarvis.voice.speak(it.text) }
            }) { SpeakerIcon(if (speaking) Cyan else CyanSoft, muted = speaking, size = 22.dp) }
            IconButton(modifier = Modifier.size(34.dp), onClick = { showAll = !showAll }) { HistoryIcon(if (showAll) Cyan else CyanSoft, 22.dp) }
            IconButton(modifier = Modifier.size(34.dp), onClick = { showStudy = true }) { BookIcon(CyanSoft, 22.dp) }
            IconButton(modifier = Modifier.size(34.dp), onClick = { showSettings = true }) { GearIcon(CyanSoft, 22.dp) }
        }

        Orb(state, Modifier.fillMaxWidth().height(190.dp))
        Text(stateText, color = CyanSoft, fontSize = 13.sp, letterSpacing = 1.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(6.dp))

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown.size) { i ->
                val m = shown[i]
                val mine = m.role == "user"
                val faded = !showAll && i < shown.size - 2
                Row(Modifier.fillMaxWidth().alpha(if (faded) 0.45f else 1f), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (mine) Color(0xFF0B2A44) else Panel,
                        border = BorderStroke(1.dp, Cyan.copy(alpha = if (mine) 0.5f else 0.25f)),
                        modifier = Modifier.widthIn(max = 310.dp)
                    ) { Text(m.text, color = Color.White, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), fontSize = 15.sp) }
                }
            }
            if (busy) item { Text("JARVIS सोच रहा है…", color = CyanSoft, fontSize = 12.sp) }
        }

        pendingImage?.let { img ->
            val thumb = remember(img) { img.path?.let { Vision.thumb(it) }?.asImageBitmap() }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (thumb != null) Image(thumb, null, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                Spacer(Modifier.width(10.dp))
                Text("फ़ोटो जुड़ गई। नीचे सवाल लिखिए या 🎤 से बोलिए, फिर भेजिए।", color = CyanSoft, fontSize = 12.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { pendingImage = null }) { CloseIcon(CyanSoft) }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = { withMic { showLive = true } },
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Cyan.copy(alpha = 0.35f)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) { MicIcon(CyanSoft, 18.dp); Spacer(Modifier.width(6.dp)); Text("लाइव", fontSize = 12.sp, maxLines = 1) }
            FilledTonalButton(onClick = {
                try {
                    val dir = File(ctx.cacheDir, "images").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val f = File(dir, "cap_${System.currentTimeMillis()}.jpg")
                    camFile = f
                    camLauncher.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".fp", f))
                } catch (e: Exception) {
                    Jarvis.status.value = "कैमरा नहीं खुल सका"
                }
            }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { CameraIcon(Cyan, 18.dp); Spacer(Modifier.width(6.dp)); Text("फ़ोटो", fontSize = 12.sp) }
            FilledTonalButton(onClick = {
                try { galleryLauncher.launch("image/*") } catch (e: Exception) { Jarvis.status.value = "गैलरी नहीं खुल सकी" }
            }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { ImageIcon(Cyan, 18.dp); Spacer(Modifier.width(6.dp)); Text("गैलरी", fontSize = 12.sp) }
            FilledTonalButton(onClick = { showEditor = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                EditIcon(Cyan, 18.dp); Spacer(Modifier.width(6.dp)); Text("एडिटर", fontSize = 12.sp)
            }
            FilledTonalButton(
                onClick = { if (handsFree) HandsFree.disable() else withMic { HandsFree.enable() } },
                colors = if (handsFree) ButtonDefaults.filledTonalButtonColors(containerColor = Cyan.copy(alpha = 0.35f)) else ButtonDefaults.filledTonalButtonColors(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                MicIcon(if (handsFree) CyanSoft else Cyan, 18.dp); Spacer(Modifier.width(6.dp)); Text(if (handsFree) "हे जार्विस ✓" else "हे जार्विस", fontSize = 12.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(if (pendingImage != null) "इस फ़ोटो के बारे में पूछिए…" else "संदेश लिखिए…", fontSize = 14.sp) },
                maxLines = 3,
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() })
            )
            Spacer(Modifier.width(6.dp))
            FilledTonalIconButton(onClick = { if (listening && !handsFree) Jarvis.voice.stopListening() else listenNow() }, modifier = Modifier.size(44.dp)) {
                if (listening && !handsFree) StopIcon(Cyan, 22.dp) else MicIcon(Cyan, 24.dp)
            }
            Spacer(Modifier.width(6.dp))
            FilledIconButton(onClick = { send() }, modifier = Modifier.size(44.dp)) { SendIcon(Bg, 22.dp) }
        }
    }
}

/**
 * JARVIS core: a soft glowing sphere. Idle = slow breathing, listening = ripples that go outward,
 * thinking = a thin arc circling the sphere, speaking = livelier pulse with ripples.
 * state: 0 idle, 1 listening, 2 thinking, 3 speaking.
 */
@Composable
fun Orb(state: Int, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "orb")
    val phase by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "phase")
    val ripple by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "ripple")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "spin")
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val base = size.minDimension * 0.27f
        val wobble = when (state) {
            3 -> 0.10f * (0.5f * sin(phase * 3f) + 0.5f * sin(phase * 5f + 1f))
            1 -> 0.06f * sin(phase * 2f)
            2 -> 0.03f * sin(phase * 4f)
            else -> 0.035f * sin(phase)
        }
        val r = base * (1f + wobble)

        // wide soft glow
        drawCircle(Brush.radialGradient(listOf(Cyan.copy(alpha = 0.30f), Color.Transparent), c, r * 2.7f), r * 2.7f, c)

        // outward ripples while listening or speaking
        if (state == 1 || state == 3) {
            for (i in 0..2) {
                val p = (ripple + i / 3f) % 1f
                drawCircle(Cyan.copy(alpha = (1f - p) * 0.35f), r * (1.1f + p * 1.2f), c, style = Stroke(width = 2f))
            }
        } else {
            drawCircle(Cyan.copy(alpha = 0.10f), r * 1.55f, c, style = Stroke(width = 1.5f))
        }

        // sphere body
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFFC9F4FF), Color(0xFF33C6FF), Color(0xFF0A5AA0), Color(0xFF04203D)),
                Offset(c.x - r * 0.30f, c.y - r * 0.35f), r * 1.6f
            ), r, c
        )
        drawCircle(Cyan.copy(alpha = 0.55f), r, c, style = Stroke(width = 1.5f))

        // thinking: a thin arc circling the sphere
        if (state == 2) {
            rotate(degrees = spin, pivot = c) {
                drawArc(
                    CyanSoft, 0f, 100f, false, Offset(c.x - r * 1.35f, c.y - r * 1.35f), Size(r * 2.7f, r * 2.7f),
                    style = Stroke(width = 3f, cap = StrokeCap.Round)
                )
            }
        }
    }
}
