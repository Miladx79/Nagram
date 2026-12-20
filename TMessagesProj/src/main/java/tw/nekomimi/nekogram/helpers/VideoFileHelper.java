package tw.nekomimi.nekogram.helpers;

import android.text.TextUtils;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.PhotoViewer;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import xyz.nextalone.nagram.NaConfig;

/**
 * Videos sent as files carry no video attribute, so stock treats them as plain documents that must finish
 * downloading before an external app opens them. This plays them in the built-in player, streaming while
 * they download (entinyGram VideoFileHelper.kt, #180 a408f499).
 * Setting: Chat settings > Chat > "Play video files in the app" (NaConfig.playVideoFiles, default off).
 */
public final class VideoFileHelper {

    private static final Set<String> EXTENSIONS = new HashSet<>(Arrays.asList("mp4", "m4v", "mov", "mkv", "webm", "3gp"));

    private VideoFileHelper() {
    }

    public static boolean canPlay(MessageObject message) {
        if (message == null || !NaConfig.INSTANCE.getPlayVideoFiles().Bool()) return false;
        if (message.getId() == 0 || message.messageOwner == null) return false;
        // streaming needs the server copy; a message still sending or from a secret chat plays only once its local file exists
        if ((message.isSending() || DialogObject.isEncryptedDialog(message.getDialogId())) && !hasLocalFile(message)) return false;
        // messages stock already plays as video (or stickers, gifs, round videos) keep their own path
        if (message.isVideo() || message.isGif() || message.isRoundVideo() || message.isAnyKindOfSticker()) return false;
        TLRPC.Document document = message.getDocument();
        if (document == null || document.mime_type == null || !document.mime_type.startsWith("video/")) return false;
        for (TLRPC.DocumentAttribute a : document.attributes) {
            if (a instanceof TLRPC.TL_documentAttributeAnimated || a instanceof TLRPC.TL_documentAttributeSticker
                    || a instanceof TLRPC.TL_documentAttributeCustomEmoji) {
                return false;
            }
        }
        String name = FileLoader.getDocumentFileName(document);
        if (name == null) return false;
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return EXTENSIONS.contains(extension);
    }

    private static boolean hasLocalFile(MessageObject message) {
        TLRPC.Message owner = message.messageOwner;
        if (owner == null) return false;
        if (!TextUtils.isEmpty(owner.attachPath) && new File(owner.attachPath).exists()) return true;
        try {
            File f = FileLoader.getInstance(message.currentAccount).getPathToMessage(owner);
            return f != null && f.exists();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * @return true when the file was opened in the built-in player.
     */
    public static boolean play(BaseFragment fragment, MessageObject message) {
        if (!(fragment instanceof ChatActivity) || !canPlay(message)) return false;
        try {
            MessageObject copy = asVideo(message);
            if (copy == null) return false;
            ChatActivity chat = (ChatActivity) fragment;
            PhotoViewer viewer = PhotoViewer.getInstance();
            viewer.setParentActivity(chat, chat.themeDelegate);
            ArrayList<MessageObject> list = new ArrayList<>();
            list.add(copy);
            return viewer.openPhoto(list, 0, 0L, 0L, 0L, null);
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    // The viewer decides by attribute, so it gets a copy of the same remote file with a streamable video attribute;
    // ids and the file reference stay the same, so the cached file, refreshes and download state are shared.
    private static MessageObject asVideo(MessageObject message) {
        TLRPC.Document source = message.getDocument();
        TLRPC.Message owner = message.messageOwner;
        if (source == null || owner == null) return null;
        TLRPC.MessageMedia ownerMedia = MessageObject.getMedia(owner);
        if (!(ownerMedia instanceof TLRPC.TL_messageMediaDocument)) return null;

        TLRPC.TL_document document = new TLRPC.TL_document();
        document.id = source.id;
        document.access_hash = source.access_hash;
        document.file_reference = source.file_reference;
        document.date = source.date;
        document.mime_type = source.mime_type;
        document.size = source.size;
        document.dc_id = source.dc_id;
        document.file_name = source.file_name;
        document.file_name_fixed = source.file_name_fixed;
        document.localPath = source.localPath;
        document.thumbs = source.thumbs;
        document.video_thumbs = source.video_thumbs;
        document.key = source.key;
        document.iv = source.iv;
        document.attributes = new ArrayList<>(source.attributes);
        TLRPC.TL_documentAttributeVideo attribute = new TLRPC.TL_documentAttributeVideo();
        attribute.supports_streaming = true;
        attribute.flags |= 2;
        document.attributes.add(attribute);

        TLRPC.TL_messageMediaDocument media = new TLRPC.TL_messageMediaDocument();
        media.flags = ownerMedia.flags;
        media.document = document;

        TLRPC.TL_message copy = new TLRPC.TL_message();
        copy.id = owner.id;
        copy.dialog_id = owner.dialog_id;
        copy.peer_id = owner.peer_id;
        copy.from_id = owner.from_id;
        copy.date = owner.date;
        copy.out = owner.out;
        copy.unread = false;
        copy.message = "";
        copy.media = media;
        copy.attachPath = owner.attachPath;
        MessageObject result = new MessageObject(message.currentAccount, copy, false, true);
        return result.isVideo() ? result : null;
    }
}
