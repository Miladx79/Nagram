package tw.nekomimi.nekogram.folder

/**
 * Folder groups (entinyGram 77e51200 "[dialogs] group chat folders locally"): the pure rules of the
 * feature, kept free of Android types so they can be unit tested on the JVM.
 * Used by [FolderGroups] (storage) and [FolderGroupTabs] (the tab list).
 */
object FolderGroupsLogic {

    data class Group(val id: Int, val name: String, val children: List<Int>)

    /** One stored entry before validation. */
    data class Raw(val id: Int, val name: String?, val children: List<Int>?)

    /**
     * Valid groups only: an id below -1, a name, at least two folders, and no folder in two groups
     * (the first group keeps it).
     */
    fun validate(raw: List<Raw>): List<Group> {
        val result = ArrayList<Group>()
        val assigned = HashSet<Int>()
        for (item in raw) {
            val id = item.id
            val name = item.name?.trim().orEmpty()
            val ids = item.children ?: continue
            if (id >= -1 || name.isEmpty() || result.any { it.id == id }) continue
            val children = ids.filter { it > 0 && it !in assigned }.distinct()
            if (children.size < 2) continue
            result.add(Group(id, name, children))
            assigned.addAll(children)
        }
        return result
    }

    /** Drops folders that no longer exist and groups left with fewer than two. */
    fun prune(groups: List<Group>, live: Set<Int>): List<Group> = groups.mapNotNull { group ->
        val children = group.children.filter { it in live }
        if (children.size < 2) null else group.copy(children = children)
    }

    /** Folder ids already used by a group other than [editingId]. */
    fun taken(groups: List<Group>, editingId: Int?): Set<Int> =
        groups.filter { it.id != editingId }.flatMapTo(HashSet()) { it.children }

    /** The next free group id: at most -2 and not used yet; null when none is left. */
    fun nextId(stored: Int, groups: List<Group>): Int? {
        var id = stored.coerceAtMost(-2)
        while (id > Int.MIN_VALUE && groups.any { it.id == id }) id--
        return if (id == Int.MIN_VALUE) null else id
    }

    /**
     * The children saved for an edited group: the chosen ones in their order, plus the original
     * children that could not be offered (locked or missing right now) kept at their old place.
     */
    fun mergeEdited(original: List<Int>, chosen: List<Int>, available: Set<Int>): List<Int> {
        val ids = chosen.distinct().toMutableList()
        original.forEachIndexed { index, id ->
            if (id !in available && id !in ids) ids.add(index.coerceAtMost(ids.size), id)
        }
        return ids
    }

    /**
     * The tab list: each grouped folder is replaced by its group, placed where the group's first
     * folder is, and every tab appears once.
     */
    fun <T> tabs(filters: List<T>, idOf: (T) -> Int, groupOf: (Int) -> T?): List<T> {
        val result = ArrayList<T>()
        val added = HashSet<Int>()
        for (filter in filters) {
            val tab = groupOf(idOf(filter)) ?: filter
            if (added.add(idOf(tab))) result.add(tab)
        }
        return result
    }

    /**
     * The lookup a combined list uses to test a chat once against its folders: folders that list
     * chats by type (or are otherwise rule based) are tried for every chat, folders made only of
     * picked chats only for the chats they pick. Locked folders take no part.
     * A chat picked by several folders keeps all of them, so each one's own rules still decide.
     */
    fun <F> index(
        children: List<F>,
        isLocked: (F) -> Boolean,
        isRule: (F) -> Boolean,
        picked: (F) -> Collection<Long>,
        excluded: (F) -> Collection<Long>,
    ): Pair<Map<Long, List<F>>, List<F>> {
        val explicit = HashMap<Long, MutableList<F>>()
        val rules = ArrayList<F>()
        for (child in children) {
            if (isLocked(child)) continue
            if (isRule(child)) {
                rules.add(child)
                continue
            }
            val never = excluded(child)
            for (id in picked(child)) {
                if (id in never) continue
                val list = explicit.getOrPut(id) { ArrayList(1) }
                if (child !in list) list.add(child)
            }
        }
        return Pair(explicit, rules)
    }
    /**
     * The folder a group shows after picking [filterId]: that folder while it is in the group and
     * not locked; null means the group's combined list.
     */
    fun <F> pickChild(children: List<F>, filterId: Int, idOf: (F) -> Int, isLocked: (F) -> Boolean): F? =
        children.firstOrNull { idOf(it) == filterId && !isLocked(it) }

    /** The id of a tab in a group's second row: 0 for the combined list, then 1 + the folder's place. */
    fun childTabId(childIndex: Int): Int = if (childIndex < 0) 0 else childIndex + 1

    /** The folder index a tab of the second row stands for, or -1 for the combined list. */
    fun childIndexOfTab(tabId: Int, childCount: Int): Int = if (tabId in 1..childCount) tabId - 1 else -1

    /**
     * Swiping the chat list moves between the top tabs only. With groups shown, a swipe whose next
     * page is the page already shown (the folder picked inside a group) does not start.
     */
    fun blocksSwipe(groupsShown: Boolean, nextPageId: Int, currentPageId: Int): Boolean =
        groupsShown && nextPageId == currentPageId

    /**
     * The tab to show after the tabs were rebuilt: the one of [oldId] (a folder, or a group whose
     * folder [find] selects), else the first unlocked tab of one of [oldChildren] (the folders of
     * the group that was shown), else All chats, else 0. [find] returns -1 for no tab.
     */
    fun <T> restoreIndex(
        tabs: List<T>,
        oldId: Int,
        oldChildren: List<Int>?,
        find: (Int) -> Int,
        isLocked: (T) -> Boolean,
        isDefault: (T) -> Boolean,
    ): Int {
        val index = find(oldId)
        if (index >= 0 && index < tabs.size && !isLocked(tabs[index])) return index
        if (oldChildren != null) {
            for (child in oldChildren) {
                val fallback = find(child)
                if (fallback >= 0 && fallback < tabs.size && !isLocked(tabs[fallback])) return fallback
            }
        }
        return tabs.indexOfFirst(isDefault).coerceAtLeast(0)
    }

    /**
     * Whether a group lists a chat: first the folders that picked it ([explicitMatches], may be
     * null), then the rule based folders. Each folder still decides by its own rules ([test]).
     */
    inline fun <F> includes(explicitMatches: List<F>?, rules: List<F>, test: (F) -> Boolean): Boolean {
        if (explicitMatches != null) {
            for (i in explicitMatches.indices) if (test(explicitMatches[i])) return true
        }
        for (i in rules.indices) if (test(rules[i])) return true
        return false
    }

    /**
     * The unread counter of each group: the unread chats ([counts]) any of its folders lists, each
     * chat counted once per group even when several of its folders list it.
     */
    inline fun <D, G> countUnread(dialogs: List<D>, groups: List<G>, counts: (D) -> Boolean, includes: (G, D) -> Boolean): IntArray {
        val result = IntArray(groups.size)
        for (i in dialogs.indices) {
            val dialog = dialogs[i]
            if (!counts(dialog)) continue
            for (j in groups.indices) if (includes(groups[j], dialog)) result[j]++
        }
        return result
    }
}
