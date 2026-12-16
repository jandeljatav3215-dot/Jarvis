package com.jarvis.ai

import android.content.Context
import android.provider.ContactsContract

/** Looks up phone contacts by spoken name (Hindi or English), tolerant of spelling differences. */
object Contacts {
    data class C(val name: String, val number: String)
    class Found(val matches: List<C>, val exact: Boolean)

    private val aliases = mapOf(
        "मम्मी" to listOf("mummy", "mommy", "mom", "mother", "maa", "ma", "mama", "मम्मी", "माँ", "मां"),
        "माँ" to listOf("mummy", "mom", "mother", "maa", "ma", "मम्मी", "माँ", "मां"),
        "मां" to listOf("mummy", "mom", "mother", "maa", "ma", "मम्मी", "माँ", "मां"),
        "पापा" to listOf("papa", "dad", "daddy", "father", "pitaji", "पापा", "पिताजी"),
        "पिताजी" to listOf("papa", "dad", "father", "pitaji", "पापा", "पिताजी"),
        "भैया" to listOf("bhaiya", "bhai", "brother", "भैया", "भाई"),
        "भाई" to listOf("bhaiya", "bhai", "brother", "भैया", "भाई"),
        "दीदी" to listOf("didi", "di", "sister", "behen", "दीदी", "बहन"),
        "बहन" to listOf("didi", "sister", "behen", "बहन", "दीदी"),
        "दादी" to listOf("dadi", "दादी"), "दादा" to listOf("dada", "दादा"),
        "नानी" to listOf("nani", "नानी"), "नाना" to listOf("nana", "नाना")
    )

    private val deva = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh",
        'न' to "n", 'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m", 'य' to "y", 'र' to "r",
        'ल' to "l", 'व' to "v", 'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h", 'ळ' to "l",
        'अ' to "a", 'आ' to "a", 'इ' to "i", 'ई' to "i", 'उ' to "u", 'ऊ' to "u", 'ए' to "e", 'ऐ' to "e", 'ओ' to "o", 'औ' to "o",
        'ा' to "a", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "u", 'े' to "e", 'ै' to "e", 'ो' to "o", 'ौ' to "o",
        'ं' to "n", 'ँ' to "n", 'ऑ' to "o", 'ॉ' to "o"
    )

    /** Rough consonant skeleton so "राहुल" and "Rahul" or "अमित" and "Amit" compare equal. */
    fun skeleton(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            val t = deva[ch]
            if (t != null) sb.append(t) else if (ch.isLetter() && ch.code < 128) sb.append(ch)
        }
        var x = sb.toString()
        listOf("chh" to "c", "ch" to "c", "kh" to "k", "gh" to "g", "jh" to "j", "th" to "t", "dh" to "d",
            "bh" to "b", "ph" to "p", "sh" to "s", "f" to "p", "z" to "j", "w" to "v", "q" to "k", "x" to "ks")
            .forEach { x = x.replace(it.first, it.second) }
        x = x.filter { it !in "aeiouh" }
        return x.replace(Regex("(.)\\1+"), "$1")
    }

    fun all(ctx: Context): List<C> {
        val out = LinkedHashMap<String, C>()
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val num = (c.getString(1) ?: continue).filter { it.isDigit() || it == '+' }
                    if (num.length >= 3) out["$name|$num"] = C(name, num)
                }
            }
        } catch (e: SecurityException) {
        }
        return out.values.toList()
    }

    fun find(ctx: Context, query: String): Found {
        val q = query.trim().lowercase()
        val all = all(ctx)
        val names = (aliases[q] ?: aliases.entries.firstOrNull { q in it.value }?.value ?: emptyList()) + q
        // 1) exact name or alias match
        val exact = all.filter { c -> names.any { it.equals(c.name.trim(), ignoreCase = true) } }
        if (exact.isNotEmpty()) return Found(distinctByName(exact), true)
        // 2) first-name exact match
        val first = all.filter { c -> names.any { it.equals(c.name.trim().split(" ").first(), ignoreCase = true) } }
        if (first.isNotEmpty()) { val f = distinctByName(first); return Found(f, f.size == 1) }
        // 3) fuzzy by consonant skeleton
        val sk = names.map { skeleton(it) }.filter { it.length >= 2 }.toSet()
        if (sk.isEmpty()) return Found(emptyList(), false)
        val fuzzy = all.filter { c ->
            val tokens = c.name.split(" ", ".", "-").filter { it.isNotBlank() }
            tokens.any { t -> skeleton(t) in sk || names.any { nm -> Fuzzy.same(t, nm) } } || skeleton(c.name) in sk
        }
        return Found(distinctByName(fuzzy), false)
    }

    private fun distinctByName(l: List<C>): List<C> = l.distinctBy { it.name.lowercase() }
}
