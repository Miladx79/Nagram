package xyz.nextalone.nagram.helper

import android.media.MediaCodec
import android.os.Bundle
import android.util.Range
import kotlin.math.abs

// The server turns video messages over ~12 MiB into plain videos, so "Auto" lowers the encoder
// bitrate while recording to keep a 60 s video message under that budget.
object RoundBitrateBudget {
    const val AUTO = -1
    const val START_BPS = 2_000_000

    private const val BUDGET_BYTES = 11_800_000L
    private const val MAX_US = 60_000_000L
    private const val FLOOR_BPS = 1_000_000L
    private const val MIN_BPS = 750_000L
    private const val OVERSHOOT = 1.06
    private const val LOOKAHEAD_S = 15.0
    private const val CHECK_US = 500_000L
    private const val AUDIO_BPS = 64_000L

    private var active = false
    private var maxBps = START_BPS
    private var range: Range<Int>? = null
    private var current = START_BPS
    private var firstPts = Long.MIN_VALUE
    private var lastCheck = Long.MIN_VALUE

    // A recording can consist of several encoder segments (pause / resume, sequential camera
    // switch); what earlier segments already used counts against the same budget.
    private var doneBytes = 0L
    private var doneUs = 0L
    private var segmentBytes = 0L
    private var segmentUs = 0L

    /** Starts a new recording: forget what earlier recordings used. */
    @JvmStatic
    @Synchronized
    fun reset() {
        doneBytes = 0L
        doneUs = 0L
        segmentBytes = 0L
        segmentUs = 0L
    }

    @JvmStatic
    @Synchronized
    fun begin(videoBitrate: Int, bitrateRange: Range<Int>?) {
        active = RoundRecorderHelper.isAutoBitrate()
        maxBps = videoBitrate
        range = bitrateRange
        current = videoBitrate
        firstPts = Long.MIN_VALUE
        lastCheck = Long.MIN_VALUE
        doneBytes += segmentBytes
        doneUs += segmentUs
        segmentBytes = 0L
        segmentUs = 0L
    }

    @JvmStatic
    @Synchronized
    fun onSample(codec: MediaCodec?, ptsUs: Long, writtenBytes: Long) {
        if (!active || codec == null) return
        if (firstPts == Long.MIN_VALUE) firstPts = ptsUs
        segmentBytes = writtenBytes
        segmentUs = maxOf(0L, ptsUs - firstPts)
        if (lastCheck != Long.MIN_VALUE && ptsUs - lastCheck < CHECK_US) return
        lastCheck = ptsUs
        val elapsedUs = doneUs + segmentUs
        val totalBytes = doneBytes + segmentBytes
        val remainingS = maxOf(1.0, (MAX_US - elapsedUs) / 1_000_000.0)
        val reserve = (FLOOR_BPS * OVERSHOOT + AUDIO_BPS) * remainingS / 8.0
        val excess = BUDGET_BYTES - totalBytes - reserve
        val window = minOf(remainingS, LOOKAHEAD_S)
        var target = (FLOOR_BPS + excess * 8.0 / window).toLong()
        target = maxOf(MIN_BPS, minOf(maxBps.toLong(), target))
        range?.let { target = it.clamp(target.toInt()).toLong() }
        if (abs(target - current) < maxOf(50_000L, current / 20L)) return
        try {
            codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, target.toInt()) })
            current = target.toInt()
        } catch (_: RuntimeException) {
            active = false
        }
    }
}
