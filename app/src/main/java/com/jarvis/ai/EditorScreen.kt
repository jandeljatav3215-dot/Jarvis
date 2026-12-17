package com.jarvis.ai

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) Cyan.copy(alpha = 0.25f) else Panel)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) { Text(text, color = if (selected) Color.White else CyanSoft, fontSize = 12.sp) }
}

/** Offline photo editor: filters, light and colour sliders, rotate, flip, crop, caption; plus typed or spoken requests. */
@Composable
fun EditorScreen(initial: Uri?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cur by remember { mutableStateOf(initial) }
    var src by remember { mutableStateOf<Bitmap?>(null) }
    var state by remember { mutableStateOf(EditState()) }
    val hist = remember { mutableStateListOf<EditState>() }
    var note by remember { mutableStateOf("") }
    var cmd by remember { mutableStateOf("") }
    var capText by remember { mutableStateOf("") }
    var camFile by remember { mutableStateOf<File?>(null) }
    val listening by Jarvis.voice.listening.collectAsState()

    LaunchedEffect(cur) {
        val u = cur
        if (u != null) {
            note = "फ़ोटो खोल रहा हूँ…"
            val b = withContext(Dispatchers.IO) { PhotoEdit.decode(ctx, u, 2400) }
            src = b
            state = EditState(); hist.clear()
            note = if (b == null) "फ़ोटो खोली नहीं जा सकी" else ""
        }
    }

    val prev = remember(src) { src?.let { PhotoEdit.scale(it, 1080) } }
    val shown = remember(prev, state) { prev?.let { PhotoEdit.render(it, state).asImageBitmap() } }

    fun change(ns: EditState) { hist.add(state); state = ns }

    fun doSave() {
        val s = src ?: return
        scope.launch {
            val ok = withContext(Dispatchers.IO) { PhotoEdit.saveToGallery(ctx, PhotoEdit.render(s, state)) }
            note = if (ok) "गैलरी में सेव हो गई (Pictures/JARVIS)" else "इस फ़ोन में सीधा सेव नहीं हो सका। शेयर दबाकर अपने ऐप में सेव कीजिए।"
        }
    }

    fun doShare() {
        val s = src ?: return
        scope.launch {
            val i = withContext(Dispatchers.IO) { PhotoEdit.shareIntent(ctx, PhotoEdit.render(s, state)) }
            if (i == null) {
                note = "फ़ोटो तैयार नहीं हो सकी"
            } else {
                try { ctx.startActivity(i) } catch (e: Exception) { note = "शेयर नहीं खुल सका" }
            }
        }
    }

    fun runCommand(text: String) {
        if (src == null) { note = "पहले फ़ोटो चुनिए"; return }
        val (ns, done) = PhotoEdit.parse(text, state)
        val acts = done.filter { it == "SAVE" || it == "SHARE" }
        val edits = done.filter { it != "SAVE" && it != "SHARE" }
        if (ns != state) change(ns)
        note = when {
            edits.isNotEmpty() -> "किया: " + edits.joinToString(", ")
            acts.isEmpty() -> "समझ नहीं पाया। जैसे बोलिए: \"ब्लैक एंड व्हाइट करो\", \"चमक बढ़ाओ\", \"घुमाओ\", \"नीचे पीले में लिखो जन्मदिन मुबारक\"।"
            else -> ""
        }
        if ("SAVE" in acts) doSave()
        if ("SHARE" in acts) doShare()
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) cur = uri }
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = camFile
        if (ok && f != null && f.exists()) cur = Uri.fromFile(f)
    }

    fun startListen() {
        Jarvis.voice.listen(
            onPartial = { cmd = it },
            onFinal = { t -> cmd = ""; if (t.isNotBlank()) runCommand(t) else note = Voice.errorText(7) },
            onError = { c -> note = Voice.errorText(c) }
        )
    }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startListen() else note = "माइक्रोफ़ोन अनुमति आवश्यक है"
    }

    Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("← वापस", color = CyanSoft) }
            Text("फ़ोटो एडिटर", color = Cyan, fontSize = 16.sp, modifier = Modifier.weight(1f))
            TextButton(enabled = hist.isNotEmpty(), onClick = { state = hist.removeAt(hist.size - 1) }) { Text("↶ पीछे", color = CyanSoft) }
        }

        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel), contentAlignment = Alignment.Center) {
            val img = shown
            if (img != null) Image(img, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("फ़ोटो चुनिए", color = CyanSoft, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { try { galleryLauncher.launch("image/*") } catch (e: Exception) { note = "गैलरी नहीं खुली" } }) { Text("गैलरी") }
                    FilledTonalButton(onClick = {
                        try {
                            val dir = File(ctx.cacheDir, "images").apply { mkdirs() }
                            val f = File(dir, "edit_cap_${System.currentTimeMillis()}.jpg")
                            camFile = f
                            camLauncher.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".fp", f))
                        } catch (e: Exception) { note = "कैमरा नहीं खुला" }
                    }) { Text("कैमरा") }
                }
            }
        }
        if (note.isNotEmpty()) Text(note, color = CyanSoft, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))

        Column(Modifier.fillMaxWidth().height(250.dp).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(6.dp))
            // typed or spoken request
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = cmd, onValueChange = { cmd = it }, modifier = Modifier.weight(1f),
                    placeholder = { Text("बोलकर या लिखकर बताइए…", fontSize = 13.sp) }, maxLines = 2, shape = RoundedCornerShape(24.dp)
                )
                Spacer(Modifier.width(6.dp))
                FilledTonalIconButton(onClick = {
                    if (listening) Jarvis.voice.stopListening()
                    else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startListen()
                    else micPerm.launch(Manifest.permission.RECORD_AUDIO)
                }, modifier = Modifier.size(44.dp)) { if (listening) StopIcon(Cyan, 22.dp) else MicIcon(Cyan, 24.dp) }
                Spacer(Modifier.width(6.dp))
                FilledIconButton(onClick = { val t = cmd.trim(); cmd = ""; if (t.isNotEmpty()) runCommand(t) }, modifier = Modifier.size(44.dp)) { SendIcon(Bg, 22.dp) }
            }

            Spacer(Modifier.height(8.dp))
            Text("फ़िल्टर", color = CyanSoft, fontSize = 11.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PhotoEdit.filterNames.forEachIndexed { i, n -> Chip(n, state.filter == i) { if (src != null) change(state.copy(filter = i)) } }
            }

            Spacer(Modifier.height(6.dp))
            Text("घुमाना, पलटना, क्रॉप", color = CyanSoft, fontSize = 11.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("⟲ बाएँ", false) { if (src != null) change(state.copy(rot = (state.rot + 3) % 4)) }
                Chip("⟳ दाएँ", false) { if (src != null) change(state.copy(rot = (state.rot + 1) % 4)) }
                Chip("↔ पलटो", state.flipH) { if (src != null) change(state.copy(flipH = !state.flipH)) }
                Chip("↕ पलटो", state.flipV) { if (src != null) change(state.copy(flipV = !state.flipV)) }
                PhotoEdit.cropNames.forEachIndexed { i, n -> Chip("क्रॉप $n", state.crop == i) { if (src != null) change(state.copy(crop = i)) } }
            }

            Spacer(Modifier.height(4.dp))
            Text("चमक", color = CyanSoft, fontSize = 11.sp)
            Slider(value = state.bright, onValueChange = { if (src != null) state = state.copy(bright = it) }, valueRange = -100f..100f)
            Text("कंट्रास्ट", color = CyanSoft, fontSize = 11.sp)
            Slider(value = state.contrast, onValueChange = { if (src != null) state = state.copy(contrast = it) }, valueRange = 0.5f..2f)
            Text("रंग की गहराई", color = CyanSoft, fontSize = 11.sp)
            Slider(value = state.sat, onValueChange = { if (src != null) state = state.copy(sat = it) }, valueRange = 0f..2f)

            Text("टेक्स्ट (कैप्शन)", color = CyanSoft, fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = capText, onValueChange = { capText = it; if (src != null) state = state.copy(text = it) },
                    modifier = Modifier.weight(1f), placeholder = { Text("फ़ोटो पर लिखें…", fontSize = 13.sp) }, singleLine = true, shape = RoundedCornerShape(24.dp)
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("ऊपर", "बीच में", "नीचे").forEachIndexed { i, n -> Chip(n, state.textPos == i) { state = state.copy(textPos = i) } }
                listOf("सफ़ेद" to android.graphics.Color.WHITE, "पीला" to android.graphics.Color.YELLOW, "लाल" to android.graphics.Color.RED,
                    "काला" to android.graphics.Color.BLACK, "नीला" to android.graphics.Color.CYAN).forEach { (n, c) ->
                    Chip(n, state.textColor == c) { state = state.copy(textColor = c) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { doSave() }, modifier = Modifier.weight(1f), enabled = src != null) { Text("गैलरी में सेव") }
            FilledTonalButton(onClick = { doShare() }, modifier = Modifier.weight(1f), enabled = src != null) { Text("शेयर") }
            FilledTonalButton(onClick = { state = EditState(); hist.clear(); capText = "" }, enabled = src != null) { Text("रीसेट") }
        }
    }
}
