package tw.nekomimi.nekogram.settings;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;

import java.util.ArrayList;

import tw.nekomimi.nekogram.BackButtonMenuRecent;
import tw.nekomimi.nekogram.helpers.RecentChatsPanels;
import xyz.nextalone.nagram.NaConfig;

/**
 * entinyGram "redesign recent chats" (0f816eb2): the four looks of the Recent chats menu entry as tappable previews,
 * or the history limit as one-tap choices, instead of a list dialog.
 */
@SuppressLint("ViewConstructor")
public class RecentChatsPickerCell extends LinearLayout {

    private static final int[] STYLE_TITLES = {
            R.string.RecentChatsStylePopup, R.string.RecentChatsStyleSidebar,
            R.string.RecentChatsStylePage, R.string.RecentChatsStyleStrip
    };

    private final boolean styles;
    private final ArrayList<Option> options = new ArrayList<>(4);
    private final TextView heading;

    public RecentChatsPickerCell(Context context, boolean styles) {
        super(context);
        this.styles = styles;
        setOrientation(VERTICAL);
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setLayoutDirection(LocaleController.isRTL ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(8), AndroidUtilities.dp(16), AndroidUtilities.dp(8));

        heading = new TextView(context);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        heading.setTypeface(AndroidUtilities.bold());
        heading.setPadding(AndroidUtilities.dp(4), 0, AndroidUtilities.dp(4), AndroidUtilities.dp(8));
        addView(heading);

        final int columns = styles ? 2 : 4;
        for (int row = 0; row < 4 / columns; row++) {
            LinearLayout line = new LinearLayout(context);
            line.setBaselineAligned(false);
            LayoutParams lineParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            if (row > 0) {
                lineParams.topMargin = AndroidUtilities.dp(8);
            }
            addView(line, lineParams);
            for (int column = 0; column < columns; column++) {
                final int index = row * columns + column;
                final Option option = new Option(context, styles ? index : -1);
                options.add(option);
                LayoutParams params = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
                if (column > 0) {
                    params.setMarginStart(AndroidUtilities.dp(styles ? 8 : 4));
                }
                line.addView(option, params);
                option.setOnClickListener(v -> {
                    if (option.isSelected()) {
                        return;
                    }
                    if (styles) {
                        NaConfig.INSTANCE.getRecentChatsStyle().setConfigInt(index);
                        RecentChatsPanels.styleChanged();
                    } else {
                        BackButtonMenuRecent.setHistoryLimit(BackButtonMenuRecent.HISTORY_LIMITS[index]);
                    }
                    bind(true);
                });
            }
        }
        bind(false);
    }

    public void bind(boolean animated) {
        heading.setText(LocaleController.getString(styles ? R.string.RecentChatsStyle : R.string.RecentChatsLimit));
        heading.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        final int selected;
        if (styles) {
            selected = NaConfig.INSTANCE.getRecentChatsStyle().Int();
        } else {
            int limit = BackButtonMenuRecent.getHistoryLimit();
            int found = -1;
            for (int i = 0; i < BackButtonMenuRecent.HISTORY_LIMITS.length; i++) {
                if (BackButtonMenuRecent.HISTORY_LIMITS[i] == limit) {
                    found = i;
                }
            }
            selected = found;
        }
        for (int i = 0; i < options.size(); i++) {
            Option option = options.get(i);
            String label = styles ? LocaleController.getString(STYLE_TITLES[i]) : String.valueOf(BackButtonMenuRecent.HISTORY_LIMITS[i]);
            option.setText(label);
            option.setContentDescription(heading.getText() + ", " + label);
            option.select(i == selected, animated);
        }
    }

    private static class Option extends TextView {
        private final Paint previewPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int style;
        private float progress;
        private ValueAnimator animator;

        Option(Context context, int style) {
            super(context);
            this.style = style;
            setGravity(Gravity.CENTER);
            setMinimumHeight(AndroidUtilities.dp(48));
            setTypeface(AndroidUtilities.bold());
            setTextSize(TypedValue.COMPLEX_UNIT_SP, style < 0 ? 15 : 13);
            setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(style < 0 ? 8 : 68), AndroidUtilities.dp(4), AndroidUtilities.dp(8));
            setFocusable(true);
        }

        void select(boolean checked, boolean animated) {
            setSelected(checked);
            setTextColor(Theme.getColor(checked ? Theme.key_windowBackgroundWhiteBlueText : Theme.key_windowBackgroundWhiteBlackText));
            final float target = checked ? 1f : 0f;
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
            if (animated && isAttachedToWindow() && progress != target) {
                animator = ValueAnimator.ofFloat(progress, target);
                animator.addUpdateListener(a -> {
                    progress = (float) a.getAnimatedValue();
                    invalidate();
                });
                animator.setDuration(220);
                animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
                animator.start();
            } else {
                progress = target;
            }
            invalidate();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
            progress = isSelected() ? 1f : 0f;
            super.onDetachedFromWindow();
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(RadioButton.class.getName());
            info.setCheckable(true);
            info.setChecked(isSelected());
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int surface = Theme.getColor(Theme.key_windowBackgroundWhite);
            final int ink = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            final int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText);
            final float p = Math.max(0f, Math.min(1f, progress));
            final float radius = AndroidUtilities.dp(14);
            previewPaint.setStyle(Paint.Style.FILL);
            previewPaint.setColor(ColorUtils.blendARGB(surface, ColorUtils.blendARGB(ink, accent, p),
                    isPressed() || isFocused() ? 0.2f : 0.055f + p * 0.065f));
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, previewPaint);
            if (p > 0f || isFocused()) {
                previewPaint.setStyle(Paint.Style.STROKE);
                previewPaint.setStrokeWidth(AndroidUtilities.dp(2));
                final float inset = previewPaint.getStrokeWidth() / 2f;
                previewPaint.setColor(Theme.multAlpha(accent, isFocused() ? 1f : p));
                canvas.drawRoundRect(inset, inset, getWidth() - inset, getHeight() - inset, radius, radius, previewPaint);
                previewPaint.setStyle(Paint.Style.FILL);
            }
            if (style >= 0) {
                canvas.save();
                canvas.translate(getWidth() / 2f, AndroidUtilities.dp(34));
                final float scale = Math.max(0f, Math.min((getWidth() - AndroidUtilities.dp(12)) / 96f, AndroidUtilities.dp(54) / 56f));
                final float zoom = scale * (0.93f + 0.07f * p);
                canvas.scale(zoom, zoom);
                canvas.translate(-48f, -28f);
                preview(canvas, style, surface, ColorUtils.blendARGB(surface, ink, 0.22f), accent);
                canvas.restore();
            }
            super.onDraw(canvas);
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        private void preview(Canvas c, int mode, int surface, int muted, int accent) {
            previewPaint.setColor(surface);
            c.drawRoundRect(0f, 0f, 96f, 56f, 7f, 7f, previewPaint);
            final boolean page = mode == RecentChatsPanels.STYLE_PAGE;
            final boolean strip = mode == RecentChatsPanels.STYLE_STRIP;
            previewPaint.setColor(page ? accent : muted);
            c.drawRoundRect(6f, 5f, 37f, 9f, 2f, 2f, previewPaint);
            for (int i = 0; i < (strip ? 2 : 3); i++) {
                final float y = (strip ? 34f : 19f) + 14f * i;
                previewPaint.setColor(page ? accent : muted);
                c.drawCircle(11f, y, 5f, previewPaint);
                previewPaint.setColor(muted);
                c.drawRoundRect(20f, y - 3f, 56f - i * 5f, y, 1.5f, 1.5f, previewPaint);
                c.drawRoundRect(20f, y + 2f, 74f - i * 6f, y + 4f, 1f, 1f, previewPaint);
            }
            previewPaint.setColor(accent);
            if (mode == RecentChatsPanels.STYLE_POPUP) {
                c.drawRoundRect(39f, 7f, 91f, 49f, 6f, 6f, previewPaint);
                previewPaint.setColor(surface);
                for (int i = 0; i < 3; i++) {
                    final float y = 16f + 12f * i;
                    c.drawCircle(48f, y, 4f, previewPaint);
                    c.drawRoundRect(56f, y - 1.5f, 84f, y + 1.5f, 1.5f, 1.5f, previewPaint);
                }
            } else if (mode == RecentChatsPanels.STYLE_SIDEBAR) {
                c.drawRoundRect(74f, 3f, 92f, 53f, 8f, 8f, previewPaint);
                previewPaint.setColor(surface);
                for (int i = 0; i < 3; i++) {
                    c.drawCircle(83f, 14f + i * 14f, 5f, previewPaint);
                }
            } else if (mode == RecentChatsPanels.STYLE_STRIP) {
                c.drawRoundRect(4f, 12f, 92f, 26f, 7f, 7f, previewPaint);
                previewPaint.setColor(surface);
                for (int i = 0; i < 6; i++) {
                    c.drawCircle(13f + i * 14f, 19f, 4.5f, previewPaint);
                }
            }
        }
    }
}
