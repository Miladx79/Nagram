package tw.nekomimi.nekogram.llm.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadioButton;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import tw.nekomimi.nekogram.llm.LlmKeyStore;
import tw.nekomimi.nekogram.llm.LlmQuotaStore;

/**
 * One API key of the key list: key icon, label, masked key, the last known quota line and the
 * radio of the active key. Laid out like the AI Chat role rows.
 */
@SuppressLint("ViewConstructor")
public class LlmKeyCell extends FrameLayout {

    private final ImageView iconView;
    private final TextView titleView;
    private final TextView subtitleView;
    private final TextView quotaView;
    private final RadioButton radioButton;
    private boolean needDivider;
    private boolean hasQuota;

    public LlmKeyCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        setWillNotDraw(false);

        iconView = new ImageView(context);
        iconView.setScaleType(ImageView.ScaleType.CENTER);
        iconView.setImageResource(R.drawable.msg_permissions);
        iconView.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider), PorterDuff.Mode.MULTIPLY));
        addView(iconView, LayoutHelper.createFrame(32, 32, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL,
                LocaleController.isRTL ? 0 : 18, 0, LocaleController.isRTL ? 18 : 0, 0));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        addView(texts, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL,
                LocaleController.isRTL ? 62 : 68, 0, LocaleController.isRTL ? 68 : 62, 0));

        titleView = makeText(context, 16, Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        texts.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        subtitleView = makeText(context, 13, Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider));
        texts.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

        quotaView = makeText(context, 12, Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4, resourcesProvider));
        texts.addView(quotaView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 3, 0, 0));

        radioButton = new RadioButton(context);
        radioButton.setSize(AndroidUtilities.dp(20));
        radioButton.setColor(Theme.getColor(Theme.key_radioBackground, resourcesProvider), Theme.getColor(Theme.key_radioBackgroundChecked, resourcesProvider));
        addView(radioButton, LayoutHelper.createFrame(48, 48, (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL,
                LocaleController.isRTL ? 8 : 0, 0, LocaleController.isRTL ? 0 : 8, 0));
    }

    private static TextView makeText(Context context, int sizeDp, int color) {
        TextView tv = new TextView(context);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp);
        tv.setTextColor(color);
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    public RadioButton getRadioButton() {
        return radioButton;
    }

    public void set(int provider, LlmKeyStore.Entry entry, boolean active, boolean divider) {
        needDivider = divider;
        titleView.setText(entry.label);
        subtitleView.setText(LlmKeyStore.mask(entry.key));
        String quota = LlmQuotaStore.formatLine(provider, entry.key);
        boolean showQuota = !TextUtils.isEmpty(quota);
        if (showQuota != hasQuota) {
            hasQuota = showQuota;
            requestLayout();
        }
        quotaView.setVisibility(showQuota ? View.VISIBLE : View.GONE);
        quotaView.setText(quota);
        radioButton.setChecked(active, true);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(hasQuota ? 76 : 62), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (needDivider) {
            float left = LocaleController.isRTL ? 0 : AndroidUtilities.dp(68);
            float right = LocaleController.isRTL ? getMeasuredWidth() - AndroidUtilities.dp(68) : getMeasuredWidth();
            canvas.drawLine(left, getMeasuredHeight() - 1, right, getMeasuredHeight() - 1, Theme.dividerPaint);
        }
    }

    /** Payload of a key row: provider, entry and whether it is the active key. */
    public static final class Row {
        public final int provider;
        public final LlmKeyStore.Entry entry;
        public final boolean active;
        public final String quota;

        public Row(int provider, LlmKeyStore.Entry entry, boolean active) {
            this.provider = provider;
            this.entry = entry;
            this.active = active;
            this.quota = LlmQuotaStore.formatLine(provider, entry.key);
        }
    }

    public static class Factory extends UItem.UItemFactory<LlmKeyCell> {
        static {
            setup(new Factory());
        }

        @Override
        public LlmKeyCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new LlmKeyCell(context, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            if (!(view instanceof LlmKeyCell) || !(item.object instanceof Row)) return;
            Row row = (Row) item.object;
            LlmKeyCell cell = (LlmKeyCell) view;
            cell.set(row.provider, row.entry, row.active, divider);
            cell.getRadioButton().setOnClickListener(item.clickCallback);
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            if (!(a.object instanceof Row) || !(b.object instanceof Row)) return false;
            Row x = (Row) a.object;
            Row y = (Row) b.object;
            return x.active == y.active
                    && TextUtils.equals(x.entry.id, y.entry.id)
                    && TextUtils.equals(x.entry.label, y.entry.label)
                    && TextUtils.equals(x.entry.key, y.entry.key)
                    && TextUtils.equals(x.quota, y.quota);
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            if (!(a.object instanceof Row) || !(b.object instanceof Row)) return false;
            return TextUtils.equals(((Row) a.object).entry.id, ((Row) b.object).entry.id);
        }

        public static UItem of(Row row, View.OnClickListener onRadioClick) {
            UItem item = UItem.ofFactory(Factory.class);
            item.object = row;
            item.checked = row.active;
            item.clickCallback = onRadioClick;
            return item;
        }
    }
}
