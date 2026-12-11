package tw.nekomimi.nekogram.settings;

import static tw.nekomimi.nekogram.utils.UpdateUtil.channelUsername;
import static tw.nekomimi.nekogram.utils.UpdateUtil.channelUsernameTips;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextSettingsCell;

import java.util.Arrays;
import java.util.List;

import tw.nekomimi.nekogram.DatacenterActivity;
import xyz.nextalone.nagram.network.NetworkLogActivity;

/**
 * N-Config › About: the links and tools that used to sit in the About section of the N-Config main page
 * (official channel, tips channel, source code, datacenter status, network log).
 */
public class NekoAboutSettingsActivity extends BaseNekoSettingsActivity {

    /** Row keys of this page; tg://nasettings/about?r=<key> with one of these opens this page. */
    public static final List<String> ROW_KEYS = Arrays.asList(
            "channel", "channelTips", "sourceCode", "datacenter", "networkLog"
    );

    private int aboutRow;
    private int channelRow;
    private int channelTipsRow;
    private int sourceCodeRow;
    private int datacenterRow;
    private int networkLogRow;
    private int about2Row;

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == channelRow) {
            getMessagesController().openByUserName(channelUsername, this, 1);
        } else if (position == channelTipsRow) {
            getMessagesController().openByUserName(channelUsernameTips, this, 1);
        } else if (position == sourceCodeRow) {
            Browser.openUrl(getParentActivity(), tw.nekomimi.nekogram.helpers.remote.GithubUpdateHelper.REPO_URL);
        } else if (position == datacenterRow) {
            presentFragment(new DatacenterActivity(0));
        } else if (position == networkLogRow) {
            presentFragment(new NetworkLogActivity());
        }
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    protected String getActionBarTitle() {
        return LocaleController.getString(R.string.About);
    }

    @Override
    protected String getKey() {
        // same key the rows had on the main page, so old copied links keep working
        return "about";
    }

    @Override
    protected void updateRows() {
        super.updateRows();

        aboutRow = addRow();
        channelRow = addRow("channel");
        channelTipsRow = addRow("channelTips");
        sourceCodeRow = addRow("sourceCode");
        datacenterRow = addRow("datacenter");
        networkLogRow = addRow("networkLog");
        about2Row = addRow();
    }

    /** Scrolls to and highlights a row once the list is laid out (used by settings search). */
    public void scrollToRowWhenReady(String key) {
        scrollToRowWhenReady(key, 0);
    }

    private void scrollToRowWhenReady(String key, int attempt) {
        AndroidUtilities.runOnUIThread(() -> {
            if ((listView == null || layoutManager == null || !listView.isAttachedToWindow() || listView.getChildCount() == 0) && attempt < 30) {
                scrollToRowWhenReady(key, attempt + 1);
                return;
            }
            if (listView != null && layoutManager != null) {
                scrollToRow(key, () -> {
                });
            }
        }, attempt == 0 ? 350 : 100);
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial, boolean divider) {
            switch (holder.getItemViewType()) {
                case TYPE_SETTINGS: {
                    TextSettingsCell textCell = (TextSettingsCell) holder.itemView;
                    if (position == channelRow) {
                        textCell.setTextAndValue(LocaleController.getString(R.string.OfficialChannel), "@" + channelUsername, divider);
                    } else if (position == channelTipsRow) {
                        textCell.setTextAndValue(LocaleController.getString(R.string.TipsChannel), "@" + channelUsernameTips, divider);
                    } else if (position == sourceCodeRow) {
                        textCell.setText(LocaleController.getString(R.string.SourceCode), divider);
                    } else if (position == datacenterRow) {
                        textCell.setText(LocaleController.getString(R.string.DatacenterStatus), divider);
                    } else if (position == networkLogRow) {
                        textCell.setText(LocaleController.getString(R.string.NetworkLog), divider);
                    }
                    break;
                }
                case TYPE_HEADER: {
                    HeaderCell headerCell = (HeaderCell) holder.itemView;
                    if (position == aboutRow) {
                        headerCell.setText(LocaleController.getString(R.string.About));
                    }
                    break;
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == about2Row) {
                return TYPE_SHADOW;
            } else if (position == aboutRow) {
                return TYPE_HEADER;
            }
            return TYPE_SETTINGS;
        }
    }
}
