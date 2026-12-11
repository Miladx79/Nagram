package xyz.nextalone.nagram.helper

import android.app.Activity
import android.content.Context
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.MediaController
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import tw.nekomimi.nekogram.helpers.HiddenChatsHelper
import xyz.nextalone.nagram.NaConfig
import java.io.File

object StoryAutoSaveHelper {
    private const val PREFS = "na_auto_saved_stories"
    private const val KEY_IDS = "ids"
    private const val MAX_REMEMBERED = 2000
    private const val RETRY_DELAY_MS = 1000L
    private const val PENDING_TIMEOUT_MS = 10000L
    private const val MAX_ATTEMPTS = 3

    private val prefs by lazy {
        ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
    }

    private val saved by lazy {
        val raw = prefs.getString(KEY_IDS, "") ?: ""
        LinkedHashSet(raw.split(',').filter { it.isNotEmpty() })
    }

    private var curAccount = -1
    private var curDialogId = 0L
    private var curStoryId = -1
    private var curDone = false
    private var attempts = 0
    private var lastCheckAt = 0L
    private var pendingKey: String? = null
    private var pendingAt = 0L

    // called from the story draw loop; only a confirmed save is remembered, so a failed or early attempt retries
    @JvmStatic
    fun onStoryShown(context: Context?, account: Int, dialogId: Long, storyId: Int, path: File?, isVideo: Boolean) {
        if (!NaConfig.autoSaveStories.Bool()) return
        if (context == null) return
        val userConfig = UserConfig.getInstance(account)
        if (!userConfig.isClientActivated || dialogId == userConfig.clientUserId) return
        // this fork: hidden chats never reach the gallery while their zone is locked (same rule as gallery autosave)
        if (HiddenChatsHelper.isInvisibleDialog(account, dialogId)) return
        // this fork: the key holds the user id, not the account slot, so a slot reused by another login starts clean
        val key = keyOf(userConfig.clientUserId, dialogId, storyId)
        if (account != curAccount || dialogId != curDialogId || storyId != curStoryId) {
            curAccount = account
            curDialogId = dialogId
            curStoryId = storyId
            curDone = saved.contains(key)
            attempts = 0
            lastCheckAt = 0L
        }
        if (curDone || attempts >= MAX_ATTEMPTS) return
        val now = System.currentTimeMillis()
        if (pendingKey == key && now - pendingAt < PENDING_TIMEOUT_MS) return
        if (now - lastCheckAt < RETRY_DELAY_MS) return
        lastCheckAt = now
        if (path == null || !path.exists()) return
        attempts++
        pendingKey = key
        pendingAt = now
        // same call as the manual "Save to gallery" of a story: Pictures / Movies / <custom save folder>
        MediaController.saveFile(path.toString(), context, if (isVideo) 1 else 0, null, null, Utilities.Callback { _ -> markSaved(key) }, false)
    }

    private fun keyOf(userId: Long, dialogId: Long, storyId: Int) = "$userId:$dialogId:$storyId"

    private fun markSaved(key: String) {
        if (pendingKey == key) {
            pendingKey = null
        }
        saved.add(key)
        while (saved.size > MAX_REMEMBERED) saved.remove(saved.first())
        prefs.edit().putString(KEY_IDS, saved.joinToString(",")).apply()
        if (curAccount >= 0 && key == keyOf(UserConfig.getInstance(curAccount).clientUserId, curDialogId, curStoryId)) curDone = true
    }
}
