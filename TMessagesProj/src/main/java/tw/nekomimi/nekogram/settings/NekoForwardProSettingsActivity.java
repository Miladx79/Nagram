package tw.nekomimi.nekogram.settings;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Cells.TextCheckCell;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellSelectBox;
import tw.nekomimi.nekogram.config.cell.ConfigCellText;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.config.cell.WithOnClick;
import xyz.nextalone.nagram.NaConfig;

/**
 * r31: entinyGram's Forward Pro page (Chats > Forwarding and replies > Forward Pro), same names, order and grouping:
 * the switch, "Forward buttons" (entry points), "Sheet controls", haptics / send notice. Our own share sheet rows
 * (folder tabs, the icon strip) follow in a last "Share sheet" section.
 */
@SuppressLint("RtlHardcoded")
public class NekoForwardProSettingsActivity extends BaseNekoXSettingsActivity {

    private final CellGroup a = cellGroup = new CellGroup(this);
    private static String s(int res) {
        return LocaleController.getString(res);
    }

    private final AbstractConfigCell enabledRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProEnabled(), s(R.string.ForwardProEnabledInfo), s(R.string.ForwardProEnabled)));
    private final AbstractConfigCell divider0 = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerEntry = cellGroup.appendCell(new ConfigCellHeader(s(R.string.ForwardProEntryPoints)));
    private final AbstractConfigCell menuRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardViaShareSheet(), null, s(R.string.ForwardProMenu)));
    private final AbstractConfigCell selectionBottomRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProSelectionBottom(), null, s(R.string.ForwardProSelectionBottom)));
    private final AbstractConfigCell selectionTopRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProSelectionTop(), null, s(R.string.ForwardProSelectionTop)));
    private final AbstractConfigCell profileRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProProfile(), null, s(R.string.ForwardProProfile)));
    private final AbstractConfigCell searchRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProSearch(), null, s(R.string.ForwardProSearch)));
    private final AbstractConfigCell mediaViewerRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProMediaViewer(), null, s(R.string.ForwardProMediaViewer)));
    private final AbstractConfigCell divider1 = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerControls = cellGroup.appendCell(new ConfigCellHeader(s(R.string.ForwardProControls)));
    private final AbstractConfigCell orderRow = cellGroup.appendCell(new ConfigCellSelectBox("ForwardProButtonsOrder", null, null, () -> {
        if (getParentActivity() == null) return;
        presentFragment(new ReorderMenuActivity(tw.nekomimi.nekogram.helpers.MenuOrderLayouts.forwardProButtonsSpec()));
    }).setTitle(s(R.string.ForwardProButtonsOrder)).setLinkIcon(R.drawable.msg_reorder));
    private final AbstractConfigCell destinationsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProDestinations(), null, s(R.string.ForwardProDestinations)));
    private final AbstractConfigCell senderRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProSender(), null, s(R.string.ForwardProSender)));
    private final AbstractConfigCell captionRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProCaption(), null, s(R.string.ForwardProCaption)));
    private final AbstractConfigCell editRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getShareAlertForwardTextEdit(), null, s(R.string.ForwardProEdit)));
    private final ConfigCellText editorLinesRow = (ConfigCellText) cellGroup.appendCell(new ConfigCellText("ForwardProEditorMaxLines", String.valueOf(editorLines()), this::pickEditorLines));
    private final AbstractConfigCell replaceRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardFindReplace(), null, s(R.string.ForwardProReplace)));
    private final AbstractConfigCell linksRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProLinks(), null, s(R.string.ForwardProLinks)));
    private final AbstractConfigCell noPreviewRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProNoPreview(), null, s(R.string.ForwardProNoPreview)));
    private final AbstractConfigCell albumRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProAlbum(), null, s(R.string.ForwardProAlbum)));
    private final AbstractConfigCell silentRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProSilent(), null, s(R.string.ForwardProSilent)));
    private final AbstractConfigCell commentOrderRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProCommentOrder(), null, s(R.string.ForwardProCommentOrder)));
    private final AbstractConfigCell commentFormatRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProCommentFormat(), null, s(R.string.ForwardProCommentFormat)));
    private final AbstractConfigCell divider2 = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell hapticsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProHaptics(), null, s(R.string.ForwardProHaptics)));
    private final AbstractConfigCell noticeRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForwardProNotice(), null, s(R.string.ForwardProNotice)));
    private final AbstractConfigCell divider3 = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerSheet = cellGroup.appendCell(new ConfigCellHeader(s(R.string.ForwardProShareSheet)));
    private final AbstractConfigCell folderTabsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getShareAlertFolderTabs(), s(R.string.ShareAlertFolderTabsNotice)));
    private final AbstractConfigCell togglesRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getShareAlertForwardToggles(), s(R.string.ShareAlertForwardTogglesNotice)));
    private final AbstractConfigCell divider4 = cellGroup.appendCell(new ConfigCellDivider());

    public static int editorLines() {
        return Math.max(3, Math.min(24, NaConfig.INSTANCE.getForwardProEditorMaxLines().Int()));
    }

    private void pickEditorLines() {
        if (getParentActivity() == null) return;
        final CharSequence[] items = new CharSequence[22];
        for (int i = 0; i < items.length; i++) {
            items[i] = LocaleController.formatNumber(i + 3, ',');
        }
        new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(s(R.string.ForwardProEditorMaxLines))
                .setItems(items, (dialog, which) -> {
                    NaConfig.INSTANCE.getForwardProEditorMaxLines().setConfigInt(which + 3);
                    editorLinesRow.setValue(String.valueOf(editorLines()));
                    int position = cellGroup.rows.indexOf(editorLinesRow);
                    if (position >= 0 && listAdapter != null) listAdapter.notifyItemChanged(position);
                })
                .show();
    }

    @Override
    public String getTitle() {
        return s(R.string.ForwardPro);
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);

        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        cellGroup.setListAdapter(listView, listAdapter);

        listView.setOnItemClickListener((v, position) -> {
            AbstractConfigCell row = cellGroup.rows.get(position);
            if (row instanceof ConfigCellTextCheck) {
                ((ConfigCellTextCheck) row).onClick((TextCheckCell) v);
            } else if (row instanceof ConfigCellSelectBox) {
                ((ConfigCellSelectBox) row).onClick(v);
            } else if (row instanceof WithOnClick) {
                ((WithOnClick) row).onClick();
            }
        });

        addRowsToMap();
        return view;
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial, boolean divider) {
            AbstractConfigCell row = cellGroup.rows.get(position);
            if (row != null) {
                row.onBindViewHolder(holder);
            }
        }
    }
}
