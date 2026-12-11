package tw.nekomimi.nekogram.helpers

// Storage: Nagram's Ayu database (table ContactChange) instead of inu_contact_changes in the Telegram cache DB.

import com.radolyn.ayugram.database.AyuData
import com.radolyn.ayugram.database.entities.ContactChange
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import xyz.nextalone.nagram.NaConfig

object ContactChangesHelper {
    const val FIELD_FIRST_NAME = "first_name"
    const val FIELD_LAST_NAME = "last_name"
    const val FIELD_USERNAME = "username"
    const val FIELD_BIO = "bio"
    const val FIELD_PHOTO = "photo"

    @JvmStatic
    fun isEnabled(): Boolean = NaConfig.saveUserInfo.Bool()

    @JvmStatic
    fun onUserChanged(account: Int, old: TLRPC.User?, new: TLRPC.User) {
        if (!isEnabled() || old == null || old === new || old is TLRPC.TL_userEmpty || new is TLRPC.TL_userEmpty) return
        val date = (System.currentTimeMillis() / 1000L).toInt()
        val changes = ArrayList<Triple<String, String?, String?>>()
        if (old.first_name.orEmpty() != new.first_name.orEmpty()) changes.add(Triple(FIELD_FIRST_NAME, old.first_name, new.first_name))
        if (old.last_name.orEmpty() != new.last_name.orEmpty()) changes.add(Triple(FIELD_LAST_NAME, old.last_name, new.last_name))
        if (old.username.orEmpty() != new.username.orEmpty()) changes.add(Triple(FIELD_USERNAME, old.username, new.username))
        if ((old.photo?.photo_id ?: 0L) != (new.photo?.photo_id ?: 0L)) changes.add(Triple(FIELD_PHOTO, null, null))
        write(account, new.id, changes, date)
    }

    @JvmStatic
    fun onFullUserChanged(account: Int, userId: Long, old: TLRPC.UserFull?, new: TLRPC.UserFull?) {
        if (!isEnabled() || old == null || new == null) return
        if (old.about.orEmpty() == new.about.orEmpty()) return
        val date = (System.currentTimeMillis() / 1000L).toInt()
        write(account, userId, listOf(Triple(FIELD_BIO, old.about, new.about)), date)
    }

    private fun write(account: Int, userId: Long, changes: List<Triple<String, String?, String?>>, date: Int) {
        if (changes.isEmpty()) return
        val owner = UserConfig.getInstance(account).getClientUserId()
        Utilities.globalQueue.postRunnable {
            try {
                val dao = AyuData.getContactChangeDao() ?: return@postRunnable
                for ((field, oldValue, newValue) in changes) {
                    val row = ContactChange()
                    row.userId = owner
                    row.peerId = userId
                    row.field = field
                    row.oldValue = oldValue
                    row.newValue = newValue
                    row.date = date
                    dao.insert(row)
                }
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
    }

    @JvmStatic
    fun showLog(fragment: BaseFragment, account: Int, userId: Long) {
        val owner = UserConfig.getInstance(account).getClientUserId()
        Utilities.globalQueue.postRunnable {
            val rows = try {
                AyuData.getContactChangeDao()?.getChanges(owner, userId, 200) ?: emptyList()
            } catch (e: Exception) {
                FileLog.e(e)
                emptyList()
            }
            AndroidUtilities.runOnUIThread {
                val activity = fragment.parentActivity ?: return@runOnUIThread
                val text = if (rows.isEmpty()) {
                    LocaleController.getString(R.string.ContactChangesEmpty)
                } else {
                    rows.joinToString("\n\n") { formatRow(it) }
                }
                AlertDialog.Builder(activity)
                    .setTitle(LocaleController.getString(R.string.ContactChanges))
                    .setMessage(text)
                    .setPositiveButton(LocaleController.getString(R.string.OK), null)
                    .show()
            }
        }
    }

    private fun formatRow(row: ContactChange): String {
        val date = LocaleController.formatDateTime(row.date.toLong(), false)
        val body = when (row.field) {
            FIELD_PHOTO -> LocaleController.getString(R.string.ContactChangePhoto)
            else -> LocaleController.formatString(
                R.string.ContactChangeLine,
                LocaleController.getString(fieldLabel(row.field)),
                row.oldValue.orEmpty(),
                row.newValue.orEmpty(),
            )
        }
        return "$date\n$body"
    }

    private fun fieldLabel(field: String): Int = when (field) {
        FIELD_FIRST_NAME -> R.string.ContactFieldFirstName
        FIELD_LAST_NAME -> R.string.ContactFieldLastName
        FIELD_USERNAME -> R.string.ContactFieldUsername
        else -> R.string.ContactFieldBio
    }
}
