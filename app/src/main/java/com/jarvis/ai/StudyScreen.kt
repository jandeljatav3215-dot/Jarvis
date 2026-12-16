package com.jarvis.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun StudyScreen(onClose: () -> Unit) {
    var subj by remember { mutableStateOf("all") }
    var q by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    BackHandler { onClose() }

    val ql = q.trim().lowercase()
    val list = Study.entries.filter {
        (subj == "all" || it.subject == subj) &&
            (ql.isEmpty() || it.title.lowercase().contains(ql) || it.body.lowercase().contains(ql) ||
                it.keys.any { k -> k.lowercase().contains(ql) })
    }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().imePadding().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("←", color = Cyan, fontSize = 24.sp) }
            Text("पढ़ाई: कक्षा 12 (ऑफ़लाइन)", color = Color.White, fontSize = 18.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("all" to "सभी", "phy" to "भौतिकी", "chem" to "रसायन", "bio" to "जीव").forEach { (code, name) ->
                if (subj == code) Button(onClick = {}, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(name, fontSize = 13.sp) }
                else OutlinedButton(onClick = { subj = code }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(name, fontSize = 13.sp) }
            }
        }
        OutlinedTextField(
            q, { q = it }, singleLine = true, label = { Text("खोजें: फॉर्मूला, अभिक्रिया, विषय") },
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
        )
        Text("${list.size} विषय · NCERT पर आधारित सार, परीक्षा से पहले किताब से मिलान करें", color = CyanSoft, fontSize = 11.sp)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list) { en ->
                val isOpen = open == en.title
                Surface(
                    shape = RoundedCornerShape(12.dp), color = Panel,
                    border = BorderStroke(1.dp, Cyan.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth().clickable { open = if (isOpen) null else en.title }
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${Study.subjectName(en.subject)} · ${en.title}", color = if (isOpen) Cyan else Color.White, fontSize = 15.sp)
                        if (isOpen) {
                            Spacer(Modifier.height(6.dp))
                            Text(en.body, color = Color.White, fontSize = 14.sp, lineHeight = 21.sp)
                        }
                    }
                }
            }
        }
    }
}
