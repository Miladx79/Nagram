package xyz.nextalone.nagram.helper

import org.telegram.tlgen.*

// send-as-sticker (chat.StickerSendHelper), copied as is
// + "Send without pack" (StickerSendHelper) — Ported from

import android.content.ClipDescription
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLMethod
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.ChatAttachAlert
import org.telegram.ui.ContentPreviewViewer

object StickerSendHelper {
    private const val STICKER_SIZE = 512
    private const val ARM_TTL_MS = 8000L

    private var armedAt = 0L

    @JvmStatic
    fun arm() {
        armedAt = System.currentTimeMillis()
    }

    @JvmStatic
    fun isPhoto(entry: Any?): Boolean =
        entry is MediaController.PhotoEntry && !entry.isVideo && !entry.isLivePhoto()

    @JvmStatic
    fun canSendPhoto(chat: ChatActivity?, current: Any?): Boolean =
        chat != null && !chat.isSecretChat && isPhoto(current)

    @JvmStatic
    fun canSendSelected(alert: ChatAttachAlert): Boolean {
        val chat = alert.baseFragment as? ChatActivity ?: return false
        if (chat.isSecretChat) return false
        val layout = alert.photoLayout ?: return false
        val photos = layout.selectedPhotos
        val order = layout.selectedPhotosOrder
        return order.isNotEmpty() && order.all { isPhoto(photos[it]) }
    }

    @JvmStatic
    fun applyIfArmed(media: ArrayList<SendMessagesHelper.SendingMediaInfo>) {
        val fresh = System.currentTimeMillis() - armedAt < ARM_TTL_MS
        armedAt = 0L
        if (!fresh) return
        for (info in media) {
            if (info.isVideo || info.isLivePhoto || info.searchImage != null || info.inlineResult != null) continue
            val source = info.path ?: continue
            val sticker = convert(source) ?: continue
            info.path = sticker.absolutePath
            info.uri = null
            info.thumbPath = null
            info.caption = null
            info.entities = null
            info.masks = null
            info.ttl = 0
            info.forceImage = false
            info.highQuality = false
            info.hasMediaSpoilers = false
            info.videoEditedInfo = null
            info.canDeleteAfter = true
        }
    }

    @JvmStatic
    fun isKeyboardSticker(description: ClipDescription): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && description.extras?.getBoolean("com.google.android.inputmethod.content.IS_STICKER") == true

    @JvmStatic
    fun convertKeyboardSticker(uri: Uri): File? = convert(null, uri)

    private fun convert(path: String?, uri: Uri? = null): File? {
        var bitmap: Bitmap? = null
        var scaled: Bitmap? = null
        var output: File? = null
        return try {
            bitmap = ImageLoader.loadBitmap(path, uri, STICKER_SIZE.toFloat(), STICKER_SIZE.toFloat(), true) ?: return null
            val scale = STICKER_SIZE / maxOf(bitmap.width, bitmap.height).toFloat()
            scaled = if (scale == 1f) bitmap else Bitmap.createScaledBitmap(
                bitmap,
                maxOf(1, Math.round(bitmap.width * scale)),
                maxOf(1, Math.round(bitmap.height * scale)),
                true,
            )
            val out = File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "${SharedConfig.getLastLocalId()}_inu_sticker.webp")
            output = out
            val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP
            if (FileOutputStream(out).use { scaled.compress(format, 100, it) }) out else {
                out.delete()
                null
            }
        } catch (e: Throwable) {
            output?.delete()
            FileLog.e(e)
            null
        } finally {
            if (scaled != null && scaled !== bitmap) scaled.recycle()
            bitmap?.recycle()
        }
    }

    // --- Send without pack ---

    const val MENU_OPTION_SEND_WITHOUT_PACK = 521

    // stock ContentPreviewViewer action codes for "send" and "send without sound"
    private const val ACTION_SEND = 0
    private const val ACTION_SEND_SILENT = 100 // Nagram: nkbtn_send_without_sound in ContentPreviewViewer

    @JvmStatic
    fun addPreviewMenuItems(
        delegate: ContentPreviewViewer.ContentPreviewViewerDelegate?,
        document: TLRPC.Document?,
        items: MutableList<CharSequence>,
        icons: MutableList<Int>,
        actions: MutableList<Int>,
    ) {
        if (delegate == null || document == null) return
        if (!MessageObject.isStickerHasSet(document) || MessageObject.isMaskDocument(document)) return
        if (DialogObject.isEncryptedDialog(delegate.dialogId)) return
        val anchor = actions.indexOf(ACTION_SEND_SILENT).takeIf { it >= 0 } ?: actions.indexOf(ACTION_SEND)
        if (anchor < 0) return
        items.add(anchor + 1, LocaleController.getString(R.string.InuSendWithoutPack))
        icons.add(anchor + 1, R.drawable.msg_send)
        actions.add(anchor + 1, MENU_OPTION_SEND_WITHOUT_PACK)
    }

    @JvmStatic
    fun processPreviewMenuOption(
        delegate: ContentPreviewViewer.ContentPreviewViewerDelegate?,
        accountId: Int,
        document: TLRPC.Document?,
        query: String?,
        parentObject: Any?,
        action: Int,
    ): Boolean {
        if (action != MENU_OPTION_SEND_WITHOUT_PACK) return false
        if (delegate == null || document == null) return true
        StickerDownloadHelper.withDownloadedFile(accountId, document, parentObject) { file ->
            Utilities.globalQueue.postRunnable {
                val local = ensureLocalFile(document, file) ?: return@postRunnable
                AndroidUtilities.runOnUIThread {
                    send(delegate, accountId, document, local, query, parentObject)
                }
            }
        }
        return true
    }

    @JvmStatic
    fun isPacklessSticker(accountId: Int, documentId: Long): Boolean =
        prefs.contains(getDocumentKey(accountId, documentId))

    @JvmStatic
    fun onStickerSent(accountId: Int, localDocument: TLRPC.Document, sentDocument: TLRPC.Document, dialogId: Long, messageId: Int) {
        val file = localDocument.localPath?.let(::File) ?: return
        if (file.parentFile != localDir) return
        val originalId = file.nameWithoutExtension.toLongOrNull() ?: return
        localDocument.localPath = null
        prefs.edit()
            .putString(getOriginalKey(accountId, originalId), "${sentDocument.id}:$dialogId:$messageId")
            .putLong(getDocumentKey(accountId, sentDocument.id), originalId)
            .apply()
        // the server adds every sent sticker to recents on its own
        val req = TLMethod_messages_saveRecentSticker()
        req.id = TLGen_InputDocument_inputDocument().apply {
            id = sentDocument.id
            access_hash = sentDocument.access_hash
            file_reference = sentDocument.file_reference ?: ByteArray(0)
        }
        req.unsave = true
        ConnectionsManager.getInstance(accountId).sendRequest(req, null)
    }

    private val prefs by lazy {
        ApplicationLoader.applicationContext.getSharedPreferences("nagram_packless_stickers", Context.MODE_PRIVATE)
    }

    private fun getOriginalKey(accountId: Int, originalId: Long) =
        "${UserConfig.getInstance(accountId).clientUserId}_o$originalId"

    private fun getDocumentKey(accountId: Int, documentId: Long) =
        "${UserConfig.getInstance(accountId).clientUserId}_d$documentId"

    // kept outside the cache dir: stock moves cache-dir attach paths away on send, which reloads the image
    private val localDir by lazy { File(ApplicationLoader.getFilesDirFixed(), "nagram_packless") }

    private fun ensureLocalFile(document: TLRPC.Document, source: File): File? {
        localDir.mkdirs()
        val file = File(localDir, "${document.id}.${source.extension}")
        if (file.exists()) return file
        val temp = File(localDir, "${document.id}.${Utilities.random.nextLong()}.tmp")
        if (!AndroidUtilities.copyFileSafe(source, temp)) return null
        return if (temp.renameTo(file) || file.exists()) file else null
    }

    private fun send(
        delegate: ContentPreviewViewer.ContentPreviewViewerDelegate,
        accountId: Int,
        document: TLRPC.Document,
        local: File,
        query: String?,
        parentObject: Any?,
    ) {
        val record = prefs.getString(getOriginalKey(accountId, document.id), null)?.split(":")
        val sentDocumentId = record?.getOrNull(0)?.toLongOrNull()
        val dialogId = record?.getOrNull(1)?.toLongOrNull()
        val messageId = record?.getOrNull(2)?.toIntOrNull()
        if (sentDocumentId == null || dialogId == null || messageId == null) {
            delegate.sendSticker(createPacklessCopy(accountId, document, local), query, parentObject, true, 0, 0)
            return
        }
        fetchSentMessage(accountId, dialogId, messageId) { message ->
            val sent = message?.media?.document
            if (sent == null || sent.id != sentDocumentId) {
                delegate.sendSticker(createPacklessCopy(accountId, document, local), query, parentObject, true, 0, 0)
            } else {
                sent.localPath = local.absolutePath
                delegate.sendSticker(sent, query, MessageObject(accountId, message, false, false), true, 0, 0)
            }
        }
    }

    private fun fetchSentMessage(accountId: Int, dialogId: Long, messageId: Int, callback: (TLRPC.Message?) -> Unit) {
        val controller = MessagesController.getInstance(accountId)
        val chat = if (DialogObject.isChatDialog(dialogId)) controller.getChat(-dialogId) else null
        val req: TLMethod<*> = if (ChatObject.isChannel(chat)) {
            TLMethod_channels_getMessages().apply {
                channel = controller.getInputChannel(-dialogId)
                id.add(MessagesController.getInputMessage(messageId))
            }
        } else {
            TLMethod_messages_getMessages().apply { id.add(MessagesController.getInputMessage(messageId)) }
        }
        ConnectionsManager.getInstance(accountId).sendRequest(req) { response, _ ->
            val message = (response as? TLGen_messages_Messages)?.messages?.firstOrNull { it.id == messageId }
            AndroidUtilities.runOnUIThread { callback(message) }
        }
    }

    // a document the server doesn't know yet gets uploaded as a new sticker with no set attached
    private fun createPacklessCopy(accountId: Int, document: TLRPC.Document, file: File): TLRPC.TL_document {
        val copy = TLRPC.TL_document()
        copy.mime_type = document.mime_type
        copy.date = ConnectionsManager.getInstance(accountId).currentTime
        copy.size = file.length()
        copy.file_reference = ByteArray(0)
        copy.localPath = file.absolutePath
        copy.thumbs.addAll(document.thumbs.filterIsInstance<TLRPC.TL_photoStrippedSize>())
        for (attribute in document.attributes) {
            copy.attributes.add(
                if (attribute is TLRPC.TL_documentAttributeSticker) {
                    TLRPC.TL_documentAttributeSticker().apply {
                        alt = attribute.alt
                        stickerset = TLGen_InputStickerSet_inputStickerSetEmpty()
                    }
                } else {
                    attribute
                }
            )
        }
        return copy
    }
}
