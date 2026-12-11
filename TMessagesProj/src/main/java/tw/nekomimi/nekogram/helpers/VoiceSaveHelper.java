package tw.nekomimi.nekogram.helpers;

import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;

import xyz.nextalone.nagram.NaConfig;

/**
 * "Save to Downloads" for voice and round video messages: copies the media files into the public
 * Downloads folder (Downloads/Nagram), downloading them first when they are not in the cache yet.
 */
public final class VoiceSaveHelper {

    private VoiceSaveHelper() {
    }

    public static boolean canSave(MessageObject messageObject) {
        return messageObject != null
                && NaConfig.INSTANCE.getSaveVoiceMessages().Bool()
                && (messageObject.isVoice() || messageObject.isRoundVideo())
                && messageObject.getDocument() != null;
    }

    public static void save(BaseFragment fragment, MessageObject messageObject) {
        if (messageObject == null) {
            return;
        }
        ArrayList<MessageObject> list = new ArrayList<>();
        list.add(messageObject);
        saveAll(fragment, list);
    }

    /** Saves every message of the list to Downloads (the list must not hold music: music goes to the Music folder). */
    public static void saveAll(BaseFragment fragment, ArrayList<MessageObject> messageObjects) {
        if (fragment == null || fragment.getParentActivity() == null || messageObjects == null || messageObjects.isEmpty()) {
            return;
        }
        MediaController.saveFilesFromMessages(fragment.getParentActivity(), fragment.getAccountInstance(), messageObjects, count -> {
            if (fragment.getParentActivity() == null || count <= 0) {
                return;
            }
            if (count == 1) {
                BulletinFactory.of(fragment).createDownloadBulletin(BulletinFactory.FileType.UNKNOWN, fragment.getResourceProvider()).show();
            } else {
                BulletinFactory.of(fragment).createDownloadBulletin(BulletinFactory.FileType.UNKNOWNS, count, fragment.getResourceProvider()).show();
            }
        });
    }
}
