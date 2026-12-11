package tw.nekomimi.nekogram.settings;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.EmptyCell;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.NotificationsCheckCell;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextCheckCell2;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BlurredRecyclerView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UndoView;

import java.util.ArrayList;
import java.util.Locale;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellAutoTextCheck;
import tw.nekomimi.nekogram.config.cell.ConfigCellCheckBox;
import tw.nekomimi.nekogram.config.cell.ConfigCellCustom;
import tw.nekomimi.nekogram.config.cell.ConfigCellSelectBox;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck2;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheckIcon;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextDetail;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextInput;
import tw.nekomimi.nekogram.config.cell.WithBindConfig;
import tw.nekomimi.nekogram.config.cell.WithKey;
import tw.nekomimi.nekogram.config.cell.WithOnClick;

/**
 * The settings page base of Nagram XF (BaseNekoXSettingsActivity there), kept as its own class so
 * the AyuMoments pages ported from XF stay close to the original. It extends this fork's
 * {@link BaseNekoXSettingsActivity}, so settings search and settings links work with these pages too.
 * Pages keep their own {@code cellGroup} and {@code listAdapter} and hand them out through
 * {@link #getCellGroup()} and {@link #getListAdapter()}.
 */
public class BaseNekoXfSettingsActivity extends BaseNekoXSettingsActivity {

    protected BlurredRecyclerView createListView(Context context) {
        return new BlurredRecyclerView(context);
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        updateRows();
        return true;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        if (simpleActionBar != null) {
            simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
            simpleActionBar.setTitle(getTitle());
            simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
                @Override
                public void onItemClick(int id) {
                    if (id == -1) {
                        finishFragment();
                    } else {
                        onActionBarItemClick(id);
                    }
                }
            });
        }

        fragmentView = new FrameLayout(context) {
            @Override
            protected void dispatchDraw(@NonNull android.graphics.Canvas canvas) {
                super.dispatchDraw(canvas);
                glassEngine.invalidate();
            }
        };
        ThemeBind.backgroundColor(fragmentView, Theme.key_windowBackgroundGray, getResourceProvider());
        FrameLayout frameLayout = (FrameLayout) fragmentView;

        BlurredRecyclerView list = createListView(context);
        // The glass header manages the list's top/bottom paddings (BaseFragmentSimpleGlass). The
        // blur overscan of BlurredRecyclerView (topMargin -203dp, set during onMeasure after the
        // parent already measured the list) shifted the whole list up by 203dp, leaving a bare
        // grey strip above the navigation bar and cutting off the last rows. XF turns it off too.
        list.setUseBlurTopPadding(false);
        listView = list;
        listView.setVerticalScrollBarEnabled(false);
        listView.setLayoutManager(layoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));

        DefaultItemAnimator itemAnimator = new DefaultItemAnimator();
        itemAnimator.setChangeDuration(350);
        itemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        itemAnimator.setDelayAnimations(false);
        itemAnimator.setSupportsChangeAnimations(false);
        listView.setItemAnimator(itemAnimator);

        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP | Gravity.LEFT));

        tooltip = new UndoView(context);
        frameLayout.addView(tooltip, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT, 8, 0, 8, 8));

        // the glass header floats over the list: the sections decoration draws the cards
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return fragmentView;
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    protected void applyRowBackground(View view) {
    }

    protected void onActionBarItemClick(int id) {
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    public void onResume() {
        super.onResume();
        if (getListAdapter() != null) {
            getListAdapter().notifyDataSetChanged();
        }
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        if (listView != null) {
            listView.setClipToPadding(false);
        }
        if (tooltip != null) {
            FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) tooltip.getLayoutParams();
            layoutParams.setMargins(dp(8), 0, dp(8), dp(8) + bottom);
            tooltip.setLayoutParams(layoutParams);
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    protected void updateRows() {
        if (getListAdapter() != null) {
            getListAdapter().notifyDataSetChanged();
        }
    }

    protected String getSettingsPrefix() {
        return null;
    }

    protected RecyclerListView.SelectionAdapter getListAdapter() {
        return null;
    }

    protected CellGroup getCellGroup() {
        return null;
    }

    @Override
    protected void addRowsToMap() {
        CellGroup group = getCellGroup();
        if (group != null) {
            addRowsToMap(group);
        }
    }

    protected void addRowsToMap(CellGroup cellGroup) {
        rowMap.clear();
        rowMapReverse.clear();
        rowConfigMapReverse.clear();
        String key;
        ConfigItem config;
        for (int i = 0; i < cellGroup.rows.size(); i++) {
            config = getBindConfig(cellGroup.rows.get(i));
            key = getRowKey(cellGroup.rows.get(i));
            if (key == null) key = String.valueOf(i);
            rowMap.put(key, i);
            rowMapReverse.put(i, key);
            rowConfigMapReverse.put(i, config);
        }
    }

    @Override
    protected ConfigItem getBindConfig(AbstractConfigCell row) {
        if (row instanceof WithBindConfig) {
            return ((WithBindConfig) row).getBindConfig();
        }
        return super.getBindConfig(row);
    }

    @Override
    protected String getRowKey(AbstractConfigCell row) {
        if (row instanceof WithKey) {
            return ((WithKey) row).getKey();
        }
        return super.getRowKey(row);
    }

    protected ItemOptions makeLongClickOptions(View view) {
        ItemOptions options = ItemOptions.makeOptions(this, view);
        Drawable background = null;
        if (listView != null) {
            background = listView.getClipBackground(view);
        }
        return options.setScrimViewBackground(background);
    }

    protected void addDefaultLongClickOptions(ItemOptions options, String prefix, int position) {
        String key = getRowKey(position);
        String value = getRowValue(position);
        addDefaultLongClickOptions(options, prefix, key, value);
    }

    protected void addDefaultLongClickOptions(ItemOptions options, String prefix, String key, String value) {
        options.add(R.drawable.msg_link2, getString(R.string.CopyLink), () -> {
            AndroidUtilities.addToClipboard(String.format(Locale.getDefault(), BaseNekoSettingsActivity.settingsPrefix, getMessagesController().linkPrefix, prefix, key));
            BulletinFactory.of(this).createCopyLinkBulletin().show();
        });
        options.addIf(value != null && !value.isEmpty(), R.drawable.msg_copy, getString(R.string.BackupSettings), () -> {
            AndroidUtilities.addToClipboard(String.format(Locale.getDefault(), BaseNekoSettingsActivity.settingsPrefix + "&v=%s", getMessagesController().linkPrefix, prefix, key, value));
            BulletinFactory.of(this).createCopyLinkBulletin().show();
        });
    }

    protected void showDefaultLongClickOptions(View view, String prefix, int position) {
        ItemOptions options = makeLongClickOptions(view);
        addDefaultLongClickOptions(options, prefix, position);
        showLongClickOptions(view, options);
    }

    protected void showLongClickOptions(View view, ItemOptions options) {
        options.show();
    }

    protected void handleCellClick(View view, int position, float x, float y) {
        CellGroup cellGroup = getCellGroup();
        if (cellGroup == null || position < 0 || position >= cellGroup.rows.size()) {
            return;
        }
        AbstractConfigCell cell = cellGroup.rows.get(position);
        if (cell instanceof ConfigCellTextCheck) {
            ((ConfigCellTextCheck) cell).onClick((TextCheckCell) view);
        } else if (cell instanceof ConfigCellTextCheck2) {
            ((ConfigCellTextCheck2) cell).onClick();
        } else if (cell instanceof ConfigCellTextCheckIcon) {
            ((ConfigCellTextCheckIcon) cell).onClick();
        } else if (cell instanceof ConfigCellSelectBox) {
            ((ConfigCellSelectBox) cell).onClick(view);
        } else if (cell instanceof ConfigCellTextInput) {
            ((ConfigCellTextInput) cell).onClick();
        } else if (cell instanceof ConfigCellAutoTextCheck) {
            ((ConfigCellAutoTextCheck) cell).onClick();
        } else if (cell instanceof ConfigCellTextDetail) {
            RecyclerListView.OnItemClickListener listener = ((ConfigCellTextDetail) cell).onItemClickListener;
            if (listener != null) {
                try {
                    listener.onItemClick(view, position);
                } catch (Exception ignored) {
                }
            }
        } else if (cell instanceof ConfigCellCheckBox) {
            onCheckBoxCellClick(view, position);
        } else if (cell instanceof ConfigCellCustom) {
            onCustomCellClick(view, position, x, y);
        } else if (cell instanceof WithOnClick) {
            ((WithOnClick) cell).onClick();
        }
    }

    protected void onCustomCellClick(View view, int position, float x, float y) {
    }

    protected void onCheckBoxCellClick(View view, int position) {
        CellGroup cellGroup = getCellGroup();
        if (cellGroup != null && cellGroup.rows.get(position) instanceof ConfigCellCheckBox && view instanceof CheckBoxCell) {
            ((ConfigCellCheckBox) cellGroup.rows.get(position)).onClick((CheckBoxCell) view);
        }
    }

    protected boolean onItemLongClick(View view, int position, float x, float y) {
        return false;
    }

    protected void setupDefaultListeners() {
        final CellGroup cellGroup = getCellGroup();
        final RecyclerListView.SelectionAdapter listAdapter = getListAdapter();
        if (cellGroup != null && listAdapter != null) {
            cellGroup.setListAdapter(listView, listAdapter);
        }
        listView.setOnItemClickListener(this::handleCellClick);

        listView.setOnItemLongClickListener((view, position, x, y) -> {
            if (onItemLongClick(view, position, x, y)) {
                return true;
            }
            if (cellGroup != null) {
                if (position < 0 || position >= cellGroup.rows.size()) {
                    return false;
                }
                if (cellGroup.rows.get(position) instanceof ConfigCellCheckBox) {
                    return true;
                }
            }
            String prefix = getSettingsPrefix();
            if (prefix == null || listAdapter == null) {
                return false;
            }
            RecyclerView.ViewHolder holder = listView.findViewHolderForAdapterPosition(position);
            if (holder != null && listAdapter.isEnabled(holder)) {
                showDefaultLongClickOptions(view, prefix, position);
                return true;
            }
            return false;
        });
    }

    @Override
    public void importToRow(String key, String value, Runnable unknown) {
        int position = -1;
        try {
            position = Integer.parseInt(key);
        } catch (NumberFormatException exception) {
            Integer temp = rowMap.get(key);
            if (temp != null) position = temp;
        }
        ConfigItem config = rowConfigMapReverse.get(position);
        Context context = getParentActivity();
        if (context != null && config != null) {
            Object new_value = config.checkConfigFromString(value);
            if (new_value == null) {
                scrollToRow(key, unknown);
                return;
            }
            AlertDialog.Builder builder = new AlertDialog.Builder(context);
            builder.setTitle(getString(R.string.ImportSettings));
            builder.setMessage(getString(R.string.ImportSettingsAlert));
            builder.setNegativeButton(getString(R.string.Cancel), (dialogInter, i) -> scrollToRow(key, unknown));
            builder.setPositiveButton(getString(R.string.Import), (dialogInter, i) -> {
                config.changed(new_value);
                config.saveConfig();
                updateRows();
                scrollToRow(key, unknown);
            });
            builder.show();
        } else {
            scrollToRow(key, unknown);
        }
    }

    @Override
    public void scrollToRow(String key, Runnable unknown) {
        CellGroup group = getCellGroup();
        if (group != null) {
            for (AbstractConfigCell row : new ArrayList<>(group.rows)) {
                if (row instanceof ConfigCellTextCheck2 && ((ConfigCellTextCheck2) row).isCollapsed()) {
                    ConfigCellTextCheck2 expandable = (ConfigCellTextCheck2) row;
                    for (ConfigCellCheckBox child : expandable.getVisibleCheckBox()) {
                        if (key.equals(child.getKey()) && getListAdapter() != null) {
                            expandable.onClick();
                            break;
                        }
                    }
                }
            }
            addRowsToMap(group);
        }
        super.scrollToRow(key, unknown);
    }

    protected void styleTextInfoPrivacyCell(TextInfoPrivacyCell cell) {
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> themeDescriptions = new ArrayList<>();
        themeDescriptions.add(new ThemeDescription(fragmentView, ThemeDescription.FLAG_BACKGROUND, null, null, null, null, Theme.key_windowBackgroundGray));
        themeDescriptions.add(new ThemeDescription(listView, ThemeDescription.FLAG_LISTGLOWCOLOR, null, null, null, null, Theme.key_avatar_backgroundActionBarBlue));
        themeDescriptions.add(new ThemeDescription(listView, ThemeDescription.FLAG_SELECTOR, null, null, null, null, Theme.key_listSelector));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{View.class}, Theme.dividerPaint, null, null, Theme.key_divider));
        themeDescriptions.add(new ThemeDescription(listView, ThemeDescription.FLAG_BACKGROUNDFILTER, new Class[]{ShadowSectionCell.class}, null, null, null, Theme.key_windowBackgroundGrayShadow));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextSettingsCell.class}, new String[]{"textView"}, null, null, null, Theme.key_windowBackgroundWhiteBlackText));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextSettingsCell.class}, new String[]{"valueTextView"}, null, null, null, Theme.key_windowBackgroundWhiteValueText));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{NotificationsCheckCell.class}, new String[]{"textView"}, null, null, null, Theme.key_windowBackgroundWhiteBlackText));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{NotificationsCheckCell.class}, new String[]{"valueTextView"}, null, null, null, Theme.key_windowBackgroundWhiteGrayText2));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{NotificationsCheckCell.class}, new String[]{"checkBox"}, null, null, null, Theme.key_switchTrack));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{NotificationsCheckCell.class}, new String[]{"checkBox"}, null, null, null, Theme.key_switchTrackChecked));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell.class}, new String[]{"textView"}, null, null, null, Theme.key_windowBackgroundWhiteBlackText));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell.class}, new String[]{"valueTextView"}, null, null, null, Theme.key_windowBackgroundWhiteGrayText2));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell.class}, new String[]{"checkBox"}, null, null, null, Theme.key_switchTrack));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell.class}, new String[]{"checkBox"}, null, null, null, Theme.key_switchTrackChecked));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{HeaderCell.class}, new String[]{"textView"}, null, null, null, Theme.key_windowBackgroundWhiteBlueHeader));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextDetailSettingsCell.class}, new String[]{"textView"}, null, null, null, Theme.key_windowBackgroundWhiteBlackText));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextDetailSettingsCell.class}, new String[]{"valueTextView"}, null, null, null, Theme.key_windowBackgroundWhiteGrayText2));
        return themeDescriptions;
    }

    /** Nagram XF list adapter: default rows bind themselves, custom rows go to the page. */
    protected class BaseListAdapter extends RecyclerListView.SelectionAdapter {

        protected final Context mContext;

        public BaseListAdapter(Context context) {
            mContext = context;
        }

        @Override
        public int getItemCount() {
            CellGroup cellGroup = getCellGroup();
            return cellGroup != null ? cellGroup.rows.size() : 0;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            CellGroup cellGroup = getCellGroup();
            if (cellGroup == null) {
                return false;
            }
            int position = holder.getAdapterPosition();
            if (position < 0 || position >= cellGroup.rows.size()) {
                return false;
            }
            AbstractConfigCell a = cellGroup.rows.get(position);
            return a != null && a.isEnabled();
        }

        @Override
        public int getItemViewType(int position) {
            CellGroup cellGroup = getCellGroup();
            if (cellGroup == null || position < 0 || position >= cellGroup.rows.size()) {
                return CellGroup.ITEM_TYPE_TEXT_DETAIL;
            }
            AbstractConfigCell a = cellGroup.rows.get(position);
            return a != null ? a.getType() : CellGroup.ITEM_TYPE_TEXT_DETAIL;
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            CellGroup cellGroup = getCellGroup();
            if (cellGroup == null || position < 0 || position >= cellGroup.rows.size()) {
                return;
            }
            AbstractConfigCell a = cellGroup.rows.get(position);
            if (a != null) {
                if (holder.itemView instanceof ShadowSectionCell) {
                    ((ShadowSectionCell) holder.itemView).setTopBottom(position > 0, position < getItemCount() - 1);
                }
                if (a instanceof ConfigCellCustom) {
                    onBindCustomViewHolder(holder, position);
                } else {
                    a.onBindViewHolder(holder);
                    onBindDefaultViewHolder(holder, position);
                }
            }
        }

        protected void onBindCustomViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        }

        protected void onBindDefaultViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = onCreateCustomViewHolder(parent, viewType);
            if (view == null) {
                view = createDefaultViewByType(viewType);
            }
            if (viewType == CellGroup.ITEM_TYPE_TEXT && view instanceof TextInfoPrivacyCell) {
                styleTextInfoPrivacyCell((TextInfoPrivacyCell) view);
            }
            // noinspection ConstantConditions
            view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        protected View onCreateCustomViewHolder(@NonNull ViewGroup parent, int viewType) {
            return null;
        }

        protected View createDefaultViewByType(int viewType) {
            View view = null;
            switch (viewType) {
                case CellGroup.ITEM_TYPE_DIVIDER:
                    view = new ShadowSectionCell(mContext, getResourceProvider());
                    break;
                case CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL:
                    view = new TextSettingsCell(mContext, getResourceProvider());
                    break;
                case CellGroup.ITEM_TYPE_TEXT_ICON_LINK:
                    view = new org.telegram.ui.Cells.TextCell(mContext, getResourceProvider());
                    break;
                case CellGroup.ITEM_TYPE_TEXT_CHECK:
                    view = new TextCheckCell(mContext, getResourceProvider());
                    break;
                case CellGroup.ITEM_TYPE_HEADER:
                    view = new HeaderCell(mContext, getResourceProvider());
                    break;
                case CellGroup.ITEM_TYPE_TEXT_DETAIL:
                case CellGroup.ITEM_TYPE_TEXT_DETAIL_ICON:
                    view = new TextDetailSettingsCell(mContext);
                    break;
                case CellGroup.ITEM_TYPE_TEXT:
                    view = new TextInfoPrivacyCell(mContext, getResourceProvider());
                    break;
                case CellGroup.ITEM_TYPE_TEXT_CHECK_ICON:
                    view = new TextCell(mContext, getResourceProvider());
                    break;
                case CellGroup.ITEM_TYPE_CHECK2:
                    view = new TextCheckCell2(mContext, getResourceProvider());
                    break;
                case CellGroup.ITEM_TYPE_CHECK_BOX:
                    CheckBoxCell checkBoxCell = new CheckBoxCell(mContext, CheckBoxCell.TYPE_CHECK_BOX_ROUND, 21, getResourceProvider());
                    checkBoxCell.getCheckBoxRound().setDrawBackgroundAsArc(14);
                    checkBoxCell.getCheckBoxRound().setColor(Theme.key_switch2TrackChecked, Theme.key_radioBackground, Theme.key_checkboxCheck);
                    checkBoxCell.setEnabled(true);
                    view = checkBoxCell;
                    break;
            }
            if (view == null) {
                view = new EmptyCell(mContext);
            }
            return view;
        }
    }

    public interface RunnableInt {
        void run(int index);
    }

    public AlertDialog showSingleChoiceDialog(Context context, int titleResId, String[] items, int selectedIndex, Theme.ResourcesProvider resourcesProvider, RunnableInt onSelected) {
        return showSingleChoiceDialog(context, getString(titleResId), items, selectedIndex, resourcesProvider, onSelected);
    }

    public AlertDialog showSingleChoiceDialog(Context context, String title, String[] items, int selectedIndex, Theme.ResourcesProvider resourcesProvider, RunnableInt onSelected) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(title);

        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(LinearLayout.VERTICAL);
        builder.setView(linearLayout);

        for (int i = 0; i < items.length; i++) {
            RadioColorCell cell = new RadioColorCell(context, resourcesProvider);
            cell.setPadding(AndroidUtilities.dp(4), 0, AndroidUtilities.dp(4), 0);
            cell.setTag(i);
            cell.setCheckColor(
                    Theme.getColor(Theme.key_radioBackground, resourcesProvider),
                    Theme.getColor(Theme.key_dialogRadioBackgroundChecked, resourcesProvider)
            );
            cell.setTextAndValue(items[i], i == selectedIndex);
            cell.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), 2));
            linearLayout.addView(cell);
            cell.setOnClickListener(v -> {
                int index = (Integer) v.getTag();
                onSelected.run(index);
                builder.getDismissRunnable().run();
            });
        }

        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        return dialog;
    }
}
