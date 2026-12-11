package xyz.nextalone.nagram.helper

import org.telegram.messenger.MessageObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.VideoPlayer
import xyz.nextalone.nagram.NaConfig

/** Prefer the original uploaded file over server-compressed qualities when playing videos. */
object VideoPlaybackHelper {
    private fun forceOriginal(): Boolean = NaConfig.playOriginalVideo.Bool()

    @JvmStatic
    fun forceInlineOriginal(): Boolean =
        NaConfig.playOriginalVideo.Bool() && NaConfig.playOriginalVideoInline.Bool()

    @JvmStatic
    fun initialQuality(
        qualities: ArrayList<VideoPlayer.Quality>?,
        messageObject: MessageObject?,
    ): VideoPlayer.Quality? {
        if (qualities == null || qualities.isEmpty()) return null
        val saved = if (messageObject == null) null else VideoPlayer.getSavedQuality(qualities, messageObject)
        if (saved != null) return saved
        if (!forceOriginal()) return null
        for (q in qualities) {
            if (q.original) return q
        }
        return null
    }

    @JvmStatic
    fun inlineDocument(messageObject: MessageObject?, fallback: TLRPC.Document?): TLRPC.Document? {
        if (!forceInlineOriginal() || messageObject?.messageOwner?.media?.document == null) return fallback
        return messageObject.messageOwner.media.document
    }
}
