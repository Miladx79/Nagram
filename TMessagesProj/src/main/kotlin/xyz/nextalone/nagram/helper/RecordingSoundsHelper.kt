package xyz.nextalone.nagram.helper

import android.content.Context
import android.media.AudioManager
import androidx.core.content.edit
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import xyz.nextalone.nagram.NaConfig

/**
 * Silences the ringtone and notification sounds while a voice or video message is recorded,
 * and puts them back exactly as they were when the recording stops, is cancelled or fails.
 *
 * What was changed is written to preferences before anything is touched, so a crash or a
 * killed process is repaired on the next start ([recover]).
 */
object RecordingSoundsHelper {

    private const val PREFS_NAME = "recording_sounds"

    private const val KEY_MUTED = "muted"
    private const val KEY_MODE_CHANGED = "mode_changed"
    private const val KEY_VOLUME_CHANGED = "volume_changed"
    private const val KEY_RINGER_MODE = "ringer_mode"
    private const val KEY_RING_VOLUME = "ring_volume"
    private const val KEY_NOTIFICATION_VOLUME = "notification_volume"

    private var muted = false

    private fun context(): Context? = ApplicationLoader.applicationContext

    private fun audioManager(context: Context): AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /** Called when a recording starts (takes the recording audio focus). */
    @JvmStatic
    @Synchronized
    fun onRecordingStarted() {
        if (muted || !NaConfig.muteSystemSoundsWhileRecording.Bool()) return
        val context = context() ?: return
        try {
            mute(context)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    /** Called when a recording stops, pauses, is cancelled or fails. Safe to call any time. */
    @JvmStatic
    @Synchronized
    fun onRecordingStopped() {
        val context = context() ?: return
        try {
            restore(context, false)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    /** Called on app start: undoes a mute left behind by a crash or a killed process. */
    @JvmStatic
    @Synchronized
    fun recover() {
        if (muted) return
        val context = context() ?: return
        // recordings only run in the main process; other processes must not touch the state
        if (!isMainProcess(context)) return
        try {
            restore(context, true)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    private fun isMainProcess(context: Context): Boolean {
        val name = try {
            java.io.File("/proc/self/cmdline").readBytes()
                .let { bytes -> String(bytes, 0, bytes.indexOf(0.toByte()).let { if (it < 0) bytes.size else it }) }
                .trim()
        } catch (e: Exception) {
            return false
        }
        return name == context.packageName
    }

    private fun mute(context: Context) {
        val audioManager = audioManager(context) ?: return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_MUTED, false)) {
            // left over from an earlier run: put that back first so we save the real state
            restore(context, true)
        }

        val currentMode = audioManager.ringerMode
        // already silent or vibrate: nothing would ring, leave it alone
        if (currentMode != AudioManager.RINGER_MODE_NORMAL) return

        val ringVolume = audioManager.getStreamVolume(AudioManager.STREAM_RING)
        val notificationVolume = audioManager.getStreamVolume(AudioManager.STREAM_NOTIFICATION)

        prefs.edit(commit = true) {
            putInt(KEY_RINGER_MODE, currentMode)
            putInt(KEY_RING_VOLUME, ringVolume)
            putInt(KEY_NOTIFICATION_VOLUME, notificationVolume)
            putBoolean(KEY_MODE_CHANGED, false)
            putBoolean(KEY_VOLUME_CHANGED, false)
            putBoolean(KEY_MUTED, true)
        }

        // Silent mode first; it can be refused without Do Not Disturb access.
        try {
            audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
            if (audioManager.ringerMode == AudioManager.RINGER_MODE_SILENT) {
                prefs.edit(commit = true) { putBoolean(KEY_MODE_CHANGED, true) }
                muted = true
                return
            }
        } catch (e: Exception) {
            FileLog.e(e)
        }

        // Otherwise turn the ring and notification streams down to zero.
        var changed = false
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_RING, 0, 0)
            changed = true
        } catch (e: Exception) {
            FileLog.e(e)
        }
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0)
            changed = true
        } catch (e: Exception) {
            FileLog.e(e)
        }

        if (changed) {
            prefs.edit(commit = true) { putBoolean(KEY_VOLUME_CHANGED, true) }
            muted = true
        } else {
            prefs.edit(commit = true) { clear() }
            muted = false
        }
    }

    /**
     * Puts back what [mute] changed. With [onlyIfUntouched] (repair after a crash) a setting the
     * user has changed since is left as the user set it.
     */
    private fun restore(context: Context, onlyIfUntouched: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_MUTED, false)) {
            muted = false
            return
        }
        val audioManager = audioManager(context)
        if (audioManager == null) {
            muted = false
            return
        }

        val modeChanged = prefs.getBoolean(KEY_MODE_CHANGED, false)
        val volumeChanged = prefs.getBoolean(KEY_VOLUME_CHANGED, false)
        val originalMode = prefs.getInt(KEY_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL)
        val originalRingVolume = prefs.getInt(KEY_RING_VOLUME, -1)
        val originalNotificationVolume = prefs.getInt(KEY_NOTIFICATION_VOLUME, -1)

        try {
            if (modeChanged
                && (!onlyIfUntouched || audioManager.ringerMode == AudioManager.RINGER_MODE_SILENT)
            ) {
                try {
                    audioManager.ringerMode = originalMode
                } catch (e: Exception) {
                    FileLog.e(e)
                }
            }
            if (volumeChanged) {
                restoreStream(audioManager, AudioManager.STREAM_RING, originalRingVolume, onlyIfUntouched)
                restoreStream(audioManager, AudioManager.STREAM_NOTIFICATION, originalNotificationVolume, onlyIfUntouched)
            }
        } finally {
            prefs.edit(commit = true) { clear() }
            muted = false
        }
    }

    private fun restoreStream(audioManager: AudioManager, stream: Int, volume: Int, onlyIfUntouched: Boolean) {
        if (volume < 0) return
        try {
            if (onlyIfUntouched && audioManager.getStreamVolume(stream) != 0) return
            audioManager.setStreamVolume(
                stream,
                volume.coerceIn(0, audioManager.getStreamMaxVolume(stream)),
                0
            )
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }
}
