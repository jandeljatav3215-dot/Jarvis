package com.jarvis.ai

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Live mode: a full-screen voice conversation. Speak, JARVIS answers aloud, then listens again by itself.
 * It runs only while this screen is open. Tap the orb to interrupt JARVIS or to start listening at once.
 */
@Composable
fun LiveScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val listening by Jarvis.voice.listening.collectAsState()
    val speaking by Jarvis.voice.speaking.collectAsState()
    val busy by Jarvis.busy.collectAsState()
    val msgs by Jarvis.messages.collectAsState()
    val partial by HandsFree.partial.collectAsState()
    val closeReq by HandsFree.closeRequests.collectAsState()
    val first = remember { closeReq }

    DisposableEffect(Unit) {
        val w = (ctx as? Activity)?.window
        w?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        HandsFree.startLive()
        onDispose {
            HandsFree.stopLive()
            w?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(closeReq) { if (closeReq != first) onClose() }
    BackHandler { onClose() }

    val state = when { listening -> 1; busy -> 2; speaking -> 3; else -> 0 }
    val label = when (state) {
        1 -> "सुन रहा हूँ…"; 2 -> "सोच रहा हूँ…"; 3 -> "बोल रहा हूँ… (रोकने के लिए गोले को छुएँ)"
        else -> "तैयार: बोलिए"
    }
    val lastUser = msgs.lastOrNull { it.role == "user" }?.text.orEmpty()
    val lastBot = msgs.lastOrNull { it.role == "assistant" }?.text.orEmpty()

    Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFF4D4D)))
            Spacer(Modifier.width(8.dp))
            Text("LIVE", color = Cyan, fontSize = 16.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { CloseIcon(CyanSoft, 24.dp) }
        }

        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().clickable { HandsFree.nudge() }) {
            Orb(state, Modifier.fillMaxWidth().height(280.dp))
        }
        Text(label, color = CyanSoft, fontSize = 14.sp, letterSpacing = 1.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))

        // what JARVIS is hearing right now, or the last thing you said
        Text(
            if (listening && partial.isNotBlank()) partial else if (lastUser.isNotBlank()) lastUser.removePrefix("📷 ") else "",
            color = if (listening && partial.isNotBlank()) Color.White else CyanSoft.copy(alpha = 0.7f),
            fontSize = 16.sp, textAlign = TextAlign.Center, maxLines = 3, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))

        Surface(
            shape = RoundedCornerShape(18.dp), color = Panel,
            border = BorderStroke(1.dp, Cyan.copy(alpha = 0.25f)),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            Text(
                lastBot, color = Color.White, fontSize = 17.sp, lineHeight = 25.sp,
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(14.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = { HandsFree.nudge() }, modifier = Modifier.weight(1f)) {
                MicIcon(Cyan, 20.dp); Spacer(Modifier.width(6.dp)); Text(if (speaking) "रोकें" else "अभी सुनो", fontSize = 14.sp)
            }
            FilledTonalButton(onClick = onClose, modifier = Modifier.weight(1f)) {
                CloseIcon(Cyan, 18.dp); Spacer(Modifier.width(6.dp)); Text("लाइव बंद", fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("\"बस करो\" या \"अलविदा\" बोलने से भी लाइव बंद हो जाएगा", color = Color.Gray, fontSize = 11.sp)
    }
}
