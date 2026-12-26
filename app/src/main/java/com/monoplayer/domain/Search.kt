package com.monoplayer.domain

/** Поиск по названию и исполнителю; латиницу можно набирать кириллицей и наоборот. */
object Search {

    fun matches(query: String, title: String, artist: String?): Boolean {
        val wanted = words(query)
        if (wanted.isEmpty()) return true
        val present = words("${artist.orEmpty()} $title")
        val full = present.joinToString(" ")
        if (full.contains(wanted.joinToString(" "))) return true
        return wanted.all { word -> full.contains(word) || present.any { soundsLike(word, it) } }
    }

    private fun words(value: String): List<String> =
        value.lowercase().replace('ё', 'е')
            .split(Regex("""[^\p{L}\p{N}]+"""))
            .filter { it.isNotEmpty() }

    private fun cyrillic(word: String) = word.any { it in 'а'..'я' }

    /** Сравнение по звучанию нужно только между разными алфавитами. */
    private fun soundsLike(query: String, word: String): Boolean {
        if (cyrillic(query) == cyrillic(word)) return false
        return keys(query).any { wanted -> keys(word).any { close(wanted, it) } }
    }

    private fun close(wanted: String, have: String): Boolean {
        if (wanted.length < 2) return wanted == have
        if (have.startsWith(wanted)) return true
        // Одна неточность в длинном слове: "богемиан" и "bohemian".
        if (wanted.length < 4) return false
        return (wanted.length - 1..wanted.length + 1).any { it <= have.length && distance(wanted, have.take(it)) <= 1 }
    }

    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length) {
                val change = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                row[j] = minOf(change, previous[j] + 1, row[j - 1] + 1)
            }
            previous = row
        }
        return previous[b.length]
    }

    private val letters = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ж' to "j", 'з' to "z",
        'и' to "i", 'й' to "i", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p",
        'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "h", 'ц' to "ts", 'ч' to "c",
        'ш' to "s", 'щ' to "s", 'ъ' to "", 'ы' to "i", 'ь' to "", 'э' to "e", 'ю' to "u", 'я' to "a"
    )

    /** Согласный "скелет" слова: гласные в английском слишком непредсказуемы. */
    private fun keys(word: String): List<String> {
        if (cyrillic(word)) {
            // "уикенд", "уайт": так передают английскую w.
            val prepared = word.replace(Regex("^у(?=[аиэео])"), "в").replace("дж", "j")
            return listOf(skeleton(prepared.map { letters[it] ?: it.toString() }.joinToString("")))
        }
        if (word == "the") return listOf("z", "t")
        val base = word.replace("tch", "C").replace("sch", "s").replace("sh", "s").replace("zh", "j")
            .replace("kh", "h").replace("ph", "f").replace("th", "t").replace("ght", "t")
            .replace(Regex("(?<=.)gh"), "").replace("ck", "k").replace("qu", "kv").replace("q", "k")
            .replace("x", "ks").replace("w", "v").replace(Regex("c(?=[eiy])"), "s")
        // ch читают и как "ч", и как "к".
        return listOf("C", "k").map { skeleton(base.replace("ch", it).replace('c', 'k').replace('C', 'c')) }.distinct()
    }

    private fun skeleton(value: String): String {
        val consonants = value.filterIndexed { index, char -> char !in "aeiouyh" || (index == 0 && char != 'h') }
        val start = if (value.firstOrNull()?.let { it in "aeiouy" } == true) "a" + consonants.drop(1) else consonants
        return start.filterIndexed { index, char -> index == 0 || start[index - 1] != char }
    }
}
