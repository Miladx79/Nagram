package tw.nekomimi.nekogram.folder

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.UserConfig
import tw.nekomimi.nekogram.folder.FolderGroupsLogic.Group
import xyz.nextalone.nagram.NaConfig

/**
 * Folder groups, ported from entinyGram 77e51200 ("[dialogs] group chat folders locally"):
 * local groups of existing chat folders, kept per account on this device only.
 * Nothing is sent to Telegram; the folders themselves are never changed.
 * Stored in the account's UserConfig preferences under the same keys entinyGram uses.
 */
object FolderGroups {
    private const val KEY = "entiny_folder_groups"
    private const val NEXT_ID = "entiny_next_folder_group"

    @JvmStatic
    fun read(account: Int): List<Group> {
        val raw = UserConfig.getInstance(account).preferences.getString(KEY, null) ?: return emptyList()
        val data = try {
            JSONArray(raw)
        } catch (_: JSONException) {
            return emptyList()
        }
        val entries = ArrayList<FolderGroupsLogic.Raw>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val ids = item.optJSONArray("children")
            entries.add(
                FolderGroupsLogic.Raw(
                    item.optInt("id"),
                    item.optString("name"),
                    ids?.let { array -> (0 until array.length()).map { array.optInt(it) } },
                )
            )
        }
        return FolderGroupsLogic.validate(entries)
    }

    private fun write(account: Int, groups: List<Group>, nextId: Int? = null) {
        val data = JSONArray()
        for (group in groups) {
            data.put(JSONObject().put("id", group.id).put("name", group.name).put("children", JSONArray(group.children)))
        }
        val editor = UserConfig.getInstance(account).preferences.edit()
        if (groups.isEmpty()) editor.remove(KEY) else editor.putString(KEY, data.toString())
        if (nextId != null) editor.putInt(NEXT_ID, nextId)
        editor.apply()
    }

    /** Folders that can go into a group: not All chats, not locked, not in another group. */
    fun available(account: Int, editing: Group?): List<MessagesController.DialogFilter> {
        val taken = FolderGroupsLogic.taken(read(account), editing?.id)
        return MessagesController.getInstance(account).dialogFilters.filter { !it.isDefault && !it.locked && it.id !in taken }
    }

    fun save(account: Int, owner: Long, original: Group?, name: String, children: List<Int>): Boolean {
        val config = UserConfig.getInstance(account)
        if (!NaConfig.folderGroups.Bool() || owner == 0L || owner != config.clientUserId || name.isBlank()) return false
        val groups = read(account).toMutableList()
        if (original != null && original !in groups) return false
        val availableIds = available(account, original).mapTo(HashSet()) { it.id }
        val ids = children.distinct()
        if (ids.size < 2 || !availableIds.containsAll(ids)) return false
        if (original == null) {
            val id = FolderGroupsLogic.nextId(config.preferences.getInt(NEXT_ID, -2), groups) ?: return false
            groups.add(Group(id, name.trim(), ids))
            write(account, groups, id - 1)
        } else {
            groups[groups.indexOf(original)] = original.copy(name = name.trim(), children = FolderGroupsLogic.mergeEdited(original.children, ids, availableIds))
            write(account, groups)
        }
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogFiltersUpdated)
        return true
    }

    fun delete(account: Int, owner: Long, group: Group) {
        if (owner == 0L || owner != UserConfig.getInstance(account).clientUserId) return
        val groups = read(account).toMutableList()
        if (!groups.remove(group)) return
        write(account, groups)
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogFiltersUpdated)
    }

    /** Forgets folders that were deleted; a group left with one folder goes away. */
    @JvmStatic
    fun prune(account: Int, filters: List<MessagesController.DialogFilter>) {
        val groups = read(account)
        if (groups.isEmpty()) return
        val live = filters.mapTo(HashSet()) { it.id }
        val updated = FolderGroupsLogic.prune(groups, live)
        if (groups != updated) write(account, updated)
    }
}
