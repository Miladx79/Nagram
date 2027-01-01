package tw.nekomimi.nekogram.helpers;

import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.ChatAttachAlert;
import org.telegram.ui.Components.CounterView;

import java.util.ArrayList;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import xyz.nextalone.nagram.NaConfig;

/**
 * Attach menu options: where the camera sits, which tabs / buttons are hidden,
 * and the counter shown on the paperclip while a selection is minimized.
 */
public class AttachMenuHelper {

    public static final int CAMERA_MODE_INSTANT = 0;
    public static final int CAMERA_MODE_FIXED = 1;
    public static final int CAMERA_MODE_FLOATING = 2;
    public static final int CAMERA_MODE_TAB = 3;

    /** Tag of the camera tab in the attach menu's bottom bar. */
    public static final int TAG_CAMERA_TAB = 1000;

    // ---- camera placement ----

    /**
     * The camera placement as the user sees it. "Fixed" and "Floating" are stored in the older
     * DisableInstantCamera / HideInstantCamera switches; the mode value only tells floating and tab apart.
     */
    public static int getCameraMode() {
        if (NaConfig.INSTANCE.getHideInstantCamera().Bool()) {
            return NaConfig.INSTANCE.getAttachCameraMode().Int() == CAMERA_MODE_TAB ? CAMERA_MODE_TAB : CAMERA_MODE_FLOATING;
        }
        return NekoConfig.disableInstantCamera.Bool() ? CAMERA_MODE_FIXED : CAMERA_MODE_INSTANT;
    }

    /** Brings the stored mode in line with the older switches (they can be restored from a backup). */
    public static void syncCameraMode() {
        int mode = getCameraMode();
        if (NaConfig.INSTANCE.getAttachCameraMode().Int() != mode) {
            NaConfig.INSTANCE.getAttachCameraMode().setConfigInt(mode);
        }
    }

    public static void applyCameraMode(int mode) {
        if (mode < CAMERA_MODE_INSTANT || mode > CAMERA_MODE_TAB) {
            mode = CAMERA_MODE_INSTANT;
        }
        NaConfig.INSTANCE.getAttachCameraMode().setConfigInt(mode);
        NekoConfig.disableInstantCamera.setConfigBool(mode == CAMERA_MODE_FIXED);
        NaConfig.INSTANCE.getHideInstantCamera().setConfigBool(mode == CAMERA_MODE_FLOATING || mode == CAMERA_MODE_TAB);
    }

    public static String[] getCameraModeNames() {
        return new String[]{
                LocaleController.getString(R.string.AttachCameraModeInstant),
                LocaleController.getString(R.string.AttachCameraModeFixed),
                LocaleController.getString(R.string.AttachCameraModeFloating),
                LocaleController.getString(R.string.AttachCameraModeTab),
        };
    }

    /** The camera is not a tile of the gallery grid (moved out of it, or hidden). */
    public static boolean isCameraOutsideGrid() {
        return NaConfig.INSTANCE.getHideInstantCamera().Bool() || NaConfig.INSTANCE.getAttachHideCameraTile().Bool();
    }

    public static boolean isCameraFloating() {
        return getCameraMode() == CAMERA_MODE_FLOATING;
    }

    public static boolean isCameraTab() {
        return getCameraMode() == CAMERA_MODE_TAB;
    }

    // ---- hidden parts ----

    public static boolean isHidden(ConfigItem item) {
        return item != null && item.Bool();
    }

    public static ArrayList<ConfigCellTextCheck> getHideItems() {
        ArrayList<ConfigCellTextCheck> list = new ArrayList<>();
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideCameraTile(), null, LocaleController.getString(R.string.AttachHideCameraTile)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideShutter(), null, LocaleController.getString(R.string.AttachHideShutter)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideGallery(), null, LocaleController.getString(R.string.ChatGallery)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideFile(), null, LocaleController.getString(R.string.ChatDocument)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideWallet(), null, LocaleController.getString(R.string.WalletAttachMoney)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideMusic(), null, LocaleController.getString(R.string.AttachMusic)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHidePoll(), null, LocaleController.getString(R.string.Poll)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideContact(), null, LocaleController.getString(R.string.AttachContact)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideQuickReplies(), null, LocaleController.getString(R.string.AttachQuickReplies)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideTodo(), null, LocaleController.getString(R.string.Todo)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideSticker(), null, LocaleController.getString(R.string.ChatSticker)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideLink(), null, LocaleController.getString(R.string.ChatLink)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideEmoji(), null, LocaleController.getString(R.string.ChatEmoji)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideArticle(), null, LocaleController.getString(R.string.AttachArticle)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideLocation(), null, LocaleController.getString(R.string.ChatLocation)));
        return list;
    }

    // ---- r29: attachment menu tabs (order and switches, like Niagram's "Attachment Menu") ----

    public static final String KEY_FILE = "file";
    public static final String KEY_MONEY = "money";
    public static final String KEY_LOCATION = "location";
    public static final String KEY_ARTICLE = "article";
    public static final String KEY_POLL = "poll";
    public static final String KEY_CONTACT = "contact";
    public static final String KEY_MUSIC = "music";
    public static final String KEY_CHECKLIST = "checklist";
    public static final String KEY_REPLIES = "replies";
    public static final String KEY_BOTS = "bots";

    /** The tabs after Gallery (and the camera tab) in the order of a chat's attach menu on a fresh install. */
    private static final String[] DEFAULT_BUTTON_ORDER = {
            KEY_FILE, KEY_MONEY, KEY_LOCATION, KEY_ARTICLE, KEY_POLL, KEY_CONTACT, KEY_MUSIC, KEY_CHECKLIST, KEY_REPLIES, KEY_BOTS,
    };

    private static ConfigItem hideItem(String key) {
        NaConfig c = NaConfig.INSTANCE;
        switch (key) {
            case KEY_FILE: return c.getAttachHideFile();
            case KEY_MONEY: return c.getAttachHideWallet();
            case KEY_LOCATION: return c.getAttachHideLocation();
            case KEY_ARTICLE: return c.getAttachHideArticle();
            case KEY_POLL: return c.getAttachHidePoll();
            case KEY_CONTACT: return c.getAttachHideContact();
            case KEY_MUSIC: return c.getAttachHideMusic();
            case KEY_CHECKLIST: return c.getAttachHideTodo();
            case KEY_REPLIES: return c.getAttachHideQuickReplies();
            case KEY_BOTS: return c.getAttachHideBots();
            default: return null;
        }
    }

    private static int buttonIcon(String key) {
        switch (key) {
            case KEY_FILE: return R.drawable.nk_attach_file;
            case KEY_MONEY: return R.drawable.msg_gift_premium;
            case KEY_LOCATION: return R.drawable.msg_location;
            case KEY_ARTICLE: return R.drawable.msg_edit;
            case KEY_POLL: return R.drawable.dialog_media_poll_20;
            case KEY_CONTACT: return R.drawable.msg_contact;
            case KEY_MUSIC: return R.drawable.nk_attach_music;
            case KEY_CHECKLIST: return R.drawable.dialog_media_checklist_20;
            case KEY_REPLIES: return R.drawable.menu_reply;
            case KEY_BOTS: return R.drawable.msg_bot;
            default: return 0;
        }
    }

    private static int buttonLabel(String key) {
        switch (key) {
            case KEY_FILE: return R.string.ChatDocument;
            case KEY_MONEY: return R.string.WalletAttachMoney;
            case KEY_LOCATION: return R.string.ChatLocation;
            case KEY_ARTICLE: return R.string.AttachArticle;
            case KEY_POLL: return R.string.Poll;
            case KEY_CONTACT: return R.string.AttachContact;
            case KEY_MUSIC: return R.string.AttachMusic;
            case KEY_CHECKLIST: return R.string.Todo;
            case KEY_REPLIES: return R.string.AttachQuickReplies;
            case KEY_BOTS: return R.string.AttachMenuBots;
            default: return 0;
        }
    }

    /** Tab keys in the user's order; a key the saved order doesn't know goes to its stock place. */
    public static ArrayList<String> getButtonOrder() {
        ArrayList<String> all = new ArrayList<>(java.util.Arrays.asList(DEFAULT_BUTTON_ORDER));
        ArrayList<String> result = new ArrayList<>();
        String raw = NaConfig.INSTANCE.getAttachMenuOrder().String();
        if (raw != null && !raw.isEmpty() && !raw.startsWith("LOC_ERR")) {
            for (String t : raw.split(",")) {
                t = t.trim();
                if (all.contains(t) && !result.contains(t)) result.add(t);
            }
        }
        for (int i = 0; i < all.size(); i++) {
            String k = all.get(i);
            if (result.contains(k)) continue;
            int at = -1;
            for (int j = i + 1; j < all.size() && at < 0; j++) {
                at = result.indexOf(all.get(j));
            }
            if (at < 0) result.add(k);
            else result.add(at, k);
        }
        return result;
    }

    /** The page in N-Settings > Chat > Menu and Buttons: drag to reorder, switch to hide (same switches as Media and camera > Attach menu). */
    public static tw.nekomimi.nekogram.settings.ReorderMenuActivity.Spec buttonsSpec() {
        return new tw.nekomimi.nekogram.settings.ReorderMenuActivity.Spec() {
            @Override public CharSequence title() { return LocaleController.getString(R.string.AttachMenuOrder); }
            @Override public CharSequence description() { return LocaleController.getString(R.string.AttachMenuOrderInfo); }
            @Override public ArrayList<String> load() { return getButtonOrder(); }
            @Override public void save(java.util.List<String> entries) {
                StringBuilder sb = new StringBuilder();
                for (String k : entries) {
                    if (hideItem(k) == null) continue;
                    if (sb.length() > 0) sb.append(',');
                    sb.append(k);
                }
                NaConfig.INSTANCE.getAttachMenuOrder().setConfigString(sb.toString());
            }
            @Override public void reset() {
                NaConfig.INSTANCE.getAttachMenuOrder().setConfigString("");
                for (String k : DEFAULT_BUTTON_ORDER) {
                    ConfigItem item = hideItem(k);
                    if (item != null) item.setConfigBool(false);
                }
            }
            @Override public boolean supportsDividers() { return false; }
            @Override public int icon(String key) { return buttonIcon(key); }
            @Override public CharSequence label(String key) {
                int res = buttonLabel(key);
                return res != 0 ? LocaleController.getString(res) : key;
            }
            @Override public boolean isShown(String key) { return !isHidden(hideItem(key)); }
            @Override public void setShown(String key, boolean shown) {
                ConfigItem item = hideItem(key);
                if (item != null) item.setConfigBool(!shown);
            }
            @Override public boolean hasPreview() { return false; }
        };
    }

    // ---- minimized selection ----

    private static final float BADGE_SCALE = 0.62f;
    private static final float BADGE_HEIGHT = 23f;
    private static final float BADGE_OFFSET = 10f;

    /** Updates the counter on the paperclip with the number of media kept by a minimized attach menu. */
    public static void syncMinimizeBadge(ChatActivity chatActivity) {
        if (chatActivity == null) {
            return;
        }
        ChatActivityEnterView enterView = chatActivity.getChatActivityEnterView();
        if (enterView == null) {
            return;
        }
        ImageView button = enterView.getAttachButton();
        if (button == null) {
            return;
        }
        ChatAttachAlert alert = chatActivity.chatAttachAlert;
        int count = alert != null ? alert.getMinimizedCount() : 0;

        CounterView.CounterDrawable badge = enterView.minimizedAttachBadge;
        if (badge == null) {
            if (count == 0) {
                return;
            }
            badge = new CounterView.CounterDrawable(button, true, chatActivity.getResourceProvider());
            badge.gravity = Gravity.LEFT;
            badge.setSize(AndroidUtilities.dp(BADGE_HEIGHT), 0);
            enterView.minimizedAttachBadge = badge;
        }
        badge.setCount(count, true);
        button.invalidate();
    }

    public static void drawMinimizeBadge(ChatActivityEnterView enterView, View button, Canvas canvas) {
        CounterView.CounterDrawable badge = enterView.minimizedAttachBadge;
        if (badge == null) {
            return;
        }
        ChatActivity fragment = enterView.getParentFragment();
        ChatAttachAlert alert = fragment != null ? fragment.chatAttachAlert : null;
        int count = alert != null ? alert.getMinimizedCount() : 0;
        if (count == 0 && badge.countChangeProgress == 1f) {
            return;
        }
        badge.updateBackgroundRect();
        canvas.save();
        canvas.translate(button.getWidth() / 2f + AndroidUtilities.dp(BADGE_OFFSET), button.getHeight() / 2f - AndroidUtilities.dp(BADGE_OFFSET));
        canvas.scale(BADGE_SCALE, BADGE_SCALE);
        canvas.translate(-badge.rectF.centerX(), -badge.rectF.centerY());
        badge.draw(canvas);
        canvas.restore();
    }
}
