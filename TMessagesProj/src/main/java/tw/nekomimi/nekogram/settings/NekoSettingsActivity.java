package tw.nekomimi.nekogram.settings;


import android.app.Activity;
import android.annotation.SuppressLint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.SettingsSearchCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import tw.nekomimi.nekogram.helpers.SettingsHelper;
import tw.nekomimi.nekogram.helpers.SettingsSearchResult;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.DocumentSelectActivity;

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import kotlin.Unit;
import kotlin.text.StringsKt;
import tw.nekomimi.nekogram.helpers.AppRestartHelper;
import tw.nekomimi.nekogram.helpers.CloudSettingsHelper;
import tw.nekomimi.nekogram.helpers.PasscodeHelper;
import tw.nekomimi.nekogram.ui.BottomBuilder;
import tw.nekomimi.nekogram.utils.AlertUtil;
import tw.nekomimi.nekogram.utils.EnvUtil;
import tw.nekomimi.nekogram.utils.FileUtil;
import tw.nekomimi.nekogram.utils.GsonUtil;
import tw.nekomimi.nekogram.utils.ShareUtil;
import xyz.nextalone.nagram.NkmrConfig;
import xyz.nextalone.nagram.helper.BackupFileHelper;

public class NekoSettingsActivity extends BaseNekoSettingsActivity {

    private static final int MENU_SEARCH = 1;

    private static final Set<String> EXCLUDED_NKMR_CONFIG_KEYS = new HashSet<>(Arrays.asList(
            "ExtendedFeatureUnlockedToken",
            "ShowHiddenFeature"
    ));

    private int categoriesRow;
    private int generalRow;
    private int appearanceRow;
    private int translatorRow;
    private int ayuMomentsRow;
    private int homeLayoutRow;
    private int accountRow;
    private int chatRow;
    private int mediaRow;
    private int passcodeRow;
    private int experimentRow;
    private int debugRow;
    private int aboutPageRow;
    private int categories2Row;

    private int settingsRow;
    private int importSettingsRow;
    private int exportSettingsRow;
    private int resetSettingsRow;
    private int settings2Row;

    @Override
    public View createView(Context context) {
        View fragmentView = super.createView(context);

        var menu = simpleActionBar.createMenu();
        // settings search (ported from NagramX)
        var searchItem = menu.addItem(MENU_SEARCH, R.drawable.outline_header_search);
        searchItem.setContentDescription(LocaleController.getString(R.string.Search));
        var syncItem = menu.addItem(0, R.drawable.cloud_sync);
        syncItem.setContentDescription(LocaleController.getString(R.string.CloudConfig));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_SEARCH) {
                    showSettingsSearchDialog();
                } else if (id == 0) {
                    CloudSettingsHelper.getInstance().showDialog(NekoSettingsActivity.this);
                }
            }
        });

        return fragmentView;
    }

    private void showSettingsSearchDialog() {
        try {
            Activity parent = getParentActivity();
            if (parent == null) return;

            ArrayList<SettingsSearchResult> results = SettingsHelper.onCreateSearchArray(fragment -> {
                try {
                    if (!presentFragment(fragment) && getParentLayout() != null) {
                        getParentLayout().presentFragment(fragment);
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            });

            final ArrayList<SettingsSearchResult> filtered = new ArrayList<>(results);
            final String[] currentQuery = new String[]{""};
            final int searchHeight = AndroidUtilities.dp(36);
            final int clearSize = AndroidUtilities.dp(36);
            final int pad = AndroidUtilities.dp(12);

            LinearLayout containerLayout = new LinearLayout(parent);
            containerLayout.setOrientation(LinearLayout.VERTICAL);
            containerLayout.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));

            FrameLayout searchFrame = new FrameLayout(parent);
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, searchHeight + AndroidUtilities.dp(12));
            layoutParams.leftMargin = AndroidUtilities.dp(10);
            layoutParams.rightMargin = AndroidUtilities.dp(10);
            layoutParams.topMargin = AndroidUtilities.dp(6);
            layoutParams.bottomMargin = AndroidUtilities.dp(2);
            searchFrame.setLayoutParams(layoutParams);
            searchFrame.setClipToPadding(true);
            searchFrame.setClipChildren(true);

            ImageView searchIcon = new ImageView(parent);
            searchIcon.setScaleType(ImageView.ScaleType.CENTER);
            searchIcon.setImageResource(R.drawable.msg_search);
            searchIcon.setColorFilter(new PorterDuffColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY));
            searchFrame.addView(searchIcon, LayoutHelper.createFrame(48, 48, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL));

            EditTextBoldCursor searchField = new EditTextBoldCursor(parent);
            searchField.setHint(LocaleController.getString(R.string.NkSettingsSearchHint));
            searchField.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
            searchField.setHintTextColor(getThemedColor(Theme.key_windowBackgroundWhiteHintText));
            searchField.setSingleLine(true);
            searchField.setBackground(null);
            searchField.setInputType(InputType.TYPE_CLASS_TEXT);
            searchField.setLineColors(getThemedColor(Theme.key_windowBackgroundWhiteInputField), getThemedColor(Theme.key_windowBackgroundWhiteInputFieldActivated), getThemedColor(Theme.key_text_RedRegular));
            searchField.setPadding(AndroidUtilities.dp(LocaleController.isRTL ? 48 : 61), pad / 2, AndroidUtilities.dp(LocaleController.isRTL ? 61 : 48), pad / 2);
            searchField.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
            searchField.setLayoutParams(new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER_VERTICAL));
            searchFrame.addView(searchField);

            ImageView clearButton = new ImageView(parent);
            clearButton.setScaleType(ImageView.ScaleType.CENTER);
            clearButton.setImageResource(R.drawable.ic_close_white);
            clearButton.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
            clearButton.setColorFilter(new PorterDuffColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY));
            clearButton.setLayoutParams(new FrameLayout.LayoutParams(clearSize, clearSize, (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL));
            searchFrame.addView(clearButton);
            containerLayout.addView(searchFrame);

            AlertDialog.Builder builder = new AlertDialog.Builder(parent, getResourceProvider());
            builder.setView(containerLayout);
            builder.setNegativeButton(LocaleController.getString(R.string.Close), null);
            final AlertDialog dialog = builder.create();
            dialog.setOnShowListener(d -> {
                try {
                    searchField.requestFocus();
                    AndroidUtilities.showKeyboard(searchField);
                } catch (Exception ignore) {
                }
            });

            RecyclerListView searchListView = new RecyclerListView(parent);
            searchListView.setOverScrollMode(View.OVER_SCROLL_NEVER);
            searchListView.setLayoutManager(new LinearLayoutManager(parent, LinearLayoutManager.VERTICAL, false));

            var adapter = new RecyclerListView.SelectionAdapter() {
                @Override
                public boolean isEnabled(RecyclerView.ViewHolder holder) {
                    return true;
                }

                @NonNull
                @Override
                public RecyclerListView.Holder onCreateViewHolder(@NonNull ViewGroup parent1, int viewType) {
                    View view = new SettingsSearchCell(parent);
                    view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
                    return new RecyclerListView.Holder(view);
                }

                @Override
                public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
                    SettingsSearchCell cell = (SettingsSearchCell) holder.itemView;
                    SettingsSearchResult r = filtered.get(position);
                    String[] path = r.path2 != null ? new String[]{r.path1, r.path2} : new String[]{r.path1};
                    CharSequence titleToSet = r.searchTitle == null ? "" : r.searchTitle;
                    String q = currentQuery[0];
                    if (q != null && !q.isEmpty() && titleToSet.length() > 0) {
                        SpannableStringBuilder ss = new SpannableStringBuilder(titleToSet);
                        String lower = titleToSet.toString().toLowerCase();
                        String[] parts = q.split("\\s+");
                        int highlightColor = getThemedColor(Theme.key_windowBackgroundWhiteBlueText4);
                        for (String p : parts) {
                            if (p.isEmpty()) continue;
                            int idx = 0;
                            while (true) {
                                int found = lower.indexOf(p, idx);
                                if (found == -1) break;
                                try {
                                    ss.setSpan(new ForegroundColorSpan(highlightColor), found, found + p.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                                } catch (Exception ignore) {
                                }
                                idx = found + p.length();
                            }
                        }
                        titleToSet = ss;
                    }
                    cell.setTextAndValueAndIcon(titleToSet, path, r.iconResId, position < filtered.size() - 1);
                }

                @Override
                public int getItemCount() {
                    return filtered.size();
                }
            };

            searchListView.setAdapter(adapter);
            searchListView.setOnItemClickListener((v, position) -> {
                if (position < 0 || position >= filtered.size()) return;
                SettingsSearchResult r = filtered.get(position);
                // close the dialog (and keyboard) first, then open the page: presenting a page while
                // the dialog was still on top was ignored, so tapping a result did nothing
                AndroidUtilities.hideKeyboard(searchField);
                dialog.dismiss();
                AndroidUtilities.runOnUIThread(() -> {
                    try {
                        if (r.openRunnable != null) r.openRunnable.run();
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }, 150);
            });

            containerLayout.addView(searchListView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));

            searchField.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @SuppressLint("NotifyDataSetChanged")
                @Override
                public void afterTextChanged(Editable s) {
                    String q = s.toString().toLowerCase().trim();
                    currentQuery[0] = q;
                    filtered.clear();
                    if (q.isEmpty()) {
                        filtered.addAll(results);
                    } else {
                        String[] parts = q.split("\\s+");
                        for (SettingsSearchResult item : results) {
                            String title = item.searchTitle == null ? "" : item.searchTitle.toLowerCase();
                            boolean ok = true;
                            for (String p : parts) {
                                if (!title.contains(p)) {
                                    ok = false;
                                    break;
                                }
                            }
                            if (ok) filtered.add(item);
                        }
                    }
                    adapter.notifyDataSetChanged();
                    searchIcon.setVisibility(q.length() > 20 ? View.GONE : View.VISIBLE);
                    clearButton.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                }
            });

            clearButton.setOnClickListener(v -> {
                searchField.setText("");
                searchField.requestFocus();
                AndroidUtilities.showKeyboard(searchField);
            });
            clearButton.setVisibility(View.GONE);

            showDialog(dialog);
        } catch (Exception ignore) {
        }
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == generalRow) {
            presentFragment(new NekoGeneralSettingsActivity());
        } else if (position == appearanceRow) {
            presentFragment(new NekoGeneralSettingsActivity(NekoGeneralSettingsActivity.MODE_APPEARANCE));
        } else if (position == homeLayoutRow) {
            presentFragment(new HomeLayoutSettingsActivity());
        } else if (position == ayuMomentsRow) {
            presentFragment(new NekoAyuMomentsSettingsActivity());
        } else if (position == translatorRow) {
            presentFragment(new NekoGeneralSettingsActivity(true));
        } else if (position == accountRow) {
            presentFragment(new NekoAccountSettingsActivity());
        } else if (position == chatRow) {
            presentFragment(new NekoChatSettingsActivity());
        } else if (position == mediaRow) {
            presentFragment(new NekoChatSettingsActivity(NekoChatSettingsActivity.MODE_MEDIA));
        } else if (position == passcodeRow) {
            presentFragment(new NekoPasscodeSettingsActivity());
        } else if (position == experimentRow) {
            presentFragment(new NekoExperimentalSettingsActivity());
        } else if (position == debugRow) {
            presentFragment(new NekoDebugSettingsActivity());
        } else if (position == aboutPageRow) {
            presentFragment(new NekoAboutSettingsActivity());
        } else if (position == importSettingsRow) {
            DocumentSelectActivity activity = getDocumentSelectActivity(getParentActivity());
            presentFragment(activity);
        } else if (position == resetSettingsRow) {
            AlertUtil.showConfirm(getParentActivity(),
                    LocaleController.getString(R.string.ResetSettingsAlert),
                    R.drawable.msg_reset,
                    LocaleController.getString(R.string.Reset),
                    true,
                    () -> {
                        ApplicationLoader.applicationContext.getSharedPreferences("nekocloud", Activity.MODE_PRIVATE).edit().clear().commit();
                        ApplicationLoader.applicationContext.getSharedPreferences("nekox_config", Activity.MODE_PRIVATE).edit().clear().commit();
                        NkmrConfig.clear();
                        AppRestartHelper.triggerRebirth();
                    });
        } else if (position == exportSettingsRow) {
            backupSettings();
        }
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    protected String getActionBarTitle() {
        return LocaleController.getString(R.string.N_Config);
    }

    @Override
    protected String getKey() {
        return "about";
    }

    @Override
    protected void updateRows() {
        super.updateRows();

        categoriesRow = addRow("categories");
        generalRow = addRow("general");
        appearanceRow = addRow("appearance");
        homeLayoutRow = addRow("home_layout");
        ayuMomentsRow = addRow("ayumoments");
        translatorRow = addRow("translator");
        accountRow = addRow("account");
        chatRow = addRow("chat");
        mediaRow = addRow("chat_media");
        if (!PasscodeHelper.isSettingsHidden()) {
            passcodeRow = addRow("passcode");
        } else {
            passcodeRow = -1;
        }
        experimentRow = addRow("experiment");
        debugRow = addRow("debug");
        aboutPageRow = addRow("aboutPage");
        categories2Row = addRow();

        settingsRow = addRow("settings");
        importSettingsRow = addRow("importSettings");
        exportSettingsRow = addRow("exportSettings");
        resetSettingsRow = addRow("resetSettings");
        settings2Row = addRow();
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
                    if (position == importSettingsRow) {
                        textCell.setText(LocaleController.getString(R.string.ImportSettings), divider);
                    } else if (position == exportSettingsRow) {
                        textCell.setText(LocaleController.getString(R.string.BackupSettings), divider);
                    } else if (position == resetSettingsRow) {
                        textCell.setText(LocaleController.getString(R.string.ResetSettings), divider);
                    }
                    break;
                }
                case TYPE_HEADER: {
                    HeaderCell headerCell = (HeaderCell) holder.itemView;
                    if (position == categoriesRow) {
                        headerCell.setText(LocaleController.getString(R.string.Categories));
                    } else if (position == settingsRow) {
                        headerCell.setText(LocaleController.getString(R.string.N_Config));
                    }
                    break;
                }
                case TYPE_TEXT: {
                    TextCell textCell = (TextCell) holder.itemView;
                    if (position == generalRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.General), R.drawable.msg_media, divider);
                    } else if (position == appearanceRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.NagramAppearance), R.drawable.msg_theme, divider);
                    } else if (position == homeLayoutRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.HomeLayout), R.drawable.tabs_reorder, divider);
                    } else if (position == ayuMomentsRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.AyuMoments), R.drawable.msg2_reactions2, divider);
                    } else if (position == translatorRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.TranslationAndAI), R.drawable.msg_translate, divider);
                    } else if (position == accountRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.Account), R.drawable.msg_contacts, divider);
                    } else if (position == chatRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.Chat), R.drawable.msg_discussion, divider);
                    } else if (position == mediaRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.ChatMediaSettings), R.drawable.msg_photos, divider);
                    } else if (position == passcodeRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.PasscodeNeko), R.drawable.msg_secret, divider);
                    } else if (position == experimentRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.Experiment), R.drawable.msg_fave, divider);
                    } else if (position == debugRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.DebugMenu), R.drawable.baseline_bug_report_24, divider);
                    } else if (position == aboutPageRow) {
                        textCell.setTextAndIcon(LocaleController.getString(R.string.About), R.drawable.msg_info, divider);
                    }
                    break;
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == categories2Row || position == settings2Row) {
                return TYPE_SHADOW;
            } else if (position == categoriesRow || position == settingsRow) {
                return TYPE_HEADER;
            } else if (position > categoriesRow && position < categories2Row) {
                return TYPE_TEXT;
            } else if (position >= importSettingsRow && position < settings2Row) {
                return TYPE_SETTINGS;
            }
            return TYPE_SETTINGS;
        }
    }

    private void backupSettings() {
        Activity parentActivity = getParentActivity();
        if (parentActivity == null) {
            return;
        }
        BottomBuilder builder = new BottomBuilder(parentActivity);
        builder.addTitle(LocaleController.getString(R.string.BackupSettings), true);

        CheckBoxCell backupThemeCell = builder.addCheckBoxItem(
                LocaleController.getString(R.string.BackupThemeData),
                true,
                "",
                null
        );

        builder.addCancelButton();
        builder.addOkButton((it) -> {
            exportSettings(backupThemeCell.isChecked());
            return Unit.INSTANCE;
        });

        builder.show();
    }

    private void exportSettings(boolean backupThemeData) {
        try {
            DateFormat formatter = DateFormat.getDateTimeInstance();
            File cacheFile = new File(EnvUtil.getShareCachePath(), formatter.format(new Date()) + BackupFileHelper.SETTINGS_SUFFIX);
            FileUtil.writeUtf8String(backupSettingsJson(4, backupThemeData), cacheFile);
            ShareUtil.shareFile(getParentActivity(), cacheFile);
        } catch (JSONException e) {
            AlertUtil.showSimpleAlert(getParentActivity(), e);
        }
    }

    public static String backupSettingsJson() throws JSONException {
        return backupSettingsJson(4, true);
    }

    public static String backupSettingsJson(int indentSpaces) throws JSONException {
        return backupSettingsJson(indentSpaces, true);
    }

    public static String backupSettingsJson(int indentSpaces, boolean backupThemeData) throws JSONException {

        JSONObject configJson = new JSONObject();

        ArrayList<String> userconfig = new ArrayList<>();
        userconfig.add("saveIncomingPhotos");
        userconfig.add("passcodeHash");
        userconfig.add("passcodeType");
        userconfig.add("passcodeHash");
        userconfig.add("autoLockIn");
        userconfig.add("useFingerprint");
        spToJSON("userconfing", configJson, userconfig::contains);

        ArrayList<String> mainconfig = new ArrayList<>();
        mainconfig.add("saveToGallery");
        mainconfig.add("autoplayGifs");
        mainconfig.add("autoplayVideo");
        mainconfig.add("mapPreviewType");
        mainconfig.add("raiseToSpeak");
        mainconfig.add("customTabs");
        mainconfig.add("directShare");
        mainconfig.add("shuffleMusic");
        mainconfig.add("playOrderReversed");
        mainconfig.add("inappCamera");
        mainconfig.add("repeatMode");
        mainconfig.add("fontSize");
        mainconfig.add("bubbleRadius");
        mainconfig.add("ivFontSize");
        mainconfig.add("allowBigEmoji");
        mainconfig.add("streamMedia");
        mainconfig.add("saveStreamMedia");
        mainconfig.add("smoothKeyboard");
        mainconfig.add("pauseMusicOnRecord");
        mainconfig.add("streamAllVideo");
        mainconfig.add("streamMkv");
        mainconfig.add("suggestStickers");
        mainconfig.add("sortContactsByName");
        mainconfig.add("sortFilesByName");
        mainconfig.add("noSoundHintShowed");
        mainconfig.add("directShareHash");
        mainconfig.add("useThreeLinesLayout");
        mainconfig.add("archiveHidden");
        mainconfig.add("distanceSystemType");
        mainconfig.add("loopStickers");
        mainconfig.add("keepMedia");
        mainconfig.add("noStatusBar");
        mainconfig.add("lastKeepMediaCheckTime");
        mainconfig.add("searchMessagesAsListHintShows");
        mainconfig.add("searchMessagesAsListUsed");
        mainconfig.add("stickersReorderingHintUsed");
        mainconfig.add("textSelectionHintShows");
        mainconfig.add("scheduledOrNoSoundHintShows");
        mainconfig.add("lockRecordAudioVideoHint");
        mainconfig.add("disableVoiceAudioEffects");
        mainconfig.add("chatSwipeAction");

        if (backupThemeData) {
            mainconfig.add("theme");
            mainconfig.add("selectedAutoNightType");
            mainconfig.add("autoNightScheduleByLocation");
            mainconfig.add("autoNightBrighnessThreshold");
            mainconfig.add("autoNightDayStartTime");
            mainconfig.add("autoNightDayEndTime");
            mainconfig.add("autoNightSunriseTime");
            mainconfig.add("autoNightCityName");
            mainconfig.add("autoNightSunsetTime");
            mainconfig.add("autoNightLocationLatitude3");
            mainconfig.add("autoNightLocationLongitude3");
            mainconfig.add("autoNightLastSunCheckDay");
        }

        mainconfig.add("lang_code");

        spToJSON("mainconfig", configJson, mainconfig::contains);
        if (backupThemeData) {
            spToJSON("themeconfig", configJson, null);
        }

        spToJSON("nkmrcfg", configJson, key -> shouldTransferPreference("nkmrcfg", key));
        spToJSON("nekodialogconfig", configJson, null);

        return indentSpaces > 0 ? configJson.toString(indentSpaces) : configJson.toString();
    }

    private static void spToJSON(String sp, JSONObject object, Function<String, Boolean> filter) throws JSONException {
        SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences(sp, Activity.MODE_PRIVATE);
        JSONObject jsonConfig = new JSONObject();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            String key = entry.getKey();
            if (filter != null && !filter.apply(key)) continue;
            if (entry.getValue() instanceof Long) {
                key = key + "_long";
            } else if (entry.getValue() instanceof Float) {
                key = key + "_float";
            }
            jsonConfig.put(key, entry.getValue());
        }
        object.put(sp, jsonConfig);
    }

    private static boolean shouldTransferPreference(String preferencesName, String key) {
        return !"nkmrcfg".equals(preferencesName) || !EXCLUDED_NKMR_CONFIG_KEYS.contains(key);
    }

    private DocumentSelectActivity getDocumentSelectActivity(Activity parent) {
        DocumentSelectActivity fragment = new DocumentSelectActivity(false);
        fragment.setMaxSelectedFiles(1);
        fragment.setAllowPhoto(false);
        fragment.setDelegate(new DocumentSelectActivity.DocumentSelectActivityDelegate() {
            @Override
            public void didSelectFiles(DocumentSelectActivity activity, ArrayList<String> files, String caption, boolean notify, int scheduleDate) {
                activity.finishFragment();
                importSettings(parent, new File(files.get(0)));
            }

            @Override
            public void didSelectPhotos(ArrayList<SendMessagesHelper.SendingMediaInfo> photos, boolean notify, int scheduleDate) {
            }

            @Override
            public void startDocumentSelectActivity() {
            }
        });
        return fragment;
    }

    public static void importSettings(Context context, File settingsFile) {

        AlertUtil.showConfirm(context,
                LocaleController.getString(R.string.ImportSettingsAlert),
                R.drawable.baseline_security_24,
                LocaleController.getString(R.string.Import),
                true,
                () -> importSettingsConfirmed(context, settingsFile));

    }

    public static void importSettingsConfirmed(Context context, File settingsFile) {

        try {
            JsonObject configJson = GsonUtil.toJsonObject(FileUtil.readUtf8String(settingsFile));
            importSettings(configJson);

            AlertDialog restart = new AlertDialog(context, 0);
            restart.setTitle(LocaleController.getString(R.string.NekoX));
            restart.setMessage(LocaleController.getString(R.string.RestartAppToTakeEffect));
            restart.setPositiveButton(LocaleController.getString(R.string.OK), (__, ___) -> AppRestartHelper.triggerRebirth());
            restart.show();
        } catch (Exception e) {
            AlertUtil.showSimpleAlert(context, e);
        }

    }

    public static void importSettings(JsonObject configJson) throws JSONException {
        for (Map.Entry<String, JsonElement> element : configJson.entrySet()) {
            String preferencesName = element.getKey();
            SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences(preferencesName, Activity.MODE_PRIVATE);
            SharedPreferences.Editor editor = preferences.edit();
            for (Map.Entry<String, JsonElement> config : ((JsonObject) element.getValue()).entrySet()) {
                String key = config.getKey();
                String preferenceKey = key;
                if (preferenceKey.endsWith("_long")) {
                    preferenceKey = StringsKt.substringBeforeLast(preferenceKey, "_long", preferenceKey);
                } else if (preferenceKey.endsWith("_float")) {
                    preferenceKey = StringsKt.substringBeforeLast(preferenceKey, "_float", preferenceKey);
                }
                if (!shouldTransferPreference(preferencesName, preferenceKey)) {
                    continue;
                }
                JsonPrimitive value = (JsonPrimitive) config.getValue();
                if (value.isBoolean()) {
                    editor.putBoolean(key, value.getAsBoolean());
                } else if (value.isNumber()) {
                    boolean isLong = false;
                    boolean isFloat = false;
                    if (key.endsWith("_long")) {
                        key = StringsKt.substringBeforeLast(key, "_long", key);
                        isLong = true;
                    } else if (key.endsWith("_float")) {
                        key = StringsKt.substringBeforeLast(key, "_float", key);
                        isFloat = true;
                    }
                    if (isLong) {
                        editor.putLong(key, value.getAsLong());
                    } else if (isFloat) {
                        editor.putFloat(key, value.getAsFloat());
                    } else {
                        editor.putInt(key, value.getAsInt());
                    }
                } else {
                    editor.putString(key, value.getAsString());
                }
            }
            editor.commit();
        }
        NkmrConfig.compact();
    }
}
