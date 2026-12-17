package com.jarvis.ai

/** subject: "phy" (भौतिकी), "chem" (रसायन), "bio" (जीव विज्ञान) */
data class StudyEntry(val subject: String, val title: String, val keys: List<String>, val body: String)

internal fun e(subject: String, title: String, keys: String, body: String) =
    StudyEntry(subject, title, keys.split("|"), body)

/** Offline Class 12 (NCERT-based) formulas, reactions and concepts. Summaries only: check the textbook before exams. */
object Study {
    val entries: List<StudyEntry> by lazy {
        StudyPhy1.list + StudyPhy2.list + StudyPhy3.list +
            StudyChem1.list + StudyChem2.list + StudyChem3.list + StudyChem4.list +
            StudyBio1.list + StudyBio2.list + StudyBio3.list
    }

    private val normKeys: List<Pair<String, StudyEntry>> by lazy {
        entries.flatMap { en -> en.keys.map { " " + Store.norm(it) + " " to en } }
    }

    fun subjectName(s: String) = when (s) {
        "phy" -> "भौतिकी"; "chem" -> "रसायन"; else -> "जीव विज्ञान"
    }

    /** Best entry whose key phrase appears (as whole words) in the normalised question. */
    fun find(n: String): StudyEntry? {
        val padded = " $n "
        var best: StudyEntry? = null
        var bestLen = 0
        for ((k, en) in normKeys) {
            if (k.length > bestLen && padded.contains(k)) { best = en; bestLen = k.length }
        }
        return best
    }

    private val idx: Fuzzy.Idx<StudyEntry> by lazy {
        Fuzzy.Idx(entries.flatMap { en -> (en.keys + en.title).map { it to en } })
    }

    private fun fmt(en: StudyEntry) = "(${subjectName(en.subject)}) ${en.title}\n${en.body}"

    /** Exact key phrase first, then a forgiving match that tolerates typos, short questions and Hinglish spelling. */
    fun lookup(n: String, fuzzy: Boolean = true): String? {
        if (n.length > 90) return null
        val en = find(n) ?: (if (fuzzy && n.split(" ").any { it.length >= 4 }) idx.best(n, 0.8) else null) ?: return null
        return fmt(en)
    }

    /** Closest topics for a question that did not match well. */
    fun suggest(n: String, k: Int = 3): List<StudyEntry> = if (n.length > 120) emptyList() else idx.suggest(n, k, 0.4)
}
