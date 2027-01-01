package xyz.nextalone.nagram

import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import tw.nekomimi.nekogram.config.ConfigItem
import xyz.nextalone.nagram.helper.AvatarCornersHelper
import xyz.nextalone.nagram.helper.DoubleTap
import tw.nekomimi.nekogram.config.ConfigItemKeyLinked
import java.io.ByteArrayInputStream
import java.io.ObjectInputStream
import androidx.core.net.toUri


object NaConfig {
    const val TAG =
        "NextAlone"
    val preferences: SharedPreferences =
        NkmrConfig.preferences
    val sync =
        Any()
    private var configLoaded =
        false
    private val configs =
        ArrayList<ConfigItem>()

    // Configs
    val forceCopy =
        addConfig(
            "ForceCopy",
            ConfigItem.configTypeBool,
            true
        )
    // feat-a: ported features
    val noMessageSelectionLimit =
        addConfig(
            "NoMessageSelectionLimit",
            ConfigItem.configTypeBool,
            true
        )
    val stripTrackingOnOpen =
        addConfig(
            "StripTrackingOnOpen",
            ConfigItem.configTypeBool,
            true
        )
    val stripTrackingOnPaste =
        addConfig(
            "StripTrackingOnPaste",
            ConfigItem.configTypeBool,
            true
        )
    val transcribeProvider =
        addConfig(
            "TranscribeProvider",
            ConfigItem.configTypeInt,
            0
        )
    val transcribeProviderCfAccountID =
        addConfig(
            "TranscribeProviderCfAccountID",
            ConfigItem.configTypeString,
            ""
        )
    val transcribeProviderCfApiToken =
        addConfig(
            "TranscribeProviderCfApiToken",
            ConfigItem.configTypeString,
            ""
        )
    val transcribeProviderGeminiApiKey =
        addConfig(
            "TranscribeProviderGeminiApiKey",
            ConfigItem.configTypeString,
            ""
        )
    val transcribeProviderGeminiPrompt =
        addConfig(
            "TranscribeProviderGeminiPrompt",
            ConfigItem.configTypeString,
            ""
        )
    val transcribeProviderOpenAiApiBase =
        addConfig(
            "TranscribeProviderOpenAiApiBase",
            ConfigItem.configTypeString,
            ""
        )
    val transcribeProviderOpenAiModel =
        addConfig(
            "TranscribeProviderOpenAiModel",
            ConfigItem.configTypeString,
            ""
        )
    val transcribeProviderOpenAiApiKey =
        addConfig(
            "TranscribeProviderOpenAiApiKey",
            ConfigItem.configTypeString,
            ""
        )
    val transcribeProviderOpenAiPrompt =
        addConfig(
            "TranscribeProviderOpenAiPrompt",
            ConfigItem.configTypeString,
            ""
        )
    val editPendingMessages =
        addConfig(
            "EditPendingMessages",
            ConfigItem.configTypeBool,
            true
        )
    val disableSecondAddress =
        addConfig(
            "disableSecondAddress",
            ConfigItem.configTypeBool,
            true
        )
    val showInvertReply =
        addConfig(
            "InvertReply",
            ConfigItem.configTypeBool,
            false
        )
    val showGreatOrPoor =
        addConfig(
            "GreatOrPoor",
            ConfigItem.configTypeBool,
            false
        )
    val showTextBold =
        addConfig(
            "TextBold",
            ConfigItem.configTypeBool,
            true
        )
    val showTextItalic =
        addConfig(
            "TextItalic",
            ConfigItem.configTypeBool,
            true
        )
    val showTextMono =
        addConfig(
            "TextMonospace",
            ConfigItem.configTypeBool,
            true
        )
    val showTextStrikethrough =
        addConfig(
            "TextStrikethrough",
            ConfigItem.configTypeBool,
            true
        )
    val showTextUnderline =
        addConfig(
            "TextUnderline",
            ConfigItem.configTypeBool,
            true
        )
    val showTextQuote =
        addConfig(
            "TextQuote",
            ConfigItem.configTypeBool,
            true
        )
    val showTextSpoiler =
        addConfig(
            "TextSpoiler",
            ConfigItem.configTypeBool,
            true
        )
    val showTextCreateLink =
        addConfig(
            "TextLink",
            ConfigItem.configTypeBool,
            true
        )
    val showTextCreateMention =
        addConfig(
            "TextCreateMention",
            ConfigItem.configTypeBool,
            true
        )
    val showTextRegular =
        addConfig(
            "TextRegular",
            ConfigItem.configTypeBool,
            true
        )
    val combineMessage =
        addConfig(
            "CombineMessage",
            ConfigItem.configTypeInt,
            0
        )
    val showTextUndoRedo =
        addConfig(
            "TextUndoRedo",
            ConfigItem.configTypeBool,
            false
        )
    val noiseSuppressAndVoiceEnhance =
        addConfig(
            "NoiseSuppressAndVoiceEnhance",
            ConfigItem.configTypeBool,
            false
        )
    // NagramX 1257: off by default, "Forward" > long press opens the forward submenu that has it
    val showNoQuoteForward =
        addConfig(
            "NoQuoteForward",
            ConfigItem.configTypeBool,
            false
        )
    val showReplyInPrivate =
        addConfig(
            "ReplyInPrivate",
            ConfigItem.configTypeBool,
            false
        )
    val showRepeatAsCopy =
        addConfig(
            "RepeatAsCopy",
            ConfigItem.configTypeBool,
            false
        )
    val doubleTapActionIncoming =
        addConfig(
            "DoubleTapActionIncoming",
            ConfigItem.configTypeInt,
            0
        )
    val doubleTapActionOutgoing =
        addConfig(
            "DoubleTapActionOutgoing",
            ConfigItem.configTypeInt,
            0
        )
    val showCopyPhoto =
        addConfig(
            "CopyPhoto",
            ConfigItem.configTypeBool,
            false
        )
    val showReactions =
        addConfig(
            "Reactions",
            ConfigItem.configTypeBool,
            true
        )
    val showServicesTime =
        addConfig(
            "ShowServicesTime",
            ConfigItem.configTypeBool,
            true
        )
    val customTitle =
        addConfig(
            "CustomTitle",
            ConfigItem.configTypeString,
            LocaleController.getString(
                R.string.NekoX
            )
        ).setDefaultRes(R.string.NekoX)
    val useSystemUnlock =
        addConfig(
            "UseSystemUnlock",
            ConfigItem.configTypeBool,
            true
        )
    // biometric lock for single sections, each with its own switch
    val biometricOpenArchive =
        addConfig(
            "BiometricOpenArchive",
            ConfigItem.configTypeBool,
            false
        )
    val biometricOpenSecretChats =
        addConfig(
            "BiometricOpenSecretChats",
            ConfigItem.configTypeBool,
            false
        )
    val biometricOpenCallsLog =
        addConfig(
            "BiometricOpenCallsLog",
            ConfigItem.configTypeBool,
            false
        )
    val biometricOpenSettings =
        addConfig(
            "BiometricOpenSettings",
            ConfigItem.configTypeBool,
            false
        )
    val codeSyntaxHighlight =
        addConfig(
            "CodeSyntaxHighlight",
            ConfigItem.configTypeBool,
            true
        )
    val dateOfForwardedMsg =
        addConfig(
            "DateOfForwardedMsg",
            ConfigItem.configTypeBool,
            false
        )
    val showForwardCount =
        addConfig(
            "ShowForwardCount",
            ConfigItem.configTypeBool,
            true
        )
    val showMessageID =
        addConfig(
            "ShowMessageID",
            ConfigItem.configTypeBool,
            false
        )
    val showRPCError =
        addConfig(
            "ShowRPCError",
            ConfigItem.configTypeBool,
            false
        )
    val showPremiumStarInChat =
        addConfig(
            "ShowPremiumStarInChat",
            ConfigItem.configTypeBool,
            true
        )
    val showPremiumAvatarAnimation =
        addConfig(
            "ShowPremiumAvatarAnimation",
            ConfigItem.configTypeBool,
            true
        )
    val alwaysSaveChatOffset =
        addConfig(
            "AlwaysSaveChatOffset",
            ConfigItem.configTypeBool,
            true
        )
    val autoReplaceRepeat =
        addConfig(
            "AutoReplaceRepeat",
            ConfigItem.configTypeBool,
            true
        )
    val autoInsertGIFCaption =
        addConfig(
            "AutoInsertGIFCaption",
            ConfigItem.configTypeBool,
            true
        )
    val defaultMonoLanguage =
        addConfig(
            "DefaultMonoLanguage",
            ConfigItem.configTypeString,
            ""
        )
    val disableGlobalSearch =
        addConfig(
            "DisableGlobalSearch",
            ConfigItem.configTypeBool,
            false
        )
    val hideOriginAfterTranslation: ConfigItem =
        addConfig(
            "HideOriginAfterTranslation",
            ConfigItem.configTypeBool,
            false
        )
    val zalgoFilter =
        addConfig(
            "ZalgoFilter",
            ConfigItem.configTypeBool,
            false
        )
    val customChannelLabel =
        addConfig(
            "CustomChannelLabel",
            ConfigItem.configTypeString,
            LocaleController.getString(
                R.string.channelLabel
            )
        ).setDefaultRes(R.string.channelLabel)
    val alwaysShowDownloadIcon =
        addConfig(
            "AlwaysShowDownloadIcon",
            ConfigItem.configTypeBool,
            false
        )
    val quickToggleAnonymous =
        addConfig(
            "QuickToggleAnonymous",
            ConfigItem.configTypeBool,
            false
        )
    val realHideTimeForSticker =
        addConfig(
            "RealHideTimeForSticker",
            ConfigItem.configTypeBool,
            false
        )
    val ignoreFolderCount =
        addConfig(
            "IgnoreFolderCount",
            ConfigItem.configTypeBool,
            false
        )
    // ( FI045): suggest a folder right after joining a channel / group
    val suggestFolderAfterJoin =
        addConfig(
            "SuggestFolderAfterJoin",
            ConfigItem.configTypeBool,
            false
        )
    // (entinyGram E410 / FE138 add-to-folder-in-folder): show "Add to folder" in the chat
    // selection menu inside folders too, not only in All chats; on by default
    val addToFolderInFolder =
        addConfig(
            "AddToFolderInFolder",
            ConfigItem.configTypeBool,
            true
        )
    // (entinyGram 77e51200 folder groups): group several chat folders under one tab, locally;
    // off by default, and with no group made the folder tabs stay exactly as they are
    val folderGroups =
        addConfig(
            "FolderGroups",
            ConfigItem.configTypeBool,
            false
        )
    val customArtworkApi =
        addConfig(
            "CustomArtworkApi",
            ConfigItem.configTypeString,
            ""
        )
    val customGreat =
        addConfig(
            "CustomGreat",
            ConfigItem.configTypeString,
            LocaleController.getString(
                R.string.Great
            )
        ).setDefaultRes(R.string.Great)
    val CustomPoor =
        addConfig(
            "CustomPoor",
            ConfigItem.configTypeString,
            LocaleController.getString(
                R.string.Poor
            )

        ).setDefaultRes(R.string.Poor)
    val customEditedMessage =
        addConfig(
            "CustomEditedMessage",
            ConfigItem.configTypeString,
            ""
        )
    val showEditedIcon =
        addConfig(
            "ShowEditedIcon",
            ConfigItem.configTypeBool,
            false
        )
    val disableProxyWhenVpnEnabled =
        addConfig(
            "DisableProxyWhenVpnEnabled",
            ConfigItem.configTypeBool,
            false
        )
    val fakeHighPerformanceDevice =
        addConfig(
            "FakeHighPerformanceDevice",
            ConfigItem.configTypeBool,
            false
        )
    val disableEmojiDrawLimit =
        addConfig(
            "DisableEmojiDrawLimit",
            ConfigItem.configTypeBool,
            false
        )
    val iconDecoration =
        addConfig(
            "IconDecoration",
            ConfigItem.configTypeInt,
            0
        )
    val notificationIcon =
        addConfig(
            "NotificationIcon",
            ConfigItem.configTypeInt,
            1
        )
    val showSetReminder =
        addConfig(
            "SetReminder",
            ConfigItem.configTypeBool,
            false
        )
    val showOnlineStatus =
        addConfig(
            "ShowOnlineStatus",
            ConfigItem.configTypeBool,
            false
        )
    val showFullAbout =
        addConfig(
            "ShowFullAbout",
            ConfigItem.configTypeBool,
            false
        )
    val hideMessageSeenTooltip =
        addConfig(
            "HideMessageSeenTooltip",
            ConfigItem.configTypeBool,
            false
        )
    val autoTranslate =
        addConfig(
            "AutoTranslate",
            ConfigItem.configTypeBool,
            false
        )
    val autoTranslatePolls =
        addConfig(
            "AutoTranslatePolls",
            ConfigItem.configTypeBool,
            true
        )
    val typeMessageHintUseGroupName =
        addConfig(
            "TypeMessageHintUseGroupName",
            ConfigItem.configTypeBool,
            false
        )
    val showSendAsUnderMessageHint =
        addConfig(
            "ShowSendAsUnderMessageHint",
            ConfigItem.configTypeBool,
            false
        )
    val hideBotButtonInInputField =
        addConfig(
            "HideBotButtonInInputField",
            ConfigItem.configTypeBool,
            false
        )
    val chatDecoration =
        addConfig(
            "ChatDecoration",
            ConfigItem.configTypeInt,
            0
        )
    val doNotUnarchiveBySwipe =
        addConfig(
            "DoNotUnarchiveBySwipe",
            ConfigItem.configTypeBool,
            false
        )
    val doNotShareMyPhoneNumber =
        addConfig(
            "DoNotShareMyPhoneNumber",
            ConfigItem.configTypeBool,
            false
        )
    val defaultDeleteMenu =
        addConfig(
            "DefaultDeleteMenu",
            ConfigItem.configTypeInt,
            0
        )
    val defaultDeleteMenuBanUsers =
        addConfig(
            "DeleteBanUsers",
            defaultDeleteMenu,
            3,
            false
        )
    val defaultDeleteMenReportSpam =
        addConfig(
            "DeleteReportSpam",
            defaultDeleteMenu,
            2,
            false
        )
    val defaultDeleteMenuDeleteAll =
        addConfig(
            "DeleteAll",
            defaultDeleteMenu,
            1,
            false
        )
    val defaultDeleteMenuDoActionsInCommonGroups =
        addConfig(
            "DoActionsInCommonGroups",
            defaultDeleteMenu,
            0,
            false
        )
    val defaultDeleteMenuDeleteAllReactions =
        addConfig(
            "DeleteAllReactionsFromUsers",
            defaultDeleteMenu,
            4,
            false
        )
    val disableSuggestionView =
        addConfig(
            "DisableSuggestionView",
            ConfigItem.configTypeBool,
            false
        )
    val disableStories =
        addConfig(
            "DisableStories",
            ConfigItem.configTypeBool,
            false
        )
    val disableSendReadStories =
        addConfig(
            "DisableSendReadStories",
            ConfigItem.configTypeBool,
            false
        )
    // archive (hide) new stories from users / channels automatically
    val archiveStoriesFromUsers =
        addConfig(
            "ArchiveStoriesFromUsers",
            ConfigItem.configTypeBool,
            false
        )
    val archiveStoriesFromChannels =
        addConfig(
            "ArchiveStoriesFromChannels",
            ConfigItem.configTypeBool,
            false
        )
    val hideFilterMuteAll =
        addConfig(
            "HideFilterMuteAll",
            ConfigItem.configTypeBool,
            false
        )
    // firestarter1996/xf-topic-notifications: per-topic notifications in forum groups
    val topicNotifications =
        addConfig(
            "TopicNotifications",
            ConfigItem.configTypeBool,
            false
        )
    val useLocalQuoteColor =
        addConfig(
            "UseLocalQuoteColor",
            ConfigItem.configTypeBool,
            false
        )
    val useLocalQuoteColorData =
        addConfig(
            "useLocalQuoteColorData",
            ConfigItem.configTypeString,
            ""
        )
    val showRecentOnlineStatus =
        addConfig(
            "ShowRecentOnlineStatus",
            ConfigItem.configTypeBool,
            false
        )
    val avatarCorners =
        addConfig(
            "AvatarCorners",
            ConfigItem.configTypeInt,
            AvatarCornersHelper.DEFAULT_PERCENT
        )
    val disableCustomWallpaperUser =
        addConfig(
            "DisableCustomWallpaperUser",
            ConfigItem.configTypeBool,
            false
        )
    val disableCustomWallpaperChannel =
        addConfig(
            "DisableCustomWallpaperChannel",
            ConfigItem.configTypeBool,
            false
        )
    val externalStickerCache =
        addConfig(
            "ExternalStickerCache",
            ConfigItem.configTypeString,
            ""
        )
    var externalStickerCacheUri: Uri?
        get() = externalStickerCache.String().let { if (it.isBlank()) return null else return it.toUri() }
        set(value) = externalStickerCache.setConfigString(value.toString())
    val externalStickerCacheAutoRefresh =
        addConfig(
            "ExternalStickerCacheAutoRefresh",
            ConfigItem.configTypeBool,
            false
        )
    val externalStickerCacheDirNameType =
        addConfig(
            "ExternalStickerCacheDirNameType",
            ConfigItem.configTypeInt,
            0
        )
    val disableMarkdown =
        addConfig(
            "DisableMarkdown",
            ConfigItem.configTypeBool,
            false
        )
    val newMarkdownParser =
        addConfig(
            "NewMarkdownParser",
            ConfigItem.configTypeBool,
            true
        )
    val markdownParseLinks =
        addConfig(
            "MarkdownParseLinks",
            ConfigItem.configTypeBool,
            true
        )
    val disableClickProfileGalleryView =
        addConfig(
            "DisableClickProfileGalleryView",
            ConfigItem.configTypeBool,
            false
        )
    val showSmallGIF =
        addConfig(
            "ShowSmallGIF",
            ConfigItem.configTypeBool,
            false
        )
    val gifSize = addConfig("GifSize", ConfigItem.configTypeInt, 100)
    val disableClickCommandToSend =
        addConfig(
            "DisableClickCommandToSend",
            ConfigItem.configTypeBool,
            false
        )
    val disableDialogsFloatingButton =
        addConfig(
            "DisableDialogsFloatingButton",
            ConfigItem.configTypeBool,
            false
        )
    // 1270: FI196 - other apps' text actions in the selection menu
    val selectionProcessText =
        addConfig(
            "SelectionProcessText",
            ConfigItem.configTypeBool,
            true
        )
    val selectionProcessTextItems =
        addConfig(
            "SelectionMenuItems2",
            ConfigItem.configTypeString,
            ""
        )
    // 1270: private messages from non-contacts arrive silently
    val silenceNonContacts =
        addConfig(
            "SilenceNonContacts",
            ConfigItem.configTypeBool,
            false
        )
    val disableFlagSecure =
        addConfig(
            "DisableFlagSecure",
            ConfigItem.configTypeBool,
            true
        )
    val showQuickReplyInBotCommands =
        addConfig(
            "ShowQuickReplyInBotCommands",
            ConfigItem.configTypeBool,
            false
        )
    val pushServiceType =
        addConfig(
            "PushServiceType",
            ConfigItem.configTypeInt,
            1
        )
    val pushServiceTypeInAppDialog =
        addConfig(
            "PushServiceTypeInAppDialog",
            ConfigItem.configTypeBool,
            true
        )
    val pushServiceTypeUnifiedGateway =
        addConfig(
            "PushServiceTypeUnifiedGateway",
            ConfigItem.configTypeString,
            "https://p2p.hoyolab.pp.ua/"
        )
    val pushServiceTypeUnifiedSimple =
        addConfig(
            "PushServiceTypeUnifiedSimple",
            ConfigItem.configTypeString,
            ""
        )
    val pushServiceTypeUnifiedWebPushPrivateKey =
        addConfig(
            "PushServiceTypeUnifiedWebPushPrivateKey",
            ConfigItem.configTypeString,
            ""
        )
    val pushServiceTypeUnifiedWebPushPublicKey =
        addConfig(
            "PushServiceTypeUnifiedWebPushPublicKey",
            ConfigItem.configTypeString,
            ""
        )
    val pushServiceTypeUnifiedWebPushAuthSecret =
        addConfig(
            "PushServiceTypeUnifiedWebPushAuthSecret",
            ConfigItem.configTypeString,
            ""
        )
    val sendMp4DocumentAsVideo =
        addConfig(
            "SendMp4DocumentAsVideo",
            ConfigItem.configTypeBool,
            false
        )
    val channelBottomButton =
        addConfig(
            "ChannelBottomButton",
            ConfigItem.configTypeInt,
            ChannelBottomButton.MUTE.value
        )
    val hideChannelGiftButton =
        addConfig(
            "HideChannelGiftButton",
            ConfigItem.configTypeBool,
            false
        )
    val hideChannelStarsReaction =
        addConfig(
            "HideChannelStarsReaction",
            ConfigItem.configTypeBool,
            false
        )
    val confirmStarsReaction =
        addConfig(
            "ConfirmStarsReaction",
            ConfigItem.configTypeBool,
            false
        )
    val ignoreBlockedReplies =
        addConfig(
            "IgnoreBlockedReplies",
            ConfigItem.configTypeBool,
            false
        )
    val disablePreviewVideoSoundShortcut =
        addConfig(
            "DisablePreviewVideoSoundShortcut",
            ConfigItem.configTypeBool,
            false
        )
    val disableAutoWebLogin =
        addConfig(
            "DisableAutoWebLogin",
            ConfigItem.configTypeBool,
            false
        )
    val sentryAnalytics =
        addConfig(
            "SentryAnalytics",
            ConfigItem.configTypeBool,
            true
        )
    val regexFiltersEnabled =
        addConfig(
            "RegexFilters",
            ConfigItem.configTypeBool,
            false
        )
    val regexFiltersData =
        addConfig(
            "RegexFiltersData",
            ConfigItem.configTypeString,
            "[]"
        )
    val regexFiltersEnableInChats =
        addConfig(
            "RegexFiltersEnableInChats",
            ConfigItem.configTypeBool,
            true
        )
    val showTimeHint =
        addConfig(
            "ShowTimeHint",
            ConfigItem.configTypeBool,
            true
        )
    val showHiddenFeature =
        addConfig(
            "ShowHiddenFeature",
            ConfigItem.configTypeBool,
            false
        )
    val searchHashtagDefaultPageChannel =
        addConfig(
            "SearchHashtagDefaultPageChannel",
            ConfigItem.configTypeInt,
            0
        )
    val searchHashtagDefaultPageChat =
        addConfig(
            "SearchHashtagDefaultPageChat",
            ConfigItem.configTypeInt,
            0
        )
    val searchMessagesByUserId =
        addConfig(
            "SearchMessagesByUserId",
            ConfigItem.configTypeBool,
            true
        )
    val showDateInBubble =
        addConfig(
            "ShowDateInBubble",
            ConfigItem.configTypeBool,
            false
        )
    val dateFormatInBubble =
        addConfig(
            "DateFormatInBubble",
            ConfigItem.configTypeInt,
            0
        )
    val usePinnedReactionsChats =
        addConfig(
            "UsePinnedReactionsChats",
            ConfigItem.configTypeBool,
            false
        )
    val pinnedReactionsChats =
        addConfig(
            "PinnedReactionsChats",
            ConfigItem.configTypeString,
            "[]"
        )
    val usePinnedReactionsChannels =
        addConfig(
            "UsePinnedReactionsChannels",
            ConfigItem.configTypeBool,
            false
        )
    val pinnedReactionsChannels =
        addConfig(
            "PinnedReactionsChannels",
            ConfigItem.configTypeString,
            "[]"
        )
    val openUrlOutBotWebViewRegex =
        addConfig(
            "OpenUrlOutBotWebViewRegex",
            ConfigItem.configTypeString,
            ""
        )
    val enablePanguOnSending =
        addConfig(
            "EnablePanguOnSending",
            ConfigItem.configTypeBool,
            false
        )
    val enablePanguOnEditing =
        addConfig(
            "EnablePanguOnEditing",
            ConfigItem.configTypeBool,
            false
        )
    val enablePanguOnReceiving =
        addConfig(
            "EnablePanguOnReceiving",
            ConfigItem.configTypeBool,
            false
        )
    val defaultHlsVideoQuality =
        addConfig(
            "DefaultHlsVideoQuality",
            ConfigItem.configTypeInt,
            0
        )
    val disableBotOpenButton =
        addConfig(
            "DisableBotOpenButton",
            ConfigItem.configTypeBool,
            false
        )
    val customTitleUserName =
        addConfig(
            "CustomTitleUserName",
            ConfigItem.configTypeBool,
            false
        )
    val enhancedVideoBitrate =
        addConfig(
            "EnhancedVideoBitrate",
            ConfigItem.configTypeBool,
            false
        )
    private val disableTrendingFlags =
        addConfig(
            "DisableTrendingFlags",
            ConfigItem.configTypeInt,
            0
        )
    val disableStarsSubscription =
        addConfig(
            "DisableStarsSubscription",
            disableTrendingFlags,
            0,
            false
        )
    val disablePremiumExpiring =
        addConfig(
            "DisablePremiumExpiring",
            disableTrendingFlags,
            1,
            false
        )
    val disablePremiumUpgrade =
        addConfig(
            "DisablePremiumUpgrade",
            disableTrendingFlags,
            2,
            false
        )
    val disablePremiumChristmas =
        addConfig(
            "DisablePremiumChristmas",
            disableTrendingFlags,
            3,
            false
        )
    val disableBirthdayContact =
        addConfig(
            "DisableBirthdayContact",
            disableTrendingFlags,
            4,
            false
        )
    val disablePremiumRestore =
        addConfig(
            "DisablePremiumRestore",
            disableTrendingFlags,
            5,
            false
        )
    val disableFeatuerdEmojis =
        addConfig(
            "DisableFeatuerdEmojis",
            disableTrendingFlags,
            6,
            false
        )
    val disableFeaturedStickers =
        addConfig(
            "DisableFeaturedStickers",
            disableTrendingFlags,
            7,
            false
        )
    val disableFeaturedGifs =
        addConfig(
            "DisableFeaturedGifs",
            disableTrendingFlags,
            8,
            false
        )
    val disablePremiumFavoriteEmojiTags =
        addConfig(
            "DisablePremiumFavoriteEmojiTags",
            disableTrendingFlags,
            9,
            false
        )
    val disableFavoriteSearchEmojiTags =
        addConfig(
            "DisableFavoriteSearchEmojiTags",
            disableTrendingFlags,
            10,
            false
        )
    val disableNonPremiumChannelChatShow =
        addConfig(
            "DisableNonPremiumChannelChatShow",
            disableTrendingFlags,
            11,
            false
        )
    val disableShortcutTagActions =
        addConfig(
            "DisableShortcutTagActions",
            disableTrendingFlags,
            12,
            false
        )
    val disablePhoneSharePrompt =
        addConfig(
            "DisablePhoneSharePrompt",
            disableTrendingFlags,
            13,
            false
        )
    val disablePremiumSendTodo =
        addConfig(
            "DisablePremiumSendTodo",
            disableTrendingFlags,
            14,
            false
        )
    val disableEmptyStarButton =
        addConfig(
            "DisableEmptyStarButton",
            disableTrendingFlags,
            15,
            false
        )
    val disableGifts =
        addConfig(
            "DisableGifts",
            disableTrendingFlags,
            16,
            false
    )
    val disableRepeatInChannel =
        addConfig(
            "DisableRepeatInChannel",
            ConfigItem.configTypeBool,
            false
        )
    val disableActionBarButton =
        addConfig(
            "DisableActionBarButton",
            ConfigItem.configTypeInt,
            0
        )
    val disableActionBarButtonReply =
        addConfig(
            "Reply",
            disableActionBarButton,
            0,
            false
        )
    val disableActionBarButtonEdit =
        addConfig(
            "Edit",
            disableActionBarButton,
            1,
            false
        )
    val disableActionBarButtonSelectBetween =
        addConfig(
            "SelectBetween",
            disableActionBarButton,
            2,
            false
        )
    val disableActionBarButtonCopy =
        addConfig(
            "Copy",
            disableActionBarButton,
            3,
            false
        )
    val disableActionBarButtonForward =
        addConfig(
            "Forward",
            disableActionBarButton,
            4,
            false
        )
    // test24: "Save to downloads" icon in the message selection bar (switch on = hidden, like the ones above)
    val disableActionBarButtonSaveToDownloads =
        addConfig(
            "SaveToDownloads",
            disableActionBarButton,
            5,
            false
        )
    // test24: order of the selection bar buttons (MenuOrderLayouts format: keys, "-" = hidden flag unused here)
    val actionBarButtonOrder =
        addConfig(
            "ActionBarButtonOrder",
            ConfigItem.configTypeString,
            ""
        )
    val coloredAdminTitle =
        addConfig(
            "ColoredAdminTitle",
            ConfigItem.configTypeBool,
            false
        )
    val playerDecoder =
        addConfig(
            "PlayerDecoder",
            ConfigItem.configTypeInt,
            2
        )
    val showUserIconsInChatsList =
        addConfig(
            "ShowUserIconsInChatsList",
            ConfigItem.configTypeBool,
            false
        )
    val removeFavouriteStickersInRecentStickers =
        addConfig(
            "RemoveFavouriteStickersInRecentStickers",
            ConfigItem.configTypeBool,
            true
        )
    val showVoteCountBeforeVote =
        addConfig(
            "ShowVoteCountBeforeVote",
            ConfigItem.configTypeBool,
            false
        )
    val hideInstantCamera =
        addConfig(
            "HideInstantCamera",
            ConfigItem.configTypeBool,
            false
        )
    // where the camera sits in the attach menu: 0 grid tile with live preview, 1 grid tile without preview,
    // 2 floating button, 3 tab in the bottom bar (1 and 2 are kept in DisableInstantCamera / HideInstantCamera)
    val attachCameraMode =
        addConfig(
            "AttachCameraMode",
            ConfigItem.configTypeInt,
            0
        )
    // attach menu parts hidden by the user, one bit per part
    val attachMenuHidden =
        addConfig(
            "AttachMenuHidden",
            ConfigItem.configTypeInt,
            0
        )
    val attachHideCameraTile =
        addConfig(
            "AttachHideCameraTile",
            attachMenuHidden,
            0,
            false
        )
    val attachHideShutter =
        addConfig(
            "AttachHideShutter",
            attachMenuHidden,
            1,
            false
        )
    val attachHideGallery =
        addConfig(
            "AttachHideGallery",
            attachMenuHidden,
            2,
            false
        )
    val attachHideFile =
        addConfig(
            "AttachHideFile",
            attachMenuHidden,
            3,
            false
        )
    val attachHideWallet =
        addConfig(
            "AttachHideWallet",
            attachMenuHidden,
            4,
            false
        )
    val attachHideMusic =
        addConfig(
            "AttachHideMusic",
            attachMenuHidden,
            5,
            false
        )
    val attachHidePoll =
        addConfig(
            "AttachHidePoll",
            attachMenuHidden,
            6,
            false
        )
    val attachHideContact =
        addConfig(
            "AttachHideContact",
            attachMenuHidden,
            7,
            false
        )
    val attachHideQuickReplies =
        addConfig(
            "AttachHideQuickReplies",
            attachMenuHidden,
            8,
            false
        )
    val attachHideTodo =
        addConfig(
            "AttachHideTodo",
            attachMenuHidden,
            9,
            false
        )
    val attachHideSticker =
        addConfig(
            "AttachHideSticker",
            attachMenuHidden,
            10,
            false
        )
    val attachHideLink =
        addConfig(
            "AttachHideLink",
            attachMenuHidden,
            11,
            false
        )
    val attachHideEmoji =
        addConfig(
            "AttachHideEmoji",
            attachMenuHidden,
            12,
            false
        )
    val attachHideArticle =
        addConfig(
            "AttachHideArticle",
            attachMenuHidden,
            13,
            false
        )
    val attachHideLocation =
        addConfig(
            "AttachHideLocation",
            attachMenuHidden,
            14,
            false
        )
    // r29: attach menu bots and inline bots in the attach menu's tab strip
    val attachHideBots =
        addConfig(
            "AttachHideBots",
            attachMenuHidden,
            15,
            false
        )
    // r29: order of the attach menu tabs after Gallery (AttachMenuHelper keys), "" = stock order
    val attachMenuOrder =
        addConfig(
            "AttachMenuOrder",
            ConfigItem.configTypeString,
            ""
        )
    // "Discard selection?" in the attach menu offers to minimize it, keeping the picked media
    val attachMinimizeSelection =
        addConfig(
            "AttachMinimizeSelection",
            ConfigItem.configTypeBool,
            false
        )
    // photo / story editor text tool: white text with a black outline
    val paintTextOutlineStyle =
        addConfig(
            "PaintTextOutlineStyle",
            ConfigItem.configTypeBool,
            false
        )
    // photo / story editor text tool: button that turns automatic line wrapping off
    val paintTextNoWrapButton =
        addConfig(
            "PaintTextNoWrapButton",
            ConfigItem.configTypeBool,
            false
        )
    // crop tool: one-tap square (1:1) button
    val cropSquareButton =
        addConfig(
            "CropSquareButton",
            ConfigItem.configTypeBool,
            false
        )
    val useSystemAiService =
        addConfig(
            "UseSystemAiService",
            ConfigItem.configTypeBool,
            true
        )
    val navigationAnimationSpring =
        addConfig(
            "NavigationAnimationSpring",
            ConfigItem.configTypeBool,
            true
        )
    val useSystemPhotoPicker =
        addConfig(
            "UseSystemPhotoPicker",
            ConfigItem.configTypeBool,
            false
        )
    val unlimitedRecentStickers =
        addConfig(
            "UnlimitedRecentStickers",
            ConfigItem.configTypeBool,
            false
        )
    val unlimitedSavedGifs =
        addConfig(
            "UnlimitedSavedGifs",
            ConfigItem.configTypeBool,
            false
        )
    val qrScanFromGallery =
        addConfig(
            "QrScanFromGallery",
            ConfigItem.configTypeBool,
            false
        )
    var tabStyle =
        addConfig(
            "TabStyle",
            ConfigItem.configTypeInt,
            0
        )
    val chatActivityNavbarTransparent =
        addConfig(
            "ChatActivityNavbarTransparent",
            ConfigItem.configTypeBool,
            false
        )
    val fixUrlPagePreview =
        addConfig(
            "FixUrlPagePreview",
            ConfigItem.configTypeBool,
            true
        )
    val fixUrlAutoInlineBot =
        addConfig(
            "FixUrlAutoInlineBot",
            ConfigItem.configTypeBool,
            true
        )
    val localInlineBotRulesData =
        addConfig(
            "LocalInlineBotRulesData",
            ConfigItem.configTypeString,
            ""
        )
    val localInlineBotRulesEnabled =
        addConfig(
            "LocalInlineBotRulesEnabled",
            ConfigItem.configTypeString,
            ""
        )
    val disabledRemoteInlineBotRules =
        addConfig(
            "DisabledRemoteInlineBotRules",
            ConfigItem.configTypeString,
            ""
        )
    val fixUrlAutoInlineBotSkipMediaPreview =
        addConfig(
            "FixUrlAutoInlineBotSkipMediaPreview",
            ConfigItem.configTypeBool,
            false
        )
    val deepLxCustomApi =
        addConfig(
            "DeepLxCustomApi",
            ConfigItem.configTypeString,
            ""
        )
    val deepLFormality =
        addConfig(
            "DeepLFormality",
            ConfigItem.configTypeInt,
            0 // 0: default, 1: more formal, 2: less formal
        )
    val deepLApiKey =
        addConfig(
            "DeepLApiKey",
            ConfigItem.configTypeString,
            ""
        )
    val deepLFreeApiKey =
        addConfig(
            "DeepLFreeApiKey",
            ConfigItem.configTypeString,
            ""
        )
    val summarizeTextButton =
        addConfig(
            "SummarizeTextButton",
            ConfigItem.configTypeInt,
            0
        )
    val disablePredictiveBackAnimation =
        addConfig(
            "DisablePredictiveBackAnimation",
            ConfigItem.configTypeBool,
            false
        )
    val llmProvider =
        addConfig(
            "LLMProvider",
            ConfigItem.configTypeInt,
            0
        )
    val llmApiFormat =
        addConfig(
            "LLMApiFormat",
            ConfigItem.configTypeInt,
            0
        )
    val llmApiKeys =
        addConfig(
            "LLMApiKeys",
            ConfigItem.configTypeString,
            ""
        )
    // Named API keys per provider (JSON, see LlmKeyStore); replaces the single LLMApiKeys field
    val llmKeyring =
        addConfig(
            "LLMKeyring",
            ConfigItem.configTypeString,
            ""
        )
    // Retry a request with the provider's next key when the current one runs out of quota
    // (translator, AI Chat, Gemini transcription)
    val llmKeyFailover =
        addConfig(
            "LLMKeyFailover",
            ConfigItem.configTypeBool,
            true
        )
    // Reasoning ("thinking") of Gemini 3.x and other reasoning models: 0 off/minimal, 1 low, 2 provider default
    val llmThinkingLevel =
        addConfig(
            "LLMThinkingLevel",
            ConfigItem.configTypeInt,
            1
        )
    val llmApiUrl =
        addConfig(
            "LLMApiUrl",
            ConfigItem.configTypeString,
            "https://api.openai.com/v1/chat/completions"
        )
    val llmOpenAIModel =
        addConfig(
            "LLMOpenAIModel",
            ConfigItem.configTypeString,
            "gpt-4.1-mini"
        )
    val llmGeminiModel =
        addConfig(
            "LLMGeminiModel",
            ConfigItem.configTypeString,
            "gemini-3.5-flash-lite"
        )
    val llmGroqModel =
        addConfig(
            "LLMGroqModel",
            ConfigItem.configTypeString,
            "openai/gpt-oss-120b"
        )
    val llmDeepSeekModel =
        addConfig(
            "LLMDeepSeekModel",
            ConfigItem.configTypeString,
            "deepseek-chat"
        )
    val llmXAIModel =
        addConfig(
            "LLMXAIModel",
            ConfigItem.configTypeString,
            "grok-3-mini-fast"
        )
    val llmZhipuAIModel =
        addConfig(
            "LLMZhipuAIModel",
            ConfigItem.configTypeString,
            "GLM-4-Flash"
        )
    val llmMistralModel =
        addConfig(
            "LLMMistralModel",
            ConfigItem.configTypeString,
            "mistral-small-latest"
        )
    val llmOpenRouterModel =
        addConfig(
            "LLMOpenRouterModel",
            ConfigItem.configTypeString,
            "meta-llama/llama-3.3-70b-instruct"
        )
    val llmQwenModel =
        addConfig(
            "LLMQwenModel",
            ConfigItem.configTypeString,
            "qwen-turbo-latest"
        )
    val llmMoonshotModel =
        addConfig(
            "LLMMoonshotModel",
            ConfigItem.configTypeString,
            "moonshot-v1-8k"
        )
    val llmSiliconFlowModel =
        addConfig(
            "LLMSiliconFlowModel",
            ConfigItem.configTypeString,
            "Qwen/Qwen2.5-7B-Instruct"
        )
    val llmCustomModel =
        addConfig(
            "LLMCustomModel",
            ConfigItem.configTypeString,
            ""
        )
    // how many following messages are sent to the LLM as context (index into 3/5/10/20, NagramX)
    val llmContextSize =
        addConfig(
            "LlmContextSize",
            ConfigItem.configTypeInt,
            1
        )
    val llmCerebrasModel =
        addConfig(
            "LLMCerebrasModel",
            ConfigItem.configTypeString,
            ""
        )
    val llmOllamaCloudModel =
        addConfig(
            "LLMOllamaCloudModel",
            ConfigItem.configTypeString,
            ""
        )
    val llmVercelAIGatewayModel =
        addConfig(
            "LLMVercelAIGatewayModel",
            ConfigItem.configTypeString,
            ""
        )
    val llmSystemPrompt =
        addConfig(
            "LLMSystemPrompt",
            ConfigItem.configTypeString,
            ""
        )
    val llmTranslationPrompt =
        addConfig(
            "LLMTranslationPrompt",
            ConfigItem.configTypeString,
            ""
        )
    val llmUseContext =
        addConfig(
            "LLMUseContext",
            ConfigItem.configTypeBool,
            false
        )
    val llmTemperature =
        addConfig(
            "LLMTemperature",
            ConfigItem.configTypeString,
            "0.7"
        )
    // AI Chat (Nagram XF): Telegram's AI editor / summaries served by the user's own AI service
    val replaceTelegramAiEditor =
        addConfig(
            "ReplaceTelegramAiEditor",
            ConfigItem.configTypeBool,
            false
        )
    val replaceTelegramAiSummaries =
        addConfig(
            "ReplaceTelegramAiSummaries",
            ConfigItem.configTypeBool,
            false
        )
    // AI Chat web search: optional API key of each search provider (kept like the LLM keys)
    val aiChatSearchKeyExa =
        addConfig(
            "AIChatSearchKeyExa",
            ConfigItem.configTypeString,
            ""
        )
    val aiChatSearchKeyTavily =
        addConfig(
            "AIChatSearchKeyTavily",
            ConfigItem.configTypeString,
            ""
        )
    val aiChatSearchKeyFirecrawl =
        addConfig(
            "AIChatSearchKeyFirecrawl",
            ConfigItem.configTypeString,
            ""
        )
    val aiChatSearchKeyKeenable =
        addConfig(
            "AIChatSearchKeyKeenable",
            ConfigItem.configTypeString,
            ""
        )
    val aiChatSearchKeyParallel =
        addConfig(
            "AIChatSearchKeyParallel",
            ConfigItem.configTypeString,
            ""
        )
    val mainTabsStyle =
        addConfig(
            "MainTabsStyle",
            ConfigItem.configTypeInt,
            0
        )
    val hideTabBarPermissionWarnings =
        addConfig(
            "HideTabBarPermissionWarnings",
            ConfigItem.configTypeBool,
            false
        )
    val showRecentChatsOnTabLongPress =
        addConfig(
            "ShowRecentChatsOnTabLongPress",
            ConfigItem.configTypeBool,
            false
        )
    val customIpStrategy =
        addConfig(
            "CustomIpStrategy",
            ConfigItem.configTypeInt,
            0
        )
    val customDialogsMenu =
        addConfig(
            "CustomDialogsMenu",
            ConfigItem.configTypeInt,
            59
        )
    val customDialogsMenuTheme =
        addConfig(
            "SwitchThemeToDay",
            customDialogsMenu,
            0,
            true
        )
    val showRecentChatsInSidebar =
        addConfig(
            "ShowRecentChatsInSidebar",
            ConfigItem.configTypeBool,
            true
        )
    val customDialogsMenuNewGroup =
        addConfig(
            "NewGroup",
            customDialogsMenu,
            1,
            true
        )
    val customDialogsMenuNewMessage =
        addConfig(
            "NewMessageTitle",
            customDialogsMenu,
            2,
            false
        )
    val customDialogsMenuSavedMessages =
        addConfig(
            "SavedMessages",
            customDialogsMenu,
            3,
            true
        )
    val customDialogsMenuSettings =
        addConfig(
            "Settings",
            customDialogsMenu,
            4,
            true
        )
    val customDialogsMenuProxy =
        addConfig(
            "MenuProxyTitle",
            customDialogsMenu,
            5,
            true
        )
    val customDialogsMenuAccount =
        addConfig(
            "AddAccount",
            customDialogsMenu,
            6,
            false
        )
    val customDialogsMenuMyProfile =
        addConfig(
            "MyProfile",
            customDialogsMenu,
            7,
            false
        )
    val sidebarSettingsActivity =
        addConfig(
            "SidebarSettingsActivity",
            ConfigItem.configTypeBool,
            true
        )
    // order / visibility / gaps of the main screen ⋮ menu, see DialogsMenuLayout
    val dialogsMenuLayout =
        addConfig(
            "DialogsMenuLayout",
            ConfigItem.configTypeString,
            ""
        )
    // Nagram XF "Customize Bottom Tabs"
    val mainTabsOrder =
        addConfig(
            "MainTabsOrder",
            ConfigItem.configTypeString,
            ""
        )
    val mainTabsShowSearchButton =
        addConfig(
            "MainTabsShowSearchButton",
            ConfigItem.configTypeBool,
            false
        )
    val mainTabsForceOpenChats =
        addConfig(
            "MainTabsForceOpenChats",
            ConfigItem.configTypeBool,
            false
        )
    val mainTabsFloating =
        addConfig(
            "MainTabsFloating",
            ConfigItem.configTypeBool,
            false
        )
    val mainTabsHideTitlesWhenShown =
        addConfig(
            "MainTabsHideTitlesWhenShown",
            ConfigItem.configTypeBool,
            false
        )
    // drag-to-reorder layouts, see MenuOrderLayouts
    val chatMenuLayout =
        addConfig(
            "ChatMenuLayout",
            ConfigItem.configTypeString,
            ""
        )
    val messageMenuOrder =
        addConfig(
            "MessageMenuOrder",
            ConfigItem.configTypeString,
            ""
        )
    val textStyleOrder =
        addConfig(
            "TextStyleOrder",
            ConfigItem.configTypeString,
            ""
        )
    // folder tabs under the search field of the share sheet
    val shareAlertFolderTabs =
        addConfig(
            "ShareAlertFolderTabs",
            ConfigItem.configTypeBool,
            true
        )
    // message menu Forward / NoQuote forward opens the share sheet instead of the chat picker
    val forwardViaShareSheet =
        addConfig(
            "ForwardViaShareSheet",
            ConfigItem.configTypeBool,
            true
        )
    // r6: Forward on selected messages (chat top / bottom bar), media viewer, shared media and search results opens the
    // share sheet instead of the full-screen "Forward to..." chat picker. Off: stock picker.
    val forwardWithShareSheet =
        addConfig(
            "ForwardWithShareSheet",
            ConfigItem.configTypeBool,
            true
        )
    val shareAlertForwardToggles =
        addConfig(
            "ShareAlertForwardToggles",
            ConfigItem.configTypeBool,
            true
        )
    val shareAlertForwardTextEdit =
        addConfig(
            "ShareAlertForwardTextEdit",
            ConfigItem.configTypeBool,
            true
        )
    val forwardHideSenderName =
        addConfig(
            "ForwardHideSenderName",
            ConfigItem.configTypeBool,
            false
        )
    val forwardHideCaption =
        addConfig(
            "ForwardHideCaption",
            ConfigItem.configTypeBool,
            false
        )
    val forwardNotify =
        addConfig(
            "ForwardNotify",
            ConfigItem.configTypeBool,
            true
        )
    // r31: entinyGram Forward Pro (N-Settings > Chat > Forwarding > Forward Pro)
    val forwardProEnabled =
        addConfig(
            "ForwardProEnabled",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProSelectionBottom =
        addConfig(
            "ForwardProSelectionBottom",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProSelectionTop =
        addConfig(
            "ForwardProSelectionTop",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProProfile =
        addConfig(
            "ForwardProProfile",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProSearch =
        addConfig(
            "ForwardProSearch",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProMediaViewer =
        addConfig(
            "ForwardProMediaViewer",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProDestinations =
        addConfig(
            "ForwardProDestinations",
            ConfigItem.configTypeBool,
            false
        )
    val forwardProSender =
        addConfig(
            "ForwardProSender",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProCaption =
        addConfig(
            "ForwardProCaption",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProSilent =
        addConfig(
            "ForwardProSilent",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProLinks =
        addConfig(
            "ForwardProLinks",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProNoPreview =
        addConfig(
            "ForwardProNoPreview",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProAlbum =
        addConfig(
            "ForwardProAlbum",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProCommentOrder =
        addConfig(
            "ForwardProCommentOrder",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProCommentFormat =
        addConfig(
            "ForwardProCommentFormat",
            ConfigItem.configTypeBool,
            false
        )
    val forwardProHaptics =
        addConfig(
            "ForwardProHaptics",
            ConfigItem.configTypeBool,
            true
        )
    val forwardProNotice =
        addConfig(
            "ForwardProNotice",
            ConfigItem.configTypeBool,
            false
        )
    // r31: editor height in lines (3..24, entinyGram default 10)
    val forwardProEditorMaxLines =
        addConfig(
            "ForwardProEditorMaxLines",
            ConfigItem.configTypeInt,
            10
        )
    // r31: order of the Forward Pro options in the share sheet's ⋮ menu (MenuOrderLayouts)
    val forwardProButtonsOrder =
        addConfig(
            "ForwardProButtonsOrder",
            ConfigItem.configTypeString,
            ""
        )
    val mediaViewerMenuOrder =
        addConfig(
            "MediaViewerMenuOrder",
            ConfigItem.configTypeString,
            ""
        )
    // NagramX-style quick action bar (reply / copy / delete / forward as icons at the bottom of the message menu)
    val groupedMessageMenu =
        addConfig(
            "GroupedMessageMenu",
            ConfigItem.configTypeBool,
            true
        )
    val compactMessageMenuOptions =
        addConfig(
            "CompactMessageMenuOptions",
            ConfigItem.configTypeString,
            ""
        )
    val hiddenMessageMenuOptions =
        addConfig(
            "HiddenMessageMenuOptions",
            ConfigItem.configTypeString,
            ""
        )
    // r29 (entinyGram): where the quick actions row sits in the message menu, false = bottom
    val quickActionsTop =
        addConfig(
            "QuickActionsTop",
            ConfigItem.configTypeBool,
            false
        )
    // r29: order of the quick actions row ("-slot_x" = a built-in slot switched off), "" = stock order
    val quickActionsOrder =
        addConfig(
            "QuickActionsOrder",
            ConfigItem.configTypeString,
            ""
        )
    val showRecentForwardTab =
        addConfig(
            "ShowRecentForwardTab",
            ConfigItem.configTypeBool,
            false
        )
    val forwardProtectedAsCopy =
        addConfig(
            "ForwardProtectedAsCopy",
            ConfigItem.configTypeBool,
            true
        )
    // AyuGram "Ayu Forward": forward messages kept after deletion by re-uploading them (ToS sensitive, off by default)
    val ayuForward =
        addConfig(
            "AyuForward",
            ConfigItem.configTypeBool,
            false
        )
    val disableProfileAvatarBlur =
        addConfig(
            "DisableProfileAvatarBlur",
            ConfigItem.configTypeBool,
            false
        )
    val extendedFeatureUnlockedToken =
        addConfig(
            "ExtendedFeatureUnlockedToken",
            ConfigItem.configTypeString,
            ""
        )
    val disableAiEditor =
        addConfig(
            "DisableAiEditor",
            ConfigItem.configTypeBool,
            false
        )
    val disableGlareEffects =
        addConfig(
            "DisableGlareEffects",
            ConfigItem.configTypeBool,
            false
        )
    val liquidGlassAngle =
        addConfig(
            "LiquidGlassAngle",
            ConfigItem.configTypeInt,
            0
    )
    val liquidGlassIntensity =
        addConfig(
            "LiquidGlassIntensity",
            ConfigItem.configTypeInt,
            75
        )
    val disableGooeyAvatarAnimation =
        addConfig(
            "DisableGooeyAvatarAnimation",
            ConfigItem.configTypeBool,
            false
        )
    val inputTextAnimations = addConfig("InputTextAnimations", ConfigItem.configTypeBool, false)
    val inputAnimationStrength = addConfig("InputAnimationStrength", ConfigItem.configTypeInt, 2)
    val forceVideoNewRewindMethod =
        addConfig(
            "ForceVideoNewRewindMethod",
            ConfigItem.configTypeBool,
            false
        )
    val tabStyleStroke =
        addConfig(
            "TabStyleStroke",
            ConfigItem.configTypeBool,
            false
        )
    val addCommaAfterMention =
        addConfig(
            "AddCommaAfterMention",
            ConfigItem.configTypeBool,
            false
        )
    val useSystemFontInTitle =
        addConfig(
            "UseSystemFontInTitle",
            ConfigItem.configTypeBool,
            false
        )
    val materialDesign3ChatHeader =
        addConfig(
            "MaterialDesign3ChatHeader",
            ConfigItem.configTypeBool,
            false
        )
    val switchStyle =
        addConfig(
            "SwitchStyle",
            ConfigItem.configTypeInt,
            SwitchStyle.TELEGRAM.value
        )
    val disableChatListSwipeGesture =
        addConfig(
            "DisableChatListSwipeGesture",
            ConfigItem.configTypeBool,
            false
        )
    val globalDisableLinkPreviews =
        addConfig(
            "GlobalDisableLinkPreviews",
            ConfigItem.configTypeBool,
            false
        )
    val alwaysSendVideosInHD =
        addConfig(
            "AlwaysSendVideosInHD",
            ConfigItem.configTypeBool,
            false
        )
    val showChannelIcon =
        addConfig(
            "ShowChannelIcon",
            ConfigItem.configTypeBool,
            false
        )
    val hideSideShareButton =
        addConfig(
            "HideSideShareButton",
            ConfigItem.configTypeBool,
            false
        )
    val askBeforeSendingSticker =
        addConfig(
            "AskBeforeSendingSticker",
            ConfigItem.configTypeBool,
            false
        )
    val keepFormatting =
        addConfig(
            "KeepFormatting",
            ConfigItem.configTypeBool,
            true
        )
    val askBeforeSendingGIF =
        addConfig(
            "AskBeforeSendingGIF",
            ConfigItem.configTypeBool,
            false
        )
    val disableCommunityChatGrouping =
        addConfig(
            "DisableCommunityChatGrouping",
            ConfigItem.configTypeBool,
            false
        )
    val communityAvatarTapAction =
        addConfig(
            "CommunityAvatarTapAction",
            ConfigItem.configTypeInt,
            1
        )
    // entinyGram DIALOG_AVATAR_OPENS_PROFILE: tapping a chat's avatar in the chat list opens the profile instead of the chat
    val dialogAvatarOpensProfile =
        addConfig(
            "DialogAvatarOpensProfile",
            ConfigItem.configTypeBool,
            false
        )
    val useSystemNotificationColor =
        addConfig(
            "UseSystemNotificationColor",
            ConfigItem.configTypeBool,
            false
        )
    val adminActionsOnAvatarLongPress =
        addConfig(
            "AdminActionsOnAvatarLongPress",
            ConfigItem.configTypeBool,
            false
        )
    val adminActionsOnMentionLongPress =
        addConfig(
            "AdminActionsOnMentionLongPress",
            ConfigItem.configTypeBool,
            false
        )
    val deleteMessagesWhenRemovingMembers =
        addConfig(
            "DeleteMessagesWhenRemovingMembers",
            ConfigItem.configTypeBool,
            false
        )
    val stickerShape =
        addConfig(
            "StickerShape",
            ConfigItem.configTypeInt,
            0
        )
    val removeMessageTail =
        addConfig(
            "RemoveMessageTail",
            ConfigItem.configTypeBool,
            false
        )
    val homeLayoutVersion =
        addConfig(
            "HomeLayoutVersion",
            ConfigItem.configTypeInt,
            0
        )
    val homeBottomBarVisible =
        addConfig(
            "HomeBottomBarVisible",
            ConfigItem.configTypeBool,
            true
        )
    val homeBottomBarCustomTabs =
        addConfig(
            "HomeBottomBarCustomTabs",
            ConfigItem.configTypeBool,
            false
        )
    val homeBottomBarItems =
        addConfig(
            "HomeBottomBarItems",
            ConfigItem.configTypeString,
            "news,chats,contacts,settings,calls,profile"
        )
    val homeBottomBarHiddenItems =
        addConfig(
            "HomeBottomBarHiddenItems",
            ConfigItem.configTypeString,
            ""
        )
    val homeBottomBarShowLabels =
        addConfig(
            "HomeBottomBarShowLabels",
            ConfigItem.configTypeBool,
            true
        )
    val homeBottomBarWidthRatio =
        addConfig(
            "HomeBottomBarWidthRatio",
            ConfigItem.configTypeInt,
            0
        )
    val homeBottomBarAlignment =
        addConfig(
            "HomeBottomBarAlignment",
            ConfigItem.configTypeString,
            "center"
        )
    val homeTopSearchButtonVisible =
        addConfig(
            "HomeTopSearchButtonVisible",
            ConfigItem.configTypeBool,
            true
        )
    val homeTopPasscodeButtonVisible =
        addConfig(
            "HomeTopPasscodeButtonVisible",
            ConfigItem.configTypeBool,
            true
        )
    val homeTopDownloadButtonMode =
        addConfig(
            "HomeTopDownloadButtonMode",
            ConfigItem.configTypeString,
            "auto"
        )
    val homeTopProxyButtonVisible =
        addConfig(
            "HomeTopProxyButtonVisible",
            ConfigItem.configTypeBool,
            false
        )
    val homeTopMoreButtonVisible =
        addConfig(
            "HomeTopMoreButtonVisible",
            ConfigItem.configTypeBool,
            true
        )
    val showContactOriginalName =
        addConfig(
            "ShowContactOriginalName",
            ConfigItem.configTypeBool,
            false
        )
    val autoFetchContactOriginalName =
        addConfig(
            "AutoFetchContactOriginalName",
            ConfigItem.configTypeBool,
            false
        )
    val allowBotContactOriginalName =
        addConfig(
            "AllowBotContactOriginalName",
            ConfigItem.configTypeBool,
            false
        )
    val contactOriginalNameBot =
        addConfig(
            "ContactOriginalNameBot",
            ConfigItem.configTypeString,
            "MissRose_bot"
        )
    val deleteBotContactOriginalNameMessages =
        addConfig(
            "DeleteBotContactOriginalNameMessages",
            ConfigItem.configTypeBool,
            true
        )
    val contactOriginalNameBotConfirmed =
        addConfig(
            "ContactOriginalNameBotConfirmed",
            ConfigItem.configTypeBool,
            false
        )

    // NagramX port: save deleted messages / edits history (AyuGram)
    val enableSaveDeletedMessages =
        addConfig(
            "EnableSaveDeletedMessages",
            ConfigItem.configTypeBool,
            false
        )
    val enableSaveEditsHistory =
        addConfig(
            "EnableSaveEditsHistory",
            ConfigItem.configTypeBool,
            false
        )
    val saveLocalLastSeen =
        addConfig(
            "SaveLocalLastSeen",
            ConfigItem.configTypeBool,
            false
        )
    val silentMessageByDefault =
        addConfig(
            "SilentMessageByDefault",
            ConfigItem.configTypeBool,
            false
        )
    val messageSavingSaveMedia =
        addConfig(
            "MessageSavingSaveMedia",
            ConfigItem.configTypeBool,
            true
        )
    // Nagram X Turbo 0b4bfdac (eager part only): download media of deleted messages right away
    val enableSaveDeletedMediaEagerDownload =
        addConfig(
            "EnableSaveDeletedMediaEagerDownload",
            ConfigItem.configTypeBool,
            false
        )
    val saveMediaInPrivateChats =
        addConfig(
            "SaveMediaInPrivateChats",
            ConfigItem.configTypeBool,
            true
        )
    val saveMediaInPublicChannels =
        addConfig(
            "SaveMediaInPublicChannels",
            ConfigItem.configTypeBool,
            true
        )
    val saveMediaInPrivateChannels =
        addConfig(
            "SaveMediaInPrivateChannels",
            ConfigItem.configTypeBool,
            true
        )
    val saveMediaInPublicGroups =
        addConfig(
            "SaveMediaInPublicGroups",
            ConfigItem.configTypeBool,
            true
        )
    val saveMediaInPrivateGroups =
        addConfig(
            "SaveMediaInPrivateGroups",
            ConfigItem.configTypeBool,
            true
        )
    val saveDeletedMessageForBot =
        addConfig(
            "SaveDeletedMessageForBot",
            ConfigItem.configTypeBool,
            false
        )
    val saveDeletedMessageForBotUser =
        addConfig(
            "SaveDeletedMessageForBotUser",
            ConfigItem.configTypeBool,
            false
        )
    val customDeletedMark =
        addConfig(
            "CustomDeletedMark",
            ConfigItem.configTypeString,
            ""
        )
    val translucentDeletedMessages =
        addConfig(
            "TranslucentDeletedMessages",
            ConfigItem.configTypeBool,
            true
        )
    val useDeletedIcon =
        addConfig(
            "UseDeletedIcon",
            ConfigItem.configTypeBool,
            true
        )
    val chatMenuItemViewDeleted =
        addConfig(
            "ChatMenuItemViewDeleted",
            ConfigItem.configTypeBool,
            true
        )
    val chatMenuItemClearDeleted =
        addConfig(
            "ChatMenuItemClearDeleted",
            ConfigItem.configTypeBool,
            true
        )
    // anti-delete extras (ported from Nagram XF)
    val saveMediaOnWiFiLimit =
        addConfig(
            "SaveMediaOnWiFiLimit",
            ConfigItem.configTypeInt,
            0
        )
    val saveMediaOnCellularDataLimit =
        addConfig(
            "SaveMediaOnCellularDataLimit",
            ConfigItem.configTypeInt,
            0
        )
    val attachmentFolderSizeLimit =
        addConfig(
            "AttachmentFolderSizeLimit",
            ConfigItem.configTypeInt,
            0
        )
    val attachmentFolderPath =
        addConfig(
            "AttachmentFolderPath",
            ConfigItem.configTypeString,
            ""
        )
    val keepDeletedDialogs =
        addConfig(
            "KeepDeletedDialogs",
            ConfigItem.configTypeBool,
            false
        )
    val deletedIconStyle =
        addConfig(
            "DeletedIconStyle",
            ConfigItem.configTypeInt,
            1 // Trash Bin
        )
    val deletedIconColor =
        addConfig(
            "DeletedIconColor",
            ConfigItem.configTypeInt,
            0
        )
    // AyuMoments (ported from Nagram XF)
    val relativeLastSeen =
        addConfig(
            "RelativeLastSeen",
            ConfigItem.configTypeBool,
            false
        )
    val saveReadDate =
        addConfig(
            "SaveReadDate",
            ConfigItem.configTypeBool,
            false
        )
    val saveMediaOnCellularDataLimitBytes =
        addConfig(
            "SaveMediaOnCellularDataLimitBytes",
            ConfigItem.configTypeLong,
            10L * 1024L * 1024L
        )
    val saveMediaOnWiFiLimitBytes =
        addConfig(
            "SaveMediaOnWiFiLimitBytes",
            ConfigItem.configTypeLong,
            25L * 1024L * 1024L
        )
    val attachmentFolderSizeLimitPreset =
        addConfig(
            "AttachmentFolderSizeLimitPreset",
            ConfigItem.configTypeInt,
            3
        )
    // DELETED_MESSAGES_TTL: 0 never, 1 day, 7 week, 30 month, 90 three months, 180 six months (days)
    val deletedMessagesTtl =
        addConfig(
            "DeletedMessagesTtl",
            ConfigItem.configTypeInt,
            0
        )
    // one-time media (SAVE_VIEW_ONCE_MEDIA, SAVE_TIMED_MESSAGES, SAVE_SELF_DESTRUCT_MEDIA, SAVE_SELF_DESTRUCT_TEXT,
    // ONE_TIME_PEEK, AUTO_SAVE_ONE_TIME, VIEW_ONCE_SHOW_NORMAL). Here they only act while Save Deleted Messages is on; the
    // keep / peek ones default on because the AyuGram code kept all of it before these switches existed.
    val keepViewOnceMedia =
        addConfig(
            "KeepViewOnceMedia",
            ConfigItem.configTypeBool,
            true
        )
    val keepTimedMessages =
        addConfig(
            "KeepTimedMessages",
            ConfigItem.configTypeBool,
            true
        )
    val keepSecretMedia =
        addConfig(
            "KeepSecretMedia",
            ConfigItem.configTypeBool,
            true
        )
    val keepSelfDestructText =
        addConfig(
            "KeepSelfDestructText",
            ConfigItem.configTypeBool,
            true
        )
    val oneTimePeek =
        addConfig(
            "OneTimePeek",
            ConfigItem.configTypeBool,
            true
        )
    val autoSaveOneTime =
        addConfig(
            "AutoSaveOneTime",
            ConfigItem.configTypeBool,
            false
        )
    val viewOnceShowNormal =
        addConfig(
            "ViewOnceShowNormal",
            ConfigItem.configTypeBool,
            false
        )
    // AyuGram 2026-10 (Nagram XF port): saved deleted messages in the in-chat search and deleted media in shared media
    val showDeletedInChatSearch =
        addConfig(
            "ShowDeletedInChatSearch",
            ConfigItem.configTypeBool,
            true
        )
    val showDeletedInSharedMedia =
        addConfig(
            "ShowDeletedInSharedMedia",
            ConfigItem.configTypeBool,
            true
        )
    // test21 anti-delete extras (each acts only while Save Deleted Messages is on)
    val showDeletedReplyQuote =
        addConfig(
            "ShowDeletedReplyQuote",
            ConfigItem.configTypeBool,
            true
        )
    val showDeletionTime =
        addConfig(
            "ShowDeletionTime",
            ConfigItem.configTypeBool,
            true
        )
    val editHistoryDiff =
        addConfig(
            "EditHistoryDiff",
            ConfigItem.configTypeBool,
            true
        )
    val rescueFromNotifications =
        addConfig(
            "RescueFromNotifications",
            ConfigItem.configTypeBool,
            true
        )
    val keepDeletedNotifications =
        addConfig(
            "KeepDeletedNotifications",
            ConfigItem.configTypeBool,
            true
        )
    val regexFiltersMaskMessages =
        addConfig(
            "RegexFiltersMaskMessages",
            ConfigItem.configTypeBool,
            false
        )
    val regexFiltersHideOnlyMatched =
        addConfig(
            "RegexFiltersHideOnlyMatched",
            ConfigItem.configTypeBool,
            false
        )
    val regexChatFiltersData =
        addConfig(
            "RegexChatFiltersData",
            ConfigItem.configTypeString,
            "[]"
        )
    val regexFiltersExcludedDialogs =
        addConfig(
            "RegexFiltersExcludedDialogs",
            ConfigItem.configTypeString,
            "[]"
        )
    val regexFiltersExcludedEntriesData =
        addConfig(
            "RegexFiltersExcludedEntriesData",
            ConfigItem.configTypeString,
            "[]"
        )
    val blockedChannelsData =
        addConfig(
            "BlockedChannelsData",
            ConfigItem.configTypeString,
            "[]"
        )
    val customFilteredUsersData =
        addConfig(
            "CustomFilteredUsersData",
            ConfigItem.configTypeString,
            "[]"
        )
    val regexFiltersLastImportLink =
        addConfig(
            "RegexFiltersLastImportLink",
            ConfigItem.configTypeString,
            ""
        )
    // "Menu and Buttons" (ported from NagramX): show/hide items of the chat and media viewer menus
    val shortcutsAdministrators =
        addConfig(
            "ShortcutsAdministrators",
            ConfigItem.configTypeBool,
            false
        )
    val shortcutsRecentActions =
        addConfig(
            "ShortcutsRecentActions",
            ConfigItem.configTypeBool,
            false
        )
    val shortcutsStatistics =
        addConfig(
            "ShortcutsStatistics",
            ConfigItem.configTypeBool,
            false
        )
    val shortcutsPermissions =
        addConfig(
            "ShortcutsPermissions",
            ConfigItem.configTypeBool,
            false
        )
    val shortcutsMembers =
        addConfig(
            "ShortcutsMembers",
            ConfigItem.configTypeBool,
            false
        )
    val chatMenuItemLinkedChat =
        addConfig(
            "ChatMenuItemLinkedChat",
            ConfigItem.configTypeBool,
            true
        )
    val chatMenuItemToBeginning =
        addConfig(
            "ChatMenuItemToBeginning",
            ConfigItem.configTypeBool,
            true
        )
    val chatMenuItemGoToMessage =
        addConfig(
            "ChatMenuItemGoToMessage",
            ConfigItem.configTypeBool,
            true
        )
    val chatMenuItemHideTitle =
        addConfig(
            "ChatMenuItemHideTitle",
            ConfigItem.configTypeBool,
            true
        )
    val chatMenuItemClearCache =
        addConfig(
            "ChatMenuItemClearCache",
            ConfigItem.configTypeBool,
            true
        )
    val chatMenuItemDeleteOwnMessages =
        addConfig(
            "ChatMenuItemDeleteOwnMessages",
            ConfigItem.configTypeBool,
            true
        )
    val chatMenuItemDeleteMyReactions =
        addConfig(
            "ChatMenuItemDeleteMyReactions",
            ConfigItem.configTypeBool,
            true
        )
    // FE156: adaptive faster uploads
    val fasterUploads =
        addConfig(
            "FasterUploads",
            ConfigItem.configTypeBool,
            false
        )
    // long-press a chat avatar in the chat list to read the chat in a bottom sheet without marking anything read
    val chatPreviewSheet =
        addConfig(
            "ChatPreviewSheet",
            ConfigItem.configTypeBool,
            false
        )
    // while the phone is locked, media buttons cannot start / resume / advance voice and round video messages
    val quietVoiceWhenLocked =
        addConfig(
            "QuietVoiceWhenLocked",
            ConfigItem.configTypeBool,
            false
        )
    // entinyGram "voice skip in session": next / previous in the media session (lock screen, headset, car) for voice messages too
    val voiceSkipInSession =
        addConfig(
            "VoiceSkipInSession",
            ConfigItem.configTypeBool,
            false
        )
    // save every story you open to the gallery, once (own stories skipped)
    val autoSaveStories =
        addConfig(
            "AutoSaveStories",
            ConfigItem.configTypeBool,
            false
        )
    // FE005 (save user info): log of name, username, bio and photo changes
    val saveUserInfo =
        addConfig(
            "SaveUserInfo",
            ConfigItem.configTypeBool,
            false
        )
    // SaigyoujiYusora/Nagram: open Telegraph pages without Instant View (image-only pages) in Instant View anyway
    val forceTelegraphInstantView =
        addConfig(
            "ForceTelegraphInstantView",
            ConfigItem.configTypeBool,
            true
        )
    // Sakura2222/Nagram: keep locally cached messages and media of channels / groups that banned or restricted you
    val keepBannedChannelHistory =
        addConfig(
            "KeepBannedChannelHistory",
            ConfigItem.configTypeBool,
            true
        )
    // round video camera controls (long tap on the flash for front flash warmth / brightness, stabilization)
    val roundVideoFlashControls =
        addConfig(
            "RoundVideoFlashControls",
            ConfigItem.configTypeBool,
            true
        )
    val roundVideoFlashWarmth =
        addConfig(
            "RoundVideoFlashWarmth",
            ConfigItem.configTypeInt,
            50
        )
    val roundVideoFlashIntensity =
        addConfig(
            "RoundVideoFlashIntensity",
            ConfigItem.configTypeInt,
            100
        )
    val roundVideoStabilization =
        addConfig(
            "RoundVideoStabilization",
            ConfigItem.configTypeBool,
            false
        )
    // "Original" option in the video quality picker: send the file without re-encoding
    val videoOriginalQuality =
        addConfig(
            "VideoOriginalQuality",
            ConfigItem.configTypeBool,
            false
        )
    // mirror the front camera in the attach camera (preview and captured photo / video)
    val cameraMirrorFrontAttach =
        addConfig(
            "CameraMirrorFrontAttach",
            ConfigItem.configTypeBool,
            false
        )
    // entinyGram bb6be2fc/7f5b2f4c: mute the in-app camera shutter sound where Android allows it
    val muteCameraShutter =
        addConfig(
            "MuteCameraShutter",
            ConfigItem.configTypeBool,
            false
        )
    // mirror the front camera in the round video message recorder
    val roundVideoMirrorFront =
        addConfig(
            "RoundVideoMirrorFront",
            ConfigItem.configTypeBool,
            false
        )
    // start videos from the original file instead of the server-compressed stream
    val playOriginalVideo =
        addConfig(
            "PlayOriginalVideo",
            ConfigItem.configTypeBool,
            false
        )
    // also use the original file for videos that autoplay inline in chats
    val playOriginalVideoInline =
        addConfig(
            "PlayOriginalVideoInline",
            ConfigItem.configTypeBool,
            false
        )
    // let the media viewer follow the sensor even with system auto-rotate off
    val viewerForceRotation =
        addConfig(
            "ViewerForceRotation",
            ConfigItem.configTypeBool,
            false
        )
    // count back / reply / tab / viewer swipes at half the usual distance
    val shorterSwipeGestures =
        addConfig(
            "ShorterSwipeGestures",
            ConfigItem.configTypeBool,
            false
        )
    // video messages: zoom arc with lens presets under the record circle
    val roundVideoZoomArc =
        addConfig(
            "RoundVideoZoomArc",
            ConfigItem.configTypeBool,
            false
        )
    // video messages: open one camera only instead of keeping front and rear open together
    val roundVideoSingleCamera =
        addConfig(
            "RoundVideoSingleCamera",
            ConfigItem.configTypeBool,
            false
        )
    // video messages: volume keys zoom in / out while recording
    val roundVideoVolumeZoom =
        addConfig(
            "RoundVideoVolumeZoom",
            ConfigItem.configTypeBool,
            false
        )
    // video messages: output resolution, 0 = default, 1 = 640p, 2 = 512p, 3 = 480p, 4 = 360p
    val roundVideoResolution =
        addConfig(
            "RoundVideoMessageResolution",
            ConfigItem.configTypeInt,
            0
        )
    // video messages: video bitrate, 0 = default, 1 = auto (keeps a full minute under the size limit),
    // then 750 kbps, 1, 1.2, 2, 3, 4 Mbps
    val roundVideoBitrate =
        addConfig(
            "RoundVideoMessageBitrate",
            ConfigItem.configTypeInt,
            0
        )
    // silence ringtone / notification sounds while recording voice or video messages
    val muteSystemSoundsWhileRecording =
        addConfig(
            "MuteSystemSoundsWhileRecording",
            ConfigItem.configTypeBool,
            false
        )
    // voice changer for voice / round video messages (ported from Novagram, Graph Messenger's presets):
    // the chosen preset id (0 = off, the default) and the settings of Modulation, Echo and Noise
    val voiceChangerPreset =
        addConfig(
            "VoiceChangerPreset",
            ConfigItem.configTypeInt,
            0
        )
    val voiceChangerTone =
        addConfig(
            "VoiceChangerTone",
            ConfigItem.configTypeInt,
            5
        )
    val voiceChangerEchoDelay =
        addConfig(
            "VoiceChangerEchoDelay",
            ConfigItem.configTypeInt,
            5
        )
    val voiceChangerEchoVolume =
        addConfig(
            "VoiceChangerEchoVolume",
            ConfigItem.configTypeInt,
            7
        )
    val voiceChangerNoiseVolume =
        addConfig(
            "VoiceChangerNoiseVolume",
            ConfigItem.configTypeInt,
            7
        )
    // E217 (save-selected-files): download button when selecting files in profile media and search
    val saveSelectedFiles =
        addConfig(
            "SaveSelectedFiles",
            ConfigItem.configTypeBool,
            false
        )
    // E350 (video-message-autoplay): don't autoplay video messages in chats / roll into the next one
    val disableVideoMessageAutoplay =
        addConfig(
            "DisableVideoMessageAutoplay",
            ConfigItem.configTypeBool,
            false
        )
    val mediaViewerMenuItemNoQuoteForward =
        addConfig(
            "MediaViewerMenuItemNoQuoteForward",
            ConfigItem.configTypeBool,
            true
        )
    val mediaViewerMenuItemCopyPhoto =
        addConfig(
            "MediaViewerMenuItemCopyPhoto",
            ConfigItem.configTypeBool,
            true
        )
    // NagramXF: copy the current video frame from the media viewer menu
    val mediaViewerMenuItemCopyFrame =
        addConfig(
            "MediaViewerMenuItemCopyFrame",
            ConfigItem.configTypeBool,
            true
        )
    val mediaViewerMenuItemSetProfilePhoto =
        addConfig(
            "MediaViewerMenuItemSetProfilePhoto",
            ConfigItem.configTypeBool,
            true
        )
    val mediaViewerMenuItemScanQRCode =
        addConfig(
            "MediaViewerMenuItemScanQRCode",
            ConfigItem.configTypeBool,
            true
        )
    // export a whole chat as an HTML archive with media or as JSON (profile ⋮ and chat ⋮)
    val chatExport =
        addConfig(
            "ChatExport",
            ConfigItem.configTypeBool,
            false
        )
    val chatExportHtml =
        addConfig(
            "ChatExportHtml",
            ConfigItem.configTypeBool,
            true
        )
    // bit per ExportMediaKind ordinal: photo, video, voice, round, sticker, gif, document
    val chatExportMedia =
        addConfig(
            "ChatExportMedia",
            ConfigItem.configTypeInt,
            0x7F
        )
    val chatExportSizeLimit =
        addConfig(
            "ChatExportSizeLimit",
            ConfigItem.configTypeInt,
            100
        )
    // include service messages (joins, pins, title changes...) in a chat export
    val chatExportServiceMessages =
        addConfig(
            "ChatExportServiceMessages",
            ConfigItem.configTypeBool,
            true
        )
    // selected messages (up to 100) as one picture, exteraGram's "share it beautifully" export sheet
    val messageShot =
        addConfig(
            "MessageShot",
            ConfigItem.configTypeBool,
            false
        )
    // offer the export sheet after a system screenshot of a chat (Android 14+), like exteraGram
    val messageExportScreenshotHint =
        addConfig(
            "MessageExportScreenshotHint",
            ConfigItem.configTypeBool,
            true
        )
    // options inside the export sheet's share menu (exteraGram ExteraConfig defaults)
    val messageExportWatermark =
        addConfig(
            "MessageExportWatermark",
            ConfigItem.configTypeBool,
            true
        )
    val messageExportSource =
        addConfig(
            "MessageExportSource",
            ConfigItem.configTypeBool,
            true
        )
    val messageExportAuthors =
        addConfig(
            "MessageExportAuthors",
            ConfigItem.configTypeBool,
            false
        )
    val messageExportTime =
        addConfig(
            "MessageExportTime",
            ConfigItem.configTypeBool,
            true
        )

    // ghost mode extras (Stealth & History page)
    // which chat types the global ghost mode covers; all on = previous behaviour
    val ghostScopeUsers =
        addConfig(
            "GhostScopeUsers",
            ConfigItem.configTypeBool,
            true
        )
    val ghostScopeGroups =
        addConfig(
            "GhostScopeGroups",
            ConfigItem.configTypeBool,
            true
        )
    val ghostScopeChannels =
        addConfig(
            "GhostScopeChannels",
            ConfigItem.configTypeBool,
            true
        )
    val ghostLiveAnonymous =
        addConfig(
            "GhostLiveAnonymous",
            ConfigItem.configTypeBool,
            false
        )
    // 0 ask, 1 join as me, 2 don't join (LiveGhostHelper.FALLBACK_*)
    val ghostLiveFallback =
        addConfig(
            "GhostLiveFallback",
            ConfigItem.configTypeInt,
            0
        )
    val ghostChatListIcon =
        addConfig(
            "GhostChatListIcon",
            ConfigItem.configTypeBool,
            false
        )
    val ghostLauncherShortcut =
        addConfig(
            "GhostLauncherShortcut",
            ConfigItem.configTypeBool,
            false
        )
    // ghost mode extras ported from entinyGram (GhostHelper / StoryGhostAlert)
    // keep chats read here after a sync while ghost mode keeps them unread on the server
    val ghostMarkReadLocally =
        addConfig(
            "GhostMarkReadLocally",
            ConfigItem.configTypeBool,
            true
        )
    val ghostHideSeenMentions =
        addConfig(
            "GhostHideSeenMentions",
            ConfigItem.configTypeBool,
            false
        )
    val ghostStoryAlert =
        addConfig(
            "GhostStoryAlert",
            ConfigItem.configTypeBool,
            false
        )
    val ghostChatHeaderIcon =
        addConfig(
            "GhostChatHeaderIcon",
            ConfigItem.configTypeBool,
            false
        )
    // last message preview in the chat list under a spoiler
    val hideDialogPreview =
        addConfig(
            "HideDialogPreview",
            ConfigItem.configTypeBool,
            false
        )
    // "Save to Downloads" in the long-press menu of voice and round video messages
    val saveVoiceMessages =
        addConfig(
            "SaveVoiceMessages",
            ConfigItem.configTypeBool,
            true
        )
    // Inugram d98a975: "Save to Profile" / "Remove from Profile" for music in the message long-press menu
    // (stock only offers it inside the music player). Off by default: the item only appears when switched on.
    val showSaveMusicToProfile =
        addConfig(
            "ShowSaveMusicToProfile",
            ConfigItem.configTypeBool,
            false
        )
    // in "From:" chat search, also offer users found by a global search, not only chat members
    val searchFromGlobal =
        addConfig(
            "SearchFromGlobal",
            ConfigItem.configTypeBool,
            false
        )
    // open PDF documents from chats in the built-in viewer instead of another app
    val inAppPdfViewer =
        addConfig(
            "InAppPdfViewer",
            ConfigItem.configTypeBool,
            false
        )
    // switch the media viewer window to HDR mode for Ultra HDR (gain map) and PQ/HLG photos
    val hdrImages =
        addConfig(
            "HdrImages",
            ConfigItem.configTypeBool,
            false
        )
    // global search: a typed link, @username or cached numeric ID gets a row on top that opens it
    val searchOpenLinkDirectly =
        addConfig(
            "SearchOpenLinkDirectly",
            ConfigItem.configTypeBool,
            false
        )
    // chat list: "Mark as read" / read swipe also offered for forums whose topics have unread messages
    val forumMarkReadFromList =
        addConfig(
            "ForumMarkReadFromList",
            ConfigItem.configTypeBool,
            false
        )
    // group & channel profile: a row with the date you joined / the chat was created
    val showChatJoinDate =
        addConfig(
            "ShowChatJoinDate",
            ConfigItem.configTypeBool,
            false
        )
    // discussion group profile: hide the linked channel card
    val hideLinkedChannelInProfile =
        addConfig(
            "HideLinkedChannelInProfile",
            ConfigItem.configTypeBool,
            false
        )
    // local search folds decorated Unicode letters (math alphabets, lookalikes) to plain ones
    val searchFoldDecoratedText =
        addConfig(
            "SearchFoldDecoratedText",
            ConfigItem.configTypeBool,
            false
        )
    // user profile menu: one screen with this person's exceptions in every privacy setting
    val profileManagePrivacy =
        addConfig(
            "ProfileManagePrivacy",
            ConfigItem.configTypeBool,
            false
        )
    // call audio as media over a Bluetooth headset that plays media (A2DP/LE), skipping the low quality headset profile
    val hdBluetoothCallAudio =
        addConfig(
            "HdBluetoothCallAudio",
            ConfigItem.configTypeBool,
            false
        )
    // incoming voice calls reported to the system telecom so headset buttons can answer or decline them
    val bluetoothCallControls =
        addConfig(
            "BluetoothCallControls",
            ConfigItem.configTypeBool,
            false
        )
    // proxy link sheet: automatic status check, save without connecting, copy
    val proxyLinkSheet =
        addConfig(
            "ProxyLinkSheet",
            ConfigItem.configTypeBool,
            false
        )
    // adding a proxy by hand: choose whether to connect right away
    val proxyConnectChoice =
        addConfig(
            "ProxyConnectChoice",
            ConfigItem.configTypeBool,
            false
        )
    // proxy list menu: copy / share every proxy link
    val proxyCopyShareAll =
        addConfig(
            "ProxyCopyShareAll",
            ConfigItem.configTypeBool,
            false
        )
    // proxy list tools (entinyGram 131b25a8): sort by ping or date added, TXT import/export, at most 4 checks at a time
    val proxyListTools =
        addConfig(
            "ProxyListTools",
            ConfigItem.configTypeBool,
            false
        )
    // proxy list order when the tools are on: false = lowest ping (stock), true = date added
    val proxySortByDate =
        addConfig(
            "ProxySortByDate",
            ConfigItem.configTypeBool,
            false
        )
    // auto switch keeps cycling through proxies while stuck connecting
    val proxyAggressiveRotation =
        addConfig(
            "ProxyAggressiveRotation",
            ConfigItem.configTypeBool,
            false
        )
    // country and IP provider of each proxy server (public IP info lookup, cached)
    val proxyServerInfo =
        addConfig(
            "ProxyServerInfo",
            ConfigItem.configTypeBool,
            false
        )
    // drafts stay on this device, never uploaded to the cloud
    val keepDraftsLocal =
        addConfig(
            "KeepDraftsLocal",
            ConfigItem.configTypeBool,
            false
        )
    // no read statistics of News / Feed posts sent to the server
    val disableFeedTelemetry =
        addConfig(
            "DisableFeedTelemetry",
            ConfigItem.configTypeBool,
            false
        )
    // entinyGram E066: "Open as User ID" in the popup of a number tapped in a message
    val openByUserId =
        addConfig(
            "OpenByUserId",
            ConfigItem.configTypeBool,
            true
        )
    // entinyGram FE198 (2e260092): remove location, camera and date tags from outgoing media copies
    val cleanMediaMetadata =
        addConfig(
            "CleanMediaMetadata",
            ConfigItem.configTypeBool,
            false
        )
    // file size badge on photos, videos, GIFs and size next to the duration of voice messages (from entinyGram)
    val showMediaSize =
        addConfig(
            "ShowMediaSize",
            ConfigItem.configTypeBool,
            false
        )
    // Nagram X Turbo 6199999e/bab2bea3: wrap long document names in bubbles instead of a 2-line middle ellipsis
    val showFullDocumentNames =
        addConfig(
            "ShowFullDocumentNames",
            ConfigItem.configTypeBool,
            false
        )
    // entinyGram E079: send GIFs as video in chats that restrict GIFs (stickers) but allow videos
    val bypassGifRestrictions =
        addConfig(
            "BypassGifRestrictions",
            ConfigItem.configTypeBool,
            false
        )
    // entinyGram "Web preview replacements": regex rules applied to links when fetching web previews
    val webPreviewReplacementsEnabled =
        addConfig(
            "WebPreviewReplacementsEnabled",
            ConfigItem.configTypeBool,
            true
        )
    // JSON array of {"p": pattern, "r": replacement}; empty = the built-in defaults
    val webPreviewReplacements =
        addConfig(
            "WebPreviewReplacementsData",
            ConfigItem.configTypeString,
            ""
        )
    val webPreviewReplaceOnPaste =
        addConfig(
            "WebPreviewReplaceOnPaste",
            ConfigItem.configTypeBool,
            false
        )
    // entinyGram E484 / FE178: Saved Messages in the Files tab of the attach menu, sent without the forward header
    val attachSavedMessages =
        addConfig(
            "AttachSavedMessages",
            ConfigItem.configTypeBool,
            false
        )
    // Plus Messenger 11.9.0.1 / Momogram: tapping send while the slow mode timer runs schedules the message for the end of the timer
    val autoSendAfterSlowMode =
        addConfig(
            "AutoSendAfterSlowMode",
            ConfigItem.configTypeBool,
            true
        )
    // entinyGram message bookmarks: master switch (entinyGram default off) and the message menu item
    val bookmarksEnabled =
        addConfig(
            "BookmarksEnabled",
            ConfigItem.configTypeBool,
            false
        )
    val showBookmarkMenu =
        addConfig(
            "ShowBookmarkMenu",
            ConfigItem.configTypeBool,
            true
        )

    // entinyGram #213 (7bec0add): warn before opening a link whose text names another destination
    val warnLinkMismatch =
        addConfig(
            "WarnLinkMismatch",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram 60f7fb60: ask before sending a tapped bot command (message links and bot menu)
    val confirmBotCommands =
        addConfig(
            "ConfirmBotCommands",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram #156 (d2addc57): skip phone.saveCallDebug and the call log upload the server asks for after a call
    val disableCallDebugUpload =
        addConfig(
            "DisableCallDebugUpload",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram #159 (b183a45e): manual read waits for the server; haptic on success, error bulletin on failure
    val ghostReadFeedback =
        addConfig(
            "GhostReadFeedback",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram e4e5cc0f: "View messages" in the group member list menu
    val memberMessagesMenu =
        addConfig(
            "MemberMessagesMenu",
            ConfigItem.configTypeBool,
            false
        )

    // NagramXF 6b134b76: "Edit My Tag" in the group profile three-dot menu
    val editOwnTagMenu =
        addConfig(
            "EditOwnTagMenu",
            ConfigItem.configTypeBool,
            false
        )

    // NagramXF 9890212f: supergroup admins with delete rights can select "pinned a message" notices in selection mode
    val selectPinNotices =
        addConfig(
            "SelectPinNotices",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram #180 (a408f499): open videos sent as files (mp4/m4v/mov/mkv/webm/3gp) in the built-in player, streaming
    val playVideoFiles =
        addConfig(
            "PlayVideoFiles",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram #200 (4979e2bb): ask for the file name before sending files (and photos sent as files)
    val renameDocumentsBeforeSending =
        addConfig(
            "RenameDocumentsBeforeSending",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram #238 (71cb0f80): "Select between" in the shared media selection menu
    val sharedMediaSelectRange =
        addConfig(
            "SharedMediaSelectRange",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram #172/88cdd105/35bc540d: extra rows in message details (link targets, bot button data, qualities, avatar DC, file metadata...)
    val messageDetailsExtended =
        addConfig(
            "MessageDetailsExtended",
            ConfigItem.configTypeBool,
            false
        )

    // Streamer mode: hide other users' phone numbers (entinyGram 805e3f03)
    val streamerHideOtherPhones =
        addConfig(
            "StreamerHideOtherPhones",
            ConfigItem.configTypeBool,
            false
        )

    // Streamer mode: no phone number in chat titles (entinyGram 805e3f03)
    val streamerHidePhoneInTitles =
        addConfig(
            "StreamerHidePhoneInTitles",
            ConfigItem.configTypeBool,
            false
        )

    // Streamer mode: hide notification content (entinyGram 805e3f03)
    val streamerHideNotificationContent =
        addConfig(
            "StreamerHideNotificationContent",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram #224: keep contacts' previous profile photos in the contact changes log
    val saveContactPhotos =
        addConfig(
            "SaveContactPhotos",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram #225: find & replace text in the messages before forwarding (share sheet send menu)
    val forwardFindReplace =
        addConfig(
            "ForwardFindReplace",
            ConfigItem.configTypeBool,
            false
        )

    // entinyGram #183: hide sender / hide caption / edit for rich posts on forward (sent as copies)
    val richForwardCopy =
        addConfig(
            "RichForwardCopy",
            ConfigItem.configTypeBool,
            false
        )

    private fun addConfig(
        k: String,
        t: Int,
        d: Any?
    ): ConfigItem {
        val a =
            ConfigItem(
                k,
                t,
                d
            )
        configs.add(
            a
        )
        return a
    }

    private fun addConfig(
        k: String,
        t: ConfigItem,
        d: Int,
        e: Any?
    ): ConfigItem {
        val a =
            ConfigItemKeyLinked(
                k,
                t,
                d,
                e,
            )
        configs.add(
            a
        )
        return a
    }

    private fun checkMigrate() {
        // 1270: screenshots/recording and saving are allowed everywhere by default, also on existing installs.
        if (!preferences.getBoolean("nk_unrestrict_1270", false)) {
            preferences.edit()
                .putBoolean("ForceCopy", true)
                .putBoolean("DisableFlagSecure", true)
                .putBoolean("nk_unrestrict_1270", true)
                .apply()
        }
        // r31: Forward with share sheet was split into Forward Pro entry points; a user who had turned it off keeps them off
        if (preferences.contains("ForwardWithShareSheet") && !preferences.getBoolean("ForwardWithShareSheet", true)
            && !preferences.contains("ForwardProSelectionBottom")) {
            preferences.edit()
                .putBoolean("ForwardProSelectionBottom", false)
                .putBoolean("ForwardProSelectionTop", false)
                .putBoolean("ForwardProProfile", false)
                .putBoolean("ForwardProSearch", false)
                .putBoolean("ForwardProMediaViewer", false)
                .apply()
        }
        // Split the legacy setting once, preserving independently saved choices.
        if (preferences.contains("DoubleTapAction")) {
            val legacyAction =
                preferences.getInt("DoubleTapAction", DoubleTap.DOUBLE_TAP_ACTION_NONE)
            val editor = preferences.edit()
            if (!preferences.contains(doubleTapActionIncoming.key)) {
                editor.putInt(
                    doubleTapActionIncoming.key,
                    if (legacyAction == DoubleTap.DOUBLE_TAP_ACTION_EDIT) DoubleTap.DOUBLE_TAP_ACTION_NONE else legacyAction
                )
            }
            if (!preferences.contains(doubleTapActionOutgoing.key)) {
                editor.putInt(doubleTapActionOutgoing.key, legacyAction)
            }
            editor.apply()
        }
        // Fold the legacy channel mute switch into the channel bottom button choice.
        if (preferences.contains("DisableChannelMuteButton")) {
            val editor = preferences.edit()
            if (!preferences.contains(channelBottomButton.key) &&
                preferences.getBoolean("DisableChannelMuteButton", false)
            ) {
                editor.putInt(channelBottomButton.key, ChannelBottomButton.HIDDEN.value)
            }
            editor.remove("DisableChannelMuteButton")
            editor.apply()
        }
        // The square avatar switch became the 0% end of the avatar corners slider.
        if (preferences.contains("ShowSquareAvatar")) {
            val legacySquare = preferences.getBoolean("ShowSquareAvatar", false)
            val editor = preferences.edit()
            if (legacySquare && !preferences.contains(avatarCorners.key)) {
                editor.putInt(avatarCorners.key, 0)
            }
            editor.remove("ShowSquareAvatar")
            editor.apply()
        }
    }

    fun loadConfig(
        force: Boolean
    ) {
        synchronized(
            sync
        ) {
            if (configLoaded && !force) {
                return
            }
            checkMigrate()
            for (i in configs.indices) {
                val o =
                    configs[i]
                if (o.type == ConfigItem.configTypeBool) {
                    o.value =
                        preferences.getBoolean(
                            o.key,
                            o.defaultValue as Boolean
                        )
                }
                if (o.type == ConfigItem.configTypeInt) {
                    o.value =
                        preferences.getInt(
                            o.key,
                            o.defaultValue as Int
                        )
                }
                if (o.type == ConfigItem.configTypeLong) {
                    o.value =
                        preferences.getLong(
                            o.key,
                            (o.defaultValue as Long)
                        )
                }
                if (o.type == ConfigItem.configTypeFloat) {
                    o.value =
                        preferences.getFloat(
                            o.key,
                            (o.defaultValue as Float)
                        )
                }
                if (o.type == ConfigItem.configTypeString) {
                    o.value =
                        preferences.getString(
                            o.key,
                            o.defaultValue as String
                        )
                }
                if (o.type == ConfigItem.configTypeSetInt) {
                    val ss =
                        preferences.getStringSet(
                            o.key,
                            HashSet()
                        )
                    val si =
                        HashSet<Int>()
                    for (s in ss!!) {
                        si.add(
                            s.toInt()
                        )
                    }
                    o.value =
                        si
                }
                if (o.type == ConfigItem.configTypeMapIntInt) {
                    val cv =
                        preferences.getString(
                            o.key,
                            ""
                        )
                    // Log.e("NC", String.format("Getting pref %s val %s", o.key, cv));
                    if (cv!!.isEmpty()) {
                        o.value =
                            HashMap<Int, Int>()
                    } else {
                        try {
                            val data =
                                Base64.decode(
                                    cv,
                                    Base64.DEFAULT
                                )
                            val ois =
                                ObjectInputStream(
                                    ByteArrayInputStream(
                                        data
                                    )
                                )
                            o.value =
                                ois.readObject() as HashMap<*, *>
                            if (o.value == null) {
                                o.value =
                                    HashMap<Int, Int>()
                            }
                            ois.close()
                        } catch (e: Exception) {
                            o.value =
                                HashMap<Int, Int>()
                        }
                    }
                }
                if (o.type == ConfigItem.configTypeBoolLinkInt) {
                    o as ConfigItemKeyLinked
                    o.changedFromKeyLinked(o.keyLinked.Int())
                }
            }
            configLoaded =
                true
        }
    }

    init {
        loadConfig(
            false
        )
    }
}
