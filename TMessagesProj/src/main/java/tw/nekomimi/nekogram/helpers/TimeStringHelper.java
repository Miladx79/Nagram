package tw.nekomimi.nekogram.helpers;

import static org.telegram.messenger.LocaleController.getString;

import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;

import androidx.core.content.ContextCompat;

import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.ui.Components.ColoredImageSpan;

import java.util.Objects;

import xyz.nextalone.nagram.NaConfig;

public class TimeStringHelper {
    public static Drawable forwardsDrawable;
    public static Drawable channelDrawable;
    // --- AyuGram: deleted message mark
    public static Drawable deletedDrawable;
    public static SpannableStringBuilder deletedSpan;

    public static Drawable getForwardsDrawable() {
        if (forwardsDrawable == null) {
            forwardsDrawable = Objects.requireNonNull(ContextCompat.getDrawable(ApplicationLoader.applicationContext, R.drawable.forwards_solar)).mutate();
        }
        return forwardsDrawable;
    }

    public static Drawable getChannelDrawable() {
        if (channelDrawable == null) {
            channelDrawable = Objects.requireNonNull(ContextCompat.getDrawable(ApplicationLoader.applicationContext, R.drawable.menu_broadcast)).mutate();
        }
        return channelDrawable;
    }

    // Deleted mark (ported from Nagram XF): style 0 = text mark ("Nothing"), 1 = trash bin, 2 = cross,
    // 3 = eye crossed, 4 = this fork's original solar trash icon (kept as an extra choice).
    // -1 (XF default) follows the legacy UseDeletedIcon switch.
    public static final int DELETED_STYLE_CLASSIC = 4;
    public static final int[] DELETED_COLORS = {
            0xFFFF0000,
            0xFFDC2626,
            0xFFDB2777,
            0xFFC026D3,
            0xFF9333EA,
            0xFF4F46E5,
            0xFF2563EB
    };
    private static int cachedDeletedStyle = Integer.MIN_VALUE;
    private static int cachedDeletedColor = Integer.MIN_VALUE;
    private static boolean styleMigrated;

    /** One-time move from the fork's old pair (UseDeletedIcon + style 0..3, 0 = solar trash) to XF's single style. */
    private static void migrateStyle() {
        if (styleMigrated) {
            return;
        }
        styleMigrated = true;
        try {
            android.content.SharedPreferences prefs = xyz.nextalone.nagram.NaConfig.INSTANCE.getPreferences();
            if (prefs.getBoolean("DeletedIconStyleXFMigrated", false)) {
                migrateToTrashBinDefault(prefs);
                return;
            }
            if (prefs.contains(NaConfig.INSTANCE.getDeletedIconStyle().getKey()) || prefs.contains(NaConfig.INSTANCE.getUseDeletedIcon().getKey())) {
                int old = prefs.getInt(NaConfig.INSTANCE.getDeletedIconStyle().getKey(), 0);
                boolean useIcon = prefs.getBoolean(NaConfig.INSTANCE.getUseDeletedIcon().getKey(), true);
                int style;
                if (!useIcon) {
                    style = 0;
                } else if (old >= 1 && old <= 3) {
                    style = old;
                } else {
                    style = DELETED_STYLE_CLASSIC;
                }
                NaConfig.INSTANCE.getDeletedIconStyle().setConfigInt(style);
            }
            prefs.edit().putBoolean("DeletedIconStyleXFMigrated", true).apply();
            migrateToTrashBinDefault(prefs);
        } catch (Exception ignored) {
        }
    }

    /**
     * Trash Bin (style 1) is the default deleted mark. Installs from before this change kept either
     * the old default (0, text mark) or the value written by the XF migration above (4, classic icon);
     * the app never recorded whether those were picked by hand, so they move to Trash Bin once.
     * Cross and eye-crossed (2, 3) could only come from an explicit choice and are kept.
     */
    private static void migrateToTrashBinDefault(android.content.SharedPreferences prefs) {
        if (prefs.getBoolean("DeletedIconStyleTrashBinDefault", false)) {
            return;
        }
        String key = NaConfig.INSTANCE.getDeletedIconStyle().getKey();
        int current = prefs.contains(key) ? prefs.getInt(key, 1) : 1;
        if (current != 2 && current != 3 && current != 1) {
            NaConfig.INSTANCE.getDeletedIconStyle().setConfigInt(1);
        }
        prefs.edit().putBoolean("DeletedIconStyleTrashBinDefault", true).apply();
    }

    public static int getDeletedIconStyle() {
        migrateStyle();
        int style = NaConfig.INSTANCE.getDeletedIconStyle().Int();
        if (style >= 0 && style <= DELETED_STYLE_CLASSIC) {
            return style;
        }
        return NaConfig.INSTANCE.getUseDeletedIcon().Bool() ? 1 : 0;
    }

    public static boolean isDeletedIconEnabled() {
        return getDeletedIconStyle() != 0;
    }

    public static int getDeletedIconRes(int style, boolean preview) {
        switch (style) {
            case 1:
                return preview ? R.drawable.ayu_trash_bin_preview : R.drawable.ayu_trash_bin;
            case 2:
                return preview ? R.drawable.ayu_cross_preview : R.drawable.ayu_cross;
            case 3:
                return preview ? R.drawable.ayu_eye_crossed_preview : R.drawable.ayu_eye_crossed;
            case DELETED_STYLE_CLASSIC:
                return R.drawable.msg_delete_solar;
            default:
                return 0;
        }
    }

    public static int getDeletedColor(int colorId) {
        if (colorId <= 0 || colorId > DELETED_COLORS.length) {
            return 0;
        }
        return DELETED_COLORS[colorId - 1];
    }

    public static void invalidateDeletedStyle() {
        deletedDrawable = null;
        deletedSpan = null;
        cachedDeletedStyle = Integer.MIN_VALUE;
        cachedDeletedColor = Integer.MIN_VALUE;
    }

    private static Drawable createDeletedDrawable(boolean preview) {
        int resId = getDeletedIconRes(getDeletedIconStyle(), preview);
        if (resId == 0) {
            return null;
        }
        Drawable drawable = Objects.requireNonNull(ContextCompat.getDrawable(ApplicationLoader.applicationContext, resId)).mutate();
        int tint = getDeletedColor(NaConfig.INSTANCE.getDeletedIconColor().Int());
        if (tint == 0 && preview) {
            tint = Theme.getColor(Theme.key_chat_inTimeText);
        }
        if (tint != 0) {
            drawable.setColorFilter(new PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN));
        }
        return drawable;
    }

    /** The mark drawn in the settings row (tinted with the time color when no color is picked). */
    public static Drawable getDeletedPreviewDrawable() {
        return createDeletedDrawable(true);
    }

    /** Null when the style is "Nothing" (text mark). */
    public static SpannableStringBuilder getDeletedSpan() {
        int style = getDeletedIconStyle();
        int colorId = NaConfig.INSTANCE.getDeletedIconColor().Int();
        if (style != cachedDeletedStyle || colorId != cachedDeletedColor) {
            deletedDrawable = null;
            deletedSpan = null;
            cachedDeletedStyle = style;
            cachedDeletedColor = colorId;
        }
        if (style == 0) {
            return null;
        }
        if (deletedDrawable == null) {
            deletedDrawable = createDeletedDrawable(false);
        }
        if (deletedDrawable == null) {
            return null;
        }
        if (deletedSpan == null) {
            deletedSpan = new SpannableStringBuilder("\u200B");
            ColoredImageSpan span = new ColoredImageSpan(deletedDrawable);
            if (getDeletedColor(colorId) != 0) {
                span.recolorDrawable = false;
            }
            if (style == 3) {
                span.setTranslateX(AndroidUtilities.dp(-1));
            }
            deletedSpan.setSpan(span, 0, 1, 0);
        }
        return deletedSpan;
    }

    private static SpannableStringBuilder replyDeletedSpan;
    private static int replyDeletedColor;
    private static int replyDeletedStyle = Integer.MIN_VALUE;

    /** Nagram test21: red deleted mark put before the reply name when the quoted message is a saved deleted one. */
    public static SpannableStringBuilder getReplyDeletedSpan() {
        int style = getDeletedIconStyle();
        int color = Theme.getColor(Theme.key_text_RedRegular);
        if (replyDeletedSpan == null || replyDeletedColor != color || replyDeletedStyle != style) {
            int resId = getDeletedIconRes(style == 0 ? 1 : style, false);
            Drawable d = resId == 0 ? null : ContextCompat.getDrawable(ApplicationLoader.applicationContext, resId);
            if (d == null) {
                return null;
            }
            d = d.mutate();
            d.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            SpannableStringBuilder sb = new SpannableStringBuilder("\u200B");
            ColoredImageSpan span = new ColoredImageSpan(d);
            span.recolorDrawable = false;
            sb.setSpan(span, 0, 1, 0);
            replyDeletedSpan = sb;
            replyDeletedColor = color;
            replyDeletedStyle = style;
        }
        return replyDeletedSpan;
    }

    public static String getDeletedMarkText() {
        String deletedStr = NaConfig.INSTANCE.getCustomDeletedMark().String();
        return TextUtils.isEmpty(deletedStr) ? getString(R.string.DeletedMessage) : deletedStr;
    }
}
