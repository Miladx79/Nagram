package tw.nekomimi.nekogram.utils;


import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class TelegramUtil {

    public static String getFileNameWithoutEx(String filename) {
        if ((filename != null) && (filename.length() > 0)) {
            int dot = filename.lastIndexOf('.');
            if ((dot > -1) && (dot < (filename.length()))) {
                return filename.substring(0, dot);
            }
        }
        return filename;
    }

    // 消息是否为文件
    public static boolean messageObjectIsFile(int type, MessageObject messageObject) {
        boolean cansave = (type == 4 || type == 5 || type == 6 || type == 10);
        boolean downloading = messageObject.loadedFileSize > 0;

        //图片的问题
        if (type == 4 && messageObject.getDocument() == null) {
            return false;
        }
        return cansave || downloading;
    }

    // 当文件有过加载过程，loadedFileSize > 0 ，所以不能用loadedFileSize判断是否正在下载
    public static boolean messageObjectIsDownloading(int type) {
        boolean cansave = (type == 4 || type == 5 || type == 6 || type == 10);
        return !cansave;
    }

    private static List<TLRPC.Document> messageDocuments(MessageObject message) {
        if (message == null) {
            return Collections.emptyList();
        }
        List<TLRPC.Document> out = new ArrayList<>(4);
        addDocument(out, message.getDocument());
        // multi-quality videos: getDocument() is the chosen quality, the original lives in media.document
        addDocument(out, MessageObject.getDocument(message.messageOwner));
        if (message.messageOwner != null && message.messageOwner.media != null && message.messageOwner.media.alt_documents != null) {
            for (TLRPC.Document alt : message.messageOwner.media.alt_documents) {
                addDocument(out, alt);
            }
        }
        return out;
    }

    private static void addDocument(List<TLRPC.Document> out, TLRPC.Document doc) {
        if (doc == null) {
            return;
        }
        for (TLRPC.Document d : out) {
            if (d.id == doc.id && d.dc_id == doc.dc_id) {
                return;
            }
        }
        out.add(doc);
    }

    private static List<File> partialDownloadFiles(TLRPC.Document doc) {
        File cacheDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
        if (cacheDir == null || doc == null) {
            return Collections.emptyList();
        }
        String base = doc.dc_id + "_" + doc.id;
        return Arrays.asList(
                new File(cacheDir, base + ".temp"),
                new File(cacheDir, base + ".temp.enc"),
                new File(cacheDir, base + "_64.pt"),
                new File(cacheDir, base + "_64.preload"),
                new File(cacheDir, base + "_64.iv"),
                new File(cacheDir, base + "_64.iv.enc")
        );
    }

    private static boolean hasPartialDownload(MessageObject message) {
        File cacheDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
        if (cacheDir == null) {
            return false;
        }
        for (TLRPC.Document doc : messageDocuments(message)) {
            String base = doc.dc_id + "_" + doc.id;
            if (new File(cacheDir, base + ".temp").exists() || new File(cacheDir, base + ".temp.enc").exists()) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasCachedFile(MessageObject selected, MessageObject.GroupedMessages group) {
        if (selected == null && group == null) {
            return false;
        }
        List<MessageObject> list = group != null ? group.messages : Collections.singletonList(selected);
        for (MessageObject msg : list) {
            if (msg != null && (msg.mediaExists || msg.attachPathExists || hasPartialDownload(msg))) {
                return true;
            }
        }
        return false;
    }

    private static void addIfManaged(List<File> out, File file, String telegramPath) {
        if (file != null && file.getAbsolutePath().startsWith(telegramPath)) {
            out.add(file);
        }
    }

    // true when path is root itself or inside it (not a sibling that only shares the prefix)
    static boolean isInsideDir(String path, String root) {
        if (path == null || root == null || root.isEmpty()) {
            return false;
        }
        String r = root.endsWith(File.separator) ? root.substring(0, root.length() - 1) : root;
        return path.equals(r) || path.startsWith(r + File.separator);
    }

    // Paths FileLoader resolved for the message: Telegram storage, or Nagram's own "Save to Gallery"
    // folders (Android/media/<pkg>/Nagram/...). The sender's attachPath / document.localPath (the user's own
    // picked files) only count when inside Telegram storage, as before.
    private static void addIfLoaderManaged(List<File> out, File file, String telegramPath, List<String> galleryDirs, List<String> userPaths) {
        if (file == null) {
            return;
        }
        String path = file.getAbsolutePath();
        if (path.startsWith(telegramPath)) {
            out.add(file);
            return;
        }
        if (userPaths.contains(path)) {
            return;
        }
        for (String dir : galleryDirs) {
            if (isInsideDir(path, dir)) {
                out.add(file);
                return;
            }
        }
    }

    private static List<File> cachedFilesForMessage(int currentAccount, MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return Collections.emptyList();
        }
        TLRPC.Message owner = message.messageOwner;
        FileLoader loader = FileLoader.getInstance(currentAccount);
        String telegramPath = EnvUtil.getTelegramPath().getAbsolutePath();
        List<String> galleryDirs = new ArrayList<>(2);
        for (int type : new int[]{FileLoader.MEDIA_DIR_IMAGE_PUBLIC, FileLoader.MEDIA_DIR_VIDEO_PUBLIC}) {
            File dir = FileLoader.checkDirectory(type);
            if (dir != null) {
                galleryDirs.add(dir.getAbsolutePath());
            }
        }
        List<TLRPC.Document> docs = messageDocuments(message);
        List<String> userPaths = new ArrayList<>(2);
        if (owner.attachPath != null && !owner.attachPath.isEmpty()) {
            userPaths.add(new File(owner.attachPath).getAbsolutePath());
        }
        for (TLRPC.Document doc : docs) {
            if (doc.localPath != null && !doc.localPath.isEmpty()) {
                userPaths.add(new File(doc.localPath).getAbsolutePath());
            }
        }
        List<File> out = new ArrayList<>(8);
        if (owner.attachPath != null && !owner.attachPath.isEmpty()) {
            addIfManaged(out, new File(owner.attachPath), telegramPath);
        }
        addIfLoaderManaged(out, loader.getPathToMessage(owner), telegramPath, galleryDirs, userPaths);
        for (TLRPC.Document doc : docs) {
            addIfLoaderManaged(out, loader.getPathToAttach(doc, false), telegramPath, galleryDirs, userPaths);
            addIfManaged(out, loader.getPathToAttach(doc, true), telegramPath);
            for (File partial : partialDownloadFiles(doc)) {
                addIfManaged(out, partial, telegramPath);
            }
        }
        return out;
    }

    public static void clearMessageCaches(ChatActivity activity, List<MessageObject> messages) {
        if (activity == null || messages == null || messages.isEmpty()) {
            return;
        }
        int account = activity.getCurrentAccount();
        FileLoader loader = FileLoader.getInstance(account);
        for (MessageObject msg : messages) {
            if (msg == null) {
                continue;
            }
            for (TLRPC.Document doc : messageDocuments(msg)) {
                loader.cancelLoadFile(doc, true);
            }
            TLRPC.PhotoSize photoSize = FileLoader.getClosestPhotoSizeWithSize(msg.photoThumbs, AndroidUtilities.getPhotoSize(true));
            if (photoSize != null) {
                loader.cancelLoadFile(photoSize, true);
            }
        }
        Utilities.globalQueue.postRunnable(() -> {
            boolean failed = false;
            for (MessageObject msg : messages) {
                if (msg == null) {
                    continue;
                }
                for (File file : cachedFilesForMessage(account, msg)) {
                    try {
                        if (file.exists() && !file.delete()) {
                            failed = true;
                            file.deleteOnExit();
                        }
                    } catch (Exception ignore) {
                        failed = true;
                    }
                }
            }
            final boolean deleteFailed = failed;
            AndroidUtilities.runOnUIThread(() -> {
                boolean stillExists = false;
                ArrayList<MessageObject> updated = new ArrayList<>(messages.size());
                for (MessageObject msg : messages) {
                    if (msg == null) {
                        continue;
                    }
                    // quality uris keep their file:// once cached; rebuild them so mediaExists() is re-checked
                    msg.resetVideoQualities();
                    msg.checkMediaExistance();
                    if (msg.mediaExists() || msg.mediaExists || msg.attachPathExists) {
                        stillExists = true;
                    }
                    msg.loadingCancelled = true;
                    msg.forceUpdate = true;
                    updated.add(msg);
                }
                // rebind the rows so an autoplaying video stops using the deleted file
                if (activity.chatAdapter != null && activity.getFragmentView() != null) {
                    for (MessageObject msg : updated) {
                        activity.chatAdapter.updateRowWithMessageObject(msg, true, false);
                    }
                }
                String text;
                if (!stillExists) {
                    text = LocaleController.getString(R.string.DeleteDownloadedFileSucceed);
                } else if (deleteFailed) {
                    text = LocaleController.getString(R.string.ErrorOccurred);
                } else {
                    text = LocaleController.getString(R.string.DeleteDownloadedFileExternal);
                }
                BulletinFactory.of(activity)
                        .createSimpleBulletin(stillExists ? R.raw.error : R.raw.ic_delete, text)
                        .show();
            });
        });
    }

}