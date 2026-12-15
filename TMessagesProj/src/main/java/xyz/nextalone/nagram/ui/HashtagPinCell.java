package xyz.nextalone.nagram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CombinedDrawable;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Hashtags+: a hashtag pinned to the chat list. Laid out like a chat row (DialogCell metrics:
 * 56dp avatar at 11dp, text from 78dp, 70 / 76dp tall) with a Saved-Messages-style gradient avatar
 * carrying the stock hashtag icon, and the stock pinned icon on the end.
 */
public class HashtagPinCell extends FrameLayout {

    private final ImageView avatarView;
    private final TextView titleView;
    private final TextView subtitleView;
    private final ImageView pinView;
    private String hashtag;

    public HashtagPinCell(Context context) {
        super(context);
        avatarView = new ImageView(context);
        avatarView.setScaleType(ImageView.ScaleType.CENTER);
        addView(avatarView, LayoutHelper.createFrame(56, 56, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL, LocaleController.isRTL ? 0 : 11, 0, LocaleController.isRTL ? 11 : 0, 0));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        addView(titleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP, LocaleController.isRTL ? 40 : 78, 12, LocaleController.isRTL ? 78 : 40, 0));

        subtitleView = new TextView(context);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        subtitleView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        addView(subtitleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP, LocaleController.isRTL ? 16 : 78, 37, LocaleController.isRTL ? 78 : 16, 0));

        pinView = new ImageView(context);
        pinView.setScaleType(ImageView.ScaleType.CENTER);
        pinView.setImageResource(R.drawable.list_pin);
        addView(pinView, LayoutHelper.createFrame(24, 24, (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.TOP, LocaleController.isRTL ? 12 : 0, 12, LocaleController.isRTL ? 0 : 12, 0));

        updateColors();
    }

    public void updateColors() {
        GradientDrawable circle = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                Theme.getColor(Theme.key_avatar_backgroundSaved), Theme.getColor(Theme.key_avatar_background2Saved)
        });
        circle.setShape(GradientDrawable.OVAL);
        Drawable icon = getContext().getResources().getDrawable(R.drawable.menu_hashtag).mutate();
        icon.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_avatar_text), PorterDuff.Mode.SRC_IN));
        CombinedDrawable avatar = new CombinedDrawable(circle, icon);
        avatar.setIconSize(dp(30), dp(30));
        avatar.setCustomSize(dp(56), dp(56));
        avatarView.setImageDrawable(avatar);
        titleView.setTextColor(Theme.getColor(Theme.key_chats_name));
        subtitleView.setTextColor(Theme.getColor(Theme.key_chats_message));
        pinView.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_chats_pinnedIcon), PorterDuff.Mode.MULTIPLY));
        setBackground(Theme.getSelectorDrawable(false));
    }

    public void setHashtag(String hashtag) {
        this.hashtag = hashtag;
        titleView.setText(hashtag);
        subtitleView.setText(LocaleController.getString(R.string.HashtagsPlusRowSubtitle));
    }

    public String getHashtag() {
        return hashtag;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(SharedConfig.useThreeLinesLayout ? 76 : 70) + 1, MeasureSpec.EXACTLY));
    }
}
