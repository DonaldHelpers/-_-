package com.monoplayer.service

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.monoplayer.data.EqualizerStore
import com.monoplayer.domain.AudioLevels
import com.monoplayer.domain.BandMeter
import com.monoplayer.domain.EqChain
import com.monoplayer.domain.EqSettings
import java.nio.ByteBuffer

/** Эквалайзер внутри плеера (одинаков на всех телефонах) и замер уровней для анимации. */
private class SoundProcessor : BaseAudioProcessor() {

    /** Время того куска, который сейчас отдаётся на обработку. */
    var inputTimeUs = 0L

    private var settings: EqSettings? = null
    private var chain: EqChain? = null
    private var meter: BandMeter? = null
    private var startUs = -1L
    private var frames = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat
        else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush() {
        settings = null
        meter = null
        startUs = -1L
        frames = 0L
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val channels = inputAudioFormat.channelCount
        val rate = inputAudioFormat.sampleRate
        val current = EqualizerStore.current
        if (current !== settings) {
            settings = current
            chain = if (current.enabled) EqChain(current, rate, channels) else null
        }
        val levels = meter ?: BandMeter(rate).also { meter = it }
        if (startUs < 0) startUs = inputTimeUs

        val count = inputBuffer.remaining() / (2 * channels)
        val output = replaceOutputBuffer(count * 2 * channels)
        val active = chain
        repeat(count) {
            var mono = 0f
            for (channel in 0 until channels) {
                val sample = inputBuffer.short
                val value = sample / 32768f
                mono += value
                if (active == null) output.putShort(sample)
                else output.putShort((active.process(value, channel) * 32767f).toInt().toShort())
            }
            frames++
            levels.add(mono / channels)?.let { AudioLevels.add(startUs + frames * 1_000_000 / rate, it) }
        }
        output.flip()
    }
}

/** Плеер с нашим эквалайзером. */
class SoundRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        val processor = SoundProcessor()
        val sink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf<AudioProcessor>(processor))
            .build()
        return object : ForwardingAudioSink(sink) {
            override fun handleBuffer(
                buffer: ByteBuffer,
                presentationTimeUs: Long,
                encodedAccessUnitCount: Int
            ): Boolean {
                processor.inputTimeUs = presentationTimeUs
                return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            }

            override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
                val position = super.getCurrentPositionUs(sourceEnded)
                if (position != AudioSink.CURRENT_POSITION_NOT_SET) {
                    AudioLevels.position(position, System.nanoTime())
                }
                return position
            }
        }
    }
}
