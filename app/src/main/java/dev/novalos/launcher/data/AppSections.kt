package dev.novalos.launcher.data

import java.text.Normalizer

data class AppSection(val letter: String, val apps: List<AppInfo>)

/** Groups an already sorted list by first letter; names starting with anything else go last, under #. */
fun alphabetical(sorted: Collection<AppInfo>): List<AppSection> =
    sorted.groupBy { sectionOf(it.label) }
        .map { (letter, apps) -> AppSection(letter, apps) }
        .sortedBy { it.letter == "#" }

/** Accents are dropped, so "Éclair" files under E. */
internal fun sectionOf(label: String): String {
    val first = Normalizer.normalize(label.trim(), Normalizer.Form.NFD).firstOrNull() ?: return "#"
    return if (first.isLetter()) first.uppercase() else "#"
}
