package tw.nekomimi.nekogram.helpers;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.LinearLayout;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Components.URLSpanReplacement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tw.nekomimi.nekogram.NekoConfig;
import xyz.nextalone.nagram.NaConfig;

/**
 * r31: entinyGram's Forward Pro (src/fork/helpers/chat/ForwardProHelper.kt + ForwardDestinations.kt), ported for our share sheet.
 * Holds one sheet's options (edits, replaced media, remove links, no link previews, album / separately), the text helpers
 * (editable, editor text, link removal) and the per-account destination tabs / remembered options / recent history.
 */
public final class ForwardProHelper {

    private ForwardProHelper() {
    }

    // ---------------------------------------------------------------- one sheet's state

    /** Media picked or edited in the Forward Pro editor (ours, beyond entiny); always sent as a copy. */
    public static class MediaReplacement {
        public static final int KIND_PHOTO = 0;
        public static final int KIND_VIDEO = 1;
        public static final int KIND_FILE = 2;
        /** A local file (an edited photo); null for a picked file that is read only when it is sent. */
        public final String path;
        public final int kind;
        public final String name;
        /** r32: the picked content uri: nothing is copied or decoded in the editor, the send reads it (like Telegram's attach). */
        public final String uri;
        /** Extension for the copy, when the uri has no file path. */
        public final String ext;

        public MediaReplacement(String path, int kind, String name) {
            this(path, kind, name, null, null);
        }

        public MediaReplacement(String path, int kind, String name, String uri, String ext) {
            this.path = path;
            this.kind = kind;
            this.name = name;
            this.uri = uri;
            this.ext = ext;
        }
    }

    public static class Content {
        public final String text;
        public final ArrayList<TLRPC.MessageEntity> entities;

        public Content(String text, ArrayList<TLRPC.MessageEntity> entities) {
            this.text = text;
            this.entities = entities != null ? entities : new ArrayList<>();
        }
    }

    /** What the copy engine (NoQuoteForwardHelper) needs: per message text / media, links and preview options. */
    public static class CopyOptions {
        public final HashMap<MessageObject, Content> texts = new HashMap<>();
        public final HashMap<MessageObject, MediaReplacement> media = new HashMap<>();
        public boolean stripLinks;
        public boolean noPreview;
        /** 0 keep albums, 1 copy everything as one album, 2 copy album items separately. */
        public int regroup;
    }

    public static class State {
        public final ArrayList<MessageObject> messages;
        /** message index -> edited text (with the formatting as spans). */
        public final HashMap<Integer, CharSequence> edits = new HashMap<>();
        /** message index -> replaced / edited media. */
        public final HashMap<Integer, MediaReplacement> media = new HashMap<>();
        public boolean stripLinks;
        public boolean noPreview;
        public boolean regroup;
        public final boolean singleAlbum;

        public State(ArrayList<MessageObject> messages) {
            this.messages = messages;
            boolean single = !messages.isEmpty() && messages.get(0).getGroupId() != 0;
            for (MessageObject m : messages) {
                if (m.getGroupId() != messages.get(0).getGroupId()) {
                    single = false;
                    break;
                }
            }
            singleAlbum = single;
        }

        public boolean hasEdits() {
            return !edits.isEmpty() || !media.isEmpty();
        }

        public boolean canEdit() {
            for (MessageObject m : messages) {
                if (editable(m)) return true;
            }
            return false;
        }

        /** entiny canRegroup: 2..10 photos / videos of one chat, all editable. */
        public boolean canRegroup() {
            if (!NaConfig.INSTANCE.getForwardProAlbum().Bool() || messages.size() < 2 || messages.size() > 10) return false;
            long dialogId = messages.get(0).getDialogId();
            for (MessageObject it : messages) {
                if (it.getDialogId() != dialogId || !editable(it) || it.isGif() || it.isRoundVideo()) return false;
                TLRPC.MessageMedia media = it.messageOwner.media;
                if (!(media instanceof TLRPC.TL_messageMediaPhoto || media instanceof TLRPC.TL_messageMediaDocument && it.isVideo())) return false;
            }
            return true;
        }

        public boolean hasWebPreview() {
            for (MessageObject m : messages) {
                if (m.messageOwner != null && m.messageOwner.media instanceof TLRPC.TL_messageMediaWebPage) return true;
            }
            return false;
        }

        public boolean hasLinks() {
            for (MessageObject m : messages) {
                if (m.messageOwner == null || TextUtils.isEmpty(m.messageOwner.message)) continue;
                if (!withoutLinks(new Content(m.messageOwner.message, m.messageOwner.entities)).text.equals(m.messageOwner.message)) return true;
            }
            return false;
        }

        /** Whether this message has to go out as a copy (entiny Sheet.prepare: edited, links removed, preview dropped, regrouped). */
        public boolean needsCopy(int index, boolean hideCaption) {
            MessageObject m = messages.get(index);
            if (regroup && canRegroup()) return true;
            if (media.containsKey(index)) return true;
            if (edits.containsKey(index) && !(hideCaption && hasMedia(m))) return true;
            if (noPreview && m.messageOwner.media instanceof TLRPC.TL_messageMediaWebPage) return true;
            if (stripLinks && !(hideCaption && hasMedia(m)) && !TextUtils.isEmpty(m.messageOwner.message)) {
                Content text = new Content(m.messageOwner.message, m.messageOwner.entities);
                return !withoutLinks(text).text.equals(text.text) || m.messageOwner.media instanceof TLRPC.TL_messageMediaWebPage;
            }
            return false;
        }

        public boolean anyCopy(boolean hideCaption) {
            for (int i = 0; i < messages.size(); i++) {
                if (needsCopy(i, hideCaption)) return true;
            }
            return false;
        }

        public CopyOptions copyOptions(int account) {
            CopyOptions o = new CopyOptions();
            o.stripLinks = stripLinks;
            o.noPreview = noPreview;
            o.regroup = regroup && canRegroup() ? (singleAlbum ? 2 : 1) : 0;
            for (Map.Entry<Integer, CharSequence> e : edits.entrySet()) {
                if (e.getKey() >= 0 && e.getKey() < messages.size()) {
                    o.texts.put(messages.get(e.getKey()), readContent(account, e.getValue()));
                }
            }
            for (Map.Entry<Integer, MediaReplacement> e : media.entrySet()) {
                if (e.getKey() >= 0 && e.getKey() < messages.size()) {
                    o.media.put(messages.get(e.getKey()), e.getValue());
                }
            }
            return o;
        }
    }

    // ---------------------------------------------------------------- text helpers (entiny)

    public static boolean hasMedia(MessageObject message) {
        TLRPC.MessageMedia media = message.messageOwner != null ? message.messageOwner.media : null;
        return media != null && !(media instanceof TLRPC.TL_messageMediaEmpty) && !(media instanceof TLRPC.TL_messageMediaWebPage);
    }

    public static boolean editable(MessageObject message) {
        if (message == null || message.messageOwner == null) return false;
        TLRPC.Message owner = message.messageOwner;
        if (!(owner instanceof TLRPC.TL_message) || owner.rich_message != null || message.isAnyKindOfSticker() || message.isLivePhoto()) return false;
        TLRPC.MessageMedia media = owner.media;
        if (media instanceof TLRPC.TL_messageMediaPhoto) return media.photo instanceof TLRPC.TL_photo;
        if (media instanceof TLRPC.TL_messageMediaDocument) return media.document instanceof TLRPC.TL_document;
        return !hasMedia(message);
    }

    /** A photo, video or file whose media the editor may replace (ours). */
    public static boolean mediaReplaceable(MessageObject message) {
        if (!editable(message) || !hasMedia(message)) return false;
        return message.isPhoto() || message.isVideo() || message.getDocument() != null && !message.isVoice() && !message.isRoundVideo() && !message.isGif();
    }

    public static CharSequence editorText(MessageObject message) {
        TLRPC.Message owner = message.messageOwner;
        SpannableStringBuilder text = new SpannableStringBuilder(owner.message != null ? owner.message : "");
        ArrayList<TLRPC.MessageEntity> entities = owner.entities;
        if (entities == null) return text;
        MediaDataController.addTextStyleRuns(entities, text, text);
        MediaDataController.addAnimatedEmojiSpans(entities, text, null);
        for (TLRPC.MessageEntity entity : entities) {
            if (entity instanceof TLRPC.TL_messageEntityTextUrl && entity.offset >= 0 && entity.length >= 1 && entity.length <= text.length() - entity.offset) {
                text.setSpan(new URLSpanReplacement(entity.url), entity.offset, entity.offset + entity.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return text;
    }

    public static Content readContent(int account, CharSequence text) {
        CharSequence[] holder = new CharSequence[]{new SpannableStringBuilder(text)};
        ArrayList<TLRPC.MessageEntity> entities = MediaDataController.getInstance(account).getEntities(holder, true);
        return new Content(holder[0].toString(), entities);
    }

    private static final Pattern TELEGRAM_LINKS = Pattern.compile("(?i)(?:tg://|mailto:)[^\\s<>\"']*[^\\s<>\"'.,;:!?)\\]}]");

    private static boolean isLink(TLRPC.MessageEntity entity) {
        return entity instanceof TLRPC.TL_messageEntityUrl || entity instanceof TLRPC.TL_messageEntityTextUrl || entity instanceof TLRPC.TL_messageEntityEmail
                || entity instanceof TLRPC.TL_messageEntityMention || entity instanceof TLRPC.TL_messageEntityMentionName || entity instanceof TLRPC.TL_inputMessageEntityMentionName
                || entity instanceof TLRPC.TL_messageEntityBotCommand || entity instanceof TLRPC.TL_messageEntityHashtag || entity instanceof TLRPC.TL_messageEntityCashtag
                || entity instanceof TLRPC.TL_messageEntityPhone || entity instanceof TLRPC.TL_messageEntityBankCard;
    }

    /** entiny withoutLinks: drops URLs, e-mails and tg:// links from the text and every link entity, moving the others. */
    public static Content withoutLinks(Content content) {
        String text = content.text;
        if (text == null || text.isEmpty()) return content;
        boolean[] deleted = new boolean[text.length()];
        for (TLRPC.MessageEntity entity : content.entities) {
            if (entity instanceof TLRPC.TL_messageEntityUrl || entity instanceof TLRPC.TL_messageEntityEmail) {
                mark(deleted, entity.offset, entity.offset + entity.length);
            }
        }
        for (Pattern p : new Pattern[]{Patterns.WEB_URL, Patterns.EMAIL_ADDRESS, TELEGRAM_LINKS}) {
            Matcher m = p.matcher(text);
            while (m.find()) mark(deleted, m.start(), m.end());
        }
        int[] offsets = new int[text.length() + 1];
        StringBuilder cleaned = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (!deleted[i]) cleaned.append(text.charAt(i));
            offsets[i + 1] = cleaned.length();
        }
        ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
        for (TLRPC.MessageEntity entity : content.entities) {
            if (isLink(entity)) continue;
            int start = Math.max(0, Math.min(text.length(), entity.offset));
            int end = Math.max(start, Math.min(text.length(), entity.offset + entity.length));
            int length = offsets[end] - offsets[start];
            if (length == 0) continue;
            if (offsets[start] == entity.offset && length == entity.length) {
                entities.add(entity);
            } else {
                TLRPC.MessageEntity copy = cloneEntity(entity);
                if (copy == null) continue;
                copy.offset = offsets[start];
                copy.length = length;
                entities.add(copy);
            }
        }
        return new Content(cleaned.toString(), entities);
    }

    private static void mark(boolean[] deleted, int start, int end) {
        int s = Math.max(0, Math.min(deleted.length, start));
        int e = Math.max(0, Math.min(deleted.length, end));
        for (int i = s; i < e; i++) deleted[i] = true;
    }

    private static TLRPC.MessageEntity cloneEntity(TLRPC.MessageEntity entity) {
        try {
            SerializedData data = new SerializedData(entity.getObjectSize());
            entity.serializeToStream(data);
            SerializedData reader = new SerializedData(data.toByteArray());
            data.cleanup();
            TLRPC.MessageEntity copy = TLRPC.MessageEntity.TLdeserialize(reader, reader.readInt32(false), false);
            reader.cleanup();
            return copy;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    /** Removes link spans and web links from an editor text (the editor's "remove links" tool, entiny MessageEditorFragment). */
    public static CharSequence removeLinks(CharSequence text) {
        SpannableStringBuilder result = new SpannableStringBuilder(text);
        for (android.text.style.URLSpan span : result.getSpans(0, result.length(), android.text.style.URLSpan.class)) {
            result.removeSpan(span);
        }
        Matcher matcher = Patterns.WEB_URL.matcher(result);
        ArrayList<int[]> ranges = new ArrayList<>();
        while (matcher.find()) ranges.add(new int[]{matcher.start(), matcher.end()});
        for (int i = ranges.size() - 1; i >= 0; i--) result.delete(ranges.get(i)[0], ranges.get(i)[1]);
        return result;
    }

    // ---------------------------------------------------------------- haptics / notice

    public static void haptic(View view) {
        haptic(view, HapticFeedbackConstants.KEYBOARD_TAP);
    }

    public static void haptic(View view, int effect) {
        if (view == null || NekoConfig.disableVibration.Bool()) return;
        if (!Destinations.enabledFor(UserConfig.selectedAccount, "haptics")) return;
        try {
            view.performHapticFeedback(effect, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- destinations (entiny ForwardDestinations.kt)

    /** Per-account Forward Pro preferences. Only accepted destination ids and times enter the history. */
    public static class Destinations {
        public static final String[] TAB_KEYS = {"recent", "users", "groups", "channels", "bots"};
        public static final String[] TAB_ICONS = {"🕘", "👤", "👥", "📢", "🤖"};
        private static final int[] TAB_TITLES = {R.string.ForwardDestRecent, R.string.ForwardDestUsers, R.string.ForwardDestGroups, R.string.ForwardDestChannels, R.string.ForwardDestBots};

        private final int account;
        private final MessagesController mc;
        private final long self;
        private final SharedPreferences prefs;
        private final String prefix;

        public Destinations(int account) {
            this.account = account;
            mc = MessagesController.getInstance(account);
            self = UserConfig.getInstance(account).clientUserId;
            prefs = MessagesController.getMainSettings(account);
            prefix = "forward_pro_" + self + "_";
        }

        /** Haptics / notice fall back to the Forward Pro page switches when the per-account options were never saved. */
        public static boolean enabledFor(int account, String key) {
            if (!NaConfig.INSTANCE.getForwardProDestinations().Bool()) {
                if ("haptics".equals(key)) return NaConfig.INSTANCE.getForwardProHaptics().Bool();
                if ("notice".equals(key)) return NaConfig.INSTANCE.getForwardProNotice().Bool();
            }
            return new Destinations(account).enabled(key);
        }

        public boolean enabled(String key) {
            boolean def;
            switch (key) {
                case "haptics": def = NaConfig.INSTANCE.getForwardProHaptics().Bool(); break;
                case "notice": def = NaConfig.INSTANCE.getForwardProNotice().Bool(); break;
                case "icons":
                case "titles": def = true; break;
                default: def = false;
            }
            return prefs.getBoolean(prefix + key, def);
        }

        public boolean saved(String key) {
            return enabled("buttons") && enabled(key);
        }

        public void save(String key, boolean value) {
            if (enabled("buttons")) prefs.edit().putBoolean(prefix + key, value).apply();
        }

        public CharSequence title(int index) {
            String icon = TAB_ICONS[index];
            String name = LocaleController.getString(TAB_TITLES[index]);
            if (!enabled("icons")) return name;
            if (!enabled("titles")) return icon;
            return icon + " " + name;
        }

        public String last() {
            return enabled("tab") ? prefs.getString(prefix + "last", null) : null;
        }

        public void remember(String key) {
            if (enabled("tab")) prefs.edit().putString(prefix + "last", key).apply();
        }

        /** The ⚙ dialog: tab icons, tab titles, remember last tab, remember send options, haptics, notice, history. */
        public void settings(Context context, Theme.ResourcesProvider provider, Map<String, Boolean> sendOptions, Runnable onSaved) {
            final LinkedHashMap<String, String> options = new LinkedHashMap<>();
            options.put("icons", LocaleController.getString(R.string.ForwardDestIcons));
            options.put("titles", LocaleController.getString(R.string.ForwardDestTitles));
            options.put("tab", LocaleController.getString(R.string.ForwardDestRememberTab));
            options.put("buttons", LocaleController.getString(R.string.ForwardDestRememberOptions));
            options.put("haptics", LocaleController.getString(R.string.ForwardProHaptics));
            options.put("notice", LocaleController.getString(R.string.ForwardProNotice));
            options.put("history", LocaleController.getString(R.string.ForwardDestHistory));
            final ArrayList<String> keys = new ArrayList<>(options.keySet());
            final boolean[] checked = new boolean[keys.size()];
            for (int i = 0; i < keys.size(); i++) checked[i] = enabled(keys.get(i));
            final int icons = keys.indexOf("icons");
            final int titles = keys.indexOf("titles");
            if (!checked[icons] && !checked[titles]) checked[titles] = true;
            final LinearLayout list = new LinearLayout(context);
            list.setOrientation(LinearLayout.VERTICAL);
            int index = 0;
            for (String label : options.values()) {
                final int i = index++;
                CheckBoxCell cell = new CheckBoxCell(context, 1, provider);
                cell.setText(label, "", checked[i], false);
                cell.setOnClickListener(v -> {
                    // keep at least one visible tab label
                    if (i == icons || i == titles) {
                        int other = i == icons ? titles : icons;
                        if (checked[i] && !checked[other]) {
                            checked[other] = true;
                            ((CheckBoxCell) list.getChildAt(other)).setChecked(true, true);
                        }
                    }
                    checked[i] = !checked[i];
                    cell.setChecked(checked[i], true);
                });
                list.addView(cell);
            }
            new AlertDialog.Builder(context, provider)
                    .setTitle(LocaleController.getString(R.string.ForwardDestOptions))
                    .setView(list)
                    .setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> {
                        SharedPreferences.Editor edit = prefs.edit();
                        for (int i = 0; i < keys.size(); i++) edit.putBoolean(prefix + keys.get(i), checked[i]);
                        if (!checked[keys.indexOf("history")]) edit.remove(prefix + "log");
                        if (!checked[keys.indexOf("tab")]) edit.remove(prefix + "last");
                        boolean remember = checked[keys.indexOf("buttons")];
                        if (!remember) {
                            for (String k : new String[]{"noPreview", "album", "separate"}) edit.remove(prefix + k);
                        }
                        for (Map.Entry<String, Boolean> e : sendOptions.entrySet()) {
                            if (remember) edit.putBoolean(prefix + e.getKey(), e.getValue());
                            else edit.remove(prefix + e.getKey());
                        }
                        edit.apply();
                        if (onSaved != null) onSaved.run();
                    })
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                    .show();
        }

        private ArrayList<long[]> history(long now) {
            ArrayList<long[]> out = new ArrayList<>();
            if (!enabled("history")) return out;
            String raw = prefs.getString(prefix + "log", "");
            if (TextUtils.isEmpty(raw)) return out;
            String[] parts = raw.split(";");
            for (int i = Math.max(0, parts.length - 400); i < parts.length; i++) {
                int colon = parts[i].indexOf(':');
                if (colon <= 0) continue;
                try {
                    long id = Long.parseLong(parts[i].substring(0, colon));
                    long time = Long.parseLong(parts[i].substring(colon + 1));
                    if (time >= now - 30L * 86400000L && time <= now) out.add(new long[]{id, time});
                } catch (NumberFormatException ignored) {
                }
            }
            return out;
        }

        public void record(long[] ids) {
            if (!enabled("history")) return;
            long now = System.currentTimeMillis();
            ArrayList<long[]> events = history(now);
            for (int i = Math.max(0, ids.length - 400); i < ids.length; i++) events.add(new long[]{ids[i], now});
            StringBuilder sb = new StringBuilder();
            for (int i = Math.max(0, events.size() - 400); i < events.size(); i++) {
                if (sb.length() > 0) sb.append(';');
                sb.append(events.get(i)[0]).append(':').append(events.get(i)[1]);
            }
            prefs.edit().putString(prefix + "log", sb.toString()).apply();
        }

        /** Filters (and for Recent orders) the sheet's dialogs for a destination tab. */
        public void filter(String key, List<TLGen_Dialog> dialogs) {
            if ("recent".equals(key)) {
                final HashMap<Long, long[]> scores = new HashMap<>(); // id -> {count, last}
                for (long[] ev : history(System.currentTimeMillis())) {
                    long[] sc = scores.get(ev[0]);
                    if (sc == null) scores.put(ev[0], new long[]{1, ev[1]});
                    else {
                        sc[0]++;
                        sc[1] = Math.max(sc[1], ev[1]);
                    }
                }
                boolean any = false;
                for (TLGen_Dialog d : dialogs) {
                    if (scores.containsKey(d.id)) {
                        any = true;
                        break;
                    }
                }
                if (any) {
                    dialogs.removeIf(d -> !scores.containsKey(d.id));
                    Collections.sort(dialogs, (a, b) -> {
                        long[] x = scores.get(a.id), y = scores.get(b.id);
                        if (x[0] != y[0]) return Long.compare(y[0], x[0]);
                        return Long.compare(y[1], x[1]);
                    });
                } else {
                    dialogs.removeIf(d -> d.id == self || d.last_message_date <= 0);
                    Collections.sort(dialogs, (a, b) -> Integer.compare(b.last_message_date, a.last_message_date));
                }
                return;
            }
            dialogs.removeIf(dialog -> {
                long id = dialog.id;
                if (id == self) return !"users".equals(key);
                if (DialogObject.isUserDialog(id)) {
                    TLGen_User user = mc.getUser(id);
                    return user == null || !key.equals(user.bot ? "bots" : "users");
                }
                if (DialogObject.isChatDialog(id)) {
                    TLGen_Chat chat = mc.getChat(-id);
                    return chat == null || !key.equals(ChatObject.isChannel(chat) && !chat.megagroup ? "channels" : "groups");
                }
                return true;
            });
        }
    }
}
