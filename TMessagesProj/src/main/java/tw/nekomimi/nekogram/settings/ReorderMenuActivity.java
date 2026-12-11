package tw.nekomimi.nekogram.settings;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.CheckBoxSquare;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RLottieImageView;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.Switch;

import java.util.ArrayList;
import java.util.Collections;

import static org.telegram.messenger.AndroidUtilities.dp;

/**
 * Menu editor page, a copy of MenuOrderActivity / MenuOrderRow:
 * info text, an "Items" card with rows (drag handle, plain grey outline icon, title, switch),
 * "Add divider" in the same card where the menu supports dividers, then "Reset to default" in its own card.
 * Message-menu items that live in the quick icon bar carry "move back" button and are moved there
 * with a long press, like quick actions row.
 */
public class ReorderMenuActivity extends BaseFragment {

    public static final String GAP = "|";

    public interface Spec {
        CharSequence title();
        CharSequence description();
        ArrayList<String> load();
        void save(java.util.List<String> entries);
        void reset();
        boolean supportsDividers();
        int icon(String key);
        CharSequence label(String key);
        boolean isShown(String key);
        void setShown(String key, boolean shown);
        default boolean canCompact(String key) { return false; }
        default boolean isCompact(String key) { return false; }
        default void setCompact(String key, boolean compact) {}
        /** false = a plain switch page with the same cards (no drag, no dividers). */
        default boolean reorderable() { return true; }
        /** Live preview: 0 = popup menu, 1 = selection action bar, 2 = delete dialog with checkboxes. */
        default int previewStyle() { return 0; }
        /** Whether the item appears in the live preview (defaults to its switch). */
        default boolean previewVisible(String key) { return isShown(key); }
        /** Sort key of an item in the message menu's quick actions row (MessageMenuCompact.barOrder), ties keep the list order. */
        default int compactOrder(String key) { return 0; }
        /** false = the item has no switch (always shown, e.g. Delete in the selection bar); it can still be dragged. */
        default boolean canToggle(String key) { return true; }
        /** An app icon shown as is (not tinted) instead of icon(key). */
        default android.graphics.drawable.Drawable iconDrawable(String key) { return null; }
        /** false = no live preview card at the top. */
        default boolean hasPreview() { return true; }
    }

    private final Spec spec;

    public ReorderMenuActivity(Spec spec) {
        this.spec = spec;
    }

    private static final int TYPE_ITEM = 0;
    private static final int TYPE_BUTTON = 1;
    private static final int TYPE_SHADOW = 2;
    private static final int TYPE_INFO = 3;
    private static final int TYPE_HEADER = 4;
    private static final int TYPE_PREVIEW = 5;

    private static final int PREVIEW_MARGIN = 12;
    private static final int CARD_RADIUS = 18;

    /** MenuOrderRow main height. */
    private static final int ROW_HEIGHT_DP = 50;

    private final ArrayList<String> entries = new ArrayList<>();
    private RecyclerListView listView;
    private ListAdapter adapter;
    private ItemTouchHelper itemTouchHelper;

    // info, [live preview], header, entries..., [add divider], shadow, reset, shadow
    private int rInfo, rPreview, rHeader, rFirstEntry, rAddGap, rResetShadow, rReset, rEndShadow, rCount;

    private void updateRows() {
        int r = 0;
        rInfo = r++;
        rPreview = spec.hasPreview() && (spec.reorderable() || spec.previewStyle() != 0) ? r++ : -1;
        rHeader = r++;
        rFirstEntry = r;
        r += entries.size();
        rAddGap = spec.supportsDividers() ? r++ : -1;
        rResetShadow = r++;
        rReset = r++;
        rEndShadow = r++;
        rCount = r;
    }

    private static final Object PAYLOAD_DIVIDER = new Object();

    /** Row divider under the entry at index i (the last row has none unless "Add divider" follows it). */
    private boolean hasDivider(int i) {
        return i != entries.size() - 1 || rAddGap >= 0;
    }

    private int entryIndex(int position) {
        int i = position - rFirstEntry;
        return i >= 0 && i < entries.size() ? i : -1;
    }

    private void loadEntries() {
        entries.clear();
        entries.addAll(spec.load());
        updateRows();
    }

    private void save() {
        spec.save(entries);
    }

    private int accent() {
        return Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader);
    }

    /** Rebuilds the live preview from the current order and switches. */
    private void refreshPreview() {
        if (listView == null || rPreview < 0) return;
        for (int i = 0; i < listView.getChildCount(); i++) {
            View child = listView.getChildAt(i);
            if (child instanceof PreviewCell) {
                ((PreviewCell) child).rebuild();
                return;
            }
        }
        if (adapter != null) adapter.notifyItemChanged(rPreview);
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public boolean onFragmentCreate() {
        loadEntries();
        return super.onFragmentCreate();
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(spec.title());
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout frameLayout = new FrameLayout(context);
        fragmentView = frameLayout;

        listView = new RecyclerListView(context);
        listView.setSectionsDrawBackground(true);
        listView.setSections();
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setVerticalScrollBarEnabled(false);
        listView.setClipToPadding(false);
        // UniversalRecyclerView's animator: the section cards are redrawn on every animation frame, so they follow the rows while dragging
        DefaultItemAnimator itemAnimator = new DefaultItemAnimator() {
            @Override
            protected void onMoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onMoveAnimationUpdate(holder);
                listView.invalidate();
            }

            @Override
            protected void onRemoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onRemoveAnimationUpdate(holder);
                listView.invalidate();
            }

            @Override
            protected void onAddAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onAddAnimationUpdate(holder);
                listView.invalidate();
            }

            @Override
            protected void onChangeAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onChangeAnimationUpdate(holder);
                listView.invalidate();
            }
        };
        itemAnimator.setSupportsChangeAnimations(false);
        itemAnimator.setDelayAnimations(false);
        itemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        itemAnimator.setDurations(350);
        listView.setItemAnimator(itemAnimator);
        adapter = new ListAdapter(context);
        listView.setAdapter(adapter);
        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        itemTouchHelper = new ItemTouchHelper(new TouchHelperCallback());
        itemTouchHelper.attachToRecyclerView(listView);

        listView.setOnItemClickListener((view, position, x, y) -> {
            int idx = entryIndex(position);
            if (idx >= 0) {
                String entry = entries.get(idx);
                MenuOrderRow row = (MenuOrderRow) view;
                if (row.isInActionButton(x)) {
                    return;
                }
                if (GAP.equals(entry)) {
                    // turning a divider off removes it right away, "Add divider" brings one back
                    row.setChecked(false);
                    listView.postDelayed(() -> removeGapAt(row), 180);
                    return;
                }
                if (!spec.canToggle(entry)) {
                    return;
                }
                boolean now = !spec.isShown(entry);
                spec.setShown(entry, now);
                row.setChecked(spec.isShown(entry));
                row.bindSubtitle(entry);
                refreshPreview();
            } else if (position == rAddGap) {
                // appended after the last row, like drawer menu dividers
                entries.add(GAP);
                save();
                updateRows();
                int at = rFirstEntry + entries.size() - 1;
                adapter.notifyItemInserted(at);
                if (at > rFirstEntry) adapter.notifyItemChanged(at - 1);
                refreshPreview();
                listView.smoothScrollToPosition(Math.min(rCount - 1, at + 1));
            } else if (position == rReset) {
                // resets right away (no confirmation)
                spec.reset();
                loadEntries();
                adapter.notifyDataSetChanged();
            }
        });
        listView.setOnItemLongClickListener((view, position) -> {
            int idx = entryIndex(position);
            if (idx < 0) return false;
            String entry = entries.get(idx);
            if (GAP.equals(entry) || !spec.canCompact(entry) || spec.isCompact(entry) || !spec.isShown(entry)) {
                return false;
            }
            // message menu: long press > "Move to quick actions row"
            ItemOptions.makeOptions(this, view)
                    .setLongPressSelectionEnabled(false)
                    .add(R.drawable.msg_go_down, LocaleController.getString(R.string.MenuMoveToQuickRow), () -> {
                        spec.setCompact(entry, true);
                        adapter.notifyItemChanged(position);
                        refreshPreview();
                    })
                    .show();
            return true;
        });
        return fragmentView;
    }

    private void removeGapAt(MenuOrderRow row) {
        if (row.holder == null) return;
        int pos = row.holder.getAdapterPosition();
        int idx = entryIndex(pos);
        if (idx < 0 || !GAP.equals(entries.get(idx))) return;
        entries.remove(idx);
        save();
        updateRows();
        adapter.notifyItemRemoved(pos);
        if (pos - 1 >= rFirstEntry) adapter.notifyItemChanged(pos - 1);
        refreshPreview();
    }

    /** Live miniature of the menu as it will open, built from the current order. */
    private class PreviewCell extends FrameLayout {
        private final LinearLayout popup;
        private final LinearLayout iconBar;
        private final LinearLayout rows;
        private final View quickGap;
        private final LinearLayout quickGrid;
        private final TextView label;

        PreviewCell(Context context) {
            super(context);
            int a = accent();
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                    ColorUtils.setAlphaComponent(a, 0x40), ColorUtils.setAlphaComponent(a, 0x12)});
            bg.setCornerRadius(dp(CARD_RADIUS + 4));
            setBackground(bg);

            label = new TextView(context);
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            label.setTypeface(AndroidUtilities.bold());
            label.setTextColor(a);
            label.setText(LocaleController.getString(R.string.ReorderPreview));
            label.setCompoundDrawablePadding(dp(6));
            addView(label, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                    (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP, 18, 14, 18, 0));

            popup = new LinearLayout(context);
            popup.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable pbg = new GradientDrawable();
            pbg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            pbg.setCornerRadius(dp(14));
            popup.setBackground(pbg);
            popup.setElevation(dp(6));
            popup.setPadding(0, dp(6), 0, dp(6));
            addView(popup, LayoutHelper.createFrame(230, LayoutHelper.WRAP_CONTENT,
                    (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.TOP, 18, 42, 18, 18));

            iconBar = new LinearLayout(context);
            iconBar.setOrientation(LinearLayout.HORIZONTAL);
            iconBar.setGravity(Gravity.CENTER);
            popup.addView(iconBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40));

            rows = new LinearLayout(context);
            rows.setOrientation(LinearLayout.VERTICAL);
            popup.addView(rows, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            // message menu quick actions row: like ChatActivity, under the text items after an 8dp GapView
            quickGap = new View(context);
            quickGap.setBackgroundColor(Theme.getColor(Theme.key_actionBarDefaultSubmenuSeparator));
            popup.addView(quickGap, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8));
            quickGrid = new LinearLayout(context);
            quickGrid.setOrientation(LinearLayout.VERTICAL);
            popup.addView(quickGrid, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            rebuild();
        }

        private void setPopupWidth(int widthDp) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) popup.getLayoutParams();
            if (lp == null) return;
            int w = widthDp < 0 ? LayoutHelper.MATCH_PARENT : dp(widthDp);
            if (lp.width != w) {
                lp.width = w;
                popup.setLayoutParams(lp);
            }
        }

        /** The bar that shows on top of a chat when a message is selected. */
        private void rebuildActionBar(Context context) {
            setPopupWidth(-1);
            popup.setPadding(0, 0, 0, 0);
            rows.setVisibility(GONE);
            quickGap.setVisibility(GONE);
            quickGrid.setVisibility(GONE);
            iconBar.setVisibility(VISIBLE);
            iconBar.setGravity(Gravity.CENTER_VERTICAL);
            iconBar.setPadding(dp(4), 0, dp(4), 0);
            ViewGroup.LayoutParams barLp = iconBar.getLayoutParams();
            if (barLp != null && barLp.height != dp(52)) { barLp.height = dp(52); iconBar.setLayoutParams(barLp); }
            int iconColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon);
            ImageView close = new ImageView(context);
            close.setScaleType(ImageView.ScaleType.CENTER);
            close.setImageResource(R.drawable.msg_close);
            close.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.MULTIPLY));
            iconBar.addView(close, LayoutHelper.createLinear(44, 44));
            TextView count = new TextView(context);
            count.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
            count.setTypeface(AndroidUtilities.bold());
            count.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            count.setText("1");
            count.setGravity(Gravity.CENTER_VERTICAL);
            iconBar.addView(count, LayoutHelper.createLinear(0, 44, 1f, 8, 0, 0, 0));
            for (String e : entries) {
                if (GAP.equals(e) || !spec.previewVisible(e)) continue;
                ImageView iv = new ImageView(context);
                iv.setScaleType(ImageView.ScaleType.CENTER);
                int res = spec.icon(e);
                if (res != 0) iv.setImageResource(res);
                iv.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.MULTIPLY));
                iconBar.addView(iv, LayoutHelper.createLinear(42, 44));
            }
            ImageView more = new ImageView(context);
            more.setScaleType(ImageView.ScaleType.CENTER);
            more.setImageResource(R.drawable.ic_ab_other);
            more.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.MULTIPLY));
            iconBar.addView(more, LayoutHelper.createLinear(40, 44));
        }

        /** The "Delete message" dialog, with each option's default tick. */
        private void rebuildDeleteDialog(Context context) {
            setPopupWidth(260);
            popup.setPadding(0, dp(14), 0, dp(10));
            iconBar.setVisibility(GONE);
            quickGap.setVisibility(GONE);
            quickGrid.setVisibility(GONE);
            rows.setVisibility(VISIBLE);
            int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            TextView title = new TextView(context);
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            title.setTypeface(AndroidUtilities.bold());
            title.setTextColor(textColor);
            title.setText(LocaleController.getString(R.string.DeleteSingleMessagesTitle));
            title.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            rows.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 18, 0, 18, 8));
            for (String e : entries) {
                if (GAP.equals(e)) continue;
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), 0, dp(16), 0);
                CheckBoxSquare box = new CheckBoxSquare(context, true);
                box.setChecked(spec.previewVisible(e), false);
                TextView tv = new TextView(context);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                tv.setTextColor(textColor);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setText(spec.label(e));
                if (LocaleController.isRTL) {
                    tv.setGravity(Gravity.RIGHT);
                    row.addView(tv, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 0, 0, 12, 0));
                    row.addView(box, LayoutHelper.createLinear(18, 18));
                } else {
                    row.addView(box, LayoutHelper.createLinear(18, 18));
                    row.addView(tv, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 12, 0, 0, 0));
                }
                rows.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 34));
            }
            LinearLayout buttons = new LinearLayout(context);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            buttons.setGravity((LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL);
            TextView cancel = new TextView(context);
            cancel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            cancel.setTypeface(AndroidUtilities.bold());
            cancel.setTextColor(accent());
            cancel.setText(LocaleController.getString(R.string.Cancel));
            TextView del = new TextView(context);
            del.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            del.setTypeface(AndroidUtilities.bold());
            del.setTextColor(Theme.getColor(Theme.key_text_RedBold));
            del.setText(LocaleController.getString(R.string.Delete));
            buttons.addView(cancel, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 18, 0));
            buttons.addView(del, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
            rows.addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 18, 8, 18, 0));
        }

        void rebuild() {
            Context context = getContext();
            iconBar.removeAllViews();
            rows.removeAllViews();
            int style = spec.previewStyle();
            if (style == 1) {
                rebuildActionBar(context);
                return;
            } else if (style == 2) {
                rebuildDeleteDialog(context);
                return;
            }
            int iconColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon);
            int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            int shown = 0;
            boolean lastWasGap = true;
            iconBar.setVisibility(GONE);
            rows.setVisibility(VISIBLE);
            quickGrid.removeAllViews();
            ArrayList<String> compact = new ArrayList<>();
            for (String e : entries) {
                if (GAP.equals(e) || !spec.isShown(e) || !spec.canCompact(e) || !spec.isCompact(e)) continue;
                compact.add(e);
            }
            // ChatActivity sorts the bar by MessageMenuCompact.barOrder, ties keep the menu order
            ArrayList<String> menuOrder = new ArrayList<>(entries);
            Collections.sort(compact, (k1, k2) -> {
                int c = Integer.compare(spec.compactOrder(k1), spec.compactOrder(k2));
                return c != 0 ? c : Integer.compare(menuOrder.indexOf(k1), menuOrder.indexOf(k2));
            });
            int more = 0;
            for (String e : entries) {
                if (GAP.equals(e)) {
                    if (!lastWasGap && shown < 7) {
                        View gap = new View(context);
                        gap.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
                        rows.addView(gap, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 6, 0, 3, 0, 3));
                        lastWasGap = true;
                    }
                    continue;
                }
                if (!spec.isShown(e)) continue;
                if (spec.canCompact(e) && spec.isCompact(e)) continue;
                if (shown >= 7) {
                    more++;
                    continue;
                }
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), 0, dp(14), 0);
                ImageView iv = new ImageView(context);
                iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                int res = spec.icon(e);
                if (res != 0) iv.setImageResource(res);
                iv.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.MULTIPLY));
                TextView tv = new TextView(context);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                tv.setTextColor(textColor);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setText(spec.label(e));
                if (LocaleController.isRTL) {
                    row.addView(tv, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 0, 0, 12, 0));
                    row.addView(iv, LayoutHelper.createLinear(20, 20));
                    tv.setGravity(Gravity.RIGHT);
                } else {
                    row.addView(iv, LayoutHelper.createLinear(20, 20));
                    row.addView(tv, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 12, 0, 0, 0));
                }
                rows.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36));
                shown++;
                lastWasGap = false;
            }
            if (more > 0) {
                TextView tv = new TextView(context);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
                tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
                tv.setGravity(Gravity.CENTER);
                tv.setText("+" + more);
                rows.addView(tv, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 24));
            }
            boolean hasText = rows.getChildCount() > 0;
            rows.setVisibility(hasText ? VISIBLE : GONE);
            quickGap.setVisibility(!compact.isEmpty() && hasText ? VISIBLE : GONE);
            quickGrid.setVisibility(compact.isEmpty() ? GONE : VISIBLE);
            if (!compact.isEmpty()) {
                // GridLayout of ChatActivity: pickCols (n <= 4 ? n : 4) equal columns, 44dp cells, icon with 10dp padding;
                // a shorter last row keeps the column width (the app is LTR-only, so is the grid)
                int cols = Math.min(4, compact.size());
                LinearLayout line = null;
                for (int i = 0; i < compact.size(); i++) {
                    if (i % cols == 0) {
                        line = new LinearLayout(context);
                        line.setOrientation(LinearLayout.HORIZONTAL);
                        quickGrid.addView(line, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44));
                    }
                    ImageView iv = new ImageView(context);
                    iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                    iv.setPadding(dp(10), dp(10), dp(10), dp(10));
                    int res = spec.icon(compact.get(i));
                    if (res != 0) iv.setImageResource(res);
                    iv.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.MULTIPLY));
                    line.addView(iv, LayoutHelper.createLinear(0, 44, 1f));
                }
                int rest = compact.size() % cols;
                if (rest != 0 && line != null) {
                    for (int i = rest; i < cols; i++) {
                        line.addView(new View(context), LayoutHelper.createLinear(0, 44, 1f));
                    }
                }
            }
        }
    }


    // ---------------------------------------------------------------- row

    private class MenuOrderRow extends FrameLayout {
        final ImageView handle;
        final RLottieImageView icon;
        final TextView text;
        final TextView subtitle;
        final Switch switchView;
        final ImageView moveBackButton;
        RecyclerView.ViewHolder holder;
        boolean needDivider;

        @SuppressLint("ClickableViewAccessibility")
        MenuOrderRow(Context context) {
            super(context);
            setWillNotDraw(false);
            final boolean rtl = LocaleController.isRTL;
            final boolean reorder = spec.reorderable();

            handle = new ImageView(context);
            handle.setScaleType(ImageView.ScaleType.CENTER);
            handle.setImageResource(R.drawable.list_reorder);
            handle.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_stickers_menu), PorterDuff.Mode.MULTIPLY));
            handle.setContentDescription(LocaleController.getString(R.string.FilterReorder));
            handle.setClickable(true);
            handle.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && holder != null) {
                    itemTouchHelper.startDrag(holder);
                }
                return false;
            });
            handle.setVisibility(reorder ? VISIBLE : GONE);
            addView(handle, LayoutHelper.createFrame(48, 48, (rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL, 4, 0, 4, 0));

            // without a handle the icon/text take TextCell's places (21dp / 71dp)
            final int iconStart = reorder ? 60 : 21;
            final int textStart = reorder ? 96 : 71;

            icon = new RLottieImageView(context);
            icon.setScaleType(ImageView.ScaleType.CENTER);
            icon.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY));
            addView(icon, LayoutHelper.createFrame(24, 24, (rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL, iconStart, 0, iconStart, 0));

            LinearLayout textBlock = new LinearLayout(context);
            textBlock.setOrientation(LinearLayout.VERTICAL);
            textBlock.setGravity(rtl ? Gravity.RIGHT : Gravity.LEFT);
            text = new TextView(context);
            text.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            text.setSingleLine(true);
            text.setEllipsize(TextUtils.TruncateAt.END);
            text.setGravity(rtl ? Gravity.RIGHT : Gravity.LEFT);
            subtitle = new TextView(context);
            subtitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            subtitle.setSingleLine(true);
            subtitle.setEllipsize(TextUtils.TruncateAt.END);
            subtitle.setGravity(rtl ? Gravity.RIGHT : Gravity.LEFT);
            subtitle.setVisibility(GONE);
            textBlock.addView(text, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            textBlock.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            addView(textBlock, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                    (rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL,
                    rtl ? 116 : textStart, 0, rtl ? textStart : 116, 0));

            switchView = new Switch(context);
            switchView.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
            // 24dp height prevents MD3 switch track from clipping
            addView(switchView, LayoutHelper.createFrame(37, 24, (rtl ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL, 22, 0, 22, 0));

            moveBackButton = new ImageView(context);
            moveBackButton.setScaleType(ImageView.ScaleType.CENTER);
            moveBackButton.setImageResource(R.drawable.msg_go_up);
            moveBackButton.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY));
            moveBackButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
            moveBackButton.setContentDescription(LocaleController.getString(R.string.MenuMoveFromQuickRow));
            moveBackButton.setVisibility(GONE);
            addView(moveBackButton, LayoutHelper.createFrame(36, 36, (rtl ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL, 16, 0, 16, 0));
        }

        void bind(String entry, boolean divider) {
            needDivider = divider;
            if (GAP.equals(entry)) {
                // divider slot: msg_list + "Divider" + switch (on)
                icon.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY));
                icon.setImageResource(R.drawable.msg_list);
                text.setText(LocaleController.getString(R.string.DialogsMenuGap));
                subtitle.setVisibility(GONE);
                setMoveBack(null);
                switchView.setVisibility(VISIBLE);
                switchView.setChecked(true, false);
            } else {
                int res = spec.icon(entry);
                android.graphics.drawable.Drawable appIcon = res == 0 ? spec.iconDrawable(entry) : null;
                if (appIcon != null) {
                    // Nagram: draw other apps' icons at menu icon size (they were cut off) and without color
                    int size = AndroidUtilities.dp(24);
                    android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas c = new android.graphics.Canvas(bmp);
                    appIcon.setBounds(0, 0, size, size);
                    appIcon.draw(c);
                    android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
                    cm.setSaturation(0f);
                    icon.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
                    icon.setImageBitmap(bmp);
                } else {
                    icon.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY));
                    if (res != 0) {
                        icon.setImageResource(res);
                    } else {
                        icon.setImageDrawable(null);
                    }
                }
                text.setText(spec.label(entry));
                switchView.setVisibility(spec.canToggle(entry) ? VISIBLE : GONE);
                switchView.setChecked(spec.isShown(entry), false);
                bindSubtitle(entry);
            }
            invalidate();
        }

        /** "Quick actions row" (+ move back button) or the "Hidden" hint of a switched-off item on reorder pages. */
        void bindSubtitle(String entry) {
            if (spec.canCompact(entry) && spec.isCompact(entry) && spec.isShown(entry)) {
                subtitle.setText(LocaleController.getString(R.string.MenuInQuickRow));
                subtitle.setVisibility(VISIBLE);
                setMoveBack(() -> {
                    spec.setCompact(entry, false);
                    if (holder != null && holder.getAdapterPosition() != RecyclerView.NO_POSITION) {
                        adapter.notifyItemChanged(holder.getAdapterPosition());
                    }
                    refreshPreview();
                });
            } else if (spec.reorderable() && !spec.isShown(entry)) {
                subtitle.setText(LocaleController.getString(R.string.ReorderHiddenHint));
                subtitle.setVisibility(VISIBLE);
                setMoveBack(null);
            } else {
                subtitle.setVisibility(GONE);
                setMoveBack(null);
            }
        }

        void setChecked(boolean checked) {
            switchView.setChecked(checked, isAttachedToWindow());
        }

        /** setActionButton: the button sits where the switch was, the switch moves 44dp inwards. */
        void setMoveBack(Runnable onClick) {
            if (onClick == null) {
                moveBackButton.setVisibility(GONE);
                moveBackButton.setOnClickListener(null);
                moveBackButton.setClickable(false);
                switchView.setTranslationX(0);
            } else {
                moveBackButton.setVisibility(VISIBLE);
                moveBackButton.setOnClickListener(v -> onClick.run());
                switchView.setTranslationX(AndroidUtilities.dpf2(LocaleController.isRTL ? 44f : -44f));
            }
        }

        boolean isInActionButton(float x) {
            return moveBackButton.getVisibility() == VISIBLE && x >= moveBackButton.getLeft() && x <= moveBackButton.getRight();
        }

        @Override
        protected void onDraw(@NonNull android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            if (needDivider && Theme.dividerPaint != null) {
                final int start = dp(spec.reorderable() ? 96 : 71);
                if (LocaleController.isRTL) {
                    canvas.drawLine(0, getMeasuredHeight() - 1, getMeasuredWidth() - start, getMeasuredHeight() - 1, Theme.dividerPaint);
                } else {
                    canvas.drawLine(start, getMeasuredHeight() - 1, getMeasuredWidth(), getMeasuredHeight() - 1, Theme.dividerPaint);
                }
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(ROW_HEIGHT_DP), MeasureSpec.EXACTLY));
        }
    }

    // ---------------------------------------------------------------- adapter

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        ListAdapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return rCount;
        }

        @Override
        public int getItemViewType(int position) {
            if (position == rInfo) return TYPE_INFO;
            if (position == rPreview) return TYPE_PREVIEW;
            if (position == rHeader) return TYPE_HEADER;
            if (entryIndex(position) >= 0) return TYPE_ITEM;
            if (position == rAddGap || position == rReset) return TYPE_BUTTON;
            return TYPE_SHADOW;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int type = holder.getItemViewType();
            return type == TYPE_ITEM || type == TYPE_BUTTON;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case TYPE_ITEM:
                    view = new MenuOrderRow(context);
                    break;
                case TYPE_BUTTON:
                    view = new TextCell(context);
                    break;
                case TYPE_HEADER:
                    view = new HeaderCell(context);
                    break;
                case TYPE_INFO:
                    view = new TextInfoPrivacyCell(context);
                    break;
                case TYPE_PREVIEW: {
                    // its own tinted card, outside the white section cards
                    view = new PreviewCell(context);
                    view.setTag(RecyclerListView.TAG_NOT_SECTION);
                    RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT);
                    lp.leftMargin = lp.rightMargin = dp(PREVIEW_MARGIN);
                    lp.topMargin = dp(2);
                    lp.bottomMargin = dp(16);
                    view.setLayoutParams(lp);
                    return new RecyclerListView.Holder(view);
                }
                default:
                    view = new ShadowSectionCell(context);
                    break;
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            RecyclerListView.Holder holder = new RecyclerListView.Holder(view);
            if (view instanceof MenuOrderRow) {
                ((MenuOrderRow) view).holder = holder;
            }
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, @NonNull java.util.List payloads) {
            if (!payloads.isEmpty() && holder.getItemViewType() == TYPE_ITEM) {
                boolean onlyDivider = true;
                for (Object p : payloads) {
                    if (p != PAYLOAD_DIVIDER) {
                        onlyDivider = false;
                        break;
                    }
                }
                int idx = entryIndex(position);
                if (onlyDivider && idx >= 0) {
                    MenuOrderRow row = (MenuOrderRow) holder.itemView;
                    row.needDivider = hasDivider(idx);
                    row.invalidate();
                    return;
                }
            }
            super.onBindViewHolder(holder, position, payloads);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            int type = holder.getItemViewType();
            if (type == TYPE_ITEM) {
                MenuOrderRow row = (MenuOrderRow) holder.itemView;
                row.holder = holder;
                int idx = entryIndex(position);
                row.bind(entries.get(idx), hasDivider(idx));
            } else if (type == TYPE_INFO) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                CharSequence info = spec.description();
                if (TextUtils.isEmpty(info)) {
                    cell.setText(null);
                    cell.setFixedSize(12);
                } else {
                    cell.setFixedSize(0);
                    cell.setText(info);
                }
            } else if (type == TYPE_PREVIEW) {
                ((PreviewCell) holder.itemView).rebuild();
            } else if (type == TYPE_HEADER) {
                ((HeaderCell) holder.itemView).setText(spec.reorderable() ? LocaleController.getString(R.string.ReorderItems) : spec.title());
            } else if (type == TYPE_BUTTON) {
                TextCell cell = (TextCell) holder.itemView;
                cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                if (position == rAddGap) {
                    cell.setTextAndIcon(LocaleController.getString(R.string.DialogsMenuAddGap), R.drawable.msg_add, false);
                } else {
                    cell.setTextAndIcon(LocaleController.getString(R.string.ReorderResetDefault), R.drawable.msg_reset, false);
                }
            }
        }
    }

    // ---------------------------------------------------------------- drag (handle only, like )

    private class TouchHelperCallback extends ItemTouchHelper.Callback {
        @Override
        public boolean isLongPressDragEnabled() {
            return false;
        }

        @Override
        public boolean isItemViewSwipeEnabled() {
            return false;
        }

        @Override
        public int getMovementFlags(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
            if (viewHolder.getItemViewType() != TYPE_ITEM || !spec.reorderable()) {
                return makeMovementFlags(0, 0);
            }
            return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
        }

        @Override
        public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder source, @NonNull RecyclerView.ViewHolder target) {
            if (source.getItemViewType() != TYPE_ITEM || target.getItemViewType() != TYPE_ITEM) {
                return false;
            }
            int fromPos = source.getAdapterPosition();
            int toPos = target.getAdapterPosition();
            int from = entryIndex(fromPos);
            int to = entryIndex(toPos);
            if (from < 0 || to < 0 || from == to) {
                return false;
            }
            // UniversalAdapter.swapElements (the adapter MenuOrderActivity drags in): notifyItemMoved has
            // MOVE semantics, and ItemTouchHelper.chooseDropTarget can return a non-adjacent target (fast drags,
            // auto-scroll), so a swap would desync the list from RecyclerView -> duplicated / overlapping rows.
            boolean fromHadDivider = hasDivider(from);
            boolean toHadDivider = hasDivider(to);
            entries.add(to, entries.remove(from));
            adapter.notifyItemMoved(fromPos, toPos);
            if (hasDivider(to) != fromHadDivider) {
                adapter.notifyItemChanged(toPos, PAYLOAD_DIVIDER);
            }
            if (hasDivider(from) != toHadDivider) {
                adapter.notifyItemChanged(fromPos, PAYLOAD_DIVIDER);
            }
            return true;
        }

        @Override
        public void onMoved(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, int fromPos,
                            @NonNull RecyclerView.ViewHolder target, int toPos, int x, int y) {
            // UniversalRecyclerView does nothing here. The default calls LinearLayoutManager.prepareForDrop,
            // whose scrollToPositionWithOffset counts the list's top padding twice (the edge-to-edge glass action bar
            // padding), so every swap scrolled the whole page by that padding -> the page jumped up/down while dragging.
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
        }

        @Override
        public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
            if (viewHolder != null) {
                listView.hideSelector(false);
            }
            if (actionState != ItemTouchHelper.ACTION_STATE_IDLE && viewHolder != null) {
                listView.cancelClickRunnables(false);
                viewHolder.itemView.setPressed(true);
                // the dragged row needs its own white background while it floats over the card
                viewHolder.itemView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            }
            super.onSelectedChanged(viewHolder, actionState);
        }

        @Override
        public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
            super.clearView(recyclerView, viewHolder);
            viewHolder.itemView.setPressed(false);
            viewHolder.itemView.setBackground(null);
            save();
            listView.post(() -> {
                adapter.notifyItemRangeChanged(rFirstEntry, entries.size());
                refreshPreview();
            });
        }
    }
}
