/*
 * Ported from entinyGram (https://github.com/entinyGram/android):
 *  - the bookmark star next to the message time: src/fork/helpers/chat/ChatMessageMetadata.kt
 *    (isBookmarked, the bookmark parts of timeAdditionsHash / extraTimeWidth / timePrefix,
 *    appendTimeIcon, isBookmarkMenuEnabled), hooked into ChatMessageCell like entinyGram's
 *    translation/translator.patch does;
 *  - the "Add to bookmarks" / "Remove bookmark" message menu item: src/fork/helpers/chat/ChatHelper.kt
 *    (finalizeMessageMenu and OPTION_BOOKMARK in its option handler).
 * Copyright (c) 2026 Oleksii Kulinich, see the entinyGram LICENSE (GPL).
 * Only the bookmark parts are taken; the other time marks of ChatMessageMetadata (deleted mark,
 * translation, forwards, compact edited) are separate features that Nagram implements on its own.
 */
package xyz.nextalone.nagram.helper

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ClickableSpan
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.ColoredImageSpan
import xyz.nextalone.nagram.NaConfig
import xyz.nextalone.nagram.ui.BookmarksActivity
import java.util.WeakHashMap
import kotlin.math.ceil

object BookmarksChatHelper {

    // ---------------------------------------------------------------- star next to the time (ChatMessageMetadata)

    // Nagram: no star on preview copies (the "Save as picture" message export renders those)
    private fun isBookmarked(msg: MessageObject?): Boolean =
        msg != null && msg.id > 0 && !msg.preview && isBookmarkMenuEnabled() &&
            BookmarksHelper.isBookmarked(msg.currentAccount, msg.getDialogId(), msg.id)

    /** Nagram: ChatMessageCell re-lays the message out when this changes (entinyGram: part of timeAdditionsHash). */
    @JvmStatic
    fun timeAdditionsHash(msg: MessageObject?): Int {
        if (msg == null) return 0
        var hash = 0
        if (isBookmarked(msg)) hash = hash * 31 + 6
        return hash
    }

    /** Width of the star the span adds; Paint.measureText does not see replacement spans. */
    @JvmStatic
    fun extraTimeWidth(msg: MessageObject?): Int {
        var width = 0
        if (isBookmarked(msg)) width += AndroidUtilities.dp(11f) + ceil(Theme.chat_timePaint.measureText(" ")).toInt()
        return width
    }

    private class CachedTimePrefix(val key: Int, val text: CharSequence)

    private val timePrefixCache = WeakHashMap<MessageObject, CachedTimePrefix>()

    @JvmStatic
    fun timePrefix(msg: MessageObject?, time: CharSequence?): CharSequence? {
        if (time == null || msg == null) return time
        val bookmarked = isBookmarked(msg)
        if (!bookmarked) {
            return time
        }
        val additionsHash = timeAdditionsHash(msg)
        val key = 31 * (31 * time.hashCode() + additionsHash)
        synchronized(timePrefixCache) {
            timePrefixCache[msg]?.let { if (it.key == key) return it.text }
        }
        val sb = SpannableStringBuilder()
        if (bookmarked) {
            appendTimeIcon(sb, R.drawable.msg_fave, sizeDp = 11f)
            sb.append(" ")
        }
        val result = if (sb.isEmpty()) time else sb.append(time)
        synchronized(timePrefixCache) {
            timePrefixCache[msg] = CachedTimePrefix(key, result)
        }
        return result
    }

    fun appendTimeIcon(
        sb: SpannableStringBuilder,
        icon: Int,
        sizeDp: Float = -1f,
        translateYDp: Float = 0f,
        align: Int = ColoredImageSpan.ALIGN_DEFAULT,
        overrideColor: Int = 0,
    ) {
        sb.append("\u200B")
        sb.setSpan(ColoredImageSpan(icon, align).apply {
            if (sizeDp > 0f) setSize(AndroidUtilities.dp(sizeDp))
            if (translateYDp != 0f) setTranslateY(AndroidUtilities.dpf2(translateYDp))
            if (overrideColor != 0) setOverrideColor(overrideColor)
        }, sb.length - 1, sb.length, 0)
    }

    /**
     * entinyGram: the master switch and the message menu item both have to be on.
     * Nagram: the menu item is NaConfig.showBookmarkMenu (Settings > Chat > Message menu).
     */
    @JvmStatic
    fun isBookmarkMenuEnabled(): Boolean =
        NaConfig.bookmarksEnabled.Bool() && NaConfig.showBookmarkMenu.Bool()

    // ---------------------------------------------------------------- message menu (ChatHelper)

    @JvmStatic
    fun addMenuItem(
        selectedObject: MessageObject?,
        items: ArrayList<CharSequence>,
        options: ArrayList<Int>,
        icons: ArrayList<Int>,
        option: Int,
    ) {
        if (selectedObject == null) return
        if (selectedObject.id > 0 && isBookmarkMenuEnabled()) {
            // Nagram: the message's own dialog (entinyGram used the chat's), so messages of a
            // migrated group's old chat show the right label
            val marked = BookmarksHelper.isBookmarked(selectedObject.currentAccount, selectedObject.getDialogId(), selectedObject.id)
            items.add(LocaleController.getString(if (marked) R.string.InuBookmarkRemove else R.string.InuBookmarkAdd))
            options.add(option)
            icons.add(R.drawable.msg_fave)
        }
    }

    @JvmStatic
    fun onMenuOption(activity: ChatActivity, selectedObject: MessageObject?, selectedObjectGroup: MessageObject.GroupedMessages?) {
        if (selectedObject == null) return
        if (!NaConfig.bookmarksEnabled.Bool()) return
        val messages = selectedObjectGroup?.messages ?: listOf(selectedObject)
        val result = BookmarksHelper.toggle(activity.currentAccount, selectedObject.getDialogId(), messages.map { it.id })
        val text = when (result) {
            BookmarksHelper.Result.NOT_READY -> return
            BookmarksHelper.Result.ADDED -> LocaleController.getString(R.string.InuBookmarkAdded)
            BookmarksHelper.Result.REMOVED -> LocaleController.getString(R.string.InuBookmarkRemoved)
            BookmarksHelper.Result.LIMIT -> LocaleController.formatString(R.string.InuBookmarksLimit, BookmarksHelper.MAX_PER_CHAT)
        }
        val bulletins = BulletinFactory.of(activity)
        val bulletin = when (result) {
            BookmarksHelper.Result.LIMIT -> bulletins.createSimpleBulletin(R.raw.error, text)
            BookmarksHelper.Result.ADDED -> {
                val dialogId = selectedObject.getDialogId()
                val label = LocaleController.getString(R.string.InuBookmarks)
                val spannable = SpannableStringBuilder(text)
                var start = spannable.toString().indexOf(label)
                var length = label.length
                if (start < 0) {
                    start = spannable.toString().lastIndexOf(' ') + 1
                    length = spannable.length - start
                }
                if (length > 0) {
                    spannable.setSpan(object : ClickableSpan() {
                        override fun onClick(widget: View) {
                            activity.presentFragment(BookmarksActivity(dialogId))
                        }

                        override fun updateDrawState(ds: TextPaint) {
                            super.updateDrawState(ds)
                            ds.color = Theme.getColor(Theme.key_undo_cancelColor)
                            ds.isUnderlineText = true
                        }
                    }, start, start + length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                bulletins.createSimpleBulletin(R.raw.saved_messages, if (length > 0) spannable else text)
            }
            else -> bulletins.createSimpleBulletin(R.raw.saved_messages, text)
        }
        bulletin.show()
        for (m in messages) activity.chatAdapter?.updateRowWithMessageObject(m, false, false)
    }
}
