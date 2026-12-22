package xyz.nextalone.nagram.helper;

import java.util.List;

/**
 * Pure decisions behind the "Save to Profile" message menu item for music (no Android classes,
 * so it is covered by a plain JVM test). See {@link ProfileMusicHelper}.
 */
public final class ProfileMusicMenuLogic {

    private ProfileMusicMenuLogic() {
    }

    /**
     * Where the item goes: right after the menu's own "Save to Music" row. Returns -1 when that row
     * is not in the menu (copy-protected chat, paid media, a poll, ...), so the item is not added either.
     */
    public static int insertIndex(List<Integer> options, int saveToMusicOption) {
        if (options == null) {
            return -1;
        }
        int at = options.indexOf(saveToMusicOption);
        return at < 0 ? -1 : at + 1;
    }

    /**
     * Whether a failed save should be tried once more with the message fetched again: only for an
     * expired file reference, only once, and only for a real server message.
     */
    public static boolean shouldRefetch(boolean fileReferenceError, boolean canRefetch, int messageId) {
        return fileReferenceError && canRefetch && messageId > 0;
    }
}
