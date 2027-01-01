/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import moe.rukamori.archivetune.equalizer.EngineEffectsSettings
import java.nio.ByteBuffer
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
internal class EngineEffectsAudioProcessor(
    private val settingsProvider: () -> EngineEffectsSettings?,
) : BaseAudioProcessor() {
    private var appliedSettings: EngineEffectsSettings? = null
    private var chain: EngineEffectsChain? = null

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val format = inputAudioFormat
        val settings = settingsProvider()
        val output = replaceOutputBuffer(remaining)
        if (settings == null || format.sampleRate <= 0 || format.channelCount <= 0) {
            chain = null
            output.put(inputBuffer)
            output.flip()
            return
        }
        val active =
            chain?.takeIf { it.sampleRate == format.sampleRate && it.channelCount == format.channelCount }
                ?: EngineEffectsChain(format.sampleRate, format.channelCount).also {
                    chain = it
                    appliedSettings = null
                }
        if (settings !== appliedSettings) {
            active.update(settings)
            appliedSettings = settings
        }
        val frame = active.frame
        if (format.encoding == C.ENCODING_PCM_16BIT) {
            while (inputBuffer.remaining() >= Short.SIZE_BYTES * frame.size) {
                for (channel in frame.indices) frame[channel] = inputBuffer.getShort() / PCM_16_SCALE
                active.process()
                for (channel in frame.indices) {
                    val sample = (frame[channel] * PCM_16_SCALE).roundToInt()
                    output.putShort(sample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                }
            }
        } else {
            while (inputBuffer.remaining() >= Float.SIZE_BYTES * frame.size) {
                for (channel in frame.indices) frame[channel] = inputBuffer.getFloat().toDouble()
                active.process()
                for (channel in frame.indices) output.putFloat(frame[channel].toFloat())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        chain?.reset()
    }

    override fun onReset() {
        chain = null
        appliedSettings = null
    }

    private companion object {
        const val PCM_16_SCALE = 32768.0
    }
}
