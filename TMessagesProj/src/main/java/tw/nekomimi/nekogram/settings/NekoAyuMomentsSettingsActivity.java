package tw.nekomimi.nekogram.settings;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UndoView;

import java.util.ArrayList;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellCustom;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellSelectBox;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheckIcon;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextInput;
import tw.nekomimi.nekogram.filters.RegexFiltersSettingActivity;

import tw.nekomimi.nekogram.helpers.TimeStringHelper;
import tw.nekomimi.nekogram.ui.cells.DeletedMessagesColorPickerCell;
import tw.nekomimi.nekogram.ui.cells.DeletedMessagesPreviewCell;
import xyz.nextalone.nagram.NaConfig;

@SuppressWarnings("unused")
public class NekoAyuMomentsSettingsActivity extends BaseNekoXfSettingsActivity {

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    private ListAdapter listAdapter;
    private DeletedMessagesPreviewCell deletedMessagesPreviewCell;
    private DeletedMessagesColorPickerCell deletedMessagesColorPickerCell;

    private final CellGroup cellGroup = new CellGroup(this);

    private final AbstractConfigCell headerAyuMoments = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.AyuMoments)));
    private final AbstractConfigCell ghostModeRow = cellGroup.appendCell(new ConfigCellTextCheckIcon(null, "GhostMode", null, R.drawable.ayu_ghost, true, () -> presentFragment(new GhostModeActivity())));
    private final AbstractConfigCell regexFiltersEnabledRow = cellGroup.appendCell(new ConfigCellTextCheckIcon(null, "RegexFilters", null, R.drawable.menu_tag_filter, true, () -> presentFragment(new RegexFiltersSettingActivity())));
    private final AbstractConfigCell spySettingsRow = cellGroup.appendCell(new ConfigCellTextCheckIcon(null, "AyuSpySettings", null, R.drawable.msg_bot, true, () -> presentFragment(new NekoAyuSpySettingsActivity())));
    private final AbstractConfigCell customSectionDividerRow = cellGroup.appendCell(new ConfigCellDivider());
    // ghost mode extras
    private final AbstractConfigCell headerGhostScopeRow = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.GhostScope)));
    private final AbstractConfigCell ghostScopeUsersRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getGhostScopeUsers()));
    private final AbstractConfigCell ghostScopeGroupsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getGhostScopeGroups()));
    private final AbstractConfigCell ghostScopeChannelsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getGhostScopeChannels()));
    private final AbstractConfigCell ghostScopeInfoRow = cellGroup.appendCell(new ConfigCellCustom("GhostScopeInfo", CellGroup.ITEM_TYPE_TEXT, false));
    private final AbstractConfigCell ghostLiveAnonymousRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getGhostLiveAnonymous()));
    private final AbstractConfigCell ghostLiveFallbackRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getGhostLiveFallback(),
            new String[]{
                    getString(R.string.GhostLiveFallbackAsk),
                    getString(R.string.GhostLiveFallbackJoin),
                    getString(R.string.GhostLiveFallbackSkip),
            }, null));
    private final AbstractConfigCell ghostLiveInfoRow = cellGroup.appendCell(new ConfigCellCustom("GhostLiveInfo", CellGroup.ITEM_TYPE_TEXT, false));
    private final AbstractConfigCell ghostChatListIconRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getGhostChatListIcon(), getString(R.string.GhostChatListIconInfo)));
    private final AbstractConfigCell ghostLauncherShortcutRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getGhostLauncherShortcut(), getString(R.string.GhostLauncherShortcutInfo)));
    private final AbstractConfigCell ghostExtrasDividerRow = cellGroup.appendCell(new ConfigCellDivider());
    private final AbstractConfigCell customHeaderRow = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.AyuMomentsCustomHeader)));
    private final AbstractConfigCell deletedMessagesPreviewRow = cellGroup.appendCell(new ConfigCellCustom("DeletedMessagesAppearancePreviewRow", ConfigCellCustom.CUSTOM_ITEM_DeletedMessagesAppearanceCard, false));
    private final AbstractConfigCell translucentDeletedMessagesRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getTranslucentDeletedMessages()));
    private final AbstractConfigCell deletedMarkRow = cellGroup.appendCell(new ConfigCellCustom(NaConfig.INSTANCE.getDeletedIconStyle().getKey(), CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true, R.string.DeletedMarkText));
    private final AbstractConfigCell deletedMarkColorRow = cellGroup.appendCell(new ConfigCellCustom(NaConfig.INSTANCE.getDeletedIconColor().getKey(), ConfigCellCustom.CUSTOM_ITEM_DeletedMessagesColorPicker, false));
    private final AbstractConfigCell customDeletedMarkRow = cellGroup.appendCell(new ConfigCellTextInput(null, NaConfig.INSTANCE.getCustomDeletedMark(), "", null));
    private final AbstractConfigCell dividerCustomExperimentalRow = cellGroup.appendCell(new ConfigCellDivider());
    private final AbstractConfigCell localPremiumRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.localPremium));
    private final AbstractConfigCell disableAdsRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.disableAds));
    private final AbstractConfigCell showGhostModeStatusRow = cellGroup.appendCell(new ConfigCellCustom("GhostModeStatusIndicator", CellGroup.ITEM_TYPE_TEXT_CHECK, true));
    // this fork: quick ghost toggle in the side menu (Nagram XF has no such row)
    private final AbstractConfigCell showGhostToggleInDrawerRow = cellGroup.appendCell(new ConfigCellCustom("GhostModeInDrawer", CellGroup.ITEM_TYPE_TEXT_CHECK, true));
    // chat preview sheet (long-press a chat avatar, nothing is marked read)
    private final AbstractConfigCell chatPreviewSheetRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getChatPreviewSheet(), getString(R.string.ChatPreviewSheetDesc)));
    private final AbstractConfigCell dividerCustomExperimentalBottomRow = cellGroup.appendCell(new ConfigCellDivider());

    public NekoAyuMomentsSettingsActivity() {
        checkDeletedMarkDetailRows();
        addRowsToMap(cellGroup);
    }

    @Override
    protected RecyclerListView.SelectionAdapter getListAdapter() {
        return listAdapter;
    }

    @Override
    protected CellGroup getCellGroup() {
        return cellGroup;
    }

    @Override
    protected String getSettingsPrefix() {
        return "ayumoments";
    }

    @Override
    public View createView(Context context) {
        View superView = super.createView(context);

        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        setupDefaultListeners();

        cellGroup.callBackSettingsChanged = (key, newValue) -> {
            if (key.equals(NaConfig.INSTANCE.getTranslucentDeletedMessages().getKey())) {
                notifyRowChanged(deletedMessagesPreviewRow);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface);
            } else if (key.equals(NaConfig.INSTANCE.getDeletedIconStyle().getKey())) {
                checkDeletedMarkDetailRows();
                notifyRowChanged(deletedMessagesPreviewRow);
                notifyRowChanged(deletedMarkRow);
                notifyRowChanged(deletedMarkColorRow);
                notifyRowChanged(customDeletedMarkRow);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface);
            } else if (key.equals(NaConfig.INSTANCE.getDeletedIconColor().getKey())) {
                notifyRowChanged(deletedMessagesPreviewRow);
                notifyRowChanged(deletedMarkRow);
                notifyRowChanged(deletedMarkColorRow);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface);
            } else if (key.equals(NaConfig.INSTANCE.getCustomDeletedMark().getKey())) {
                notifyRowChanged(deletedMessagesPreviewRow);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface);
            } else if (key.equals(NekoConfig.localPremium.getKey())) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.mainUserInfoChanged);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface);
            } else if (key.equals(NaConfig.INSTANCE.getGhostScopeUsers().getKey())
                    || key.equals(NaConfig.INSTANCE.getGhostScopeGroups().getKey())
                    || key.equals(NaConfig.INSTANCE.getGhostScopeChannels().getKey())
                    || key.equals(NaConfig.INSTANCE.getGhostLiveAnonymous().getKey())
                    || key.equals(NaConfig.INSTANCE.getGhostChatListIcon().getKey())) {
                // the main title listens for mainUserInfoChanged, chat list rows rebind their ghost icon on updateInterfaces
                NotificationCenter.getInstance(UserConfig.selectedAccount).postNotificationName(NotificationCenter.mainUserInfoChanged);
                xyz.nextalone.nagram.helper.GhostExtrasHelper.notifyGhostChanged();
            } else if (key.equals(NaConfig.INSTANCE.getGhostLauncherShortcut().getKey())) {
                xyz.nextalone.nagram.helper.GhostShortcutHelper.sync(getParentActivity());
            } else if (key.equals(NekoConfig.disableAds.getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
                for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
                    if (UserConfig.getInstance(account).isClientActivated()) {
                        org.telegram.messenger.MessagesController.getInstance(account).checkPromoInfo(true);
                    }
                }
            }
        };

        return superView;
    }

    @Override
    protected void onCustomCellClick(View view, int position, float x, float y) {
        AbstractConfigCell row = cellGroup.rows.get(position);
        if (row == deletedMarkRow) {
            showDeletedMarkDialog();
            return;
        } else if (row == showGhostModeStatusRow) {
            NekoConfig.showGhostModeStatus = !NekoConfig.showGhostModeStatus;
            NekoConfig.putBoolean("showGhostModeStatus", NekoConfig.showGhostModeStatus);
            ((TextCheckCell) view).setChecked(NekoConfig.showGhostModeStatus);
            NotificationCenter.getInstance(UserConfig.selectedAccount).postNotificationName(NotificationCenter.mainUserInfoChanged);
            return;
        } else if (row == showGhostToggleInDrawerRow) {
            NekoConfig.showGhostToggleInDrawer = !NekoConfig.showGhostToggleInDrawer;
            NekoConfig.putBoolean("showGhostToggleInDrawer", NekoConfig.showGhostToggleInDrawer);
            ((TextCheckCell) view).setChecked(NekoConfig.showGhostToggleInDrawer);
            NotificationCenter.getInstance(UserConfig.selectedAccount).postNotificationName(NotificationCenter.mainUserInfoChanged);
            return;
        }
        super.onCustomCellClick(view, position, x, y);
    }

    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        if (position == cellGroup.rows.indexOf(deletedMarkRow)) {
            ItemOptions options = makeLongClickOptions(view);
            addDefaultLongClickOptions(
                    options,
                    getSettingsPrefix(),
                    NaConfig.INSTANCE.getDeletedIconStyle().getKey(),
                    NaConfig.INSTANCE.getDeletedIconStyle().String()
            );
            showLongClickOptions(view, options);
            return true;
        }
        if (position == cellGroup.rows.indexOf(deletedMarkColorRow)) {
            ItemOptions options = makeLongClickOptions(view);
            addDefaultLongClickOptions(
                    options,
                    getSettingsPrefix(),
                    NaConfig.INSTANCE.getDeletedIconColor().getKey(),
                    NaConfig.INSTANCE.getDeletedIconColor().String()
            );
            showLongClickOptions(view, options);
            return true;
        }
        return super.onItemLongClick(view, position, x, y);
    }

    @Override
    public int getBaseGuid() {
        return 15000;
    }

    @Override
    public int getDrawable() {
        return R.drawable.msg2_reactions2;
    }

    @Override
    public String getTitle() {
        return getString(R.string.AyuMoments);
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> themeDescriptions = super.getThemeDescriptions();
        if (!useSimpleActionBar()) {
            // the glass list draws the row card itself, a white cell background would cover its corners
            themeDescriptions.add(new ThemeDescription(listView, ThemeDescription.FLAG_CELLBACKGROUNDCOLOR, new Class[]{TextCell.class}, null, null, null, Theme.key_windowBackgroundWhite));
        }
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCell.class}, new String[]{"textView"}, null, null, null, Theme.key_windowBackgroundWhiteBlackText));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCell.class}, new String[]{"valueTextView"}, null, null, null, Theme.key_windowBackgroundWhiteValueText));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCell.class}, new String[]{"imageView"}, null, null, null, Theme.key_windowBackgroundWhiteGrayIcon));
        return themeDescriptions;
    }

    @Override
    public void importToRow(String key, String value, Runnable unknown) {
        ConfigItem config = getDeletedMessagesAppearanceConfigItem(key);
        if (config == null) {
            super.importToRow(key, value, unknown);
            return;
        }

        Context context = getParentActivity();
        if (context != null && value != null) {
            Object newValue = config.checkConfigFromString(value);
            if (newValue == null) {
                scrollToRow(key, unknown);
                return;
            }
            new AlertDialog.Builder(context)
                    .setTitle(getString(R.string.ImportSettings))
                    .setMessage(getString(R.string.ImportSettingsAlert))
                    .setNegativeButton(getString(R.string.Cancel), (dialogInter, i) -> scrollToRow(key, unknown))
                    .setPositiveButton(getString(R.string.Import), (dialogInter, i) -> {
                        config.changed(newValue);
                        config.saveConfig();
                        TimeStringHelper.invalidateDeletedStyle();
                        cellGroup.runCallback(key, newValue);
                        updateRows();
                        scrollToRow(key, unknown);
                    })
                    .show();
            return;
        }

        scrollToRow(key, unknown);
    }

    @Override
    public void scrollToRow(String key, Runnable unknown) {
        if (NaConfig.INSTANCE.getDeletedIconColor().getKey().equals(key) && !cellGroup.rows.contains(deletedMarkColorRow)) {
            String rowKey = getRowKey(deletedMarkRow);
            super.scrollToRow(rowKey != null ? rowKey : key, unknown);
            return;
        }
        if (NaConfig.INSTANCE.getCustomDeletedMark().getKey().equals(key) && !cellGroup.rows.contains(customDeletedMarkRow)) {
            String rowKey = getRowKey(deletedMarkRow);
            super.scrollToRow(rowKey != null ? rowKey : key, unknown);
            return;
        }
        super.scrollToRow(key, unknown);
    }

    private ConfigItem getDeletedMessagesAppearanceConfigItem(String key) {
        if (NaConfig.INSTANCE.getDeletedIconStyle().getKey().equals(key)) {
            return NaConfig.INSTANCE.getDeletedIconStyle();
        }
        if (NaConfig.INSTANCE.getDeletedIconColor().getKey().equals(key)) {
            return NaConfig.INSTANCE.getDeletedIconColor();
        }
        if (NaConfig.INSTANCE.getCustomDeletedMark().getKey().equals(key)) {
            return NaConfig.INSTANCE.getCustomDeletedMark();
        }
        return null;
    }

    private void checkDeletedMarkDetailRows() {
        boolean showColorRow = TimeStringHelper.getDeletedIconStyle() != 0;
        AbstractConfigCell rowToShow = showColorRow ? deletedMarkColorRow : customDeletedMarkRow;
        AbstractConfigCell rowToHide = showColorRow ? customDeletedMarkRow : deletedMarkColorRow;
        if (listAdapter == null) {
            cellGroup.rows.remove(rowToHide);
            if (!cellGroup.rows.contains(rowToShow)) {
                int index = cellGroup.rows.indexOf(deletedMarkRow);
                if (index >= 0) {
                    cellGroup.rows.add(index + 1, rowToShow);
                }
            }
            return;
        }
        int hiddenIndex = cellGroup.rows.indexOf(rowToHide);
        if (hiddenIndex != -1) {
            cellGroup.rows.remove(hiddenIndex);
            listAdapter.notifyItemRemoved(hiddenIndex);
        }
        int index = cellGroup.rows.indexOf(deletedMarkRow);
        if (index >= 0 && !cellGroup.rows.contains(rowToShow)) {
            cellGroup.rows.add(index + 1, rowToShow);
            listAdapter.notifyItemInserted(index + 1);
        }
        addRowsToMap(cellGroup);
    }

    private void bindDeletedMarkRow(TextSettingsCell cell) {
        cell.setTextAndValue(getString(R.string.DeletedMarkText), null, cellGroup.needSetDivider(deletedMarkRow));

        ImageView valueImageView = cell.getValueImageView();
        Drawable drawable = TimeStringHelper.getDeletedPreviewDrawable();
        int style = TimeStringHelper.getDeletedIconStyle();

        if (style == 0 || drawable == null) {
            valueImageView.setImageDrawable(null);
            valueImageView.setVisibility(View.INVISIBLE);
            valueImageView.setTranslationX(0f);
            return;
        }

        valueImageView.setImageDrawable(drawable);
        valueImageView.setVisibility(View.VISIBLE);
        valueImageView.setTranslationX(style == 3 ? -AndroidUtilities.dp(1) : 0f);
        valueImageView.setColorFilter(new PorterDuffColorFilter(
                Theme.getColor(Theme.key_chat_inTimeText, getResourceProvider()),
                PorterDuff.Mode.SRC_IN
        ));
    }

    private void showDeletedMarkDialog() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }

        CharSequence[] entries = new CharSequence[]{
                getString(R.string.DeletedMarkNothing),
                getString(R.string.DeletedMarkTrashBin),
                getString(R.string.DeletedMarkCross),
                getString(R.string.DeletedMarkEyeCrossed),
                getString(R.string.DeletedMarkClassic) // this fork's original trash icon
        };
        int checkedIndex = TimeStringHelper.getDeletedIconStyle();

        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.DeletedMarkText));

        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(LinearLayout.VERTICAL);
        builder.setView(linearLayout);

        for (int i = 0; i < entries.length; i++) {
            RadioColorCell cell = new RadioColorCell(context, getResourceProvider());
            cell.setPadding(AndroidUtilities.dp(4), 0, AndroidUtilities.dp(4), 0);
            cell.setTag(i);
            cell.setCheckColor(
                    Theme.getColor(Theme.key_radioBackground, getResourceProvider()),
                    Theme.getColor(Theme.key_dialogRadioBackgroundChecked, getResourceProvider())
            );
            cell.setTextAndValue(entries[i], checkedIndex == i);
            cell.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, getResourceProvider()), 2));
            linearLayout.addView(cell);
            cell.setOnClickListener(v -> {
                Integer index = (Integer) v.getTag();
                NaConfig.INSTANCE.getDeletedIconStyle().setConfigInt(index);
                TimeStringHelper.invalidateDeletedStyle();
                cellGroup.runCallback(NaConfig.INSTANCE.getDeletedIconStyle().getKey(), index);
                builder.getDismissRunnable().run();
            });
        }

        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void notifyRowChanged(AbstractConfigCell row) {
        if (listAdapter == null) {
            return;
        }
        int index = cellGroup.rows.indexOf(row);
        if (index >= 0) {
            listAdapter.notifyItemChanged(index);
        }
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        private void bindInfoCell(TextInfoPrivacyCell cell, String text) {
            cell.setBackground(Theme.getThemedDrawable(mContext, R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
            cell.setText(text);
        }

        @Override
        protected View onCreateCustomViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == ConfigCellCustom.CUSTOM_ITEM_DeletedMessagesAppearanceCard) {
                return deletedMessagesPreviewCell = new DeletedMessagesPreviewCell(mContext, getParentLayout());
            } else if (viewType == ConfigCellCustom.CUSTOM_ITEM_DeletedMessagesColorPicker) {
                deletedMessagesColorPickerCell = new DeletedMessagesColorPickerCell(mContext, getResourceProvider());
                deletedMessagesColorPickerCell.setOnColorSelected(colorId -> {
                    NaConfig.INSTANCE.getDeletedIconColor().setConfigInt(colorId);
                    TimeStringHelper.invalidateDeletedStyle();
                    cellGroup.runCallback(NaConfig.INSTANCE.getDeletedIconColor().getKey(), colorId);
                });
                return deletedMessagesColorPickerCell;
            }
            return null;
        }

        @Override
        protected void onBindCustomViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            AbstractConfigCell row = cellGroup.rows.get(position);

            if (row == deletedMessagesPreviewRow) {
                DeletedMessagesPreviewCell previewCell = (DeletedMessagesPreviewCell) holder.itemView;
                previewCell.refresh();
            } else if (row == deletedMarkRow) {
                bindDeletedMarkRow((TextSettingsCell) holder.itemView);
            } else if (row == deletedMarkColorRow) {
                DeletedMessagesColorPickerCell colorPickerCell = (DeletedMessagesColorPickerCell) holder.itemView;
                colorPickerCell.setSelectedColorId(NaConfig.INSTANCE.getDeletedIconColor().Int(), false);
            } else if (row == showGhostModeStatusRow) {
                TextCheckCell textCheckCell = (TextCheckCell) holder.itemView;
                textCheckCell.setEnabled(true, null);
                textCheckCell.setTextAndCheck(getString(R.string.GhostModeStatusIndicator), NekoConfig.showGhostModeStatus, cellGroup.needSetDivider(row));
            } else if (row == ghostScopeInfoRow) {
                bindInfoCell((TextInfoPrivacyCell) holder.itemView, getString(R.string.GhostScopeInfo));
            } else if (row == ghostLiveInfoRow) {
                bindInfoCell((TextInfoPrivacyCell) holder.itemView, getString(R.string.GhostLiveInfo));
            } else if (row == showGhostToggleInDrawerRow) {
                TextCheckCell textCheckCell = (TextCheckCell) holder.itemView;
                textCheckCell.setEnabled(true, null);
                textCheckCell.setTextAndCheck(getString(R.string.GhostModeInDrawer), NekoConfig.showGhostToggleInDrawer, cellGroup.needSetDivider(row));
            }
        }
    }
}
