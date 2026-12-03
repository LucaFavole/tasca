package app.tasca.domain

/** Edit-distance similarity; short words must match exactly, since one wrong letter changes them completely. */
internal fun similar(a: String, b: String, min: Double = 0.75): Boolean {
    if (a == b) return true
    if (b.length < 5 || a.length < 4) return false
    return 1.0 - levenshtein(a, b).toDouble() / maxOf(a.length, b.length) >= min
}

private fun levenshtein(a: String, b: String): Int {
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val cur = IntArray(b.length + 1)
        cur[0] = i
        for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        prev = cur
    }
    return prev[b.length]
}

/** This text in lowercase without accents, so "Caffè" and "caffe" compare equal. */
internal fun String.searchKey(): String = buildString {
    for (c in this@searchKey.lowercase()) {
        append(
            when (c) {
                'à', 'á', 'â', 'ä' -> 'a'
                'è', 'é', 'ê', 'ë' -> 'e'
                'ì', 'í', 'î', 'ï' -> 'i'
                'ò', 'ó', 'ô', 'ö' -> 'o'
                'ù', 'ú', 'û', 'ü' -> 'u'
                'ç' -> 'c'
                'ñ' -> 'n'
                else -> c
            },
        )
    }
}
