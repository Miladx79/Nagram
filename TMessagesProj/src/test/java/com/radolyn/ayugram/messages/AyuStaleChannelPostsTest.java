package com.radolyn.ayugram.messages;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AyuStaleChannelPostsTest {

    @Test
    public void postsAboveTheNewTopAreStale() {
        assertTrue(AyuStaleChannelPosts.isStale(101, 100, false));
        assertTrue(AyuStaleChannelPosts.isStale(5000, 100, false));
    }

    @Test
    public void postsUpToTheTopAreNotStale() {
        assertFalse(AyuStaleChannelPosts.isStale(100, 100, false));
        assertFalse(AyuStaleChannelPosts.isStale(1, 100, false));
    }

    @Test
    public void unknownTopKeepsNothing() {
        assertFalse(AyuStaleChannelPosts.isStale(101, 0, false));
        assertFalse(AyuStaleChannelPosts.isStale(101, -1, false));
    }

    @Test
    public void ownPostsAreNeverKept() {
        assertFalse(AyuStaleChannelPosts.isStale(101, 100, true));
    }

    @Test
    public void subscriberCanInfer() {
        assertTrue(AyuStaleChannelPosts.canInferDeletions(true, false, false));
    }

    @Test
    public void creatorOrDeletingAdminOrUnknownChatCannotInfer() {
        assertFalse(AyuStaleChannelPosts.canInferDeletions(true, true, false));
        assertFalse(AyuStaleChannelPosts.canInferDeletions(true, false, true));
        assertFalse(AyuStaleChannelPosts.canInferDeletions(false, false, false));
    }
}
