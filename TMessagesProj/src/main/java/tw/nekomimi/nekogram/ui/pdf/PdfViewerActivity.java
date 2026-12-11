package tw.nekomimi.nekogram.ui.pdf;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;

import java.io.File;
import java.util.ArrayList;

import tw.nekomimi.nekogram.helpers.PdfViewerHelper;

/** Shows a PDF document inside the app: scrolling pages, zoom, search and text selection. */
public class PdfViewerActivity extends BaseFragment {

    private static final int MENU_SEARCH = 1;
    private static final int MENU_OTHER = 2;
    private static final int MENU_GO_TO_PAGE = 3;
    private static final int MENU_OPEN_EXTERNAL = 4;

    private final MessageObject messageObject;
    private final File file;
    private final String fileName;

    private PdfDocumentLoader loader;
    private boolean opening;
    private float[] pageWidths;
    private float[] pageHeights;
    private int openError = PdfDocumentLoader.ERROR_NONE;

    private PdfPagesView pagesView;
    private TextView pageIndicator;
    private RadialProgressView progressView;
    private LinearLayout errorLayout;
    private TextView errorText;
    private FrameLayout searchPanel;
    private TextView searchCounter;
    private ImageView searchUp;
    private ImageView searchDown;
    private LinearLayout selectionPopup;
    private ActionBarMenuItem searchItem;
    private ActionBarMenuItem otherItem;

    private final ArrayList<PdfDocumentLoader.Match> matches = new ArrayList<>();
    private int currentMatch = -1;
    private int searchStartPage;
    private boolean searching;
    private String searchQuery = "";
    private final Runnable searchRunnable = this::startSearch;
    private final Runnable hideIndicatorRunnable = () -> {
        if (pageIndicator != null) {
            pageIndicator.animate().alpha(0f).setDuration(250).start();
        }
    };

    public PdfViewerActivity(MessageObject messageObject, File file) {
        this.messageObject = messageObject;
        this.file = file;
        String name = messageObject != null ? messageObject.getDocumentName() : null;
        if (TextUtils.isEmpty(name)) {
            name = file.getName();
        }
        this.fileName = name;
    }

    @Override
    public boolean onFragmentCreate() {
        loader = new PdfDocumentLoader();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        AndroidUtilities.cancelRunOnUIThread(searchRunnable);
        AndroidUtilities.cancelRunOnUIThread(hideIndicatorRunnable);
        if (pagesView != null) {
            pagesView.release();
        }
        if (loader != null) {
            loader.close();
            loader = null;
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(fileName);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_GO_TO_PAGE) {
                    showGoToPage();
                } else if (id == MENU_OPEN_EXTERNAL) {
                    openExternally();
                }
            }
        });

        ActionBarMenu menu = actionBar.createMenu();
        if (PdfDocumentLoader.isTextSupported()) {
            searchItem = menu.addItem(MENU_SEARCH, R.drawable.outline_header_search).setIsSearchField(true).setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                @Override
                public void onSearchExpand() {
                    if (pagesView != null) {
                        pagesView.clearSelection();
                    }
                    if (otherItem != null) {
                        otherItem.setVisibility(View.GONE);
                    }
                    showSearchPanel(true);
                }

                @Override
                public void onSearchCollapse() {
                    if (otherItem != null) {
                        otherItem.setVisibility(View.VISIBLE);
                    }
                    stopSearch();
                    showSearchPanel(false);
                }

                @Override
                public void onTextChanged(EditText editText) {
                    searchQuery = editText.getText().toString();
                    AndroidUtilities.cancelRunOnUIThread(searchRunnable);
                    AndroidUtilities.runOnUIThread(searchRunnable, 350);
                }

                @Override
                public void onSearchPressed(EditText editText) {
                    AndroidUtilities.hideKeyboard(editText);
                    String query = editText.getText().toString();
                    if (!query.equals(searchQuery) || !searching && matches.isEmpty()) {
                        searchQuery = query;
                        AndroidUtilities.cancelRunOnUIThread(searchRunnable);
                        startSearch();
                    } else {
                        moveMatch(1);
                    }
                }
            });
            searchItem.setSearchFieldHint(LocaleController.getString(R.string.PdfSearchHint));
            searchItem.setContentDescription(LocaleController.getString(R.string.Search));
            searchItem.setVisibility(pageWidths != null ? View.VISIBLE : View.GONE);
        }
        otherItem = menu.addItem(MENU_OTHER, R.drawable.ic_ab_other);
        otherItem.setContentDescription(LocaleController.getString(R.string.AccDescrMoreOptions));
        otherItem.addSubItem(MENU_GO_TO_PAGE, R.drawable.msg_go_down, LocaleController.getString(R.string.PdfGoToPage));
        otherItem.addSubItem(MENU_OPEN_EXTERNAL, R.drawable.msg_openin, LocaleController.getString(R.string.PdfOpenWithOtherApp));
        otherItem.setSubItemShown(MENU_GO_TO_PAGE, pageWidths != null);

        FrameLayout frameLayout = new FrameLayout(context);
        frameLayout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = frameLayout;

        if (pagesView != null) {
            pagesView.release();
        }
        pagesView = new PdfPagesView(context, loader, getResourceProvider(), new PdfPagesView.Delegate() {
            @Override
            public void onPageChanged(int page) {
                updatePageViews(page);
            }

            @Override
            public void onSelectionChanged(PdfDocumentLoader.Selection selection) {
                if (selection == null) {
                    selectionPopup.setVisibility(View.GONE);
                }
            }

            @Override
            public void onSelectionRectChanged(RectF screenRect) {
                placeSelectionPopup(screenRect);
            }

            @Override
            public void onZoomChanged(float zoom) {
            }
        });
        frameLayout.addView(pagesView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        pageIndicator = new TextView(context);
        pageIndicator.setTextColor(0xffffffff);
        pageIndicator.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        pageIndicator.setTypeface(AndroidUtilities.bold());
        pageIndicator.setGravity(Gravity.CENTER);
        pageIndicator.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(4), AndroidUtilities.dp(10), AndroidUtilities.dp(4));
        pageIndicator.setBackground(Theme.createRoundRectDrawable(AndroidUtilities.dp(12), 0x99000000));
        pageIndicator.setAlpha(0f);
        frameLayout.addView(pageIndicator, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 12, 0, 0));

        progressView = new RadialProgressView(context);
        progressView.setProgressColor(Theme.getColor(Theme.key_featuredStickers_addButton));
        frameLayout.addView(progressView, LayoutHelper.createFrame(48, 48, Gravity.CENTER));

        errorLayout = new LinearLayout(context);
        errorLayout.setOrientation(LinearLayout.VERTICAL);
        errorLayout.setGravity(Gravity.CENTER_HORIZONTAL);
        errorLayout.setVisibility(View.GONE);
        errorText = new TextView(context);
        errorText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        errorText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        errorText.setGravity(Gravity.CENTER);
        errorLayout.addView(errorText, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        TextView errorButton = new TextView(context);
        errorButton.setText(LocaleController.getString(R.string.PdfOpenWithOtherApp));
        errorButton.setTextColor(0xffffffff);
        errorButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        errorButton.setTypeface(AndroidUtilities.bold());
        errorButton.setGravity(Gravity.CENTER);
        errorButton.setPadding(AndroidUtilities.dp(18), 0, AndroidUtilities.dp(18), 0);
        errorButton.setBackground(Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(8), Theme.getColor(Theme.key_featuredStickers_addButton), 0x22ffffff));
        errorButton.setOnClickListener(v -> openExternally());
        errorLayout.addView(errorButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40, Gravity.CENTER_HORIZONTAL, 0, 16, 0, 0));
        frameLayout.addView(errorLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 32, 0, 32, 0));

        searchPanel = new FrameLayout(context);
        searchPanel.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        searchPanel.setVisibility(View.GONE);
        searchPanel.setOnTouchListener((v, e) -> true);
        searchCounter = new TextView(context);
        searchCounter.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        searchCounter.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        searchCounter.setGravity(Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT));
        searchPanel.addView(searchCounter, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP | Gravity.LEFT, 18, 0, 110, 0));
        int iconColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        searchUp = createSearchButton(context, R.drawable.msg_go_up, iconColor);
        searchUp.setOnClickListener(v -> moveMatch(-1));
        searchUp.setContentDescription(LocaleController.getString(R.string.AccDescrSearchPrev));
        searchPanel.addView(searchUp, LayoutHelper.createFrame(48, 48, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 52, 0));
        searchDown = createSearchButton(context, R.drawable.msg_go_down, iconColor);
        searchDown.setOnClickListener(v -> moveMatch(1));
        searchDown.setContentDescription(LocaleController.getString(R.string.AccDescrSearchNext));
        searchPanel.addView(searchDown, LayoutHelper.createFrame(48, 48, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 4, 0));
        frameLayout.addView(searchPanel, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48, Gravity.BOTTOM));

        selectionPopup = new LinearLayout(context);
        selectionPopup.setOrientation(LinearLayout.HORIZONTAL);
        selectionPopup.setBackground(Theme.createRoundRectDrawable(AndroidUtilities.dp(8), Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground)));
        selectionPopup.setElevation(AndroidUtilities.dp(4));
        selectionPopup.setVisibility(View.GONE);
        TextView copyButton = new TextView(context);
        copyButton.setText(LocaleController.getString(R.string.Copy));
        copyButton.setTextColor(Theme.getColor(Theme.key_actionBarDefaultSubmenuItem));
        copyButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        copyButton.setGravity(Gravity.CENTER);
        copyButton.setPadding(AndroidUtilities.dp(18), 0, AndroidUtilities.dp(18), 0);
        copyButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ALL));
        copyButton.setOnClickListener(v -> copySelection());
        selectionPopup.addView(copyButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 44));
        frameLayout.addView(selectionPopup, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT));

        if (pageWidths != null) {
            onOpened();
        } else if (openError != PdfDocumentLoader.ERROR_NONE) {
            onOpenError(openError);
        } else if (!opening && loader != null) {
            opening = true;
            loader.open(file, new PdfDocumentLoader.OpenCallback() {
                @Override
                public void onOpened(float[] widths, float[] heights) {
                    opening = false;
                    pageWidths = widths;
                    pageHeights = heights;
                    PdfViewerActivity.this.onOpened();
                }

                @Override
                public void onError(int error) {
                    opening = false;
                    openError = error;
                    onOpenError(error);
                }
            });
        }
        return fragmentView;
    }

    private ImageView createSearchButton(Context context, int icon, int color) {
        ImageView imageView = new ImageView(context);
        imageView.setScaleType(ImageView.ScaleType.CENTER);
        imageView.setImageResource(icon);
        imageView.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.MULTIPLY));
        imageView.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        return imageView;
    }

    private void onOpened() {
        if (pagesView == null) {
            return;
        }
        progressView.setVisibility(View.GONE);
        errorLayout.setVisibility(View.GONE);
        pagesView.setPages(pageWidths, pageHeights);
        if (searchItem != null) {
            searchItem.setVisibility(View.VISIBLE);
        }
        if (otherItem != null) {
            otherItem.setSubItemShown(MENU_GO_TO_PAGE, true);
        }
        updatePageViews(pagesView.getCurrentPage());
    }

    private void onOpenError(int error) {
        if (progressView == null) {
            return;
        }
        progressView.setVisibility(View.GONE);
        errorText.setText(LocaleController.getString(error == PdfDocumentLoader.ERROR_PASSWORD ? R.string.PdfPasswordError : R.string.PdfOpenError));
        errorLayout.setVisibility(View.VISIBLE);
        if (searchItem != null) {
            searchItem.setVisibility(View.GONE);
        }
    }

    private void updatePageViews(int page) {
        if (pageWidths == null || pageIndicator == null) {
            return;
        }
        int count = pageWidths.length;
        actionBar.setSubtitle(LocaleController.formatString(R.string.PdfPageOf, page + 1, count));
        pageIndicator.setText(LocaleController.formatString(R.string.PdfPageIndicator, page + 1, count));
        if (count > 1) {
            pageIndicator.animate().cancel();
            pageIndicator.setAlpha(1f);
            AndroidUtilities.cancelRunOnUIThread(hideIndicatorRunnable);
            AndroidUtilities.runOnUIThread(hideIndicatorRunnable, 1500);
        }
    }

    // ---------------------------------------------------------------- search

    private void showSearchPanel(boolean show) {
        if (searchPanel == null) {
            return;
        }
        searchPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        updateSearchCounter();
    }

    private void stopSearch() {
        AndroidUtilities.cancelRunOnUIThread(searchRunnable);
        if (loader != null) {
            loader.cancelSearch();
        }
        searching = false;
        searchQuery = "";
        matches.clear();
        currentMatch = -1;
        if (pagesView != null) {
            pagesView.clearMatches();
        }
        updateSearchCounter();
    }

    private void startSearch() {
        if (loader == null || pagesView == null || pageWidths == null) {
            return;
        }
        loader.cancelSearch();
        matches.clear();
        currentMatch = -1;
        pagesView.clearMatches();
        final String query = searchQuery.trim();
        if (query.isEmpty()) {
            searching = false;
            updateSearchCounter();
            return;
        }
        searching = true;
        searchStartPage = pagesView.getCurrentPage();
        updateSearchCounter();
        loader.search(query, pageWidths.length, new PdfDocumentLoader.SearchCallback() {
            @Override
            public void onPageMatches(int page, ArrayList<PdfDocumentLoader.Match> pageMatches) {
                int firstIndex = matches.size();
                matches.addAll(pageMatches);
                pagesView.addMatches(page, pageMatches);
                if (currentMatch < 0 && page >= searchStartPage) {
                    selectMatch(firstIndex);
                }
                updateSearchCounter();
            }

            @Override
            public void onFinished() {
                searching = false;
                if (currentMatch < 0 && !matches.isEmpty()) {
                    selectMatch(0);
                }
                updateSearchCounter();
            }
        });
    }

    private void selectMatch(int index) {
        if (index < 0 || index >= matches.size()) {
            return;
        }
        currentMatch = index;
        pagesView.setCurrentMatch(matches.get(index));
        updateSearchCounter();
    }

    private void moveMatch(int direction) {
        if (matches.isEmpty()) {
            return;
        }
        int index = currentMatch < 0 ? 0 : currentMatch + direction;
        if (index < 0) {
            index = matches.size() - 1;
        } else if (index >= matches.size()) {
            index = 0;
        }
        selectMatch(index);
    }

    private void updateSearchCounter() {
        if (searchCounter == null) {
            return;
        }
        boolean hasQuery = !searchQuery.trim().isEmpty();
        if (!hasQuery) {
            searchCounter.setText("");
        } else if (matches.isEmpty()) {
            searchCounter.setText(LocaleController.getString(searching ? R.string.PdfSearching : R.string.PdfNoMatches));
        } else {
            String text = LocaleController.formatString(R.string.PdfSearchCount, Math.max(1, currentMatch + 1), matches.size());
            searchCounter.setText(searching ? text + "…" : text);
        }
        boolean enabled = matches.size() > 0;
        searchUp.setEnabled(enabled);
        searchDown.setEnabled(enabled);
        searchUp.setAlpha(enabled ? 1f : 0.4f);
        searchDown.setAlpha(enabled ? 1f : 0.4f);
    }

    // ---------------------------------------------------------------- selection

    private void placeSelectionPopup(RectF rect) {
        if (selectionPopup == null || fragmentView == null) {
            return;
        }
        if (rect == null || pagesView == null || !pagesView.hasSelection()) {
            selectionPopup.setVisibility(View.GONE);
            return;
        }
        int width = fragmentView.getWidth();
        int height = fragmentView.getHeight();
        if (rect.bottom < 0 || rect.top > height) {
            selectionPopup.setVisibility(View.GONE);
            return;
        }
        selectionPopup.setVisibility(View.VISIBLE);
        selectionPopup.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
        int pw = selectionPopup.getMeasuredWidth();
        int ph = selectionPopup.getMeasuredHeight();
        float x = rect.centerX() - pw / 2f;
        x = Math.max(AndroidUtilities.dp(8), Math.min(width - pw - AndroidUtilities.dp(8), x));
        float y = rect.top - ph - AndroidUtilities.dp(10);
        if (y < AndroidUtilities.dp(8)) {
            // no room above: place it under the selection, below the handles
            y = rect.bottom + AndroidUtilities.dp(30);
        }
        y = Math.max(AndroidUtilities.dp(8), Math.min(height - ph - AndroidUtilities.dp(8), y));
        selectionPopup.setTranslationX(x);
        selectionPopup.setTranslationY(y);
    }

    private void copySelection() {
        if (pagesView == null) {
            return;
        }
        PdfDocumentLoader.Selection selection = pagesView.getSelection();
        if (selection == null || TextUtils.isEmpty(selection.text)) {
            return;
        }
        AndroidUtilities.addToClipboard(selection.text);
        pagesView.clearSelection();
        BulletinFactory.of(this).createCopyBulletin(LocaleController.getString(R.string.TextCopied)).show();
    }

    // ---------------------------------------------------------------- actions

    private void showGoToPage() {
        Context context = getParentActivity();
        if (context == null || pageWidths == null) {
            return;
        }
        final int count = pageWidths.length;
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.PdfGoToPage));
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setInputType(InputType.TYPE_CLASS_NUMBER);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        editText.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        editText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        editText.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        editText.setHint(LocaleController.formatString(R.string.PdfGoToPageHint, count));
        editText.setSingleLine(true);
        layout.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 0, 24, 0));
        builder.setView(layout);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> {
            int page;
            try {
                page = Integer.parseInt(editText.getText().toString().trim());
            } catch (Exception e) {
                return;
            }
            if (page >= 1 && page <= count && pagesView != null) {
                pagesView.scrollToPage(page - 1);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        showDialog(dialog);
    }

    private void openExternally() {
        if (getParentActivity() == null) {
            return;
        }
        try {
            PdfViewerHelper.openExternally(messageObject, file, getParentActivity());
        } catch (Exception e) {
            FileLog.e(e);
            BulletinFactory.of(this).createErrorBulletin(LocaleController.formatString(R.string.NoHandleAppInstalled, PdfViewerHelper.PDF_MIME)).show();
        }
    }

    // ---------------------------------------------------------------- navigation

    @Override
    public boolean isSwipeBackEnabled(MotionEvent event) {
        return pagesView == null || pagesView.getZoom() <= 1.01f && !pagesView.hasSelection();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (pagesView != null && pagesView.hasSelection()) {
            if (invoked) {
                pagesView.clearSelection();
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }
}
