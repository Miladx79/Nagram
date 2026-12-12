/*
 * Ported from entinyGram (https://github.com/entinyGram/android),
 * src/fork/helpers/media/VoiceSkipHelper.kt (patch media/voice-skip-session, "next/previous for
 * voice messages in the media session"). Copyright (c) 2026 Oleksii Kulinich, see the
 * entinyGram LICENSE. Copied as-is; only the config switch is Nagram's (NaConfig.voiceSkipInSession).
 */
package xyz.nextalone.nagram.helper

import android.support.v4.media.session.PlaybackStateCompat
import org.telegram.messenger.MessageObject
import xyz.nextalone.nagram.NaConfig

object VoiceSkipHelper {
    @JvmStatic
    fun allows(message: MessageObject?): Boolean = actions(message) != 0L

    @JvmStatic
    fun actions(message: MessageObject?): Long {
        if (message == null || !NaConfig.voiceSkipInSession.Bool() || !message.isVoice) return 0L
        return PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SKIP_TO_NEXT
    }
}
