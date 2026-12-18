package com.radolyn.ayugram.messages;

/**
 * entinyGram "keep deleted channel posts during history resync": which cached posts of a channel may be taken as
 * deleted while we were away, when its difference is too long and its local history is about to be wiped.
 * Pure rules (no Android, no TL) so they are unit tested; MessagesStorage.ayu_keepStaleChannelPosts applies them.
 */
public final class AyuStaleChannelPosts {

    private AyuStaleChannelPosts() {
    }

    /**
     * Nothing can be inferred when the user may have deleted other people's posts there himself (creator, or an admin
     * with the delete right), e.g. from another device while this one was offline: the resync does not say who deleted.
     */
    public static boolean canInferDeletions(boolean chatKnown, boolean creator, boolean adminCanDeleteMessages) {
        return chatKnown && !creator && !adminCanDeleteMessages;
    }

    /**
     * A cached post above the channel's current top message no longer exists on the server. The user's own posts are
     * never kept: he may have deleted them himself on another device.
     */
    public static boolean isStale(int messageId, int topMessage, boolean ownMessage) {
        return topMessage > 0 && messageId > topMessage && !ownMessage;
    }
}
