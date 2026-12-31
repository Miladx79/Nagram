package tw.nekomimi.nekogram.helpers;

import org.telegram.tlgen.*;

import static org.telegram.messenger.LocaleController.getString;

import android.graphics.Bitmap;
import android.text.TextUtils;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BaseController;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_keyboard;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedFileDrawable;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;


public class MessageHelper extends BaseController {
    public MessageHelper(int num) {
        super(num);
    }

    public static String getDCLocation(int dc) {
        switch (dc) {
            case 1:
            case 3:
                return "Miami";
            case 2:
            case 4:
                return "Amsterdam";
            case 5:
                return "Singapore";
            default:
                return "Unknown";
        }
    }

    public static String getDCName(int dc) {
        switch (dc) {
            case 1:
                return "Pluto";
            case 2:
                return "Venus";
            case 3:
                return "Aurora";
            case 4:
                return "Vesta";
            case 5:
                return "Flora";
            default:
                return "Unknown";
        }
    }

    private static void appendFilterPlainText(StringBuilder text, MessageObject messageObject) {
        if (text == null || messageObject == null || messageObject.messageOwner == null) {
            return;
        }
        // XF b455969c2: A push object shows "Sender: text"; the text the chat will filter is in messageOwner.message.
        CharSequence messageText = messageObject.isFcmMessage() ? messageObject.messageOwner.message : messageObject.messageText;
        if (!TextUtils.isEmpty(messageText)
            && !TextUtils.equals(messageText, LocaleController.getString(R.string.AttachVideo))
            && !TextUtils.equals(messageText, LocaleController.getString(R.string.AttachPhoto))
            && !TextUtils.equals(messageText, LocaleController.getString(R.string.Album))) {
            text.append(messageText);
            text.append("\n");
        }
        if (!TextUtils.isEmpty(messageObject.caption)) {
            text.append(messageObject.caption);
            text.append("\n");
        }
        if (!TextUtils.isEmpty(messageObject.getVoiceTranscription())) {
            text.append(messageObject.getVoiceTranscription());
            text.append("\n");
        }
        String restrictionReason = MessagesController.getInstance(messageObject.currentAccount).getRestrictionReason(messageObject.messageOwner.restriction_reason);
        if (!TextUtils.isEmpty(restrictionReason)) {
            text.append(restrictionReason);
            text.append("\n");
        }
    }

    public static CharSequence getMessageFilterMatchText(MessageObject messageObject, MessageObject.GroupedMessages messageGroup) {
        StringBuilder text = new StringBuilder();
        if (messageGroup != null && messageGroup.messages != null) {
            for (var groupedMessage : messageGroup.messages) {
                appendFilterPlainText(text, groupedMessage);
            }
        } else {
            appendFilterPlainText(text, messageObject);
        }

        if (messageObject != null && messageObject.messageOwner != null) {
            if (messageObject.isPoll()) {
                TLGen_Poll poll = ((TLRPC.TL_messageMediaPoll) messageObject.messageOwner.media).poll;
                StringBuilder pollText = new StringBuilder(poll.question.text).append("\n");
                for (TLRPC.PollAnswer answer : poll.answers) {
                    pollText.append("\n\uD83D\uDD18 ");
                    pollText.append(answer.text.text);
                }
                text.append(pollText);
                text.append("\n");
            }

            ArrayList<TLRPC.MessageEntity> entities = messageObject.messageOwner.entities;
            if (entities != null && !entities.isEmpty()) {
                for (TLRPC.MessageEntity entity : entities) {
                    if (entity instanceof TLRPC.TL_messageEntityTextUrl && !TextUtils.isEmpty(entity.url)) {
                        text.append("\n");
                        text.append(entity.url);
                    }
                }
                text.append("\n");
            }

            if (messageObject.messageOwner.reply_markup instanceof TLRPC.TL_replyKeyboardMarkup keyboardMarkup) {
                if (!keyboardMarkup.rows.isEmpty()) {
                    text.append("\n");
                    for (TLGen_KeyboardButtonRow row : keyboardMarkup.rows) {
                        if (row == null || row.buttons == null) {
                            continue;
                        }
                        for (TL_keyboard.KeyboardButton button : row.buttons) {
                            if (button == null) {
                                continue;
                            }
                            text.append("<button>");
                            if (!TextUtils.isEmpty(button.getText())) {
                                text.append(button.getText());
                            }
                            if (!TextUtils.isEmpty(button.getUrl())) {
                                text.append(" ");
                                text.append(button.getUrl());
                            }
                            text.append("</button>\n");
                        }
                    }
                }
            } else if (messageObject.messageOwner.reply_markup instanceof TLRPC.TL_replyInlineMarkup inlineMarkup) {
                if (!inlineMarkup.rows.isEmpty()) {
                    text.append("\n");
                    for (TL_keyboard.KeyboardInlineButtonRow row : inlineMarkup.rows) {
                        if (row == null || row.buttons == null) {
                            continue;
                        }
                        for (TL_keyboard.KeyboardInlineButton button : row.buttons) {
                            if (button == null) {
                                continue;
                            }
                            text.append("<button>");
                            if (!TextUtils.isEmpty(button.getText())) {
                                text.append(button.getText());
                            }
                            if (!TextUtils.isEmpty(button.getUrl())) {
                                text.append(" ");
                                text.append(button.getUrl());
                            }
                            text.append("</button>\n");
                        }
                    }
                }
            }

            text.append("\n<type>");
            text.append(messageObject.type);
            text.append("</type>");
        }
        return text.toString();
    }

    // NagramXF: copy the current video frame to the clipboard
    public static void copyVideoFrameToClipboard(File videoFile, long positionMs, View bulletinContainer, Theme.ResourcesProvider resourcesProvider, Runnable fallbackAction) {
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap bitmap = null;
            if (videoFile != null && videoFile.exists()) {
                bitmap = createVideoFrameBitmap(videoFile, positionMs);
            }
            if (bitmap == null) {
                if (fallbackAction != null) {
                    AndroidUtilities.runOnUIThread(fallbackAction);
                }
                return;
            }
            saveFrameBitmapToClipboard(bitmap, bulletinContainer, resourcesProvider);
        });
    }

    public static Bitmap createVideoFrameBitmap(File videoFile, long positionMs) {
        Bitmap bitmap = null;
        AnimatedFileDrawable fileDrawable = null;
        try {
            fileDrawable = new AnimatedFileDrawable(videoFile, true, 0, 0, null, null, null, 0, 0, true, null);
            bitmap = fileDrawable.getFrameAtTime(positionMs, true);
        } catch (Exception e) {
            FileLog.e(e);
        } finally {
            if (fileDrawable != null) {
                fileDrawable.recycle();
            }
        }
        if (bitmap == null) {
            bitmap = SendMessagesHelper.createVideoThumbnailAtTime(videoFile.getAbsolutePath(), positionMs * 1000);
        }
        return bitmap;
    }

    public static void saveFrameBitmapToClipboard(Bitmap bitmap, View bulletinContainer, Theme.ResourcesProvider resourcesProvider) {
        if (bitmap == null) {
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            File tempFile = null;
            boolean saved = false;
            try {
                File cacheDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
                tempFile = new File(cacheDir, "frame_" + System.currentTimeMillis() + ".png");
                try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                    saved = bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
                }
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                try {
                    bitmap.recycle();
                } catch (Exception ignore) {
                }
            }
            if (!saved) {
                if (tempFile != null) {
                    try {
                        if (!tempFile.delete()) {
                            tempFile.deleteOnExit();
                        }
                    } catch (Exception ignore) {
                    }
                }
                return;
            }
            final File finalTempFile = tempFile;
            AndroidUtilities.runOnUIThread(() -> {
                Runnable callback = () -> {};
                if (bulletinContainer instanceof FrameLayout container) {
                    callback = () -> BulletinFactory.of(container, resourcesProvider).createCopyBulletin(getString(R.string.PhotoCopied)).show();
                }
                xyz.nextalone.nagram.helper.MessageHelper.INSTANCE.addFileToClipboard(finalTempFile, callback);
            });
        });
    }
}
