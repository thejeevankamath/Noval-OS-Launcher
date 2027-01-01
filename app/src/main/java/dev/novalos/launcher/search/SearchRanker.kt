package dev.novalos.launcher.search

import java.text.Normalizer

object SearchRanker {
    private val marks = Regex("\\p{Mn}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase().trim()

    /** Higher is better; 0 means no match. */
    fun score(query: String, label: String): Int {
        val q = normalize(query)
        val l = normalize(label)
        if (q.isEmpty() || l.isEmpty()) return 0
        val words = l.split(separators).filter { it.isNotEmpty() }
        return when {
            l == q -> 100
            l.startsWith(q) -> 90
            words.any { it.startsWith(q) } -> 75
            q.length > 1 && words.joinToString("") { it.take(1) }.startsWith(q) -> 65
            q.length > 1 && q in l -> 50
            q.length > 2 && isSubsequence(q, l) -> 20
            else -> 0
        }
    }

    private fun isSubsequence(q: String, l: String): Boolean {
        var i = 0
        for (c in l) if (i < q.length && c == q[i]) i++
        return i == q.length
    }
}
