package xyz.nextalone.nagram.helper


import org.telegram.messenger.MessageObject
import xyz.nextalone.nagram.NaConfig

object VideoMessageHelper {
    @JvmStatic
    fun shouldAutoplayRoundVideo(playingMessage: MessageObject?): Boolean {
        if (NaConfig.disableVideoMessageAutoplay.Bool()) return false
        return playingMessage == null || !playingMessage.isRoundVideo
    }

    @JvmStatic
    fun shouldAutoplayRoundPreview(): Boolean =
        !NaConfig.disableVideoMessageAutoplay.Bool()
}
