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

    fun shift(lines: List<LyricLine>, offsetMs: Long): List<LyricLine> =
        lines.map { it.copy(timeMs = (it.timeMs + offsetMs).coerceAtLeast(0L)) }

    /** Собирает LRC из строк, размеченных пользователем. */
    fun toLrc(lines: List<LyricLine>): String = lines.joinToString("\n") {
        val minutes = it.timeMs / 60_000
        val seconds = it.timeMs / 1000 % 60
        val millis = it.timeMs % 1000
        "[" + minutes.toString().padStart(2, '0') + ":" + seconds.toString().padStart(2, '0') +
            "." + millis.toString().padStart(3, '0') + "]" + it.text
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

    /** Совпадают ли названия или имена с точностью до регистра, скобок и "feat.". */
    fun similar(first: String, second: String): Boolean {
        val a = normalize(first)
        val b = normalize(second)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || " $a ".contains(" $b ") || " $b ".contains(" $a ")
    }
}
