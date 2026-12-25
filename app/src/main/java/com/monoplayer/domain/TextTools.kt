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
        var name = artist?.let { cleanTitle(fixEncoding(it)) }
        var song = cleanTitle(fixEncoding(title))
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

    private fun splitArtist(value: String): Pair<String?, String> {
        val parts = value.split(Regex("""\s+[-–—]\s*|\s*[-–—]\s+"""), limit = 2)
        return if (parts.size == 2 && parts.all { it.isNotBlank() }) {
            parts[0].trim() to parts[1].trim()
        } else {
            null to value
        }
    }

    /** Примерные тайминги для текста без разметки: время делится по длине строк. */
    fun estimateLines(text: String, durationMs: Long): List<LyricLine> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty() || durationMs <= 0) return emptyList()
        val start = minOf(durationMs / 10, 15_000L)
        val span = durationMs * 95 / 100 - start
        val total = lines.sumOf { it.length + 10 }
        var passed = 0
        return lines.map { line ->
            LyricLine(start + span * passed / total, line).also { passed += line.length + 10 }
        }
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

    /** Совпадают ли названия или имена с точностью до регистра, скобок и "feat.". */
    fun similar(first: String, second: String): Boolean {
        val a = normalize(first)
        val b = normalize(second)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || " $a ".contains(" $b ") || " $b ".contains(" $a ")
    }
}
