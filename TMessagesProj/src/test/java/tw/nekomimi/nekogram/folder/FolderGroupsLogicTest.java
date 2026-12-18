package tw.nekomimi.nekogram.folder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import kotlin.Pair;

/** Pure rules of the folder groups port (entinyGram 77e51200). */
public class FolderGroupsLogicTest {

    private static final FolderGroupsLogic L = FolderGroupsLogic.INSTANCE;

    private static FolderGroupsLogic.Raw raw(int id, String name, Integer... children) {
        return new FolderGroupsLogic.Raw(id, name, children == null ? null : Arrays.asList(children));
    }

    private static FolderGroupsLogic.Group group(int id, String name, Integer... children) {
        return new FolderGroupsLogic.Group(id, name, Arrays.asList(children));
    }

    @Test
    public void validateDropsBadEntries() {
        List<FolderGroupsLogic.Group> groups = L.validate(Arrays.asList(
                raw(-2, " Work ", 1, 2, 2),      // trimmed name, duplicate child removed
                raw(-1, "bad id", 3, 4),         // id must be below -1
                raw(5, "positive id", 3, 4),
                raw(-3, "  ", 3, 4),             // blank name
                raw(-4, "one", 3),               // one folder only
                raw(-2, "dup id", 5, 6),         // id already used
                raw(-5, "taken", 1, 7),          // 1 is in Work: left with one folder
                raw(-6, "zero", 0, -7, 8, 9),    // only positive folder ids
                new FolderGroupsLogic.Raw(-7, "null children", null),
                new FolderGroupsLogic.Raw(-8, null, Arrays.asList(10, 11))
        ));
        assertEquals(Arrays.asList(group(-2, "Work", 1, 2), group(-6, "zero", 8, 9)), groups);
    }

    @Test
    public void pruneForgetsDeletedFolders() {
        List<FolderGroupsLogic.Group> groups = Arrays.asList(group(-2, "a", 1, 2, 3), group(-3, "b", 4, 5));
        assertEquals(Collections.singletonList(group(-2, "a", 1, 3)), L.prune(groups, new HashSet<>(Arrays.asList(1, 3, 4))));
        assertEquals(groups, L.prune(groups, new HashSet<>(Arrays.asList(1, 2, 3, 4, 5))));
        assertTrue(L.prune(groups, Collections.emptySet()).isEmpty());
    }

    @Test
    public void takenSkipsTheGroupBeingEdited() {
        List<FolderGroupsLogic.Group> groups = Arrays.asList(group(-2, "a", 1, 2), group(-3, "b", 4, 5));
        assertEquals(new HashSet<>(Arrays.asList(1, 2, 4, 5)), L.taken(groups, null));
        assertEquals(new HashSet<>(Arrays.asList(4, 5)), L.taken(groups, -2));
    }

    @Test
    public void nextIdIsFreeAndBelowMinusOne() {
        assertEquals(Integer.valueOf(-2), L.nextId(0, Collections.emptyList()));
        assertEquals(Integer.valueOf(-2), L.nextId(-1, Collections.emptyList()));
        assertEquals(Integer.valueOf(-4), L.nextId(-2, Arrays.asList(group(-2, "a", 1, 2), group(-3, "b", 3, 4))));
        assertEquals(Integer.valueOf(-9), L.nextId(-9, Collections.singletonList(group(-2, "a", 1, 2))));
        assertNull(L.nextId(Integer.MIN_VALUE, Collections.emptyList()));
    }

    @Test
    public void mergeEditedKeepsFoldersThatCouldNotBeOffered() {
        // 2 is locked right now (not offered): it stays at its old place
        assertEquals(Arrays.asList(3, 2, 1), L.mergeEdited(Arrays.asList(1, 2, 3), Arrays.asList(3, 1), new HashSet<>(Arrays.asList(1, 3, 4))));
        // the user removed 1 and added 4
        assertEquals(Arrays.asList(3, 4), L.mergeEdited(Arrays.asList(1, 3), Arrays.asList(3, 4), new HashSet<>(Arrays.asList(1, 3, 4))));
        // an unavailable folder at the end
        assertEquals(Arrays.asList(1, 2, 9), L.mergeEdited(Arrays.asList(1, 2, 9), Arrays.asList(1, 2, 2), new HashSet<>(Arrays.asList(1, 2))));
    }

    @Test
    public void tabsReplaceGroupedFoldersByTheirGroupOnce() {
        // All chats (0), folders 1..5; group -2 holds 2 and 4, group -3 holds 5 and 1
        Map<Integer, Integer> groupOf = new HashMap<>();
        groupOf.put(2, -2);
        groupOf.put(4, -2);
        groupOf.put(5, -3);
        groupOf.put(1, -3);
        List<Integer> tabs = L.tabs(Arrays.asList(0, 1, 2, 3, 4, 5), id -> id, groupOf::get);
        assertEquals(Arrays.asList(0, -3, -2, 3), tabs);
        // no group: the list is unchanged
        assertEquals(Arrays.asList(0, 1, 2), L.tabs(Arrays.asList(0, 1, 2), id -> id, id -> null));
    }

    private static final class F {
        final String name;
        final boolean locked;
        final boolean rule;
        final List<Long> picked;
        final List<Long> never;

        F(String name, boolean locked, boolean rule, List<Long> picked, List<Long> never) {
            this.name = name;
            this.locked = locked;
            this.rule = rule;
            this.picked = picked;
            this.never = never;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    @Test
    public void indexSplitsRuleAndPickedFolders() {
        F types = new F("types", false, true, Arrays.asList(1L), Collections.emptyList());
        F picks = new F("picks", false, false, Arrays.asList(1L, 2L, 2L, 3L), Arrays.asList(3L));
        F picks2 = new F("picks2", false, false, Arrays.asList(2L), Collections.emptyList());
        F locked = new F("locked", true, true, Arrays.asList(9L), Collections.emptyList());
        Pair<Map<Long, List<F>>, List<F>> index = L.index(Arrays.asList(types, picks, picks2, locked),
                f -> f.locked, f -> f.rule, f -> f.picked, f -> f.never);
        assertEquals(Collections.singletonList(types), index.getSecond());
        Map<Long, List<F>> explicit = index.getFirst();
        assertEquals(Collections.singletonList(picks), explicit.get(1L));
        assertEquals(Arrays.asList(picks, picks2), explicit.get(2L));
        assertNull(explicit.get(3L)); // excluded by its own folder
        assertNull(explicit.get(9L)); // locked folders take no part
        assertEquals(2, explicit.size());
    }
    // ---- tab switching, swipes and unread counters (round 15) ----

    private static final class T {
        final int id;
        final boolean locked;

        T(int id, boolean locked) {
            this.id = id;
            this.locked = locked;
        }

        boolean isDefault() {
            return id == 0;
        }
    }

    @Test
    public void pickChildSkipsLockedAndMissingFolders() {
        List<T> children = Arrays.asList(new T(3, false), new T(5, true), new T(7, false));
        assertEquals(7, L.pickChild(children, 7, t -> t.id, t -> t.locked).id);
        assertNull(L.pickChild(children, 5, t -> t.id, t -> t.locked)); // locked: the combined list
        assertNull(L.pickChild(children, 9, t -> t.id, t -> t.locked)); // not in the group
        assertNull(L.pickChild(children, -2, t -> t.id, t -> t.locked)); // the group's own id
    }

    @Test
    public void childRowTabIdsMapToFolders() {
        // tab 0 is the combined list, then the folders in order
        assertEquals(0, L.childTabId(-1));
        assertEquals(1, L.childTabId(0));
        assertEquals(3, L.childTabId(2));
        assertEquals(-1, L.childIndexOfTab(0, 3));
        assertEquals(0, L.childIndexOfTab(1, 3));
        assertEquals(2, L.childIndexOfTab(3, 3));
        assertEquals(-1, L.childIndexOfTab(4, 3));
        assertEquals(-1, L.childIndexOfTab(-1, 3));
        for (int i = -1; i < 3; i++) {
            assertEquals(i, L.childIndexOfTab(L.childTabId(i), 3));
        }
    }

    @Test
    public void swipeIsOnlyBlockedWithGroupsOnTheSamePage() {
        assertFalse(L.blocksSwipe(false, 2, 2)); // no groups: exactly as before
        assertFalse(L.blocksSwipe(false, 3, 2));
        assertFalse(L.blocksSwipe(true, 3, 2));
        assertTrue(L.blocksSwipe(true, 2, 2));
    }

    private static int restore(List<T> tabs, int oldId, List<Integer> oldChildren) {
        return L.restoreIndex(tabs, oldId, oldChildren, id -> {
            for (int i = 0; i < tabs.size(); i++) if (tabs.get(i).id == id) return i;
            return -1;
        }, t -> t.locked, T::isDefault);
    }

    @Test
    public void restoreIndexKeepsTheShownFolder() {
        // All chats, folders 3, 5, 7
        List<T> plain = Arrays.asList(new T(0, false), new T(3, false), new T(5, false), new T(7, false));
        assertEquals(2, restore(plain, 5, null));
        assertEquals(0, restore(plain, 0, null));
        // the group that was shown is gone (deleted or the setting turned off): its first folder left
        assertEquals(1, restore(plain, -2, Arrays.asList(3, 5)));
        assertEquals(3, restore(plain, -2, Arrays.asList(9, 7)));
        // nothing left of it: All chats
        assertEquals(0, restore(plain, -2, Arrays.asList(8, 9)));
        assertEquals(0, restore(plain, 42, null));
        // a locked folder is not reopened
        List<T> locked = Arrays.asList(new T(3, false), new T(0, false), new T(5, true));
        assertEquals(1, restore(locked, 5, null));
        assertEquals(0, restore(locked, -2, Arrays.asList(5, 3)));
        // no All chats tab at all: the first tab
        assertEquals(0, restore(Arrays.asList(new T(3, true), new T(5, true)), 5, null));
    }

    @Test
    public void includesTriesPickedFoldersThenRules() {
        List<String> seen = new java.util.ArrayList<>();
        assertTrue(L.includes(Arrays.asList("a", "b"), Collections.singletonList("r"), f -> {
            seen.add(f);
            return f.equals("b");
        }));
        assertEquals(Arrays.asList("a", "b"), seen); // stops at the first match, rules untouched
        seen.clear();
        assertTrue(L.includes(null, Arrays.asList("r1", "r2"), f -> {
            seen.add(f);
            return f.equals("r2");
        }));
        assertEquals(Arrays.asList("r1", "r2"), seen);
        assertFalse(L.includes(Collections.singletonList("a"), Collections.singletonList("r"), f -> false));
        assertFalse(L.includes(null, Collections.<String>emptyList(), f -> true));
    }

    @Test
    public void unreadCountsEachChatOncePerGroup() {
        // chats 1..6; unread: 1, 2, 3, 5 (4 and 6 read)
        List<Long> dialogs = Arrays.asList(1L, 2L, 3L, 4L, 5L, 6L);
        HashSet<Long> unread = new HashSet<>(Arrays.asList(1L, 2L, 3L, 5L));
        // group A: folder {1,2,4} + folder {2,3} (chat 2 in both); group B: folder {5,6}
        List<List<List<Long>>> groups = Arrays.asList(
                Arrays.asList(Arrays.asList(1L, 2L, 4L), Arrays.asList(2L, 3L)),
                Collections.singletonList(Arrays.asList(5L, 6L)));
        int[] counts = L.countUnread(dialogs, groups, unread::contains, (group, dialog) -> {
            for (List<Long> folder : group) if (folder.contains(dialog)) return true;
            return false;
        });
        assertArrayEquals(new int[]{3, 1}, counts);
        // no groups: nothing counted, nothing to show
        assertEquals(0, L.countUnread(dialogs, Collections.<List<List<Long>>>emptyList(), unread::contains, (g, d) -> true).length);
    }

    @Test
    public void noGroupsLeavesEverythingAsIs() {
        assertTrue(L.validate(Collections.<FolderGroupsLogic.Raw>emptyList()).isEmpty());
        assertTrue(L.prune(Collections.<FolderGroupsLogic.Group>emptyList(), new HashSet<>(Arrays.asList(1, 2))).isEmpty());
        List<Integer> folders = Arrays.asList(0, 4, 2, 9);
        assertEquals(folders, L.tabs(folders, id -> id, id -> null));
    }
}
