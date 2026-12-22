package com.jarvis.ai

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Add, check and delete the owner's face samples. Everything stays on this phone. */
@Composable
fun FaceScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf("add") } // add | check
    var faces by remember { mutableStateOf<List<FaceEngine.Found>>(emptyList()) }
    var sel by remember { mutableIntStateOf(0) }
    var tag by remember { mutableStateOf(FaceId.TAGS.last()) }
    var result by remember { mutableStateOf("") }
    var canConfirm by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }
    var camUri by remember { mutableStateOf<Uri?>(null) }

    BackHandler { onClose() }

    fun handle(uri: Uri) {
        busy = true; msg = ""; result = ""; faces = emptyList(); canConfirm = false
        scope.launch {
            try {
                val bmp = FaceEngine.load(ctx, uri)
                if (bmp == null) {
                    msg = "फ़ोटो खोली नहीं जा सकी।"
                } else if (mode == "add") {
                    val f = FaceEngine.faces(ctx, bmp)
                    if (f.isEmpty()) msg = "इस फ़ोटो में कोई चेहरा नहीं मिला। साफ़ रोशनी में सामने से ली फ़ोटो चुनिए."
                    else { faces = f; sel = 0; msg = if (f.size > 1) "कई चेहरे मिले। जो आप हैं उसे छुइए।" else "चेहरा मिल गया। उम्र चुनकर \"जोड़ें\" दबाइए।" }
                } else {
                    result = FaceId.check(ctx, bmp)
                    canConfirm = FaceId.hasLast()
                }
            } catch (e: Throwable) {
                msg = "क्षमा करें सर, चेहरा-जाँच में त्रुटि हुई।"
            }
            busy = false
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) handle(u) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null) handle(u)
    }
    fun openCamera() {
        try {
            val dir = File(ctx.cacheDir, "images").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val f = File(dir, "face_${System.currentTimeMillis()}.jpg")
            val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".fp", f)
            camUri = u
            camera.launch(u)
        } catch (e: Exception) {
            msg = "कैमरा नहीं खुल सका।"
        }
    }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("← वापस", color = CyanSoft) }
            Spacer(Modifier.width(8.dp))
            Text("चेहरा पहचान", color = Cyan, fontSize = 20.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FNote("यह सिर्फ़ आपका अपना चेहरा पहचानती है, सिर्फ़ इसी फ़ोन में, बिना इंटरनेट के। यह ताले या सुरक्षा के लिए नहीं है। अलग-अलग उम्र की फ़ोटो जोड़ने से पहचान बेहतर होती है, लेकिन बचपन या भविष्य की फ़ोटो में सही पहचान की गारंटी नहीं दी जा सकती।")

            val list = remember(tick) { FaceId.templates() }
            Text(FaceId.summary().replace("सर, ", ""), color = Color.White, fontSize = 13.sp)
            if (list.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list, key = { it.id }) { t ->
                        val th = remember(t.id) { FaceId.thumb(ctx, t.id) }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (th != null) Image(th.asImageBitmap(), null, Modifier.size(72.dp))
                            else Box(Modifier.size(72.dp).background(Panel))
                            Text(t.tag, color = CyanSoft, fontSize = 11.sp)
                            TextButton(onClick = { FaceId.remove(ctx, t.id); tick++ }, contentPadding = PaddingValues(0.dp)) { Text("✕ हटाएँ", fontSize = 11.sp) }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mode == "add") Button(onClick = {}) { Text("जोड़ना") } else OutlinedButton(onClick = { mode = "add"; faces = emptyList(); result = ""; msg = ""; canConfirm = false }) { Text("जोड़ना") }
                if (mode == "check") Button(onClick = {}) { Text("जाँचना") } else OutlinedButton(onClick = { mode = "check"; faces = emptyList(); result = ""; msg = ""; canConfirm = false }) { Text("जाँचना") }
            }
            Text(if (mode == "add") "फ़ोटो चुनिए जिसमें आप हों:" else "वह फ़ोटो चुनिए जिसे जाँचना है:", color = Cyan, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = { gallery.launch("image/*") }) { Text("गैलरी") }
                Button(enabled = !busy, onClick = { openCamera() }) { Text("कैमरा") }
            }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("देख रहा हूँ…", color = CyanSoft) }

            if (faces.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    faces.forEachIndexed { i, f ->
                        Surface(
                            shape = RoundedCornerShape(10.dp), color = Panel,
                            border = BorderStroke(if (i == sel) 3.dp else 1.dp, if (i == sel) Cyan else Cyan.copy(alpha = 0.3f)),
                            modifier = Modifier.clickable { sel = i }
                        ) { Image(f.crop.asImageBitmap(), null, Modifier.size(96.dp).padding(3.dp)) }
                    }
                }
                Text("यह किस उम्र की फ़ोटो है?", color = Cyan, fontSize = 14.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FaceId.TAGS.forEach { t ->
                        if (tag == t) Button(onClick = {}, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(t, fontSize = 13.sp) }
                        else OutlinedButton(onClick = { tag = t }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(t, fontSize = 13.sp) }
                    }
                }
                Button(enabled = !busy, onClick = {
                    val f = faces.getOrNull(sel)
                    if (f != null) {
                        busy = true
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { FaceId.add(ctx, tag, f) }
                            msg = r.second
                            if (r.first) { faces = emptyList(); tick++ }
                            busy = false
                        }
                    }
                }) { Text("जोड़ें") }
            }

            if (result.isNotEmpty()) {
                Surface(shape = RoundedCornerShape(12.dp), color = Panel, border = BorderStroke(1.dp, Cyan.copy(alpha = 0.3f))) {
                    Text(result, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(12.dp))
                }
                if (canConfirm) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { msg = FaceId.confirmLast(ctx).replace("सर, ", "").replace("ठीक है सर, ", ""); canConfirm = false; result = ""; tick++ }) { Text("हाँ, यह मैं हूँ") }
                    OutlinedButton(onClick = { msg = FaceId.denyLast().replace("ठीक है सर, ", ""); canConfirm = false }) { Text("नहीं") }
                }
            }
            if (msg.isNotEmpty()) Text(msg, color = CyanSoft, fontSize = 14.sp)

            if (list.isNotEmpty()) OutlinedButton(onClick = { confirmWipe = true }) { Text("सारे चेहरे के नमूने मिटाएँ") }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("सब नमूने मिटाएँ?") },
            text = { Text("आपके चेहरे के सारे नमूने और छोटी तस्वीरें इस फ़ोन से मिट जाएँगी।") },
            confirmButton = { TextButton(onClick = { val n = FaceId.clearAll(ctx); confirmWipe = false; tick++; msg = "$n नमूने मिटा दिए।" }) { Text("मिटाएँ") } },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("रद्द") } }
        )
    }
}

@Composable
private fun FNote(t: String) {
    Text(t, color = CyanSoft, fontSize = 12.sp)
}
