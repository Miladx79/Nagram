package tw.nekomimi.nekogram.config.cell;

import androidx.recyclerview.widget.RecyclerView;

import tw.nekomimi.nekogram.config.ConfigItem;

public class ConfigCellCustom extends AbstractConfigCell implements WithKey {

    public static final int CUSTOM_ITEM_StickerSize = 998;
    public static final int CUSTOM_ITEM_CharBlurAlpha = 997;
    public static final int CUSTOM_ITEM_EmojiSet = 996;
    public static final int CUSTOM_ITEM_LiquidGlassAngle = 995;
    public static final int CUSTOM_ITEM_LiquidGlassIntensity = 994;
    public static final int CUSTOM_ITEM_MessagesPreview = 993;
    public static final int CUSTOM_ITEM_InputAnimationStrength = 992;
    public static final int CUSTOM_ITEM_FilterTabsPreview = 991;
    public static final int CUSTOM_ITEM_StickerShape = 990;
    public static final int CUSTOM_ITEM_DoubleTap = 989;
    public static final int CUSTOM_ITEM_ActionBarPreview = 988;
    public static final int CUSTOM_ITEM_AvatarCorners = 987;
    // Nagram XF (AyuMoments)
    public static final int CUSTOM_ITEM_AttachmentSizeLimit = 979;
    public static final int CUSTOM_ITEM_DeletedMessagesAppearanceCard = 978;
    public static final int CUSTOM_ITEM_DeletedMessagesColorPicker = 977;
    public static final int CUSTOM_ITEM_HomeLayoutPreview = 986;
    public static final int CUSTOM_ITEM_HomeBottomBarChips = 985;
    public static final int CUSTOM_ITEM_HomeBottomBarWidth = 984;
    public static final int CUSTOM_ITEM_RecentChatsStyle = 983;
    public static final int CUSTOM_ITEM_RecentChatsLimit = 982;

    public final int type;
    public boolean enabled;
    private final String key;
    private final ConfigItem bindConfig;
    private final int[] searchTitleResIds;

    public ConfigCellCustom(String key, int type, boolean enabled) {
        this(key, null, type, enabled);
    }

    public ConfigCellCustom(ConfigItem bindConfig, int type, boolean enabled) {
        this(bindConfig.getKey(), bindConfig, type, enabled);
    }

    public ConfigCellCustom(String key, ConfigItem bindConfig, int type, boolean enabled) {
        this.key = key;
        this.bindConfig = bindConfig;
        this.type = type;
        this.enabled = enabled;
        this.searchTitleResIds = new int[0];
    }

    /** Nagram XF signature: a custom row whose search title comes from the given string resources. */
    public ConfigCellCustom(String key, int type, boolean enabled, int firstSearchTitleResId, int... moreSearchTitleResIds) {
        this.key = key;
        this.bindConfig = null;
        this.type = type;
        this.enabled = enabled;
        this.searchTitleResIds = new int[1 + moreSearchTitleResIds.length];
        this.searchTitleResIds[0] = firstSearchTitleResId;
        System.arraycopy(moreSearchTitleResIds, 0, this.searchTitleResIds, 1, moreSearchTitleResIds.length);
    }

    public int[] getSearchTitleResIds() {
        return searchTitleResIds;
    }

    public int getType() {
        return type;
    }

    public String getKey() {
        return this.key;
    }

    public ConfigItem getBindConfig() {
        return bindConfig;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void onBindViewHolder(RecyclerView.ViewHolder holder) {
        // Not Used
    }

    public void runCallback(Object newValue) {
        if (bindConfig == null || cellGroup == null) return;
        cellGroup.runCallback(bindConfig.getKey(), newValue);
    }
}
