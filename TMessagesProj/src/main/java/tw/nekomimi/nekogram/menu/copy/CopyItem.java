package tw.nekomimi.nekogram.menu.copy;

import static org.telegram.messenger.LocaleController.getString;

import org.telegram.messenger.R;
import org.telegram.ui.ChatActivity;

import java.util.HashMap;

// Ported from NagramX (tw.nekomimi.nekogram.menu.copy), GPL-3.0
public class CopyItem {
    public static final int ID_COPY_LINK = ChatActivity.OPTION_COPY_LINK;
    public static final int ID_COPY_IN_PM = ChatActivity.nkbtn_copy_link_in_pm;
    public static final int ID_COPY_PHOTO = ChatActivity.OPTION_COPY_PHOTO;
    public static final int ID_COPY_PHOTO_AS_STICKER = ChatActivity.OPTION_COPY_PHOTO_AS_STICKER;

    static final int[] ITEM_IDS = new int[]{
            ID_COPY_LINK,
            ID_COPY_IN_PM,
            ID_COPY_PHOTO,
            ID_COPY_PHOTO_AS_STICKER
    };

    static String title(int id) {
        switch (id) {
            case ID_COPY_PHOTO:
                return getString(R.string.CopyPhoto);
            case ID_COPY_PHOTO_AS_STICKER:
                return getString(R.string.CopyPhotoAsSticker);
            default:
                return getString(R.string.CopyLink);
        }
    }
}
