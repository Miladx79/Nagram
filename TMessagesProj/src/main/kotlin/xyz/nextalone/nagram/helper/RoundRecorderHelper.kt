package xyz.nextalone.nagram.helper

import android.media.MediaCodecList
import android.media.MediaFormat
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.utils.recorder.round.RoundVideoSession
import xyz.nextalone.nagram.NaConfig
import kotlin.math.abs
import kotlin.math.pow

/** Video message recorder options: output resolution, bitrate and volume key zoom. */
object RoundRecorderHelper {

    // order of the "RoundVideoResolution" choices; index 0 keeps the app default
    private val RESOLUTIONS = arrayOf(
        null,
        RoundVideoSession.OutputResolution.P640,
        RoundVideoSession.OutputResolution.P512,
        RoundVideoSession.OutputResolution.P480,
        RoundVideoSession.OutputResolution.P360,
    )

    // order of the "RoundVideoBitrate" choices; index 0 keeps the app default, 1 is auto
    private val BITRATES = intArrayOf(
        0,
        RoundBitrateBudget.AUTO,
        750_000,
        1_000_000,
        1_200_000,
        2_000_000,
        3_000_000,
        4_000_000,
    )

    // four presses double / halve the zoom
    private val VOLUME_ZOOM_STEP = 2.0.pow(0.25).toFloat()

    @JvmStatic
    fun resolutionLabels(): Array<String> = arrayOf(
        LocaleController.getString(R.string.Default),
        "640p",
        "512p",
        "480p",
        "360p",
    )

    @JvmStatic
    fun bitrateLabels(): Array<String> = Array(BITRATES.size) { index ->
        when (val bitrate = BITRATES[index]) {
            0 -> LocaleController.getString(R.string.Default)
            RoundBitrateBudget.AUTO -> LocaleController.getString(R.string.RoundVideoBitrateAuto)
            else -> formatBitrate(bitrate)
        }
    }

    private fun formatBitrate(bitrate: Int): String = when {
        bitrate % 1_000_000 == 0 -> "${bitrate / 1_000_000} Mbps"
        bitrate > 1_000_000 -> String.format(java.util.Locale.US, "%.1f Mbps", bitrate / 1_000_000f)
        else -> "${bitrate / 1_000} kbps"
    }

    @JvmStatic
    fun isAutoBitrate(): Boolean = selectedBitrate() == RoundBitrateBudget.AUTO

    private fun selectedBitrate(): Int =
        BITRATES.getOrElse(NaConfig.roundVideoBitrate.Int()) { 0 }

    /** Encoder bitrate for a new recording; [defaultBps] is used when the option is left at default. */
    @JvmStatic
    fun videoBitrate(defaultBps: Int): Int = when (val bitrate = selectedBitrate()) {
        0 -> defaultBps
        RoundBitrateBudget.AUTO -> RoundBitrateBudget.START_BPS
        else -> bitrate
    }

    /** Output resolution for a new recording; falls back to 480p when the encoder can't do 640p / 512p. */
    @JvmStatic
    fun outputResolution(default: RoundVideoSession.OutputResolution): RoundVideoSession.OutputResolution {
        val resolution = RESOLUTIONS.getOrNull(NaConfig.roundVideoResolution.Int()) ?: return default
        if (isLarge(resolution) && !avcEncoderSupports(resolution.size, 30)) {
            return RoundVideoSession.OutputResolution.P480
        }
        return resolution
    }

    @JvmStatic
    fun frameRate(
        resolution: RoundVideoSession.OutputResolution,
        default: RoundVideoSession.FrameRate,
    ): RoundVideoSession.FrameRate {
        if (isLarge(resolution)
            && default == RoundVideoSession.FrameRate.FPS_60
            && !avcEncoderSupports(resolution.size, 60)
        ) return RoundVideoSession.FrameRate.FPS_30
        return default
    }

    private fun isLarge(resolution: RoundVideoSession.OutputResolution): Boolean =
        resolution == RoundVideoSession.OutputResolution.P640 || resolution == RoundVideoSession.OutputResolution.P512

    private fun avcEncoderSupports(size: Int, fps: Int): Boolean = runCatching {
        val info = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { codec ->
            codec.isEncoder && codec.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) }
        } ?: return@runCatching false
        info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
            .areSizeAndRateSupported(size, size, fps.toDouble())
    }.getOrDefault(false)

    /**
     * Next zoom ratio for a volume key press. Zooming out stops at 1x once before going
     * to the ultra wide lens, so the main lens is easy to get back to.
     */
    @JvmStatic
    fun volumeZoomTarget(current: Float, minimum: Float, maximum: Float, zoomIn: Boolean): Float {
        val from = if (current.isNaN()) 1f else current.coerceIn(minimum, maximum)
        var target = if (zoomIn) from * VOLUME_ZOOM_STEP else from / VOLUME_ZOOM_STEP
        if (minimum < 1f - 0.01f && 1f <= maximum) {
            // below 1x there is just the ultra wide lens: jump between it and 1x
            if (zoomIn && from < 1f - 0.01f) {
                target = 1f
            } else if (!zoomIn && abs(from - 1f) <= 0.01f) {
                target = minimum
            } else if (!zoomIn && from > 1f && target < 1f) {
                target = 1f
            }
        }
        return target.coerceIn(minimum, maximum)
    }

    fun interface RoundSessionProvider {
        fun get(): RoundVideoSession?
    }
}
