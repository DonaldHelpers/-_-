package com.monoplayer.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class EqSettings(
    val enabled: Boolean = false,
    val gains: List<Float> = List(FREQUENCIES.size) { 0f },
    val bass: Float = 0f
) {
    companion object {
        val FREQUENCIES = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

        val PRESETS: List<Pair<String, List<Float>>> = listOf(
            "Ровно" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Бас" to listOf(7f, 6f, 5f, 3f, 1f, 0f, 0f, 0f, 0f, 0f),
            "Рок" to listOf(5f, 4f, 3f, 1f, -1f, -1f, 1f, 3f, 4f, 5f),
            "Поп" to listOf(-1f, 1f, 3f, 4f, 3f, 0f, -1f, -1f, 1f, 2f),
            "Хип-хоп" to listOf(6f, 5f, 3f, 2f, -1f, -1f, 1f, 0f, 2f, 3f),
            "Электроника" to listOf(5f, 4f, 2f, 0f, -2f, 1f, 1f, 2f, 4f, 5f),
            "Вокал" to listOf(-2f, -2f, -1f, 1f, 4f, 5f, 4f, 2f, 0f, -1f),
            "Классика" to listOf(4f, 3f, 2f, 1f, 0f, 0f, 0f, 1f, 2f, 3f)
        )
    }
}

/** Звено второго порядка (формулы RBJ) со своим состоянием на каждый канал. */
class Biquad(
    private val b0: Float, private val b1: Float, private val b2: Float,
    private val a1: Float, private val a2: Float
) {
    fun process(x: Float, state: FloatArray, offset: Int): Float {
        val y = b0 * x + state[offset]
        state[offset] = b1 * x - a1 * y + state[offset + 1]
        state[offset + 1] = b2 * x - a2 * y
        return y
    }

    companion object {
        private fun of(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) = Biquad(
            (b0 / a0).toFloat(), (b1 / a0).toFloat(), (b2 / a0).toFloat(), (a1 / a0).toFloat(), (a2 / a0).toFloat()
        )

        fun peaking(rate: Int, frequency: Float, gainDb: Float, q: Float = 1.41f): Biquad {
            val a = 10.0.pow(gainDb / 40.0)
            val w = 2 * PI * frequency / rate
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            return of(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
        }

        fun lowShelf(rate: Int, frequency: Float, gainDb: Float): Biquad {
            val a = 10.0.pow(gainDb / 40.0)
            val w = 2 * PI * frequency / rate
            val c = cos(w)
            val k = 2 * sqrt(a) * sin(w) / sqrt(2.0)
            return of(
                a * ((a + 1) - (a - 1) * c + k), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - k),
                (a + 1) + (a - 1) * c + k, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - k
            )
        }
    }
}

/** Цепочка фильтров эквалайзера для чередующихся отсчётов от -1 до 1. */
class EqChain(settings: EqSettings, rate: Int, private val channels: Int) {

    private val filters: List<Biquad> = buildList {
        EqSettings.FREQUENCIES.forEachIndexed { index, frequency ->
            val gain = settings.gains.getOrElse(index) { 0f }
            if (gain != 0f && frequency < rate * 0.45f) add(Biquad.peaking(rate, frequency.toFloat(), gain))
        }
        if (settings.bass > 0f) add(Biquad.lowShelf(rate, 100f, settings.bass))
    }
    private val state = Array(filters.size) { FloatArray(channels * 2) }

    // Запас по громкости, чтобы подъём частот не превращался в хрип.
    private val preamp: Float = run {
        val boost = max(settings.gains.maxOrNull() ?: 0f, settings.bass).coerceAtLeast(0f)
        10f.pow(-boost * 0.6f / 20f)
    }

    fun process(sample: Float, channel: Int): Float {
        var value = sample * preamp
        for (i in filters.indices) value = filters[i].process(value, state[i], channel * 2)
        // Мягкое ограничение у самого потолка.
        val size = abs(value)
        if (size <= 0.9f) return value
        val limited = 0.9f + 0.1f * ((size - 0.9f) / (size - 0.8f))
        return if (value > 0) limited else -limited
    }
}

/** Громкость баса, середины и верхов по отрезкам в 20 мс: под неё двигается анимация. */
class BandMeter(private val rate: Int) {
    private val window = max(1, rate / 50)
    private val lowStep = step(150f)
    private val highStep = step(2000f)
    private var low = 0f
    private var mid = 0f
    private var count = 0
    private val sums = FloatArray(3)

    private fun step(frequency: Float) = (1 - kotlin.math.exp(-2 * PI * frequency / rate)).toFloat()

    /** Возвращает три значения, когда отрезок закончился. */
    fun add(mono: Float): FloatArray? {
        low += lowStep * (mono - low)
        mid += highStep * (mono - mid)
        sums[0] += low * low
        sums[1] += (mid - low) * (mid - low)
        sums[2] += (mono - mid) * (mono - mid)
        if (++count < window) return null
        val result = FloatArray(3) { sqrt(sums[it] / count) }
        sums.fill(0f)
        count = 0
        return result
    }
}

/** Уровни с привязкой ко времени трека: звук обрабатывается раньше, чем слышен. */
object AudioLevels {
    private class Frame(val timeUs: Long, val levels: FloatArray)

    private val frames = ArrayDeque<Frame>()
    private val peaks = FloatArray(3) { 0.01f }
    private var positionUs = 0L
    private var positionNanos = 0L
    private val silence = FloatArray(3)

    @Synchronized
    fun add(timeUs: Long, raw: FloatArray) {
        // После перемотки назад старые отрезки больше не нужны.
        while (frames.isNotEmpty() && frames.last().timeUs >= timeUs) frames.removeLast()
        val levels = FloatArray(3) {
            peaks[it] = max(peaks[it] * 0.998f, max(raw[it], 0.01f))
            raw[it] / peaks[it]
        }
        frames.addLast(Frame(timeUs, levels))
        while (frames.size > 1500) frames.removeFirst()
    }

    @Synchronized
    fun position(us: Long, nanos: Long) {
        positionUs = us
        positionNanos = nanos
        while (frames.size > 1 && frames[1].timeUs < us - 1_000_000) frames.removeFirst()
    }

    /** Уровни того, что звучит прямо сейчас. */
    @Synchronized
    fun now(nanos: Long): FloatArray {
        val passed = (nanos - positionNanos) / 1000
        if (passed > 300_000) return silence
        val at = positionUs + passed
        val frame = frames.lastOrNull { it.timeUs <= at } ?: return silence
        return if (at - frame.timeUs > 200_000) silence else frame.levels
    }
}
