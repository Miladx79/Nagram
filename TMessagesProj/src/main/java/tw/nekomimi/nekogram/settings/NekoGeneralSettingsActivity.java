package tw.nekomimi.nekogram.settings;

import static tw.nekomimi.nekogram.settings.NekoChatSettingsActivity.showConfigMenuAlert;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.text.TextPaint;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;

import org.openintents.openpgp.OpenPgpError;
import org.openintents.openpgp.util.OpenPgpApi;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsService;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.ActionBarLayout;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Cells.EmptyCell;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.NotificationsCheckCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SeekBarView;
import org.telegram.ui.Components.Switch;
import org.telegram.ui.Components.UndoView;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

import cn.hutool.core.util.StrUtil;
import kotlin.Unit;
import tw.nekomimi.nekogram.ui.BottomBuilder;
import tw.nekomimi.nekogram.NekoXConfig;
import tw.nekomimi.nekogram.ui.PopupBuilder;
import tw.nekomimi.nekogram.transtale.Translator;
import tw.nekomimi.nekogram.transtale.TranslatorKt;
import tw.nekomimi.nekogram.utils.AlertUtil;
import tw.nekomimi.nekogram.utils.PGPUtil;

import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.helpers.HiddenChatsHelper;
import tw.nekomimi.nekogram.helpers.TranscribeHelper;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.*;
import tw.nekomimi.nekogram.settings.cell.AvatarCornersPreviewCell;
import xyz.nextalone.nagram.NaConfig;
import xyz.nextalone.nagram.helper.AvatarCornersHelper;

@SuppressLint("RtlHardcoded")
public class NekoGeneralSettingsActivity extends BaseNekoXSettingsActivity {

    private ValueAnimator statusBarColorAnimator;

    /** N-Settings > General. */
    public static final int MODE_GENERAL = 0;
    /** N-Settings > Translation and AI (translator, AI tools, AI chat, voice-to-text). */
    public static final int MODE_TRANSLATOR = 1;
    /** N-Settings > Appearance (NagramXF layout: styles, avatars, chat blur, liquid glass). */
    public static final int MODE_APPEARANCE = 2;

    // rows of the Translation and AI page and of the Appearance page; every other row belongs to General
    private final ArrayList<AbstractConfigCell> translatorCells = new ArrayList<>();
    private final ArrayList<AbstractConfigCell> appearanceCells = new ArrayList<>();

    private AbstractConfigCell tr(AbstractConfigCell cell) {
        translatorCells.add(cell);
        return cell;
    }

    private AbstractConfigCell ap(AbstractConfigCell cell) {
        appearanceCells.add(cell);
        return cell;
    }

    private final CellGroup a = cellGroup = new CellGroup(this);

    // ---- General page (N-Settings > General)
    private final AbstractConfigCell header7 = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.General)));
    private final AbstractConfigCell disableUndoRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.disableUndo));
    private final AbstractConfigCell disableNumberRoundingRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.disableNumberRounding, "4.8K -> 4777"));
    private final AbstractConfigCell nameOrderRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NekoConfig.nameOrder, new String[]{
            LocaleController.getString("LastFirst", R.string.LastFirst),
            LocaleController.getString("FirstLast", R.string.FirstLast)
    }, null));
    private final AbstractConfigCell usePersianCalendarRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.usePersianCalendar, LocaleController.getString("UsePersiancalendarInfo")));
    private final AbstractConfigCell displayPersianCalendarByLatinRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.displayPersianCalendarByLatin));
    private final AbstractConfigCell autoPauseVideoRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.autoPauseVideo, LocaleController.getString("AutoPauseVideoAbout")));
    private final AbstractConfigCell inappCameraRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.inappCamera));
    private final AbstractConfigCell useSystemUnlockRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getUseSystemUnlock()));
    private final AbstractConfigCell customSavePathRow = cellGroup.appendCell(new ConfigCellTextInput(null, NekoConfig.customSavePath,
            LocaleController.getString("customSavePathHint", R.string.customSavePathHint), null,
            (input) -> input.matches("^[A-za-z0-9.]{1,255}$") || input.isEmpty() ? input : (String) NekoConfig.customSavePath.defaultValue));
    private final AbstractConfigCell divider7 = cellGroup.appendCell(new ConfigCellDivider());

    // profile and member list (entinyGram: Interface > Profile > User profile)
    private final AbstractConfigCell headerProfile = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.NagramProfileHeader)));
    private final AbstractConfigCell showIdAndDcRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.showIdAndDc));
    private final AbstractConfigCell showChatJoinDateRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getShowChatJoinDate(), LocaleController.getString(R.string.ShowChatJoinDateNotice)));
    private final AbstractConfigCell hideLinkedChannelInProfileRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getHideLinkedChannelInProfile(), LocaleController.getString(R.string.HideLinkedChannelInProfileNotice)));
    private final AbstractConfigCell openByUserIdRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getOpenByUserId(), LocaleController.getString(R.string.OpenByUserIdInfo)));
    private final AbstractConfigCell memberMessagesMenuRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getMemberMessagesMenu(), LocaleController.getString(R.string.MemberMessagesMenuDesc)));
    private final AbstractConfigCell editOwnTagMenuRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getEditOwnTagMenu(), LocaleController.getString(R.string.EditOwnTagMenuDesc)));
    private final AbstractConfigCell contactOriginalNameSettingsRow = cellGroup.appendCell(new ConfigCellCustom("ContactOriginalNameSettings", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true));
    private final AbstractConfigCell dividerProfile = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell header4 = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString("DialogsSettings")));
    private final AbstractConfigCell sortMenuRow = cellGroup.appendCell(new ConfigCellSelectBox("SortMenu", null, null, () -> {
        if (getParentActivity() == null) return;
        showDialog(showConfigMenuAlert(getParentActivity(), "SortMenu", new ArrayList<>() {{
            add(new ConfigCellTextCheck(NekoConfig.sortByUnread, null, LocaleController.getString(R.string.SortByUnread)));
            add(new ConfigCellTextCheck(NekoConfig.sortByUnmuted, null, LocaleController.getString(R.string.SortByUnmuted)));
            add(new ConfigCellTextCheck(NekoConfig.sortByUser, null, LocaleController.getString(R.string.SortByUser)));
            add(new ConfigCellTextCheck(NekoConfig.sortByContacts, null, LocaleController.getString(R.string.SortByContacts)));
        }}));
    }));
    private final AbstractConfigCell mediaPreviewRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.mediaPreview));
    private final AbstractConfigCell showUserIconsInChatsListRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getShowUserIconsInChatsList()));
    // last message preview under a spoiler
    private final AbstractConfigCell hideDialogPreviewRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getHideDialogPreview(), LocaleController.getString(R.string.HideDialogPreviewInfo)));
    private final AbstractConfigCell disableCommunityChatGroupingRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableCommunityChatGrouping()));
    private final AbstractConfigCell communityAvatarTapActionRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getCommunityAvatarTapAction(),
            new String[]{
                    LocaleController.getString(R.string.CommunityAvatarTapActionChat),
                    LocaleController.getString(R.string.CommunityAvatarTapActionCommunity),
                    LocaleController.getString(R.string.CommunityAvatarTapActionArrow),
            }, null));
    // tap a chat's avatar in the chat list to open the profile (from entinyGram)
    private final AbstractConfigCell dialogAvatarOpensProfileRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDialogAvatarOpensProfile(), LocaleController.getString(R.string.DialogAvatarOpensProfileInfo)));
    private final AbstractConfigCell openArchiveOnPullRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.openArchiveOnPull));
    private final AbstractConfigCell doNotUnarchiveBySwipeRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDoNotUnarchiveBySwipe()));
    private final AbstractConfigCell disableChatListSwipeGestureRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableChatListSwipeGesture()));
    private final AbstractConfigCell disableBotOpenButtonRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableBotOpenButton()));
    private final AbstractConfigCell hideFilterMuteAllRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getHideFilterMuteAll()));
    private final AbstractConfigCell forumMarkReadFromListRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getForumMarkReadFromList(), LocaleController.getString(R.string.ForumMarkReadFromListNotice)));
    private final AbstractConfigCell searchOpenLinkDirectlyRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getSearchOpenLinkDirectly(), LocaleController.getString(R.string.SearchOpenLinkDirectlyNotice)));
    private final AbstractConfigCell searchFoldDecoratedTextRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getSearchFoldDecoratedText(), LocaleController.getString(R.string.SearchFoldDecoratedTextNotice)));
    private final AbstractConfigCell divider4 = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerFolder = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.Folder)));
    private final AbstractConfigCell filterTabsPreviewRow = cellGroup.appendCell(new ConfigCellCustom("Folder", ConfigCellCustom.CUSTOM_ITEM_FilterTabsPreview, false));
    private final AbstractConfigCell tabsTitleTypeRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NekoConfig.tabsTitleType,
            new String[]{
                    LocaleController.getString("TabTitleTypeText", R.string.TabTitleTypeText),
                    LocaleController.getString("TabTitleTypeIcon", R.string.TabTitleTypeIcon),
                    LocaleController.getString("TabTitleTypeMix", R.string.TabTitleTypeMix)
            }, null));
    private final AbstractConfigCell tabStyleRow = cellGroup.appendCell(new ConfigCellSelectBox("TabStyle", NaConfig.INSTANCE.getTabStyle(),
            new String[]{
                    LocaleController.getString(R.string.Default),
                    LocaleController.getString(R.string.TabStylePure),
                    LocaleController.getString(R.string.TabStylePills),
            }, null));
    private final AbstractConfigCell tabStyleStrokeRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getTabStyleStroke()));
    private final AbstractConfigCell hideAllTabRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.hideAllTab, LocaleController.getString("HideAllTabAbout")));
    private final AbstractConfigCell ignoreMutedCountRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.ignoreMutedCount));
    private final AbstractConfigCell ignoreFolderCountRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getIgnoreFolderCount()));
    // entinyGram 77e51200 folder groups: the switch, and "Manage folder groups" while it is on
    private final AbstractConfigCell folderGroupsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getFolderGroups(), LocaleController.getString(R.string.FolderGroupsInfo)));
    private final AbstractConfigCell folderGroupsManageRow = cellGroup.appendCell(new ConfigCellCustom("FolderGroupsManage", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true));
    private final AbstractConfigCell suggestFolderAfterJoinRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getSuggestFolderAfterJoin(), LocaleController.getString(R.string.SuggestFolderAfterJoinInfo)));
    private final AbstractConfigCell addToFolderInFolderRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getAddToFolderInFolder(), LocaleController.getString(R.string.AddToFolderInFolderInfo)));
    private final AbstractConfigCell dividerFolder = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerPushService = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.Notifications)));
    private final AbstractConfigCell pushServiceTypeRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getPushServiceType(), new String[]{
            LocaleController.getString(R.string.PushServiceTypeInApp),
            LocaleController.getString(R.string.PushServiceTypeFCM),
            LocaleController.getString(R.string.PushServiceTypeUnified),
            LocaleController.getString(R.string.PushServiceTypeMicroG),
    }, null));
    private final AbstractConfigCell pushServiceTypeInAppDialogRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getPushServiceTypeInAppDialog()));
    private final AbstractConfigCell pushServiceTypeUnifiedGatewayRow = cellGroup.appendCell(new ConfigCellTextInput(null, NaConfig.INSTANCE.getPushServiceTypeUnifiedGateway(), null, null, (input) -> input.isEmpty() ? (String) NaConfig.INSTANCE.getPushServiceTypeUnifiedGateway().defaultValue : input));
    private final AbstractConfigCell disableNotificationBubblesRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.disableNotificationBubbles));
    private final AbstractConfigCell topicNotificationsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getTopicNotifications(), LocaleController.getString(R.string.TopicNotificationsDesc)));
    private final AbstractConfigCell silenceNonContactsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getSilenceNonContacts(), LocaleController.getString(R.string.SilenceNonContactsDesc)));
    private final AbstractConfigCell divider8 = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell header6 = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.PrivacyTitle)));
    private final AbstractConfigCell hidePhoneRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.hidePhone));
    private final AbstractConfigCell doNotShareMyPhoneNumberRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDoNotShareMyPhoneNumber()));
    private final AbstractConfigCell disableSystemAccountRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.disableSystemAccount));
    private final AbstractConfigCell disableSuggestionViewRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableSuggestionView()));
    private final AbstractConfigCell disableAutoWebLoginRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableAutoWebLogin()));
    private final AbstractConfigCell profileManagePrivacyRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getProfileManagePrivacy(), LocaleController.getString(R.string.ProfileManagePrivacyNotice)));
    private final AbstractConfigCell keepDraftsLocalRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getKeepDraftsLocal(), LocaleController.getString(R.string.KeepDraftsLocalDesc)));
    private final AbstractConfigCell disableFeedTelemetryRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableFeedTelemetry(), LocaleController.getString(R.string.DisableFeedTelemetryDesc)));
    private final AbstractConfigCell disableCallDebugUploadRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableCallDebugUpload(), LocaleController.getString(R.string.DisableCallDebugUploadDesc)));
    private final AbstractConfigCell sentryAnalyticsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getSentryAnalytics()));
    private final AbstractConfigCell divider6 = cellGroup.appendCell(new ConfigCellDivider());

    // entinyGram: Privacy > Anonymity > Hide numbers and notifications
    private final AbstractConfigCell headerStreamer = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.StreamerModeHeader)));
    private final AbstractConfigCell streamerHideOtherPhonesRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getStreamerHideOtherPhones(), LocaleController.getString(R.string.StreamerHideOtherPhonesDesc), LocaleController.getString(R.string.StreamerHideOtherPhonesShort)));
    private final AbstractConfigCell streamerHidePhoneInTitlesRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getStreamerHidePhoneInTitles(), LocaleController.getString(R.string.StreamerHidePhoneInTitlesDesc), LocaleController.getString(R.string.StreamerHidePhoneInTitlesShort)));
    private final AbstractConfigCell streamerHideNotificationContentRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getStreamerHideNotificationContent(), LocaleController.getString(R.string.StreamerHideNotificationContentDesc), LocaleController.getString(R.string.StreamerHideNotificationContentShort)));
    private final AbstractConfigCell dividerStreamer = cellGroup.appendCell(new ConfigCellDivider());

    // OctoGram biometric lock for single sections; NagramXTurbo hidden chats zone
    private final AbstractConfigCell headerLocks = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.NagramLocksHeader)));
    private final AbstractConfigCell biometricOpenArchiveRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getBiometricOpenArchive(), LocaleController.getString(R.string.BiometricLockDesc)));
    private final AbstractConfigCell biometricOpenSecretChatsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getBiometricOpenSecretChats()));
    private final AbstractConfigCell biometricOpenCallsLogRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getBiometricOpenCallsLog()));
    private final AbstractConfigCell biometricOpenSettingsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getBiometricOpenSettings()));
    // NagramXTurbo hidden chats zone (nothing changes until a zone password is set there)
    private final AbstractConfigCell hiddenChatsSettingsRow = cellGroup.appendCell(new ConfigCellCustom("HiddenChatsSettings", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true));
    private final AbstractConfigCell dividerLocks = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerConnection = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.Connection)));
    private final AbstractConfigCell customIpStrategyRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getCustomIpStrategy(),
            new String[]{
                    LocaleController.getString(R.string.Default),
                    LocaleController.getString(R.string.CustomIpStrategyIPV4),
                    LocaleController.getString(R.string.CustomIpStrategyIPV6),
                    LocaleController.getString(R.string.CustomIpStrategyAuto),
            }, null));
    private final AbstractConfigCell useSystemDNSRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.useSystemDNS));
    private final AbstractConfigCell customDoHRow = cellGroup.appendCell(new ConfigCellTextInput(null, NekoConfig.customDoH, "https://1.0.0.1/dns-query", null));
    private final AbstractConfigCell disableProxyWhenVpnEnabledRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableProxyWhenVpnEnabled()));
private final AbstractConfigCell defaultHlsVideoQualityRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getDefaultHlsVideoQuality(),
        new String[]{
                LocaleController.getString(R.string.QualityAuto),
                LocaleController.getString(R.string.QualityOriginal),
                LocaleController.getString(R.string.Quality1440),
                LocaleController.getString(R.string.Quality1080),
                LocaleController.getString(R.string.Quality720),
                LocaleController.getString(R.string.Quality144),
        }, null));
    private final AbstractConfigCell dividerConnection = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerProxy = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.NagramProxyHeader)));
    private final AbstractConfigCell proxyLinkSheetRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getProxyLinkSheet(), LocaleController.getString(R.string.ProxyLinkSheetDesc)));
    private final AbstractConfigCell proxyConnectChoiceRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getProxyConnectChoice(), LocaleController.getString(R.string.ProxyConnectChoiceDesc)));
    private final AbstractConfigCell proxyCopyShareAllRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getProxyCopyShareAll(), LocaleController.getString(R.string.ProxyCopyShareAllDesc)));
    private final AbstractConfigCell proxyListToolsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getProxyListTools(), LocaleController.getString(R.string.ProxyListToolsDesc)));
    private final AbstractConfigCell proxyAggressiveRotationRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getProxyAggressiveRotation(), LocaleController.getString(R.string.ProxyAggressiveRotationDesc)));
    private final AbstractConfigCell proxyServerInfoRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getProxyServerInfo(), LocaleController.getString(R.string.ProxyServerInfoDesc)));
    private final AbstractConfigCell dividerProxy = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerMap = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.NagramMap)));
    private final AbstractConfigCell useOSMDroidMapRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.useOSMDroidMap));
    private final AbstractConfigCell mapDriftingFixForGoogleMapsRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.mapDriftingFixForGoogleMaps));
    private final AbstractConfigCell mapPreviewRow = cellGroup.appendCell(new ConfigCellSelectBox(null, NekoConfig.mapPreviewProvider,
            new String[]{
                    LocaleController.getString("MapPreviewProviderTelegram", R.string.MapPreviewProviderTelegram),
                    LocaleController.getString("MapPreviewProviderYandex", R.string.MapPreviewProviderYandex),
                    LocaleController.getString("MapPreviewProviderNobody", R.string.MapPreviewProviderNobody)
            }, null));
    private final AbstractConfigCell dividerMap = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerAutoDownload = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString("AutoDownload")));
    private final AbstractConfigCell win32Row = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.disableAutoDownloadingWin32Executable));
    private final AbstractConfigCell archiveRow = cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.disableAutoDownloadingArchive));
    private final AbstractConfigCell dividerAutoDownload = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell header3 = cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString("OpenKayChain")));
    private final AbstractConfigCell pgpAppRow = cellGroup.appendCell(new ConfigCellCustom("OpenPGPApp", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true));
    private final AbstractConfigCell keyRow = cellGroup.appendCell(new ConfigCellTextDetail(NekoConfig.openPGPKeyId, (view, position) -> {
        requestKey(new Intent(OpenPgpApi.ACTION_GET_SIGN_KEY_ID));
    }, "0"));
    private final AbstractConfigCell divider3 = cellGroup.appendCell(new ConfigCellDivider());

    // ---- Translation and AI page (N-Settings > Translation and AI; entinyGram "Translation and AI")
    private final AbstractConfigCell headerTranslation = tr(cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.TranslatorSettingsTitle))));
    private final AbstractConfigCell translationProviderRow = tr(cellGroup.appendCell(new ConfigCellCustom("TranslationProvider", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true)));
    private final AbstractConfigCell translateToLangRow = tr(cellGroup.appendCell(new ConfigCellCustom("TransToLang", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true)));
    private final AbstractConfigCell translateInputToLangRow = tr(cellGroup.appendCell(new ConfigCellCustom("TransInputToLang", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true)));
    private final AbstractConfigCell doNotTranslateRow = tr(cellGroup.appendCell(new ConfigCellCustom("DoNotTranslate", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true)));
    private final AbstractConfigCell googleCloudTranslateKeyRow = tr(cellGroup.appendCell(new ConfigCellTextDetail(NekoConfig.googleCloudTranslateKey, (view, position) -> {
        customDialog_BottomInputString(position, NekoConfig.googleCloudTranslateKey, LocaleController.getString("GoogleCloudTransKeyNotice"), LocaleController.getString(R.string.LlmApiKey));
    }, LocaleController.getString("UsernameEmpty", R.string.UsernameEmpty))));
    private final AbstractConfigCell deepLxCustomApiRow = tr(cellGroup.appendCell(new ConfigCellTextInput(null, NaConfig.INSTANCE.getDeepLxCustomApi(), "", null)));
    private final AbstractConfigCell deepLApiKeyRow = tr(cellGroup.appendCell(new ConfigCellTextDetail(NaConfig.INSTANCE.getDeepLApiKey(), (view, position) -> {
        customDialog_BottomInputString(position, NaConfig.INSTANCE.getDeepLApiKey(), LocaleController.getString(R.string.DeepLApiKeyNotice), LocaleController.getString(R.string.LlmApiKey));
    }, LocaleController.getString("UsernameEmpty", R.string.UsernameEmpty))));
    private final AbstractConfigCell deepLFreeApiKeyRow = tr(cellGroup.appendCell(new ConfigCellTextDetail(NaConfig.INSTANCE.getDeepLFreeApiKey(), (view, position) -> {
        customDialog_BottomInputString(position, NaConfig.INSTANCE.getDeepLFreeApiKey(), LocaleController.getString(R.string.DeepLFreeApiKeyNotice), LocaleController.getString(R.string.LlmApiKey));
    }, LocaleController.getString("UsernameEmpty", R.string.UsernameEmpty))));
    private final AbstractConfigCell deepLFormalityRow = tr(cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getDeepLFormality(),
            new String[]{
                    LocaleController.getString(R.string.DeepLFormalityDefault),
                    LocaleController.getString(R.string.DeepLFormalityMore),
                    LocaleController.getString(R.string.DeepLFormalityLess),
            }, null)));
    private final AbstractConfigCell llmSettingsRow = tr(cellGroup.appendCell(new ConfigCellCustom("LLMSettings", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true)));
    private final AbstractConfigCell dividerTranslation = tr(cellGroup.appendCell(new ConfigCellDivider()));
    private final AbstractConfigCell headerTranslationOptions = tr(cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.TranslationOptionsHeader))));
    // NagramX-style translator options
    private final AbstractConfigCell showTranslateRow = tr(cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.showTranslate, null, LocaleController.getString(R.string.ShowTranslateButton))));
    private final AbstractConfigCell useTelegramTranslateInChatRow = tr(cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.useTelegramTranslateInChat)));
    private final AbstractConfigCell hideOriginAfterTranslationRow = tr(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getHideOriginAfterTranslation())));
    private final AbstractConfigCell autoTranslateRow = tr(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getAutoTranslate(), LocaleController.getString("AutoTranslateAbout"))));
    private final AbstractConfigCell autoTranslatePollsRow = tr(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getAutoTranslatePolls(), LocaleController.getString(R.string.AutoTranslatePollsAbout))));
    private final AbstractConfigCell keepFormattingRow = tr(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getKeepFormatting())));
    private final AbstractConfigCell dividerTranslationOptions = tr(cellGroup.appendCell(new ConfigCellDivider()));
    private final AbstractConfigCell headerAiTools = tr(cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.NagramAiToolsHeader))));
    private final AbstractConfigCell summarizeTextButtonRow = tr(cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getSummarizeTextButton(),
            new String[]{
                    LocaleController.getString(R.string.Default),
                    LocaleController.getString(R.string.SummarizeTextButtonDisable),
                    LocaleController.getString(R.string.SummarizeTextButtonAlways),
            }, null)));
    private final AbstractConfigCell disableAiEditorRow = tr(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableAiEditor())));
    private final AbstractConfigCell dividerAiTools = tr(cellGroup.appendCell(new ConfigCellDivider()));
    // AI Chat (Nagram XF): services, roles, history and web search
    private final AbstractConfigCell aiChatRow = tr(cellGroup.appendCell(new ConfigCellTextDetailIcon("AIChat", LocaleController.getString(R.string.AIChat), LocaleController.getString(R.string.AIChatInfo), R.drawable.ai_chat, true, () ->
            presentFragment(new com.exteragram.messenger.ai.ui.activities.AiPreferencesActivity()))));
    private final AbstractConfigCell dividerAiChat = tr(cellGroup.appendCell(new ConfigCellDivider()));
    // Voice-to-text with own API (Nagram XF TranscribeHelper)
    private final AbstractConfigCell headerTranscribe = tr(cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.VoiceToTextHeader))));
    private final AbstractConfigCell transcribeProviderRow = tr(cellGroup.appendCell(new ConfigCellSelectBox("TranscribeProviderShort", NaConfig.INSTANCE.getTranscribeProvider(), new String[]{
            LocaleController.getString(R.string.TranscribeProviderAuto),
            LocaleController.getString(R.string.TelegramPremium),
            LocaleController.getString(R.string.TranscribeProviderWorkersAI),
            LocaleController.getString(R.string.TranscribeProviderGemini),
            LocaleController.getString(R.string.TranscribeProviderOpenAI),
    }, null)));
    private final AbstractConfigCell transcribeProviderCfCredentialsRow = tr(cellGroup.appendCell(new ConfigCellCustom("CloudflareCredentials", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true)));
    private final AbstractConfigCell transcribeProviderGeminiApiKeyRow = tr(cellGroup.appendCell(new ConfigCellCustom("TranscribeProviderGeminiApiKey", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true)));
    private final AbstractConfigCell transcribeProviderOpenAiRow = tr(cellGroup.appendCell(new ConfigCellCustom("TranscribeProviderOpenAI", CellGroup.ITEM_TYPE_TEXT_SETTINGS_CELL, true)));
    private final AbstractConfigCell dividerTranscribe = tr(cellGroup.appendCell(new ConfigCellDivider()));

    // ---- Appearance page (N-Settings > Appearance; NagramXF NekoAppearanceSettingsActivity)
    private final AbstractConfigCell header5 = ap(cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.NagramAppearance))));
    private final AbstractConfigCell typefaceRow = ap(cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.typeface)));
    private final AbstractConfigCell transparentStatusBarRow = ap(cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.transparentStatusBar)));
    private final AbstractConfigCell switchStyleRow = ap(cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getSwitchStyle(), new String[]{
            LocaleController.getString(R.string.SwitchStyleTelegram),
            LocaleController.getString(R.string.SwitchStyleModern)
    }, null)));
    private final AbstractConfigCell notificationIconRow = ap(cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getNotificationIcon(), new String[]{
            LocaleController.getString("Official", R.string.Official),
            LocaleController.getString("Nagram", R.string.NekoX),
            LocaleController.getString("Nekogram", R.string.Nekogram)
    }, null)));
    private final AbstractConfigCell tabletModeRow = ap(cellGroup.appendCell(new ConfigCellSelectBox(null, NekoConfig.tabletMode, new String[]{
            LocaleController.getString(R.string.TabletModeDefault),
            LocaleController.getString(R.string.TabletModeBig),
            LocaleController.getString(R.string.Disable),
            LocaleController.getString(R.string.TabletModeSmall)
    }, null)));
    private final AbstractConfigCell iconDecorationRow = ap(cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getIconDecoration(), new String[]{
            LocaleController.getString("DependsOnDate", R.string.DependsOnDate),
            LocaleController.getString("Christmas", R.string.Christmas),
            LocaleController.getString("Valentine", R.string.Valentine),
            LocaleController.getString("HalloWeen", R.string.HalloWeen),
            LocaleController.getString("DecorationNone", R.string.DecorationNone),
    }, null)));
    private final AbstractConfigCell chatDecorationRow = ap(cellGroup.appendCell(new ConfigCellSelectBox(null, NaConfig.INSTANCE.getChatDecoration(), new String[]{
            LocaleController.getString("DependsOnDate", R.string.DependsOnDate),
            LocaleController.getString("Snowflakes", R.string.Snowflakes),
            LocaleController.getString("DecorationNone", R.string.DecorationNone),
    }, null)));
    private final AbstractConfigCell disablePredictiveBackAnimationRow = ap(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisablePredictiveBackAnimation())));
    private final AbstractConfigCell divider5 = ap(cellGroup.appendCell(new ConfigCellDivider()));
    private final AbstractConfigCell headerAvatars = ap(cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.NagramAvatarsHeader))));
    private final AbstractConfigCell avatarCornersRow = ap(cellGroup.appendCell(new ConfigCellCustom("AvatarCorners", ConfigCellCustom.CUSTOM_ITEM_AvatarCorners, true)));
    private final AbstractConfigCell disableProfileAvatarBlurRow = ap(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableProfileAvatarBlur())));
    private final AbstractConfigCell disableGooeyAvatarAnimationRow = ap(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableGooeyAvatarAnimation())));
    private final AbstractConfigCell divider0 = ap(cellGroup.appendCell(new ConfigCellDivider()));
    private final AbstractConfigCell header_chatblur = ap(cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.NagramChatBlurHeader))));
    private final AbstractConfigCell forceBlurInChatRow = ap(cellGroup.appendCell(new ConfigCellTextCheck(NekoConfig.forceBlurInChat)));
    private final AbstractConfigCell chatBlurAlphaValueRow = ap(cellGroup.appendCell(new ConfigCellCustom("ChatBlurAlphaValue", ConfigCellCustom.CUSTOM_ITEM_CharBlurAlpha, NekoConfig.forceBlurInChat.Bool())));
    private final AbstractConfigCell dividerChatBlur = ap(cellGroup.appendCell(new ConfigCellDivider()));
    private final AbstractConfigCell headerBlur = ap(cellGroup.appendCell(new ConfigCellHeader(LocaleController.getString(R.string.NagramLiquidGlassHeader))));
    private final AbstractConfigCell disableGlareEffectsRow = ap(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getDisableGlareEffects())));
    private final AbstractConfigCell liquidGlassAngleRow = ap(cellGroup.appendCell(new ConfigCellCustom("LiquidGlassAngle", ConfigCellCustom.CUSTOM_ITEM_LiquidGlassAngle, true)));
    private final AbstractConfigCell liquidGlassIntensityRow = ap(cellGroup.appendCell(new ConfigCellCustom("LiquidGlassIntensity", ConfigCellCustom.CUSTOM_ITEM_LiquidGlassIntensity, true)));
    private final AbstractConfigCell materialDesign3ChatHeaderRow = ap(cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getMaterialDesign3ChatHeader(), LocaleController.getString(R.string.MaterialDesign3ChatHeaderDes))));
    private final AbstractConfigCell dividerBlur = ap(cellGroup.appendCell(new ConfigCellDivider()));

    private ChatBlurAlphaSeekBar chatBlurAlphaSeekbar;
    private FilterTabsPreviewCell filterTabsPreviewCell;
    private AvatarCornersPreviewCell avatarCornersPreviewCell;

    private final int mode;

    public NekoGeneralSettingsActivity() {
        this(MODE_GENERAL);
    }

    /** true: the Translation and AI page; false: General. */
    public NekoGeneralSettingsActivity(boolean translatorOnly) {
        this(translatorOnly ? MODE_TRANSLATOR : MODE_GENERAL);
    }

    public NekoGeneralSettingsActivity(int mode) {
        this.mode = mode;
        updateRows();
    }

    public int getMode() {
        return mode;
    }

    public boolean isTranslatorOnly() {
        return mode == MODE_TRANSLATOR;
    }

    public boolean isAppearance() {
        return mode == MODE_APPEARANCE;
    }

    // OctoGram OctoPrivacySettingsUI.checkAvailability: a lock can be turned on only with a fingerprint set up,
    // and turning it off asks for the fingerprint
    private boolean onBiometricLockChanged(String key, Object newValue) {
        tw.nekomimi.nekogram.config.ConfigItem item;
        AbstractConfigCell row;
        if (key.equals(NaConfig.INSTANCE.getBiometricOpenArchive().getKey())) {
            item = NaConfig.INSTANCE.getBiometricOpenArchive();
            row = biometricOpenArchiveRow;
        } else if (key.equals(NaConfig.INSTANCE.getBiometricOpenSecretChats().getKey())) {
            item = NaConfig.INSTANCE.getBiometricOpenSecretChats();
            row = biometricOpenSecretChatsRow;
        } else if (key.equals(NaConfig.INSTANCE.getBiometricOpenCallsLog().getKey())) {
            item = NaConfig.INSTANCE.getBiometricOpenCallsLog();
            row = biometricOpenCallsLogRow;
        } else if (key.equals(NaConfig.INSTANCE.getBiometricOpenSettings().getKey())) {
            item = NaConfig.INSTANCE.getBiometricOpenSettings();
            row = biometricOpenSettingsRow;
        } else {
            return false;
        }
        final boolean enabled = (boolean) newValue;
        if (enabled) {
            tw.nekomimi.nekogram.helpers.BiometricLockHelper.reloadFingerprintState();
        }
        if (!tw.nekomimi.nekogram.helpers.BiometricLockHelper.hasFingerprintCached()) {
            item.setConfigBool(false);
            listAdapter.notifyItemChanged(cellGroup.rows.indexOf(row));
            org.telegram.ui.Components.BulletinFactory.of(this).createSimpleBulletin(R.raw.info, LocaleController.getString(R.string.BiometricUnavailable_Title), LocaleController.getString(R.string.BiometricUnavailable_Unavailable)).show();
            return true;
        }
        if (!enabled) {
            item.setConfigBool(true);
            listAdapter.notifyItemChanged(cellGroup.rows.indexOf(row));
            tw.nekomimi.nekogram.helpers.BiometricLockHelper.checkFingerprint(getParentActivity(), tw.nekomimi.nekogram.helpers.BiometricLockHelper.ACTION_EDIT_SETTINGS, () -> {
                item.setConfigBool(false);
                listAdapter.notifyItemChanged(cellGroup.rows.indexOf(row));
            });
        }
        return true;
    }

    private void applyTranslatorFilter() {
        if (mode == MODE_TRANSLATOR) {
            cellGroup.rows.removeIf(row -> !translatorCells.contains(row));
        } else if (mode == MODE_APPEARANCE) {
            cellGroup.rows.removeIf(row -> !appearanceCells.contains(row));
        } else {
            cellGroup.rows.removeIf(row -> translatorCells.contains(row) || appearanceCells.contains(row));
        }
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();

        updateRows();

        return true;
    }

    @SuppressLint("NewApi")
    @Override
    public View createView(Context context) {
        var superView = super.createView(context);

        listAdapter = new ListAdapter(context);

        if (listView.getItemAnimator() != null) {
            ((DefaultItemAnimator) listView.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        listView.setAdapter(listAdapter);
        listView.setItemSelectorColorProvider(position ->
                position == cellGroup.rows.indexOf(filterTabsPreviewRow) ? Color.TRANSPARENT : null);

        // Fragment: Set OnClick Callbacks
        listView.setOnItemClickListener((view, position, x, y) -> {
            AbstractConfigCell a = cellGroup.rows.get(position);
            if (a instanceof ConfigCellTextCheck) {
                ((ConfigCellTextCheck) a).onClick((TextCheckCell) view);
            } else if (a instanceof ConfigCellSelectBox) {
                ((ConfigCellSelectBox) a).onClick(view);
            } else if (a instanceof ConfigCellTextInput) {
                ((ConfigCellTextInput) a).onClick();
            } else if (a instanceof ConfigCellTextDetailIcon) {
                ((ConfigCellTextDetailIcon) a).onClick();
            } else if (a instanceof ConfigCellTextDetail) {
                RecyclerListView.OnItemClickListener o = ((ConfigCellTextDetail) a).onItemClickListener;
                if (o != null) {
                    try {
                        o.onItemClick(view, position);
                    } catch (Exception e) {
                    }
                }
            } else if (a instanceof ConfigCellCustom) { // Custom OnClick
                if (position == cellGroup.rows.indexOf(filterTabsPreviewRow)) {
                    return;
                }
                if (position == cellGroup.rows.indexOf(contactOriginalNameSettingsRow)) {
                    presentFragment(new NekoContactOriginalNameSettingsActivity());
                    return;
                }
                if (position == cellGroup.rows.indexOf(folderGroupsManageRow)) {
                    presentFragment(new tw.nekomimi.nekogram.folder.FolderGroupsActivity());
                    return;
                }
                if (position == cellGroup.rows.indexOf(hiddenChatsSettingsRow)) {
                    if (HiddenChatsHelper.hasPinForAccount(UserConfig.selectedAccount) && !HiddenChatsHelper.isUnlocked(UserConfig.selectedAccount)) {
                        HiddenChatsHelper.requestUnlock(getParentActivity(), LocaleController.getString(R.string.HiddenChatsEnterPassword), () ->
                                presentFragment(new HiddenChatsSettingsActivity()));
                    } else {
                        presentFragment(new HiddenChatsSettingsActivity());
                    }
                    return;
                }
                if (position == cellGroup.rows.indexOf(pgpAppRow)) {
                    PopupBuilder builder = new PopupBuilder(view);
                    builder.setTitle(LocaleController.getString("OpenPGPApp", R.string.OpenPGPApp));

                    builder.addSubItem(0, LocaleController.getString("None", R.string.None));

                    LinkedList<String> appsMap = new LinkedList<>();
                    appsMap.add("");

                    Intent intent = new Intent(OpenPgpApi.SERVICE_INTENT_2);
                    List<ResolveInfo> resInfo = getParentActivity().getPackageManager().queryIntentServices(intent, 0);

                    if (resInfo != null) {
                        for (ResolveInfo resolveInfo : resInfo) {
                            if (resolveInfo.serviceInfo == null) {
                                continue;
                            }

                            String packageName = resolveInfo.serviceInfo.packageName;
                            String simpleName = String.valueOf(resolveInfo.serviceInfo.loadLabel(getParentActivity().getPackageManager()));

                            builder.addSubItem(appsMap.size(), simpleName);
                            appsMap.add(packageName);

                        }
                    }

                    int selectedPgp = appsMap.indexOf(NekoConfig.openPGPApp.String());
                    if (selectedPgp >= 0) {
                        builder.setSelectedItem(selectedPgp);
                    }

                    builder.setDelegate((i) -> {
                        NekoConfig.openPGPApp.setConfigString(appsMap.get(i));
                        NekoConfig.openPGPKeyId.setConfigLong(0L);
                        listAdapter.notifyItemChanged(cellGroup.rows.indexOf(pgpAppRow));
                        listAdapter.notifyItemChanged(cellGroup.rows.indexOf(keyRow));

                        if (i > 0) PGPUtil.recreateConnection();
                    });

                    builder.show();
                } else if (position == cellGroup.rows.indexOf(translationProviderRow)) {
                    if (!((ConfigCellCustom) a).enabled) return;
                    PopupBuilder builder = new PopupBuilder(view);
                    builder.setTitle(LocaleController.getString("TranslationProvider", R.string.TranslationProvider));
                    int currentProvider = NekoConfig.translationProvider.Int();
                    int[] providers = Translator.getProviders();
                    int selected = -1;
                    for (int i = 0; i < providers.length; i++) {
                        if (providers[i] == currentProvider) {
                            selected = i;
                            break;
                        }
                    }
                    if (selected >= 0) {
                        builder.setSelectedItem(selected);
                    }

                    builder.setItems(Translator.getProviderNames(), (i, __) -> {
                        NekoConfig.translationProvider.setConfigInt(Translator.getProviders()[i]);
                        updateRows();
                        listAdapter.notifyItemChanged(position);
                        return Unit.INSTANCE;
                    });
                    builder.show();
                } else if (position == cellGroup.rows.indexOf(translateToLangRow) || position == cellGroup.rows.indexOf(translateInputToLangRow)) {
                    Translator.showTargetLangSelect(view, position == cellGroup.rows.indexOf(translateInputToLangRow), (locale) -> {
                        if (position == cellGroup.rows.indexOf(translateToLangRow)) {
                            if (locale.equals(LocaleController.getInstance().currentLocale)) {
                                NekoConfig.translateToLang.setConfigString("");
                            } else {
                                NekoConfig.translateToLang.setConfigString(TranslatorKt.getLocale2code(locale));
                            }
                        } else {
                            NekoConfig.translateInputLang.setConfigString(TranslatorKt.getLocale2code(locale));
                        }
                        listAdapter.notifyItemChanged(position);
                        return Unit.INSTANCE;
                    });
                } else if (position == cellGroup.rows.indexOf(llmSettingsRow)) {
                    presentFragment(new NekoLLMSettingsActivity());
                } else if (position == cellGroup.rows.indexOf(doNotTranslateRow)) {
                    presentFragment(new org.telegram.ui.RestrictedLanguagesSelectActivity());
                } else if (position == cellGroup.rows.indexOf(nameOrderRow)) {
                    LocaleController.getInstance().recreateFormatters();
                } else if (position == cellGroup.rows.indexOf(transcribeProviderCfCredentialsRow)) {
                    TranscribeHelper.showCfCredentialsDialog(this);
                } else if (position == cellGroup.rows.indexOf(transcribeProviderGeminiApiKeyRow)) {
                    TranscribeHelper.showGeminiApiKeyDialog(this);
                } else if (position == cellGroup.rows.indexOf(transcribeProviderOpenAiRow)) {
                    TranscribeHelper.showOpenAiCredentialsDialog(this);
                }
            }
        });
        listView.setOnItemLongClickListener((view, position, x, y) -> {
            var holder = listView.findViewHolderForAdapterPosition(position);
            if (holder != null && listAdapter.isEnabled(holder)) {
                createLongClickDialog(view, NekoGeneralSettingsActivity.this, mode == MODE_TRANSLATOR ? "translator" : mode == MODE_APPEARANCE ? "appearance" : "general", position);
                return true;
            }
            return false;
        });

        // Cells: Set OnSettingChanged Callbacks
        cellGroup.callBackSettingsChanged = (key, newValue) -> {
            if (onBiometricLockChanged(key, newValue)) {
                return;
            }
            if (key.equals(NaConfig.INSTANCE.getHideDialogPreview().getKey())) {
                xyz.nextalone.nagram.helper.DialogPreviewHelper.refresh();
            } else if (key.equals(NaConfig.INSTANCE.getProxyAggressiveRotation().getKey())) {
                xyz.nextalone.nagram.helper.ProxyRotationBoostHelper.onToggle();
            } else if (key.equals(NaConfig.INSTANCE.getProxyServerInfo().getKey())) {
                if (!(boolean) newValue) {
                    xyz.nextalone.nagram.helper.ProxyServerInfoHelper.clearCache();
                }
            } else if (key.equals(NaConfig.INSTANCE.getCustomIpStrategy().getKey())) {
                ConnectionsManager.ipStrategy = -1;
                for (int a : SharedConfig.activeAccounts) {
                    if (UserConfig.getInstance(a).isClientActivated()) {
                        ConnectionsManager.native_setIpStrategy(a, ConnectionsManager.getIpStrategy());
                    }
                }
            } else if (key.equals(NaConfig.INSTANCE.getDisableBotOpenButton().getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NaConfig.INSTANCE.getSwitchStyle().getKey())) {
                Switch.invalidateAll();
            } else if (key.equals(NekoConfig.inappCamera.getKey())) {
                SharedConfig.setInappCamera((boolean) newValue);
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NekoConfig.hidePhone.getKey())) {
                parentLayout.rebuildAllFragmentViews(false, false);
                getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
            } else if (key.equals(NekoConfig.transparentStatusBar.getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NekoConfig.hideProxySponsorChannel.getKey())) {
                for (int a : SharedConfig.activeAccounts) {
                    if (UserConfig.getInstance(a).isClientActivated()) {
                        MessagesController.getInstance(a).checkPromoInfo(true);
                    }
                }
            } else if (key.equals(NaConfig.INSTANCE.getDisableCommunityChatGrouping().getKey())) {
                for (int a : SharedConfig.activeAccounts) {
                    if (UserConfig.getInstance(a).isClientActivated()) {
                        MessagesController.getInstance(a).onCommunityChatGroupingChanged();
                    }
                }
            } else if (key.equals(NaConfig.INSTANCE.getNotificationIcon().getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NekoConfig.tabletMode.getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NekoConfig.usePersianCalendar.getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NekoConfig.displayPersianCalendarByLatin.getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NekoConfig.typeface.getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NekoConfig.disableSystemAccount.getKey())) {
                if ((boolean) newValue) {
                    getContactsController().deleteUnknownAppAccounts();
                } else {
                    for (int a : SharedConfig.activeAccounts) {
                        ContactsController.getInstance(a).checkAppAccount();
                    }
                }
            } else if (key.equals(NekoConfig.largeAvatarInDrawer.getKey())) {
                getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
                updateRows();
            } else if (key.equals(NekoConfig.avatarBackgroundBlur.getKey())) {
                getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
            } else if (key.equals(NekoConfig.avatarBackgroundDarken.getKey())) {
                getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
            } else if (NekoConfig.forceBlurInChat.getKey().equals(key)) {
                boolean enabled = (Boolean) newValue;
                if (chatBlurAlphaSeekbar != null)
                    chatBlurAlphaSeekbar.setEnabled(enabled);
                ((ConfigCellCustom) chatBlurAlphaValueRow).enabled = enabled;
            } else if (NekoConfig.useOSMDroidMap.getKey().equals(key)) {
                boolean enabled = (Boolean) newValue;
                ((ConfigCellTextCheck) mapDriftingFixForGoogleMapsRow).setEnabled(!enabled);
                listAdapter.notifyItemChanged(cellGroup.rows.indexOf(mapDriftingFixForGoogleMapsRow));
            } else if (key.equals(NekoConfig.useTelegramTranslateInChat.getKey())) {
                var cell = (TextSettingsCell) (listView.findViewHolderForAdapterPosition(cellGroup.rows.indexOf(translationProviderRow)).itemView);
                if (NekoConfig.useTelegramTranslateInChat.Bool()) {
                    NekoConfig.translationProvider.setConfigInt(Translator.providerTelegram);
                    ((ConfigCellCustom) translationProviderRow).setEnabled(false);
                    cell.setEnabled(false);
                } else {
                    ((ConfigCellCustom) translationProviderRow).setEnabled(true);
                    cell.setEnabled(true);
                }
                updateRows();
                listAdapter.notifyItemChanged(cellGroup.rows.indexOf(translationProviderRow));
            } else if (key.equals(NaConfig.INSTANCE.getLlmProvider().getKey())) {
                // Rebuild LLM rows to show/hide API format and URL
                updateRows();
                listAdapter.notifyDataSetChanged();
            } else if (key.equals(NaConfig.INSTANCE.getPushServiceType().getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NaConfig.INSTANCE.getPushServiceTypeInAppDialog().getKey())) {
                ApplicationLoader.applicationContext.stopService(new Intent(ApplicationLoader.applicationContext, NotificationsService.class));
                ApplicationLoader.startPushService();
            } else if (key.equals(NaConfig.INSTANCE.getPushServiceTypeUnifiedGateway().getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NaConfig.INSTANCE.getSentryAnalytics().getKey())) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
            } else if (key.equals(NaConfig.INSTANCE.getTabStyleStroke().getKey())) {
                getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            } else if (key.equals(NaConfig.INSTANCE.getFolderGroups().getKey())) {
                // show or hide "Manage folder groups", and rebuild the folder tabs of every account
                updateRows();
                for (int a : SharedConfig.activeAccounts) {
                    if (UserConfig.getInstance(a).isClientActivated()) {
                        NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.dialogFiltersUpdated);
                    }
                }
            } else if (key.equals(NekoConfig.hideAllTab.getKey())) {
                getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            } else if (key.equals(NekoConfig.tabsTitleType.getKey())) {
                getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            } else if (key.equals(NaConfig.INSTANCE.getTabStyle().getKey())) {
                getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            } else if (key.equals(NaConfig.INSTANCE.getIgnoreFolderCount().getKey())) {
                getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            } else if (key.equals(NekoConfig.ignoreMutedCount.getKey())) {
                getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            } else if (key.equals(NaConfig.INSTANCE.getMaterialDesign3ChatHeader().getKey())) {
                parentLayout.rebuildAllFragmentViews(false, false);
            }
        };

        //Cells: Set ListAdapter
        cellGroup.setListAdapter(listView, listAdapter);

        return superView;
    }

    private void requestKey(Intent data) {

        PGPUtil.post(() -> PGPUtil.api.executeApiAsync(data, null, null, result -> {

            switch (result.getIntExtra(OpenPgpApi.RESULT_CODE, OpenPgpApi.RESULT_CODE_ERROR)) {

                case OpenPgpApi.RESULT_CODE_SUCCESS: {

                    long keyId = result.getLongExtra(OpenPgpApi.EXTRA_SIGN_KEY_ID, 0L);
                    NekoConfig.openPGPKeyId.setConfigLong(keyId);

                    listAdapter.notifyItemChanged(cellGroup.rows.indexOf(keyRow));

                    break;
                }
                case OpenPgpApi.RESULT_CODE_USER_INTERACTION_REQUIRED: {

                    PendingIntent pi = result.getParcelableExtra(OpenPgpApi.RESULT_INTENT);
                    try {
                        Activity act = (Activity) getParentActivity();
                        act.startIntentSenderFromChild(
                                act, pi.getIntentSender(),
                                114, null, 0, 0, 0);
                    } catch (IntentSender.SendIntentException e) {
                        Log.e(OpenPgpApi.TAG, "SendIntentException", e);
                    }
                    break;
                }
                case OpenPgpApi.RESULT_CODE_ERROR: {
                    OpenPgpError error = result.getParcelableExtra(OpenPgpApi.RESULT_ERROR);
                    AlertUtil.showToast(error.getMessage());
                    break;
                }
            }

        }));


    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode == 114 && resultCode == Activity.RESULT_OK) {
            requestKey(data);
        }
    }

    private static class OpenPgpProviderEntry {
        private String packageName;
        private String simpleName;
        private Intent intent;

        OpenPgpProviderEntry(String packageName, String simpleName) {
            this.packageName = packageName;
            this.simpleName = simpleName;
        }

        OpenPgpProviderEntry(String packageName, String simpleName, Intent intent) {
            this(packageName, simpleName);
            this.intent = intent;
        }

        @Override
        public String toString() {
            return simpleName;
        }
    }

    @Override
    public int getBaseGuid() {
        return 12000;
    }

    @Override
    public int getDrawable() {
        if (mode == MODE_TRANSLATOR) return R.drawable.msg_translate;
        if (mode == MODE_APPEARANCE) return R.drawable.msg_theme;
        return R.drawable.msg_media;
    }

    @Override
    public String getTitle() {
        if (mode == MODE_TRANSLATOR) {
            return LocaleController.getString(R.string.TranslationAndAI);
        }
        if (mode == MODE_APPEARANCE) {
            return LocaleController.getString(R.string.NagramAppearance);
        }
        return LocaleController.getString("General", R.string.General);
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> themeDescriptions = new ArrayList<>();
        themeDescriptions.add(new ThemeDescription(listView, ThemeDescription.FLAG_CELLBACKGROUNDCOLOR, new Class[]{EmptyCell.class, TextSettingsCell.class, TextCheckCell.class, HeaderCell.class, TextDetailSettingsCell.class, NotificationsCheckCell.class, FilterTabsPreviewCell.class, AvatarCornersPreviewCell.class}, null, null, null, Theme.key_windowBackgroundWhite));
        themeDescriptions.add(new ThemeDescription(fragmentView, ThemeDescription.FLAG_BACKGROUND, null, null, null, null, Theme.key_windowBackgroundGray));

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

    //impl ListAdapter
    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial, boolean divider) {
            AbstractConfigCell a = cellGroup.rows.get(position);
            if (a != null) {
                if (a instanceof ConfigCellCustom) {
                    // Custom binds
                    if (holder.itemView instanceof TextSettingsCell) {
                        TextSettingsCell textCell = (TextSettingsCell) holder.itemView;
                        if (position == cellGroup.rows.indexOf(translationProviderRow)) {
                            String value = Translator.getProviderName(NekoConfig.translationProvider.Int());
                            textCell.setTextAndValue(LocaleController.getString("TranslationProvider", R.string.TranslationProvider), value, divider);
                            textCell.setCanDisable(true);
                            if (NekoConfig.useTelegramTranslateInChat.Bool()) textCell.setEnabled(false);
                        } else if (position == cellGroup.rows.indexOf(pgpAppRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.OpenPGPApp), NekoXConfig.getOpenPGPAppName(), divider);
                        } else if (position == cellGroup.rows.indexOf(translateToLangRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.TransToLang), NekoXConfig.formatLang(NekoConfig.translateToLang.String()), divider);
                        } else if (position == cellGroup.rows.indexOf(translateInputToLangRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.TransInputToLang), NekoXConfig.formatLang(NekoConfig.translateInputLang.String()), divider);
                        } else if (position == cellGroup.rows.indexOf(llmSettingsRow)) {
                            textCell.setTextAndValue(LocaleController.getString("LLMTranslatorSettings", R.string.LLMTranslatorSettings), "", divider);
                        } else if (position == cellGroup.rows.indexOf(doNotTranslateRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.DoNotTranslate), "", divider);
                        } else if (position == cellGroup.rows.indexOf(contactOriginalNameSettingsRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.ContactOriginalNameSettings), "", divider);
                        } else if (position == cellGroup.rows.indexOf(folderGroupsManageRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.FolderGroupsManage), "", divider);
                        } else if (position == cellGroup.rows.indexOf(hiddenChatsSettingsRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.HiddenChatsSettings), "", divider);
                        } else if (position == cellGroup.rows.indexOf(transcribeProviderCfCredentialsRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.CloudflareCredentials), "", divider);
                        } else if (position == cellGroup.rows.indexOf(transcribeProviderGeminiApiKeyRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.TranscribeProviderGeminiApiKey), "", divider);
                        } else if (position == cellGroup.rows.indexOf(transcribeProviderOpenAiRow)) {
                            textCell.setTextAndValue(LocaleController.getString(R.string.TranscribeProviderOpenAI), "", divider);
                        }
                    } else if (holder.itemView instanceof FilterTabsPreviewCell) {
                        ((FilterTabsPreviewCell) holder.itemView).updateTabs(false);
                    } else if (holder.itemView instanceof AvatarCornersPreviewCell) {
                        ((AvatarCornersPreviewCell) holder.itemView).updatePreview();
                    }
                } else {
                    // Default binds
                    a.onBindViewHolder(holder);
                }
                // Other things
            }
        }

        @Override
        public View onCreateViewHolderView(int viewType) {
            View view = null;
            if (viewType == ConfigCellCustom.CUSTOM_ITEM_CharBlurAlpha) {
                view = chatBlurAlphaSeekbar = new ChatBlurAlphaSeekBar(mContext);
                chatBlurAlphaSeekbar.setEnabled(NekoConfig.forceBlurInChat.Bool());
            }
            if (viewType == ConfigCellCustom.CUSTOM_ITEM_FilterTabsPreview) {
                view = filterTabsPreviewCell = new FilterTabsPreviewCell(mContext, currentAccount);
            }
            if (viewType == ConfigCellCustom.CUSTOM_ITEM_LiquidGlassAngle) {
                view = new LiquidGlassSeekBar(mContext, true);
            } else if (viewType == ConfigCellCustom.CUSTOM_ITEM_LiquidGlassIntensity) {
                view = new LiquidGlassSeekBar(mContext, false);
            } else if (viewType == ConfigCellCustom.CUSTOM_ITEM_AvatarCorners) {
                view = avatarCornersPreviewCell = new AvatarCornersPreviewCell(mContext, currentAccount, () -> {
                    tooltip.showWithAction(0, UndoView.ACTION_NEED_RESATRT, null, null);
                });
            }
            if (view != null) {
                return view;
            }
            return super.onCreateViewHolderView(viewType);
        }
    }

    @Override
    protected void setCanNotChange() {
        super.setCanNotChange();

        if (NekoConfig.useOSMDroidMap.Bool())
            ((ConfigCellTextCheck) mapDriftingFixForGoogleMapsRow).setEnabled(false);

        if (NekoConfig.useTelegramTranslateInChat.Bool())
            ((ConfigCellCustom) translationProviderRow).setEnabled(false);

        // Control LLM config rows visibility
        boolean isLLMProvider = NekoConfig.translationProvider.Int() == Translator.providerLLM;
        boolean isDeepLProvider = NekoConfig.translationProvider.Int() == Translator.providerDeepL;
        boolean isDeepLOfficialProvider = NekoConfig.translationProvider.Int() == Translator.providerDeepLOfficial;
        boolean isDeepLFreeProvider = NekoConfig.translationProvider.Int() == Translator.providerDeepLFree;
        boolean isGoogleCloudProvider = NekoConfig.translationProvider.Int() == Translator.providerGoogle;

        cellGroup.rows.remove(folderGroupsManageRow);
        int folderGroupsIndex = cellGroup.rows.indexOf(folderGroupsRow);
        if (folderGroupsIndex >= 0 && NaConfig.INSTANCE.getFolderGroups().Bool()) {
            cellGroup.rows.add(folderGroupsIndex + 1, folderGroupsManageRow);
        }

        cellGroup.rows.remove(llmSettingsRow);
        cellGroup.rows.remove(deepLxCustomApiRow);
        cellGroup.rows.remove(deepLApiKeyRow);
        cellGroup.rows.remove(deepLFreeApiKeyRow);
        cellGroup.rows.remove(deepLFormalityRow);
        cellGroup.rows.remove(googleCloudTranslateKeyRow);

        if (isLLMProvider) {
            int insertIndex = cellGroup.rows.indexOf(doNotTranslateRow) + 1;
            cellGroup.rows.add(insertIndex, llmSettingsRow);
        } else if (isDeepLProvider) {
            int insertIndex = cellGroup.rows.indexOf(doNotTranslateRow) + 1;
            cellGroup.rows.add(insertIndex, deepLxCustomApiRow);
            cellGroup.rows.add(insertIndex + 1, deepLFormalityRow);
        } else if (isDeepLOfficialProvider) {
            int insertIndex = cellGroup.rows.indexOf(doNotTranslateRow) + 1;
            cellGroup.rows.add(insertIndex, deepLApiKeyRow);
            cellGroup.rows.add(insertIndex + 1, deepLFormalityRow);
        } else if (isDeepLFreeProvider) {
            int insertIndex = cellGroup.rows.indexOf(doNotTranslateRow) + 1;
            cellGroup.rows.add(insertIndex, deepLFreeApiKeyRow);
            cellGroup.rows.add(insertIndex + 1, deepLFormalityRow);
        } else if (isGoogleCloudProvider) {
            int insertIndex = cellGroup.rows.indexOf(doNotTranslateRow) + 1;
            cellGroup.rows.add(insertIndex, googleCloudTranslateKeyRow);
        }

        applyTranslatorFilter();
        addRowsToMap();
    }

    //Custom dialogs

    private void customDialog_BottomInputString(int position, ConfigItem bind, String subtitle, String hint) {
        BottomBuilder builder = new BottomBuilder(getParentActivity());

        builder.addTitle(
                LocaleController.getString(bind.getKey()),
                subtitle
        );

        EditText keyField = builder.addEditText(hint);

        if (StrUtil.isNotBlank(bind.String())) {
            keyField.setText(bind.String());
        }

        builder.addCancelButton();

        builder.addOkButton((it) -> {

            String key = keyField.getText().toString();

            if (StrUtil.isBlank(key)) key = null;

            bind.setConfigString(key);

            listAdapter.notifyItemChanged(position);

            return Unit.INSTANCE;

        });

        builder.show();

        keyField.requestFocus();
        AndroidUtilities.showKeyboard(keyField);
    }

    private class ChatBlurAlphaSeekBar extends FrameLayout {

        private final SeekBarView sizeBar;
        private final TextPaint textPaint;
        private boolean enabled = true;

        public ChatBlurAlphaSeekBar(Context context) {
            super(context);

            setWillNotDraw(false);

            textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setTextSize(AndroidUtilities.dp(16));

            sizeBar = new SeekBarView(context);
            sizeBar.setReportChanges(true);
            sizeBar.setDelegate(new SeekBarView.SeekBarViewDelegate() {
                @Override
                public void onSeekBarDrag(boolean stop, float progress) {
                    NekoConfig.chatBlueAlphaValue.setConfigInt(Math.min(255, (int) (255 * progress)));
                    invalidate();
                }

                @Override
                public void onSeekBarPressed(boolean pressed) {

                }
            });
            sizeBar.setOnTouchListener((v, event) -> !enabled);
            sizeBar.setProgress(NekoConfig.chatBlueAlphaValue.Int());
            addView(sizeBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 38, Gravity.LEFT | Gravity.TOP, 9, 5, 43, 11));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            textPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteValueText));
            canvas.drawText(String.valueOf(NekoConfig.chatBlueAlphaValue.Int()), getMeasuredWidth() - AndroidUtilities.dp(39), AndroidUtilities.dp(28), textPaint);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            sizeBar.setProgress((NekoConfig.chatBlueAlphaValue.Int() / 255.0f));
        }

        @Override
        public void invalidate() {
            super.invalidate();
            sizeBar.invalidate();
        }

        @Override
        public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            this.enabled = enabled;
            sizeBar.setAlpha(enabled ? 1.0f : 0.5f);
            textPaint.setAlpha((int) ((enabled ? 1.0f : 0.3f) * 255));
            this.invalidate();
        }
    }

    private class LiquidGlassSeekBar extends FrameLayout {
        private final SeekBarView bar;
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final boolean angle;

        LiquidGlassSeekBar(Context context, boolean angle) {
            super(context);
            this.angle = angle;
            setWillNotDraw(false);
            textPaint.setTextSize(AndroidUtilities.dp(14));
            bar = new SeekBarView(context);
            bar.setReportChanges(true);
            bar.setDelegate(new SeekBarView.SeekBarViewDelegate() {
                @Override
                public void onSeekBarDrag(boolean stop, float progress) {
                    if (angle) {
                        NaConfig.INSTANCE.getLiquidGlassAngle().setConfigInt(Math.round(progress * 360f));
                    } else {
                        NaConfig.INSTANCE.getLiquidGlassIntensity().setConfigInt(Math.round(progress * 150f));
                    }
                    invalidate();
                }

                @Override
                public void onSeekBarPressed(boolean pressed) {}
            });
            addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 38, Gravity.LEFT | Gravity.TOP, 12, 23, 52, 5));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            textPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            canvas.drawText(LocaleController.getString(angle ? R.string.LiquidGlassAngle : R.string.LiquidGlassIntensity), AndroidUtilities.dp(21), AndroidUtilities.dp(20), textPaint);
            textPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteValueText));
            String value = angle ? NaConfig.INSTANCE.getLiquidGlassAngle().Int() + "°" : NaConfig.INSTANCE.getLiquidGlassIntensity().Int() + "%";
            canvas.drawText(value, getMeasuredWidth() - AndroidUtilities.dp(47), AndroidUtilities.dp(47), textPaint);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(66), MeasureSpec.EXACTLY));
            float value = angle ? NaConfig.INSTANCE.getLiquidGlassAngle().Int() / 360f : NaConfig.INSTANCE.getLiquidGlassIntensity().Int() / 150f;
            bar.setProgress(value);
        }
    }
}
