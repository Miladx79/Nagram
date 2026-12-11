package xyz.nextalone.nagram.helper

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import org.telegram.messenger.FileLog
import org.telegram.messenger.UserConfig
import org.telegram.messenger.voip.CallAudioDevice
import org.telegram.messenger.voip.VoIPService
import org.webrtc.audio.JavaAudioDeviceModule
import xyz.nextalone.nagram.NaConfig

/**
 * Plays a private call as media (normal audio mode, media usage) while a Bluetooth device that plays media is
 * connected, so the headset stays on its high quality media profile instead of switching to the narrow-band
 * headset (SCO) profile. The phone microphone records. Output routing (Bluetooth / speaker / earpiece) is done by
 * picking the preferred output device of the call's audio track.
 *
 * Only for the Java audio module without the system ConnectionService: everything else keeps the stock path.
 */
object CallAudioHelper {
    @JvmStatic
    @Volatile
    var isActive = false
        private set

    @Volatile
    private var currentRoute = VoIPService.AUDIO_ROUTE_BLUETOOTH

    @Volatile
    private var bluetoothPresent = false

    @JvmStatic
    fun evaluate(service: VoIPService): Boolean {
        isActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            NaConfig.hdBluetoothCallAudio.Bool() &&
            !VoIPService.USE_CONNECTION_SERVICE &&
            !VoIPService.hasRtmpStream() &&
            isPrivateCall(service) &&
            usesJavaModule(service) &&
            hasBluetoothMediaOutput(service)
        return isActive
    }

    // group, channel and conference calls keep the stock audio path
    private fun isPrivateCall(service: VoIPService): Boolean =
        service.user != null && service.chat == null && service.groupCall == null && !service.isConference

    private fun usesJavaModule(service: VoIPService): Boolean = try {
        CallAudioDevice.getMode(if (service.account >= 0) service.account else UserConfig.selectedAccount) == CallAudioDevice.MODE_JAVA
    } catch (e: Throwable) {
        FileLog.e(e)
        false
    }

    @JvmStatic
    fun hasBluetoothMediaOutput(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in bluetoothMediaTypes }
        } catch (e: Throwable) {
            FileLog.e(e)
            false
        }
    }

    private val bluetoothMediaTypes: Set<Int> by lazy {
        buildSet {
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(AudioDeviceInfo.TYPE_HEARING_AID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }
    }

    /** At call audio setup: decides the mode for this call and starts on Bluetooth. */
    @JvmStatic
    fun onConfigureCall(service: VoIPService): Boolean {
        bluetoothPresent = evaluate(service)
        currentRoute = VoIPService.AUDIO_ROUTE_BLUETOOTH
        setPreferredDevice(null)
        return isActive
    }

    /** The call is over: the next one decides again. */
    @JvmStatic
    fun onCallEnded() {
        if (!isActive) return
        isActive = false
        bluetoothPresent = false
        currentRoute = VoIPService.AUDIO_ROUTE_BLUETOOTH
        setPreferredDevice(null)
    }

    @JvmStatic
    fun getCurrentRoute(): Int = currentRoute

    /** A device came or went: follow the headset like the stock path does. */
    @JvmStatic
    fun onDevicesChanged(service: VoIPService) {
        if (!isActive) return
        val present = hasBluetoothMediaOutput(service)
        if (present == bluetoothPresent) return
        bluetoothPresent = present
        if (present) {
            service.setAudioOutput(2)
        } else if (currentRoute == VoIPService.AUDIO_ROUTE_BLUETOOTH) {
            service.setAudioOutput(if (service.hasEarpiece()) 1 else 0)
        }
    }

    /** setAudioOutput (0 speaker, 1 earpiece, 2 Bluetooth); true when handled here. */
    @JvmStatic
    fun handleSetAudioOutput(service: VoIPService, output: Int): Boolean {
        if (!isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val deviceType = when (output) {
            0 -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            1 -> AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            else -> null
        }
        if (deviceType == null) {
            setPreferredDevice(null)
            currentRoute = VoIPService.AUDIO_ROUTE_BLUETOOTH
        } else {
            val am = service.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val device = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == deviceType }
                ?: return true
            setPreferredDevice(device)
            currentRoute = if (output == 0) VoIPService.AUDIO_ROUTE_SPEAKER else VoIPService.AUDIO_ROUTE_EARPIECE
        }
        return true
    }

    private fun setPreferredDevice(device: AudioDeviceInfo?) {
        try {
            JavaAudioDeviceModule.setPreferredOutputDevice(device)
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }
}
