package xyz.nextalone.nagram.voicechanger

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The voice changer in the round video recorder (org.telegram.utils.recorder.round.RoundVideoCodecRecorder), one per
 * recorded segment, used from its audio thread only.
 *
 * The recorder reads the microphone straight into the AAC encoder's input buffer and dates every buffer by the samples
 * queued before it, so the effect's output, which comes in pieces of its own size, waits in a queue here and is handed
 * to the encoder as it comes ([pull]). The first output sample carries the first microphone sample's time, so the
 * effect's small lag is not added to the video's audio. The tape speeds would change the audio's length and lose lip
 * sync, so with one of them the voice is recorded as it is; any other preset is followed live, a new pick (the picker
 * can be opened while recording) takes over from the next chunk.
 */
class RoundVideoEffect(private val sampleRate: Int) {

    private var preset: VoicePreset? = null
    private var effect: VoiceEffect? = null
    private var input = ShortArray(0)
    private var queue = ShortArray(sampleRate)
    private var queueStart = 0
    private var queueSize = 0
    private var finished = false

    /** True while chunks must go through [push] and [pull]: an effect is on, or some of its output is still queued. */
    fun isActive(): Boolean {
        updatePreset()
        return effect != null || queueSize > 0
    }

    /** Runs the first [bytes] bytes of [pcm] (native-order PCM16, read from position 0) through the effect. */
    fun push(pcm: ByteBuffer, bytes: Int) {
        val samples = bytes / 2
        if (samples <= 0) return
        if (input.size < samples) input = ShortArray(samples)
        pcm.order(ByteOrder.nativeOrder())
        pcm.position(0)
        pcm.asShortBuffer().get(input, 0, samples)
        val current = effect
        if (current != null) {
            append(current.process(input, samples))
        } else {
            append(input, samples)
        }
    }

    /** At the end of the segment, once: what the effect still holds, so the last words aren't cut. */
    fun finish() {
        if (finished) return
        finished = true
        effect?.let { append(it.drain()) }
        effect = null
    }

    /** Samples waiting to be handed to the encoder. */
    fun available(): Int = queueSize

    /**
     * Writes up to [maxBytes] bytes of the queued output into [dst] from its position 0, in native order, and returns
     * how many bytes it wrote (even, 0 when nothing is queued yet).
     */
    fun pull(dst: ByteBuffer, maxBytes: Int): Int {
        val count = minOf(queueSize, maxBytes / 2)
        if (count <= 0) return 0
        dst.order(ByteOrder.nativeOrder())
        dst.position(0)
        val shorts = dst.asShortBuffer()
        val firstPart = minOf(count, queue.size - queueStart)
        shorts.put(queue, queueStart, firstPart)
        if (count > firstPart) {
            shorts.put(queue, 0, count - firstPart)
        }
        queueStart = (queueStart + count) % queue.size
        queueSize -= count
        if (queueSize == 0) queueStart = 0
        dst.position(0)
        return count * 2
    }

    private fun updatePreset() {
        if (finished) return
        val chosen = VoiceChanger.preset
        if (chosen === preset) return
        preset = chosen
        // The old effect's last few milliseconds, still inside it, are dropped at a switch.
        effect = if (chosen.id == VoicePreset.OFF || VoicePreset.isSpeed(chosen.id)) null else VoiceEffect(chosen, sampleRate)
    }

    private fun append(samples: ShortArray, count: Int = samples.size) {
        if (count <= 0) return
        ensureCapacity(queueSize + count)
        var end = (queueStart + queueSize) % queue.size
        var left = count
        var from = 0
        while (left > 0) {
            val part = minOf(left, queue.size - end)
            System.arraycopy(samples, from, queue, end, part)
            from += part
            left -= part
            end = (end + part) % queue.size
        }
        queueSize += count
    }

    private fun ensureCapacity(size: Int) {
        if (size <= queue.size) return
        var newSize = queue.size * 2
        while (newSize < size) newSize *= 2
        val grown = ShortArray(newSize)
        val firstPart = minOf(queueSize, queue.size - queueStart)
        System.arraycopy(queue, queueStart, grown, 0, firstPart)
        if (queueSize > firstPart) {
            System.arraycopy(queue, 0, grown, firstPart, queueSize - firstPart)
        }
        queue = grown
        queueStart = 0
    }
}
