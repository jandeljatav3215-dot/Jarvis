package com.jarvis.ai

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Forgiving matcher: copes with spelling slips, Hinglish (Roman Hindi) vs Devanagari, and short questions.
 * Words are compared by a consonant "skeleton" so कूलॉम, coulomb and kulom all look alike.
 */
object Fuzzy {
    private val stop = setOf(
        "का", "की", "के", "क्या", "है", "हैं", "को", "से", "में", "और", "या", "बताओ", "बताइए", "बताएं", "बता", "मुझे", "दो", "करो", "समझाओ",
        "what", "is", "the", "of", "a", "an", "tell", "me", "about", "explain", "kya", "hai", "ka", "ki", "ke", "batao", "bataiye", "bata", "btao",
        "mujhe", "do", "karo", "samjhao", "please", "plz", "में", "बारे", "bare", "ek", "यह", "ये", "yeh", "ye"
    )

    private fun skel(t: String) = Contacts.skeleton(t).replace('c', 'k')

    private class Tok(val norm: String, val skel: String)

    private fun toks(s: String): List<Tok> =
        Store.norm(s).split(" ").filter { it.length >= 2 && it !in stop }.map { Tok(it, skel(it)) }

    private fun ed(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    private fun sim(a: Tok, b: Tok): Double {
        if (a.norm == b.norm) return 1.0
        if (a.skel.length >= 2 && a.skel == b.skel) return 0.9
        if (min(a.norm.length, b.norm.length) >= 3 && (a.norm.startsWith(b.norm) || b.norm.startsWith(a.norm))) return 0.75
        val mn = min(a.skel.length, b.skel.length); val mx = max(a.skel.length, b.skel.length)
        val d = ed(a.skel, b.skel)
        if (mn >= 3 && mx >= 4 && d <= 1) return 0.75
        if (mn >= 6 && d <= 2) return 0.65
        return 0.0
    }

    /**
     * Strict check used for COMMAND words (weather, play, open...): only a one-letter slip, or a spelling variant of a
     * longer word. Short or different words never match, so a song name cannot be mistaken for a command.
     */
    fun close(a: String, b: String): Boolean {
        val x = Store.norm(a); val y = Store.norm(b)
        if (x == y) return true
        val mn = min(x.length, y.length)
        if (mn < 4 || kotlin.math.abs(x.length - y.length) > 2) return false
        if (ed(x, y) <= (if (mn >= 7) 2 else 1)) return true
        val sx = skel(x); val sy = skel(y)
        return sx.length >= 4 && sx == sy
    }

    /** True when two single words are probably the same (spelling slips, Hindi vs Roman script). */
    fun same(a: String, b: String): Boolean {
        val x = Store.norm(a); val y = Store.norm(b)
        if (x.length < 2 || y.length < 2) return false
        return sim(Tok(x, skel(x)), Tok(y, skel(y))) >= 0.75
    }

    class Hit<T>(val item: T, val conf: Double)

    /** Index of (phrase, item) pairs; one item may have many phrases. */
    class Idx<T>(pairs: List<Pair<String, T>>) {
        private class Ph<T>(val toks: List<Tok>, val item: T)

        private val phrases: List<Ph<*>> = pairs.map { Ph(toks(it.first), it.second) }.filter { it.toks.isNotEmpty() }
        private val df: Map<String, Int> = phrases.flatMap { p -> p.toks.map { it.skel }.distinct() }.groupingBy { it }.eachCount()
        private val n = phrases.size.coerceAtLeast(1)

        private fun w(t: Tok): Double = df[t.skel]?.let { ln(n.toDouble() / it) + 1.0 } ?: 1.0

        @Suppress("UNCHECKED_CAST")
        fun rank(query: String): List<Hit<T>> {
            val q = toks(query)
            if (q.isEmpty()) return emptyList()
            val best = HashMap<Any, Double>()
            val order = ArrayList<Any>()
            for (p in phrases) {
                // phrase coverage: how much of the phrase the question contains
                var pn = 0.0; var pd = 0.0
                for (t in p.toks) { val wt = w(t); pd += wt; pn += wt * (q.maxOf { sim(t, it) }) }
                // question coverage: how much of the question the phrase explains
                var qn = 0.0; var qd = 0.0
                for (t in q) { val wt = w(t); qd += wt; qn += wt * (p.toks.maxOf { sim(t, it) }) }
                val conf = min(pn / pd, qn / qd)
                val item = p.item as Any
                val old = best[item]
                if (old == null) order.add(item)
                if (old == null || conf > old) best[item] = conf
            }
            return order.map { Hit(it as T, best[it]!!) }.sortedByDescending { it.conf }
        }

        fun best(query: String, min: Double = 0.7): T? = rank(query).firstOrNull()?.takeIf { it.conf >= min }?.item
        fun suggest(query: String, k: Int = 3, min: Double = 0.35): List<T> = rank(query).filter { it.conf >= min }.take(k).map { it.item }
    }
}
