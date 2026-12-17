package com.jarvis.ai

/** Turns common Hinglish spellings and typos of command words into the forms the command matchers know. */
object Canon {
    private val pairs = mapOf(
        "lga do" to "लगा दो", "lagaa do" to "लगा दो", "laga du" to "लगा दो", "kr do" to "करो", "krdo" to "करो", "laga do" to "लगा दो", "laga de" to "लगा दो", "laga dena" to "लगा दो",
        "kar do" to "करो", "kar de" to "करो", "kar dena" to "करो",
        "se baat" to "से बात", "se baat" to "से बात",
        "mobile data" to "मोबाइल डेटा", "mobile datta" to "मोबाइल डेटा",
        "wi fi" to "वाईफाई", "flash light" to "टॉर्च",
        "ka varg" to "का वर्ग", "ka warg" to "का वर्ग", "ka ghan" to "का घन",
        "varg mool" to "वर्गमूल", "warg mool" to "वर्गमूल",
        "note karo" to "नोट करो", "note kro" to "नोट करो", "note kar" to "नोट करो", "note kar lo" to "नोट करो",
        "yaad dilana" to "याद दिलाना", "yaad dilao" to "याद दिलाओ", "yad dilao" to "याद दिलाओ", "yaad dila" to "याद दिलाओ",
        "kaise ho" to "कैसे हो", "kaise hain" to "कैसे हैं", "kya haal" to "क्या हाल",
        "tum kaun" to "तुम कौन", "aap kaun" to "आप कौन", "tumhara naam" to "तुम्हारा नाम", "aapka naam" to "आपका नाम",
        "good morning" to "good morning", "ka naam" to "ka naam"
    )

    private val words = mapOf(
        "kol" to "call", "kall" to "call", "cal" to "call", "caal" to "call",
        "phone" to "फोन", "fone" to "फोन", "phon" to "फोन", "foon" to "फोन", "फ़ोन" to "फोन",
        "lagao" to "लगाओ", "lagaao" to "लगाओ", "lagaon" to "लगाओ", "laga" to "लगाओ", "lga" to "लगाओ", "lagado" to "लगा दो",
        "karo" to "करो", "kro" to "करो", "karna" to "करना", "krna" to "करना", "karao" to "कराओ", "karwao" to "करवाओ",
        "ko" to "को", "se" to "से", "baat" to "बात", "mein" to "में",
        "kholo" to "खोलो", "kholiye" to "खोलो", "khol" to "खोलो", "kholna" to "खोलना", "khodo" to "खोलो",
        "chalu" to "चालू", "chaalu" to "चालू", "band" to "बंद", "bnd" to "बंद", "bandh" to "बंद",
        "alaram" to "अलार्म", "alram" to "अलार्म", "elarm" to "अलार्म", "alarm" to "अलार्म",
        "tymer" to "टाइमर", "taimer" to "टाइमर", "timer" to "टाइमर",
        "torch" to "टॉर्च", "tarch" to "टॉर्च", "torchh" to "टॉर्च", "flashlight" to "टॉर्च", "flaslight" to "टॉर्च",
        "wifi" to "वाईफाई", "wi-fi" to "वाईफाई", "vaifai" to "वाईफाई", "waifai" to "वाईफाई",
        "bluetooth" to "ब्लूटूथ", "blutooth" to "ब्लूटूथ", "bluetoth" to "ब्लूटूथ", "blututh" to "ब्लूटूथ",
        "samay" to "समय", "samai" to "समय", "tarikh" to "तारीख", "tareekh" to "तारीख", "tarik" to "तारीख",
        "baje" to "बजे", "kitne" to "कितने", "subah" to "सुबह", "subha" to "सुबह", "savere" to "सुबह",
        "shaam" to "शाम", "sham" to "शाम", "raat" to "रात", "dopahar" to "दोपहर", "dophar" to "दोपहर",
        "tasks" to "task", "taask" to "task", "mujhe" to "मुझे",
        "jod" to "जोड़", "jodo" to "जोड़", "ghata" to "घटा", "ghatao" to "घटा", "minus" to "घटा",
        "guna" to "गुणा", "gunaa" to "गुणा", "multiply" to "गुणा", "bhag" to "भाग", "bhaag" to "भाग", "divide" to "भाग",
        "pratishat" to "प्रतिशत", "pratisat" to "प्रतिशत", "percent" to "प्रतिशत",
        "varg" to "वर्ग", "warg" to "वर्ग", "vargmool" to "वर्गमूल", "vargmul" to "वर्गमूल", "ghan" to "घन",
        "ka" to "का", "dhanyavad" to "धन्यवाद", "dhanyavaad" to "धन्यवाद", "dhanyawad" to "धन्यवाद", "shukriya" to "शुक्रिया",
        "kharch" to "खर्च", "kharcha" to "खर्च", "karch" to "खर्च", "mausam" to "मौसम", "mosam" to "मौसम", "mausaam" to "मौसम",
        "khabar" to "खबर", "khabrein" to "खबर", "khabren" to "खबर", "samachar" to "समाचार", "padho" to "पढ़ो", "sunao" to "सुनाओ",
        "batao" to "बताओ", "bataiye" to "बताइए", "btao" to "बताओ", "dikhao" to "दिखाओ", "bhejo" to "भेजो", "likho" to "लिखो",
        "sawal" to "सवाल", "prashn" to "प्रश्न", "puchho" to "पूछो", "pucho" to "पूछो", "poocho" to "पूछो", "agla" to "अगला",
        "aaj" to "आज", "kal" to "कल", "kitna" to "कितना", "kitni" to "कितनी", "kul" to "कुल", "hisab" to "हिसाब", "hisaab" to "हिसाब", "suchi" to "सूची",
        "dobara" to "दोबारा", "dohrao" to "दोहराओ", "phir" to "फिर", "bolo" to "बोलो", "rasta" to "रास्ता", "raasta" to "रास्ता", "chalao" to "चलाओ", "bajao" to "बजाओ", "gaana" to "गाना", "gana" to "गाना", "chutkula" to "चुटकुला", "chutkule" to "चुटकुला", "kaun" to "कौन"
    )

    private fun clean(s: String) = s.lowercase().trim(',', '.', '?', '!', '।')

    fun apply(raw: String): String {
        val t = raw.trim().split(Regex("\\s+"))
        val out = ArrayList<String>()
        var i = 0
        while (i < t.size) {
            if (i + 1 < t.size) {
                val m = pairs[clean(t[i]) + " " + clean(t[i + 1])]
                if (m != null) { out.add(m); i += 2; continue }
            }
            if (i + 2 < t.size) {
                val m = pairs[clean(t[i]) + " " + clean(t[i + 1]) + " " + clean(t[i + 2])]
                if (m != null) { out.add(m); i += 3; continue }
            }
            out.add(words[clean(t[i])] ?: t[i]); i++
        }
        return out.joinToString(" ")
    }
}
