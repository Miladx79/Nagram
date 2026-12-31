package xyz.nextalone.nagram.helper

import android.hardware.Camera
import xyz.nextalone.nagram.NaConfig
import java.util.WeakHashMap

/** Mutes the legacy camera shutter sound when allowed (entinyGram bb6be2fc/7f5b2f4c). */
@Suppress("DEPRECATION")
object CameraShutterHelper {
    private val muted = WeakHashMap<Camera, Boolean>()

    @JvmStatic
    @Synchronized
    fun apply(camera: Camera) {
        val mute = NaConfig.muteCameraShutter.Bool()
        if (!mute && camera !in muted) return
        try {
            if (camera.enableShutterSound(!mute)) {
                if (mute) muted[camera] = true else muted.remove(camera)
            }
        } catch (_: RuntimeException) {
            if (mute) muted[camera] = true
        }
    }
}
