package com.monoplayer.domain

import java.text.Normalizer

data class LyricLine(val timeMs: Long, val text: String)

/** Разбор LRC, чистка названий и сравнение результатов поиска. Без зависимостей от Android. */
object TextTools {

    /** Старые русские MP3 хранят теги в cp1251, а читаются они как latin-1: "Êèíî" -> "Кино". */
    fun fixEncoding(value: String): String {
        if (value.any { it.code > 0xFF }) return value
        val letters = value.count { it.isLetter() }
        val suspicious = value.count { it.code in 0xC0..0xFF }
        if (suspicious < 2 || suspicious * 10 < letters * 6) return value
        return String(value.toByteArray(Charsets.ISO_8859_1), charset("windows-1251"))
    }

    /** Приводит теги к виду, по которому базы умеют искать. */
    fun searchNames(artist: String?, title: String): Pair<String?, String> {
        var name = artist?.let { dropBrackets(cleanTitle(fixEncoding(it))) }
        var song = dropBrackets(cleanTitle(fixEncoding(title)))
        if (name == null) {
            val (guessed, rest) = splitArtist(song)
            name = guessed
            song = rest
        }
        // Базы обычно знают трек по первому исполнителю.
        name = name?.split(Regex("""\s*(?:,|;|/| feat\.? | ft\.? | & | x )\s*""", RegexOption.IGNORE_CASE))
            ?.firstOrNull { it.isNotBlank() }
        return name to song
    }

    private val brackets = Regex("""\([^()]*\)|\[[^\[\]]*]|\{[^{}]*\}""")

    fun hasBrackets(value: String): Boolean = brackets.containsMatchIn(value)

    /** "Песня (без цензуры)" и "Песня (цензура)" ищутся одинаково: просто "Песня". */
    private fun dropBrackets(value: String): String =
        value.replace(brackets, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifEmpty { value }

    private fun splitArtist(value: String): Pair<String?, String> {
        val parts = value.split(Regex("""\s+[-–—]\s*|\s*[-–—]\s+"""), limit = 2)
        return if (parts.size == 2 && parts.all { it.isNotBlank() }) {
            parts[0].trim() to parts[1].trim()
        } else {
            null to value
        }
    }

    fun shift(lines: List<LyricLine>, offsetMs: Long): List<LyricLine> =
        lines.map { it.copy(timeMs = (it.timeMs + offsetMs).coerceAtLeast(0L)) }

    /**
     * Тайминги для текста без разметки: время делится по числу слогов,
     * пустые строки между куплетами дают паузу.
     */
    fun estimateLines(text: String, durationMs: Long): List<LyricLine> {
        val weighted = mutableListOf<Pair<String, Int>>()
        var pause = 0
        text.lines().map { it.trim() }.forEach { line ->
            if (line.isEmpty()) {
                if (weighted.isNotEmpty()) pause = 8
            } else {
                if (pause > 0) weighted.add("" to pause)
                pause = 0
                val syllables = line.count { it.lowercaseChar() in "аеёиоуыэюяaeiouy" }
                weighted.add(line to syllables + 2)
            }
        }
        if (weighted.isEmpty() || durationMs <= 0) return emptyList()
        val start = minOf(durationMs * 8 / 100, 15_000L)
        val span = durationMs * 95 / 100 - start
        val total = weighted.sumOf { it.second }
        var passed = 0
        return weighted.map { (line, weight) ->
            LyricLine(start + span * passed / total, line).also { passed += weight }
        }
    }

    /** Убирает служебные строки с авторами, которые добавляет NetEase. */
    fun stripCredits(lrc: String): String =
        lrc.lines().filterNot {
            Regex("""](\s*(作词|作曲|编曲|制作|混音|监制|录音|母带|纯音乐))""").containsMatchIn(it) ||
                Regex("""]\s*(lyrics|composed|written|produced)\s+by\s*[:：]""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(it)
        }.joinToString("\n")

    /** Та же самая песня: названия равны, а не просто одно входит в другое. */
    fun sameTitle(first: String, second: String): Boolean {
        fun key(value: String) = normalize(
            value.replace(Regex("""\s[-–—]\s.*\b(remaster(ed)?|version|edit|mix)\b.*""", RegexOption.IGNORE_CASE), "")
        )
        val a = key(first)
        return a.isNotEmpty() && a == key(second)
    }

    /** Файлы .lrc бывают в UTF-8 и в старой русской cp1251. */
    fun decodeText(bytes: ByteArray): String {
        val utf = String(bytes, Charsets.UTF_8)
        val text = if ('\uFFFD' in utf) String(bytes, charset("windows-1251")) else utf
        return text.removePrefix("\uFEFF")
    }

    /** 3, 2, 1 перед первой строкой со словами; иначе null. */
    fun countdown(lines: List<LyricLine>, positionMs: Long): Int? {
        val first = lines.firstOrNull { it.text.isNotBlank() } ?: return null
        val left = first.timeMs - positionMs
        return if (left in 1..3000) ((left + 999) / 1000).toInt() else null
    }

    private val timeTag = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)]""", RegexOption.IGNORE_CASE)

    fun parseLrc(source: String): List<LyricLine> {
        val offset = offsetTag.find(source)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val lines = mutableListOf<LyricLine>()

        source.lineSequence().forEach { raw ->
            var rest = raw.trim()
            val times = mutableListOf<Long>()
            while (true) {
                val tag = timeTag.find(rest)?.takeIf { it.range.first == 0 } ?: break
                val (minutes, seconds, fraction) = tag.destructured
                val millis = if (fraction.isEmpty()) 0L else fraction.padEnd(3, '0').toLong()
                times += minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + millis
                rest = rest.substring(tag.range.last + 1).trimStart()
            }
            // Положительный offset по стандарту LRC показывает строки раньше.
            times.forEach { lines += LyricLine((it - offset).coerceAtLeast(0L), rest) }
        }

        return lines.sortedBy { it.timeMs }
    }

    /** Индекс звучащей строки или -1, если первая ещё не началась. */
    fun activeLine(lines: List<LyricLine>, positionMs: Long): Int {
        var low = 0
        var high = lines.lastIndex
        var found = -1
        while (low <= high) {
            val middle = (low + high) / 2
            if (lines[middle].timeMs <= positionMs) {
                found = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return found
    }

    private val junk = Regex(
        """[(\[][^)\]]*(official|video|audio|lyrics?|клип|hq|hd|320|kbps|muz|\.(com|net|ru|org|fm|me|cc|su|uz|kz|ua|by))[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE
    )

    fun cleanTitle(value: String): String =
        value.replace('_', ' ')
            .replace(junk, " ")
            .replace(Regex("""^\s*\d{1,3}\s*[.)]\s+|^\s*0\d\s*-?\s+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifEmpty { value.trim() }

    /** "Исполнитель - Название.mp3" -> пара (исполнитель, название). */
    fun guessFromFileName(fileName: String): Pair<String?, String> =
        splitArtist(cleanTitle(fileName.substringBeforeLast('.')))

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFKC)
            .replace('ё', 'е')
            .replace(Regex("""[(\[].*?[)\]]|\b(feat|ft)\b\.?.*"""), " ")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()


    private val latinToCyrillic = mapOf(
        "shch" to "щ", "yo" to "ё", "zh" to "ж", "kh" to "х", "ts" to "ц",
        "ch" to "ч", "sh" to "ш", "yu" to "ю", "ya" to "я",
        "a" to "а", "b" to "б", "c" to "к", "d" to "д", "e" to "е",
        "f" to "ф", "g" to "г", "h" to "х", "i" to "и", "j" to "й",
        "k" to "к", "l" to "л", "m" to "м", "n" to "н", "o" to "о",
        "p" to "п", "q" to "к", "r" to "р", "s" to "с", "t" to "т",
        "u" to "у", "v" to "в", "w" to "в", "x" to "кс", "y" to "ы", "z" to "з"
    )
    private val cyrillicToLatin = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d",
        'е' to "e", 'ё' to "yo", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n",
        'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch",
        'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "",
        'э' to "e", 'ю' to "yu", 'я' to "ya"
    )

    private fun toLatin(value: String): String = buildString {
        value.lowercase().forEach { char -> append(cyrillicToLatin[char] ?: char) }
    }

    private fun toCyrillic(value: String): String {
        val source = value.lowercase()
        val keys = latinToCyrillic.keys.sortedByDescending { it.length }
        val result = StringBuilder()
        var index = 0
        while (index < source.length) {
            val match = keys.firstOrNull { source.startsWith(it, index) }
            if (match != null) {
                result.append(latinToCyrillic.getValue(match))
                index += match.length
            } else {
                result.append(source[index])
                index++
            }
        }
        return result.toString()
    }

    private fun searchVariants(value: String): Set<String> =
        listOf(value, toLatin(value), toCyrillic(value))
            .map(::normalize).filter(String::isNotBlank).toSet()

    /** Готовит запрос один раз, а не пересчитывает транслитерацию на каждый трек. */
    fun searchMatcher(query: String): (String, String) -> Boolean {
        val queryVariants = searchVariants(query)
        if (queryVariants.isEmpty()) return { _, _ -> true }
        return { title, artist ->
            val targetVariants = searchVariants("$title $artist")
            queryVariants.any { q -> targetVariants.any { target -> target == q || target.contains(q) } }
        }
    }

    /** Search titles and artists across Cyrillic/Latin transliterations. */
    fun matchesSearch(query: String, title: String, artist: String): Boolean =
        searchMatcher(query)(title, artist)

    /** Совпадают ли названия или имена с точностью до регистра, скобок и "feat.". */
    fun similar(first: String, second: String): Boolean {
        val a = normalize(first)
        val b = normalize(second)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || " $a ".contains(" $b ") || " $b ".contains(" $a ")
    }
}
