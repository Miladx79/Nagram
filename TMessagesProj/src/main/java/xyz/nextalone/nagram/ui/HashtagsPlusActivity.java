package xyz.nextalone.nagram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.HashtagActivity;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

import xyz.nextalone.nagram.helper.HashtagsPlusHelper;

/**
 * Hashtags+ (feature of Graph Messenger 11.10, closed source, rebuilt on stock components):
 * the hashtags the user follows; each one opens the stock hashtag feed ({@link HashtagActivity}:
 * public posts of channels.searchPosts and public stories with the hashtag).
 * List look follows the stock UniversalFragment pages (e.g. Business links).
 */
public class HashtagsPlusActivity extends UniversalFragment {

    private static final int BUTTON_ADD = 1;
    private static final int TAG_ID_BASE = 1000;

    private ArrayList<HashtagsPlusHelper.Tag> tags = new ArrayList<>();

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Nullable
    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        tags = HashtagsPlusHelper.getTags(currentAccount);
        super.createView(context);
        simpleActionBar.setTitle(getTitle());
        contentView.setBackground(null);

        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.adapter.setApplyBackground(false);

        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        // the feed page can follow / unfollow / pin too
        refresh();
    }

    private void refresh() {
        tags = HashtagsPlusHelper.getTags(currentAccount);
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.HashtagsPlus);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asTopViewStatic(getString(R.string.HashtagsPlusInfo), R.drawable.large_hashtags));
        adapter.whiteSectionStart();
        items.add(UItem.asButton(BUTTON_ADD, R.drawable.msg_add, getString(R.string.HashtagsPlusAdd)).accent());
        for (int i = 0; i < tags.size(); i++) {
            HashtagsPlusHelper.Tag tag = tags.get(i);
            UItem item = UItem.asButton(TAG_ID_BASE + i, tag.pinned ? R.drawable.msg_pin : R.drawable.menu_hashtag, tag.tag,
                    tag.pinned ? getString(R.string.HashtagsPlusPinnedValue) : "");
            item.object = tag.tag;
            items.add(item);
        }
        adapter.whiteSectionEnd();
        items.add(UItem.asShadow(getString(tags.isEmpty() ? R.string.HashtagsPlusEmpty : R.string.HashtagsPlusFooter)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == BUTTON_ADD) {
            showAddDialog(this, null);
        } else if (item.object instanceof String) {
            presentFragment(new HashtagActivity((String) item.object, getResourceProvider()));
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (!(item.object instanceof String)) {
            return false;
        }
        final String tag = (String) item.object;
        final boolean pinned = HashtagsPlusHelper.isPinned(currentAccount, tag);
        ItemOptions.makeOptions(this, view)
                .add(R.drawable.menu_hashtag, getString(R.string.HashtagsPlusOpen), () -> presentFragment(new HashtagActivity(tag, getResourceProvider())))
                .add(pinned ? R.drawable.msg_unpin : R.drawable.msg_pin, getString(pinned ? R.string.HashtagsPlusUnpin : R.string.HashtagsPlusPin), () -> {
                    HashtagsPlusHelper.setPinned(currentAccount, tag, !pinned);
                    refresh();
                })
                .add(R.drawable.msg_copy, getString(R.string.Copy), () -> {
                    AndroidUtilities.addToClipboard(tag);
                    BulletinFactory.of(this).createCopyBulletin(getString(R.string.HashtagCopied)).show();
                })
                .add(R.drawable.msg_delete, getString(R.string.HashtagsPlusUnfollow), true, () -> {
                    HashtagsPlusHelper.unfollow(currentAccount, tag);
                    refresh();
                })
                .show();
        return true;
    }

    /**
     * "Add hashtag" alert (stock alert + EditTextBoldCursor, as in the stock Business links rename alert).
     * @param onAdded runs with the normalized hashtag after it was followed
     */
    public static void showAddDialog(BaseFragment fragment, @Nullable Runnable onAdded) {
        if (fragment == null || fragment.getParentActivity() == null) return;
        final Context context = fragment.getParentActivity();
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        final int account = fragment.getCurrentAccount();

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(getString(R.string.HashtagsPlusAdd));

        EditTextBoldCursor editText = new EditTextBoldCursor(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(36), MeasureSpec.EXACTLY));
            }
        };
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        editText.setText("#");
        editText.setSelection(1);
        ThemeBind.textColor(editText, Theme.key_dialogTextBlack, resourcesProvider);
        ThemeBind.editHintColor(editText, Theme.key_groupcreate_hintText, resourcesProvider);
        ThemeBind.cursorColor(editText, Theme.key_chat_messagePanelCursor);
        editText.setHintText(getString(R.string.HashtagsPlusAddHint));
        editText.setSingleLine(true);
        editText.setFocusable(true);
        ThemeBind.lineColors(editText, Theme.key_windowBackgroundWhiteInputField, Theme.key_windowBackgroundWhiteInputFieldActivated, Theme.key_text_RedRegular, resourcesProvider);
        editText.setImeOptions(EditorInfo.IME_ACTION_DONE);
        editText.setBackgroundDrawable(null);
        editText.setPadding(0, 0, 0, 0);

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        TextView textView = new TextView(context);
        ThemeBind.textColor(textView, Theme.key_dialogTextBlack, resourcesProvider);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        textView.setText(getString(R.string.HashtagsPlusAddMessage));
        container.addView(textView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 5, 24, 12));
        container.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 0, 24, 10));
        builder.setView(container);
        builder.setWidth(dp(292));

        final AlertDialog[] dialog = new AlertDialog[1];
        final Runnable done = () -> {
            String tag = HashtagsPlusHelper.normalize(editText.getText().toString());
            if (tag == null) {
                AndroidUtilities.shakeViewSpring(editText, -6);
                return;
            }
            if (HashtagsPlusHelper.isFollowed(account, tag)) {
                if (dialog[0] != null) dialog[0].dismiss();
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, getString(R.string.HashtagsPlusAlready)).show();
                return;
            }
            if (!HashtagsPlusHelper.follow(account, tag)) {
                AndroidUtilities.shakeViewSpring(editText, -6);
                return;
            }
            if (dialog[0] != null) dialog[0].dismiss();
            if (fragment instanceof HashtagsPlusActivity) {
                ((HashtagsPlusActivity) fragment).refresh();
            }
            if (onAdded != null) onAdded.run();
        };
        editText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                done.run();
                return true;
            }
            return false;
        });
        builder.setPositiveButton(getString(R.string.Add), (d, w) -> {
        });
        builder.setNegativeButton(getString(R.string.Cancel), (d, w) -> d.dismiss());

        dialog[0] = builder.create();
        dialog[0].setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        fragment.showDialog(dialog[0]);
        View positive = dialog[0].getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        if (positive != null) {
            // keep the alert open on an empty / invalid hashtag
            positive.setOnClickListener(v -> done.run());
        }
    }
}
