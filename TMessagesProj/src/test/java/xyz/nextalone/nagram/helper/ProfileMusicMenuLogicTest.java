package xyz.nextalone.nagram.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

/** Pure JVM tests for the "Save to Profile" music menu item placement and retry rule. */
public class ProfileMusicMenuLogicTest {

    private static final int SAVE_TO_MUSIC = 10;

    @Test
    public void goesRightAfterSaveToMusic() {
        assertEquals(3, ProfileMusicMenuLogic.insertIndex(Arrays.asList(1, 2, SAVE_TO_MUSIC, 4), SAVE_TO_MUSIC));
    }

    @Test
    public void lastRowAppends() {
        assertEquals(2, ProfileMusicMenuLogic.insertIndex(Arrays.asList(1, SAVE_TO_MUSIC), SAVE_TO_MUSIC));
        assertEquals(1, ProfileMusicMenuLogic.insertIndex(Collections.singletonList(SAVE_TO_MUSIC), SAVE_TO_MUSIC));
    }

    @Test
    public void noSaveRowMeansNoItem() {
        // copy-protected chat / paid media: the menu has no "Save to Music", so no "Save to Profile" either
        assertEquals(-1, ProfileMusicMenuLogic.insertIndex(Arrays.asList(1, 2, 3), SAVE_TO_MUSIC));
        assertEquals(-1, ProfileMusicMenuLogic.insertIndex(new ArrayList<>(), SAVE_TO_MUSIC));
        assertEquals(-1, ProfileMusicMenuLogic.insertIndex(null, SAVE_TO_MUSIC));
    }

    @Test
    public void firstOccurrenceWins() {
        assertEquals(1, ProfileMusicMenuLogic.insertIndex(Arrays.asList(SAVE_TO_MUSIC, 5, SAVE_TO_MUSIC), SAVE_TO_MUSIC));
    }

    @Test
    public void refetchOnlyOnceForFileReferenceErrorOfServerMessage() {
        assertTrue(ProfileMusicMenuLogic.shouldRefetch(true, true, 42));
        assertFalse(ProfileMusicMenuLogic.shouldRefetch(false, true, 42));   // other error: show it
        assertFalse(ProfileMusicMenuLogic.shouldRefetch(true, false, 42));   // already retried / scheduled
        assertFalse(ProfileMusicMenuLogic.shouldRefetch(true, true, 0));     // local message
        assertFalse(ProfileMusicMenuLogic.shouldRefetch(true, true, -5));    // unsent / local id
    }
}
