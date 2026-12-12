/*
 * Ported from entinyGram (https://github.com/entinyGram/android),
 * src/fork/helpers/chat/BookmarksHelper.kt ("entiny: inspired by NagramX bookmarks").
 * Copyright (c) 2026 Oleksii Kulinich, see the entinyGram LICENSE (GPL).
 *
 * The in-memory cache, the per-chat limit and the add/remove/toggle rules are copied as-is.
 * Storage glue for Nagram: entinyGram keeps the rows in its own `inu_bookmarks` table inside
 * Telegram's per-account cache database (opened and migrated by its EntinyDatabase/InuHooks slot
 * machinery, which Nagram does not have). Here every Telegram account keeps its bookmarks in a
 * private SharedPreferences file named after its user id ("nagram_bookmarks_<userId>"), one key
 * per chat (dialog id) holding the message ids in the order they were bookmarked. This survives
 * "Clear local database" and a reused account slot never sees another user's bookmarks.
 */
package xyz.nextalone.nagram.helper

import android.content.Context
import android.content.SharedPreferences
import android.util.SparseArray
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.UserConfig

// entiny: inspired by NagramX bookmarks
object BookmarksHelper {
    const val MAX_PER_CHAT = 500

    enum class Result { ADDED, REMOVED, LIMIT, NOT_READY }

    private class Slot(val userId: Long, val prefs: SharedPreferences, val map: HashMap<Long, LinkedHashSet<Int>>)

    private val cache = SparseArray<Slot>()

    // Nagram: replaces entinyGram's InuHooks slot loading; read lazily, once per account and user
    private fun slot(account: Int): Slot? {
        val userId = try {
            UserConfig.getInstance(account).getClientUserId()
        } catch (e: Exception) {
            0L
        }
        if (userId == 0L) return null
        synchronized(cache) {
            cache.get(account)?.let { if (it.userId == userId) return it }
            val prefs = ApplicationLoader.applicationContext.getSharedPreferences("nagram_bookmarks_$userId", Context.MODE_PRIVATE)
            val map = HashMap<Long, LinkedHashSet<Int>>()
            try {
                for ((key, value) in prefs.all) {
                    val dialogId = key.toLongOrNull() ?: continue
                    val raw = value as? String ?: continue
                    val set = LinkedHashSet<Int>()
                    for (part in raw.split(',')) part.trim().toIntOrNull()?.let { if (it != 0) set.add(it) }
                    if (set.isNotEmpty()) map[dialogId] = set
                }
            } catch (e: Exception) {
                FileLog.e(e)
            }
            val slot = Slot(userId, prefs, map)
            cache.put(account, slot)
            return slot
        }
    }

    // Nagram: one key per chat, written after every change (entinyGram: INSERT/DELETE on its table)
    private fun persist(slot: Slot, dialogId: Long) {
        val set = slot.map[dialogId]
        val editor = slot.prefs.edit()
        if (set.isNullOrEmpty()) {
            editor.remove(dialogId.toString())
        } else {
            editor.putString(dialogId.toString(), set.joinToString(","))
        }
        editor.apply()
    }

    @JvmStatic
    fun load(account: Int) {
        slot(account)
    }

    @JvmStatic
    fun isBookmarked(account: Int, dialogId: Long, msgId: Int): Boolean {
        val slot = slot(account) ?: return false
        return synchronized(cache) { slot.map[dialogId]?.contains(msgId) == true }
    }

    @JvmStatic
    fun ids(account: Int, dialogId: Long): IntArray {
        val slot = slot(account) ?: return IntArray(0)
        return synchronized(cache) { slot.map[dialogId]?.toIntArray() ?: IntArray(0) }
    }

    @JvmStatic
    fun counts(account: Int): Map<Long, Int> {
        val slot = slot(account) ?: return emptyMap()
        return synchronized(cache) { slot.map.filterValues { it.isNotEmpty() }.mapValues { it.value.size } }
    }

    @JvmStatic
    fun toggle(account: Int, dialogId: Long, msgIds: Collection<Int>): Result {
        val slot = slot(account) ?: return Result.NOT_READY
        val ids = msgIds.filter { it != 0 }.distinct()
        if (ids.isEmpty()) return Result.REMOVED
        val adding: Boolean
        synchronized(cache) {
            val set = slot.map.getOrPut(dialogId) { LinkedHashSet() }
            adding = !set.containsAll(ids)
            if (adding) {
                if (set.size + ids.count { it !in set } > MAX_PER_CHAT) return Result.LIMIT
                set.addAll(ids)
            } else {
                set.removeAll(ids.toSet())
            }
            if (set.isEmpty()) slot.map.remove(dialogId)
            persist(slot, dialogId)
        }
        return if (adding) Result.ADDED else Result.REMOVED
    }

    @JvmStatic
    fun remove(account: Int, dialogId: Long, msgId: Int) {
        removeExisting(account, dialogId, msgId)
    }

    internal fun removeForChat(account: Int, dialogId: Long): Boolean =
        removeExisting(account, dialogId, null)

    private fun removeExisting(account: Int, dialogId: Long, msgId: Int?): Boolean {
        val slot = slot(account) ?: return false
        synchronized(cache) {
            val set = slot.map[dialogId] ?: return true
            val ids = when {
                msgId == null -> set.filter { it != 0 }
                msgId != 0 && msgId in set -> listOf(msgId)
                else -> return true
            }
            if (ids.isEmpty()) return true
            for (id in ids) set.remove(id)
            if (set.isEmpty()) slot.map.remove(dialogId)
            persist(slot, dialogId)
        }
        return true
    }

    @JvmStatic
    fun clearAll(account: Int) {
        val slot = slot(account) ?: return
        synchronized(cache) {
            slot.map.clear()
            slot.prefs.edit().clear().apply()
        }
    }
}
