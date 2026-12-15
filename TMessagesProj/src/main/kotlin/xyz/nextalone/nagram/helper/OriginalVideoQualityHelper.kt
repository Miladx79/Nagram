@file:Suppress("DEPRECATION")

package xyz.nextalone.nagram.helper

import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.CheckBox2
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.PhotoViewer
import org.telegram.ui.Components.voip.AnimatedFileInfo
import java.io.FileInputStream

/**
 * "Original" row above the video quality slider: when checked the video is sent without
 * re-encoding (or, when muted, remuxed without its audio track), keeping codec and bitrate.
 */
object OriginalVideoQualityHelper {
    private const val PREF_KEY = "na_compress_video_original"
    private const val HEVC_MIME = "video/hevc"

    @JvmStatic
    fun loadPref(): Boolean =
        MessagesController.getGlobalMainSettings().getBoolean(PREF_KEY, false)

    @JvmStatic
    fun savePref(checked: Boolean) {
        MessagesController.getGlobalMainSettings().edit().putBoolean(PREF_KEY, checked).apply()
    }

    @JvmStatic
    fun createRow(
        viewer: PhotoViewer,
        anchor: View,
        resourcesProvider: Theme.ResourcesProvider?,
    ) {
        val context = anchor.context
        val checkBox = CheckBox2(context, 18, resourcesProvider).apply {
            setColor(
                Theme.key_dialogRoundCheckBox,
                Theme.key_checkboxDisabled,
                Theme.key_dialogRoundCheckBoxCheck,
            )
            setDrawUnchecked(true)
            isClickable = false
        }
        val label = TextView(context).apply {
            text = LocaleController.getString(R.string.QualityOriginal)
            setTextColor(0xffcdcdcd.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            includeFontPadding = false
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(0x7f000000)
            visibility = View.INVISIBLE
            translationY = anchor.translationY
            contentDescription = label.text
            addView(checkBox, LayoutHelper.createLinear(24, 24, Gravity.CENTER_VERTICAL))
            addView(
                label,
                LayoutHelper.createLinear(
                    LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL, 8f, 0f, 0f, 0f,
                ),
            )
            setOnClickListener {
                viewer.na_originalQualitySelected = !viewer.na_originalQualitySelected
                viewer.didChangedCompressionLevel(false)
                viewer.requestVideoPreview(1)
            }
        }

        val parent = anchor.parent as ViewGroup
        val anchorLp = anchor.layoutParams as FrameLayout.LayoutParams
        val rowLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            AndroidUtilities.dp(36f),
            Gravity.LEFT or Gravity.BOTTOM,
        )
        rowLp.bottomMargin = anchorLp.bottomMargin + anchorLp.height
        parent.addView(row, rowLp)

        val backdrop = View(context).apply {
            background = anchor.background
            visibility = anchor.visibility
            translationY = anchor.translationY
        }
        anchor.background = null
        parent.addView(backdrop, parent.indexOfChild(anchor), FrameLayout.LayoutParams(anchorLp))

        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            val available = viewer.na_originalVideoQualityAvailable()
            val checked = viewer.na_originalQualitySelected
            checkBox.setChecked(checked, row.visibility == View.VISIBLE)
            row.translationY = anchor.translationY
            row.visibility =
                if (anchor.visibility == View.VISIBLE && available) View.VISIBLE else View.INVISIBLE
            backdrop.translationY = anchor.translationY
            backdrop.visibility = anchor.visibility
            anchor.alpha = if (available && checked) 0.4f else 1f
            true
        }
        anchor.setOnTouchListener { _, _ ->
            viewer.na_originalVideoQualityAvailable() && viewer.na_originalQualitySelected
        }
        // re-register on attach because ViewTreeObserver becomes inactive across detach/reattach
        anchor.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.viewTreeObserver.addOnPreDrawListener(preDrawListener)
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (v.viewTreeObserver.isAlive) {
                    v.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
                }
            }
        })
        if (anchor.isAttachedToWindow) {
            anchor.viewTreeObserver.addOnPreDrawListener(preDrawListener)
        }
    }

    @JvmStatic
    fun getVideoCodecMime(videoPath: String?): String? {
        if (videoPath == null) return null
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(videoPath)
            val videoIndex = MediaController.findTrack(extractor, false)
            if (videoIndex < 0) return null
            return extractor.getTrackFormat(videoIndex).getString(MediaFormat.KEY_MIME)
        } catch (e: Exception) {
            FileLog.e(e)
            return null
        } finally {
            extractor.release()
        }
    }

    @JvmStatic
    fun isHevc(codecMime: String?): Boolean = codecMime == HEVC_MIME

    /**
     * Port of Inugram MediaSendHelper.updateVideoConversionSupport (MIT, teidesu/inugram,
     * patches/bugfix/video-codec-support.patch): treat a video as editable when Android
     * itself has a decoder for its codec, even when the bundled ffmpeg does not know it.
     */
    @JvmStatic
    fun updateVideoConversionSupport(path: String, params: IntArray, fileOffset: Long) {
        if (params[AnimatedFileInfo.PARAM_NUM_SUPPORTED_VIDEO_CODEC] != 0 ||
            params[AnimatedFileInfo.PARAM_NUM_WIDTH] <= 0 ||
            params[AnimatedFileInfo.PARAM_NUM_HEIGHT] <= 0
        ) return

        val extractor = MediaExtractor()
        try {
            if (fileOffset > 0) {
                FileInputStream(path).use { input ->
                    extractor.setDataSource(input.fd, fileOffset, input.channel.size() - fileOffset)
                }
            } else {
                extractor.setDataSource(path)
            }
            val videoIndex = MediaController.findTrack(extractor, false)
            if (videoIndex < 0) return
            val format = extractor.getTrackFormat(videoIndex)
            if (MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format) != null) {
                params[AnimatedFileInfo.PARAM_NUM_SUPPORTED_VIDEO_CODEC] = 1
            }
        } catch (e: Exception) {
            FileLog.e(e)
        } finally {
            extractor.release()
        }
    }

    /**
     * The default lookup only trusts an Exynos allowlist (stories have no avc fallback).
     * Re-encoding at original quality does fall back to avc, so any hardware encoder
     * that reports the target size/rate will do.
     */
    @JvmStatic
    fun findHevcEncoderName(width: Int, height: Int, framerate: Int): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        for (i in 0 until MediaCodecList.getCodecCount()) {
            val info = try {
                MediaCodecList.getCodecInfoAt(i)
            } catch (e: Exception) {
                continue
            }
            if (!info.isEncoder || !info.isHardwareAccelerated) continue
            if (info.supportedTypes.none { it.equals(HEVC_MIME, ignoreCase = true) }) continue
            val capabilities = try {
                info.getCapabilitiesForType(HEVC_MIME).videoCapabilities
            } catch (e: Exception) {
                continue
            }
            if (capabilities.areSizeAndRateSupported(width, height, framerate.toDouble())) {
                return info.name
            }
        }
        return null
    }
}
