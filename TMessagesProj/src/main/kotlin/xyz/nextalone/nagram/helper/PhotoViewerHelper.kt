package xyz.nextalone.nagram.helper

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.ColorSpace
import android.os.Build
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessageObject
import org.telegram.ui.PhotoViewer
import tw.nekomimi.nekogram.NekoConfig
import xyz.nextalone.nagram.NaConfig

object PhotoViewerHelper {
    @JvmStatic
    fun gifAsVideo(msg: MessageObject?): Boolean =
        msg != null && msg.isNewGif && NekoConfig.takeGIFasVideo.Bool()

    private var orientationBeforeViewer: Int? = null

    /** Lets the viewer follow the sensor even when system auto-rotate is off. */
    @JvmStatic
    fun forceRotation(activity: Activity?) {
        if (activity == null || !NaConfig.viewerForceRotation.Bool() || orientationBeforeViewer != null) return
        orientationBeforeViewer = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
    }

    /** Restores the orientation saved by [forceRotation]; true when it was restored. */
    @JvmStatic
    fun restoreRotation(activity: Activity?): Boolean {
        val previous = orientationBeforeViewer ?: return false
        orientationBeforeViewer = null
        activity?.requestedOrientation = previous
        return activity != null
    }

    /** Leaves HDR display mode (when closing, pausing or switching to another item). */
    @JvmStatic
    fun clearHdrMode(viewer: PhotoViewer) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        setHdrMode(viewer, false)
    }

    /**
     * Puts the viewer window into HDR color mode while an HDR photo (Ultra HDR gain map, or a
     * PQ / HLG color space) is shown on an HDR capable display, so it gets its real brightness.
     */
    @JvmStatic
    fun updateHdrMode(viewer: PhotoViewer) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (
            !NaConfig.hdrImages.Bool() ||
            viewer.centerImageIsVideo ||
            viewer.centerImageIsLivePhoto ||
            viewer.parentActivity?.display?.isHdr != true
        ) {
            clearHdrMode(viewer)
            return
        }

        val bitmap = viewer.centerImage.bitmap?.takeUnless { it.isRecycled }
        val colorSpace = bitmap?.colorSpace
        val enabled = bitmap != null && (
            bitmap.hasGainmap() ||
                colorSpace == ColorSpace.get(ColorSpace.Named.BT2020_PQ) ||
                colorSpace == ColorSpace.get(ColorSpace.Named.BT2020_HLG) ||
                colorSpace?.name?.contains("PQ", ignoreCase = true) == true ||
                colorSpace?.name?.contains("2084", ignoreCase = true) == true ||
                colorSpace?.name?.contains("HLG", ignoreCase = true) == true
            )
        setHdrMode(viewer, enabled)
    }

    private fun setHdrMode(viewer: PhotoViewer, enabled: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val params = viewer.windowLayoutParams ?: return
        if (enabled) {
            if (params.colorMode == ActivityInfo.COLOR_MODE_HDR) return
            params.colorMode = ActivityInfo.COLOR_MODE_HDR
        } else {
            if (params.colorMode != ActivityInfo.COLOR_MODE_HDR) return
            params.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
        }

        val window = viewer.windowView ?: return
        if (window.parent == null) return
        val windowManager = viewer.parentActivity?.windowManager ?: return
        try {
            windowManager.updateViewLayout(window, params)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }
}
