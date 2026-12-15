package com.exteragram.messenger.ai.data;

import com.exteragram.messenger.ai.AiConfig;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AnimatedEmojiDrawable;

import java.io.Serializable;
import java.util.Locale;
import java.util.Objects;

public class Role implements Comparable<Role>, Serializable {
    private String name;
    private String prompt;
    private long emojiId;
    private boolean isSuggestion;
    // Built-in roles only (never saved): localized name/prompt and a standard emoji as icon.
    private transient int nameRes;
    private transient int promptRes;
    private transient String emoji;

    public Role(String name, String prompt) {
        this.name = name;
        this.prompt = prompt;
    }

    @Override
    public int compareTo(Role other) {
        return this.name.compareTo(other.getName());
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;
        return this.name.equals(((Role) obj).name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name);
    }

    public String getName() {
        return name;
    }

    /** Name shown to the user: localized for built-in roles, else the stored name. */
    public String getDisplayName() {
        return nameRes != 0 ? LocaleController.getString(nameRes) : name;
    }

    /**
     * System prompt: localized for built-in roles; "{app_language}" becomes the app language so
     * translator style roles know the default target.
     */
    public String getPrompt() {
        String p = promptRes != 0 ? LocaleController.getString(promptRes) : prompt;
        if (p != null && p.contains("{app_language}")) {
            String lang;
            try {
                lang = LocaleController.getInstance().getCurrentLocale().getDisplayLanguage(Locale.ENGLISH);
            } catch (Exception e) {
                lang = "English";
            }
            p = p.replace("{app_language}", lang);
        }
        return p;
    }

    /**
     * Custom emoji of the role. Built-in roles with only a standard emoji use Telegram's animated
     * version of that emoji once the animated emoji set is loaded (0 until then).
     */
    public long getEmojiId() {
        if (emojiId == 0 && emoji != null) {
            try {
                int account = UserConfig.selectedAccount;
                TLRPC.Document document = MediaDataController.getInstance(account).getEmojiAnimatedSticker(emoji);
                if (document != null) {
                    AnimatedEmojiDrawable.getDocumentFetcher(account).putDocument(document);
                    return document.id;
                }
            } catch (Exception ignored) {
            }
        }
        return emojiId;
    }

    public String getEmoji() {
        return emoji;
    }

    public Role setLocalized(int nameRes, int promptRes, String emoji) {
        this.nameRes = nameRes;
        this.promptRes = promptRes;
        this.emoji = emoji;
        return this;
    }

    public Role setEmojiId(long emojiId) {
        this.emojiId = emojiId;
        return this;
    }

    public boolean isSuggestion() {
        return isSuggestion;
    }

    public Role setSuggestion(boolean suggestion) {
        this.isSuggestion = suggestion;
        return this;
    }

    public boolean isSelected() {
        return Objects.equals(AiConfig.getSelectedRole(), this.name);
    }
}
