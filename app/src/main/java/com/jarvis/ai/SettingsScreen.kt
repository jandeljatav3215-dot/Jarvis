package com.jarvis.ai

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun pageTitle(p: String) = when (p) {
    "profile" -> "प्रोफ़ाइल"
    "custom" -> "JARVIS को अपने हिसाब से ढालें"
    "memory" -> "मेमोरी"
    "voice" -> "आवाज़"
    "general" -> "सामान्य"
    "usage" -> "उपयोग"
    "data" -> "डेटा और सुरक्षा"
    else -> "सेटिंग्स"
}

@Composable
private fun Item(title: String, sub: String = "", onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp), color = Panel,
        border = BorderStroke(1.dp, Cyan.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onClick() }
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp)
            if (sub.isNotEmpty()) Text(sub, color = CyanSoft, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Note(t: String) = Text(t, color = CyanSoft, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))

@Composable
fun SettingsScreen(onClose: () -> Unit) {
    val s = Jarvis.store
    var page by remember { mutableStateOf("home") }
    var tick by remember { mutableIntStateOf(0) }
    var confirmWipe by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    BackHandler { if (page == "home") onClose() else page = "home" }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (page == "home") onClose() else page = "home" }) {
                Text("←", color = Cyan, fontSize = 24.sp)
            }
            Text(pageTitle(page), color = Color.White, fontSize = 20.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (page) {
                "home" -> {
                    Item("प्रोफ़ाइल", "JARVIS आपको क्या कहकर बुलाए") { page = "profile" }
                    Item("JARVIS को अपने हिसाब से ढालें", "अपने निर्देश, मेमोरी चालू/बंद") { page = "custom" }
                    Item("मेमोरी", "जो JARVIS ने याद रखा या सीखा") { page = "memory" }
                    Item("आवाज़", "बोलने की गति, गहराई, अपने-आप बोलना") { page = "voice" }
                    Item("सामान्य", "AI चुनाव, API Key, भाषा") { page = "general" }
                    Item("चेहरा पहचान", "अपना चेहरा जोड़ें, फ़ोटो में खुद को पहचानें") { Jarvis.openFace.value = true }
                    Item("उपयोग", "आपके संदेशों की गिनती") { page = "usage" }
                    Item("डेटा और सुरक्षा", "हिस्ट्री/मेमोरी साफ़ करें") { page = "data" }
                }
                "profile" -> {
                    var call by remember { mutableStateOf(s.userCall) }
                    OutlinedTextField(call, { call = it; s.userCall = it }, label = { Text("JARVIS आपको क्या कहे (जैसे सर)") }, singleLine = true)
                    Note("यह नाम AI के जवाबों में इस्तेमाल होगा। ऑफ़लाइन कमांड के कुछ जवाबों में \"सर\" ही रहेगा।")
                }
                "custom" -> {
                    var ins by remember { mutableStateOf(s.instructions) }
                    var mem by remember { mutableStateOf(s.memoryOn) }
                    OutlinedTextField(ins, { ins = it; s.instructions = it }, label = { Text("विशेष निर्देश") },
                        placeholder = { Text("जैसे: जवाब बहुत छोटे रखो, मैं विद्यार्थी हूँ") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                    Note("ये निर्देश हर बातचीत में AI को दिए जाएँगे।")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("मेमोरी इस्तेमाल करें", color = Color.White, modifier = Modifier.weight(1f))
                        Switch(mem, { mem = it; s.memoryOn = it })
                    }
                    Note("बंद करने पर याद रखी बातें और सिखाए जवाब AI को नहीं दिए जाएँगे।")
                }
                "memory" -> {
                    var newFact by remember { mutableStateOf("") }
                    val facts = remember(tick) { s.facts() }
                    val learned = remember(tick) { s.learned().entries.toList() }
                    Text("याद रखी बातें", color = Cyan)
                    if (facts.isEmpty()) Note("अभी कुछ नहीं। बोलिए: \"याद रखो मेरा नाम ... है\"")
                    facts.forEach { f ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f, color = Color.White, modifier = Modifier.weight(1f))
                            TextButton(onClick = { s.removeFact(f); tick++ }) { Text("✕", color = Cyan) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(newFact, { newFact = it }, label = { Text("नई बात") }, singleLine = true, modifier = Modifier.weight(1f))
                        TextButton(onClick = { if (newFact.isNotBlank()) { s.addFact(newFact); newFact = ""; tick++ } }) { Text("जोड़ें") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("सिखाए हुए जवाब", color = Cyan)
                    if (learned.isEmpty()) Note("अभी कुछ नहीं। लिखिए: \"सीखो: सवाल => जवाब\"")
                    learned.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${e.key} → ${e.value}", color = Color.White, modifier = Modifier.weight(1f))
                            TextButton(onClick = { s.removeLearned(e.key); tick++ }) { Text("✕", color = Cyan) }
                        }
                    }
                }
                "voice" -> {
                    var auto by remember { mutableStateOf(s.autoSpeak) }
                    var pitch by remember { mutableFloatStateOf(s.pitch) }
                    var rate by remember { mutableFloatStateOf(s.rate) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("जवाब अपने-आप बोलें", color = Color.White, modifier = Modifier.weight(1f))
                        Switch(auto, { auto = it; s.autoSpeak = it })
                    }
                    Text("आवाज़ की गहराई (कम = ज़्यादा गहरी)", color = Color.White, fontSize = 13.sp)
                    Slider(pitch, { pitch = it; s.pitch = it }, valueRange = 0.3f..1.5f)
                    Text("बोलने की गति", color = Color.White, fontSize = 13.sp)
                    Slider(rate, { rate = it; s.rate = it }, valueRange = 0.5f..1.5f)
                    Button(onClick = { Jarvis.voice.speak("नमस्ते, मैं JARVIS हूँ। यह मेरी आवाज़ है।") }) { Text("आवाज़ सुनें") }
                    Note("बिना इंटरनेट के माइक चलाने के लिए: Google ऐप खोलिए > प्रोफ़ाइल > सेटिंग्स > वॉइस > ऑफ़लाइन स्पीच रिकग्निशन > Hindi (भारत) डाउनलोड कीजिए। एक बार डाउनलोड के बाद माइक बिना नेट के भी सुनेगा।")
                    if (!Jarvis.voice.hindiVoiceOk)
                        Note("Hindi आवाज़ नहीं मिली। फ़ोन सेटिंग्स > Text-to-speech में Hindi डेटा इंस्टॉल कीजिए।")
                }
                "general" -> {
                    var provider by remember { mutableStateOf(s.provider) }
                    var gkey by remember { mutableStateOf(s.geminiKey) }
                    var ckey by remember { mutableStateOf(s.apiKey) }
                    var gmodel by remember { mutableStateOf(s.geminiModel) }
                    var cmodel by remember { mutableStateOf(s.model) }
                    var lang by remember { mutableStateOf(s.lang) }
                    Text("AI सेवा", color = Cyan)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (provider == "gemini") Button(onClick = {}) { Text("Gemini") }
                        else OutlinedButton(onClick = { provider = "gemini"; s.provider = "gemini" }) { Text("Gemini") }
                        if (provider == "claude") Button(onClick = {}) { Text("Claude") }
                        else OutlinedButton(onClick = { provider = "claude"; s.provider = "claude" }) { Text("Claude") }
                    }
                    if (provider == "gemini") {
                        OutlinedTextField(gkey, { gkey = it; s.geminiKey = it }, label = { Text("Gemini API Key") },
                            visualTransformation = PasswordVisualTransformation(), singleLine = true)
                        OutlinedTextField(gmodel, { gmodel = it; s.geminiModel = it }, label = { Text("मॉडल") }, singleLine = true)
                    } else {
                        OutlinedTextField(ckey, { ckey = it; s.apiKey = it }, label = { Text("Claude API Key") },
                            visualTransformation = PasswordVisualTransformation(), singleLine = true)
                        OutlinedTextField(cmodel, { cmodel = it; s.model = it }, label = { Text("मॉडल") }, singleLine = true)
                    }
                    if (!s.secureAvailable) Note("इस फ़ोन पर एन्क्रिप्टेड स्टोरेज नहीं चला, Key ऐप के निजी स्टोरेज में रखी जाएगी।")
                    Spacer(Modifier.height(8.dp))
                    Text("जवाब की भाषा", color = Cyan)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("hi" to "हिंदी", "hinglish" to "Hinglish", "en" to "English").forEach { (code, name) ->
                            if (lang == code) Button(onClick = {}) { Text(name) }
                            else OutlinedButton(onClick = { lang = code; s.lang = code }) { Text(name) }
                        }
                    }
                }
                "usage" -> {
                    Item("आज के संदेश", "${s.todayMsgs}") {}
                    Item("कुल संदेश", "${s.totalMsgs}") {}
                    Item("चैट में सेव संदेश", "${Jarvis.messages.value.size} (अधिकतम 200)") {}
                    Item("सिखाए जवाब / याद रखी बातें", "${s.learned().size} / ${s.facts().size}") {}
                    Item("चालू AI", if (s.provider == "gemini") "Gemini · ${s.geminiModel}" else "Claude · ${s.model}") {}
                    Note("यह सिर्फ़ इस ऐप की गिनती है। API की असली सीमा आपके AI खाते (जैसे Google AI Studio) में दिखेगी।")
                }
                "data" -> {
                    Note("आपका सारा डेटा सिर्फ़ इसी फ़ोन में रहता है। चेहरे के नमूने कभी बैकअप या इंटरनेट पर नहीं जाते। सिर्फ़ आपके सवाल चुनी हुई AI सेवा को भेजे जाते हैं।")
                    OutlinedButton(onClick = { Jarvis.clearHistory(); msg = "चैट हिस्ट्री साफ़ हुई" }) { Text("चैट हिस्ट्री साफ़ करें") }
                    OutlinedButton(onClick = { s.clearMemory(); tick++; msg = "मेमोरी साफ़ हुई" }) { Text("मेमोरी साफ़ करें") }
                    OutlinedButton(onClick = { confirmWipe = true }) { Text("सारा डेटा और Keys मिटाएँ") }
                    if (msg.isNotEmpty()) Note(msg)
                }
            }
        }
    }
    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("सारा डेटा मिटाएँ?") },
            text = { Text("हिस्ट्री, मेमोरी, सेटिंग्स और API Keys सब मिट जाएँगी।") },
            confirmButton = {
                TextButton(onClick = { try { FaceId.clearAll(Jarvis.app) } catch (_: Throwable) {}; s.wipeAll(); Jarvis.clearHistory(); confirmWipe = false; msg = "सब मिटा दिया गया" }) { Text("मिटाएँ") }
            },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("रद्द") } }
        )
    }
}
