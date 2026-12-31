package tw.nekomimi.nekogram.helpers

import org.telegram.tlgen.*

// Storage: Nagram's Ayu database (table ContactChange) instead of inu_contact_changes in the Telegram cache DB.

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ClickableSpan
import android.text.style.ImageSpan
import android.util.Base64
import android.view.View
import android.widget.ImageView
import com.radolyn.ayugram.database.AyuData
import java.io.ByteArrayOutputStream
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLoader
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
    fun onUserChanged(account: Int, old: TLGen_User?, new: TLGen_User) {
        if (!isEnabled() || old == null || old === new || old is TLGen_User_userEmpty || new is TLGen_User_userEmpty) return
        val date = (System.currentTimeMillis() / 1000L).toInt()
        val changes = ArrayList<Triple<String, String?, String?>>()
        if (old.first_name.orEmpty() != new.first_name.orEmpty()) changes.add(Triple(FIELD_FIRST_NAME, old.first_name, new.first_name))
        if (old.last_name.orEmpty() != new.last_name.orEmpty()) changes.add(Triple(FIELD_LAST_NAME, old.last_name, new.last_name))
        if (old.username.orEmpty() != new.username.orEmpty()) changes.add(Triple(FIELD_USERNAME, old.username, new.username))
        val photoChanged = (old.photo?.photo_id ?: 0L) != (new.photo?.photo_id ?: 0L)
        if (photoChanged) changes.add(Triple(FIELD_PHOTO, null, null))
        // entinyGram #224: keep the previous photo (as a small JPEG in oldValue of the existing photo row; no schema change)
        val previousPhoto = if (photoChanged && NaConfig.saveContactPhotos.Bool()) old.photo?.takeIf { (it.photo_id) != 0L } else null
        write(account, new.id, changes, date, previousPhoto)
    }

    @JvmStatic
    fun onFullUserChanged(account: Int, userId: Long, old: TLGen_UserFull?, new: TLGen_UserFull?) {
        if (!isEnabled() || old == null || new == null) return
        if (old.about.orEmpty() == new.about.orEmpty()) return
        val date = (System.currentTimeMillis() / 1000L).toInt()
        write(account, userId, listOf(Triple(FIELD_BIO, old.about, new.about)), date)
    }

    private fun write(account: Int, userId: Long, changes: List<Triple<String, String?, String?>>, date: Int, previousPhoto: TLRPC.UserProfilePhoto? = null) {
        if (changes.isEmpty()) return
        val owner = UserConfig.getInstance(account).getClientUserId()
        Utilities.globalQueue.postRunnable {
            try {
                val dao = AyuData.getContactChangeDao() ?: return@postRunnable
                for ((field, oldValue, newValue) in changes) {
                    val thumbnail = if (field == FIELD_PHOTO && previousPhoto != null) encodePhoto(account, previousPhoto) else null
                    val row = ContactChange()
                    row.userId = owner
                    row.peerId = userId
                    row.field = field
                    row.oldValue = thumbnail ?: oldValue
                    row.newValue = newValue
                    row.date = date
                    dao.insert(row)
                    if (thumbnail != null) dao.trimPhotos(owner, userId, MAX_PHOTOS)
                }
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
    }

    private const val MAX_PHOTOS = 10
    private const val PHOTO_SIZE = 320

    private fun encodePhoto(account: Int, photo: TLRPC.UserProfilePhoto): String? = runCatching {
        for (location in listOfNotNull(photo.photo_big, photo.photo_small)) {
            val encoded = runCatching cached@{
                val file = FileLoader.getInstance(account).getPathToAttach(location, true)
                if (!file.isFile || file.length() !in 1L..4194304L) return@cached null
                val bitmap = decodePhoto(file.readBytes(), PHOTO_SIZE) ?: return@cached null
                compressPhoto(bitmap, PHOTO_SIZE)
            }.getOrNull()
            if (encoded != null) return encoded
        }
        val thumb = photo.stripped_thumb?.takeIf { it.size > 3 } ?: return null
        compressPhoto(ImageLoader.getStrippedPhotoBitmap(thumb, null) ?: return null, 96)
    }.getOrNull()

    private fun decodePhoto(bytes: ByteArray, limit: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..4096 || options.outHeight !in 1..4096) return null
        val side = maxOf(options.outWidth, options.outHeight)
        while (side / options.inSampleSize >= limit * 2) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun compressPhoto(bitmap: Bitmap, limit: Int): String? {
        val scale = minOf(1f, limit.toFloat() / maxOf(bitmap.width, bitmap.height))
        val preview = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        val bytes = ByteArrayOutputStream()
        if (!preview.compress(Bitmap.CompressFormat.JPEG, if (limit == 96) 82 else 88, bytes)) return null
        if (bytes.size() > 262144) return null
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    }

    private fun openPhoto(fragment: BaseFragment, value: String) {
        Utilities.globalQueue.postRunnable {
            val bitmap = runCatching { decodePhoto(Base64.decode(value, Base64.NO_WRAP), 1024) }.getOrNull()
                ?: return@postRunnable
            AndroidUtilities.runOnUIThread {
                val activity = fragment.parentActivity ?: return@runOnUIThread
                val image = ImageView(activity).apply {
                    adjustViewBounds = true
                    setImageBitmap(bitmap)
                }
                AlertDialog.Builder(activity).setView(image)
                    .setPositiveButton(LocaleController.getString(R.string.OK), null).show()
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
            val photos = if (NaConfig.saveContactPhotos.Bool()) rows.mapIndexedNotNull { index, row ->
                if (row.field != FIELD_PHOTO) return@mapIndexedNotNull null
                val value = row.oldValue ?: return@mapIndexedNotNull null
                runCatching { decodePhoto(Base64.decode(value, Base64.NO_WRAP), 96)?.let { index to it } }.getOrNull()
            }.toMap() else emptyMap()
            AndroidUtilities.runOnUIThread {
                val activity = fragment.parentActivity ?: return@runOnUIThread
                val text: CharSequence = if (rows.isEmpty()) {
                    LocaleController.getString(R.string.ContactChangesEmpty)
                } else {
                    SpannableStringBuilder().apply {
                        rows.forEachIndexed { index, row ->
                            if (index > 0) append("\n\n")
                            append(formatRow(row))
                            photos[index]?.let { bitmap ->
                                val drawable = BitmapDrawable(activity.resources, bitmap)
                                val size = AndroidUtilities.dp(80f)
                                drawable.setBounds(0, 0, size, size)
                                append("\n\uFFFC")
                                setSpan(object : ClickableSpan() {
                                    override fun onClick(widget: View) {
                                        row.oldValue?.let { openPhoto(fragment, it) }
                                    }
                                }, length - 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                setSpan(ImageSpan(drawable), length - 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }
                    }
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
