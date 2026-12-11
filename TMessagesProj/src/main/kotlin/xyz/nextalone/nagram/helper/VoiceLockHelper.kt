package xyz.nextalone.nagram.helper

import android.app.KeyguardManager
import android.content.Context
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.MessageObject
import xyz.nextalone.nagram.NaConfig

object VoiceLockHelper {
    // MediaController.playMessage is the single entry for start, resume (headset / car / lock screen) and advance
    @JvmStatic
    fun blocks(message: MessageObject): Boolean {
        if (!NaConfig.quietVoiceWhenLocked.Bool()) return false
        if (!message.isVoice && !message.isRoundVideo) return false
        val keyguard = ApplicationLoader.applicationContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return keyguard?.isKeyguardLocked == true
    }
}
