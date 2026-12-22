package com.radolyn.ayugram.messages;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AyuEagerMediaPolicyTest {

    private static final long MB = 1024L * 1024L;
    private static final long NO_LIMIT = 4000L * MB;

    @Test
    public void limitFollowsNetwork() {
        assertEquals(25 * MB, AyuEagerMediaPolicy.sizeLimit(true, 25 * MB, 10 * MB, NO_LIMIT));
        assertEquals(10 * MB, AyuEagerMediaPolicy.sizeLimit(false, 25 * MB, 10 * MB, NO_LIMIT));
    }

    @Test
    public void zeroOrSentinelMeansNoLimit() {
        assertEquals(0L, AyuEagerMediaPolicy.sizeLimit(false, 25 * MB, 0, NO_LIMIT));
        assertEquals(0L, AyuEagerMediaPolicy.sizeLimit(true, NO_LIMIT, 10 * MB, NO_LIMIT));
        assertEquals(0L, AyuEagerMediaPolicy.sizeLimit(true, -1, 10 * MB, NO_LIMIT));
    }

    @Test
    public void roamingAndAutoDownloadOffBlock() {
        assertFalse(AyuEagerMediaPolicy.allowed(true, false, 1, 0));
        assertFalse(AyuEagerMediaPolicy.allowed(false, true, 1, 0));
    }

    @Test
    public void sizeLimitRespected() {
        assertTrue(AyuEagerMediaPolicy.allowed(false, false, 10 * MB, 10 * MB));
        assertFalse(AyuEagerMediaPolicy.allowed(false, false, 10 * MB + 1, 10 * MB));
        assertTrue(AyuEagerMediaPolicy.allowed(false, false, 3000 * MB, 0));
        assertTrue(AyuEagerMediaPolicy.allowed(false, false, 0, 10 * MB)); // unknown size (small photo)
        assertFalse(AyuEagerMediaPolicy.allowed(false, false, -1, 0));
    }

    @Test
    public void keyMatching() {
        assertTrue(AyuEagerMediaPolicy.keyMatches("2_123.pdf", "2_123.pdf"));
        assertTrue(AyuEagerMediaPolicy.keyMatches("2_123.pdf", "some/dir/2_123.pdf"));
        assertFalse(AyuEagerMediaPolicy.keyMatches("2_123.pdf", "12_123.pdf"));
        assertFalse(AyuEagerMediaPolicy.keyMatches(null, "a"));
        assertFalse(AyuEagerMediaPolicy.keyMatches("a", ""));
    }
}
