package tw.nekomimi.nekogram.helpers;

import org.telegram.tlgen.*;

import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.text.TextUtils;
import android.webkit.MimeTypeMap;

import androidx.exifinterface.media.ExifInterface;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_keyboard;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import xyz.nextalone.nagram.NaConfig;

/**
 * Extra rows for the message details page (entinyGram MessageInsights.kt / MediaInsights.kt / MessageDetailsHelper.kt,
 * #172 8d74f940, 88cdd105, 35bc540d): real link targets, bot button data, other video qualities, avatar data center,
 * restrictions, fact check, view-once state, live location details and the metadata of the downloaded file.
 * Setting: Chat settings > Menu and buttons > "More message details" (NaConfig.messageDetailsExtended, default off).
 */
public final class MessageInsightsHelper {

    public static final class Row {
        public final String title;
        public final String value;

        Row(String title, String value) {
            this.title = title;
            this.value = value;
        }
    }

    private MessageInsightsHelper() {
    }

    public static boolean enabled() {
        return NaConfig.INSTANCE.getMessageDetailsExtended().Bool();
    }

    private static String s(int res) {
        return LocaleController.getString(res);
    }

    private static final class Builder {
        final ArrayList<Row> out = new ArrayList<>();

        void add(String title, Object value) {
            if (value == null) return;
            String text = value.toString().trim();
            if (text.isEmpty() || TextUtils.isEmpty(title)) return;
            for (Row r : out) {
                if (r.title.equals(title) && r.value.equals(text)) return;
            }
            out.add(new Row(title, text));
        }
    }

    public static List<Row> build(int account, MessageObject message) {
        Builder b = new Builder();
        if (message == null || message.messageOwner == null) return b.out;
        TLRPC.Message owner = message.messageOwner;
        TLRPC.MessageMedia media = MessageObject.getMedia(owner);
        try {
            hidden(account, owner, media, b);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        try {
            viewOnce(message, media, b);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        try {
            location(owner, media, b);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        try {
            fileMetadata(account, message, media, b);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        try {
            avatarDc(account, message, media, b);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        return b.out;
    }

    // ------------------------------------------------------------------ links, bot buttons, server flags

    private static String peerLabel(int account, long id) {
        if (id == 0) return null;
        MessagesController controller = MessagesController.getInstance(account);
        if (id > 0) {
            TLGen_User u = controller.getUser(id);
            return u != null ? UserObject.getUserName(u) + " (" + id + ")" : String.valueOf(id);
        }
        TLGen_Chat c = controller.getChat(-id);
        return c != null ? c.title + " (" + id + ")" : String.valueOf(id);
    }

    private static void hidden(int account, TLRPC.Message owner, TLRPC.MessageMedia media, Builder b) {
        final String text = owner.message == null ? "" : owner.message;
        LinkedHashMap<String, LinkedHashSet<String>> links = new LinkedHashMap<>();
        int customEmoji = 0;
        if (owner.entities != null) {
            for (TLRPC.MessageEntity e : owner.entities) {
                if (e instanceof TLRPC.TL_messageEntityTextUrl) {
                    addLink(links, entityLabel(text, e, "URL"), ((TLRPC.TL_messageEntityTextUrl) e).url);
                } else if (e instanceof TLRPC.TL_messageEntityMentionName) {
                    b.add(entityLabel(text, e, "@"), peerLabel(account, ((TLRPC.TL_messageEntityMentionName) e).user_id));
                } else if (e instanceof TLRPC.TL_messageEntityCustomEmoji) {
                    customEmoji++;
                }
            }
        }
        if (customEmoji > 0) b.add(s(R.string.MsgInsCustomEmoji), customEmoji);

        if (owner.reply_markup instanceof TLRPC.TL_replyInlineMarkup) {
            for (TL_keyboard.KeyboardInlineButtonRow row : ((TLRPC.TL_replyInlineMarkup) owner.reply_markup).rows) {
                if (row == null || row.buttons == null) continue;
                for (TL_keyboard.KeyboardInlineButton button : row.buttons) {
                    if (button == null) continue;
                    String label = TextUtils.isEmpty(button.text) || button.text.trim().isEmpty() ? "•" : button.text;
                    TL_keyboard.InlineButtonType type = button.type;
                    if (type instanceof TL_keyboard.TL_inlineButtonTypeCallback) {
                        b.add(label, "callback: " + payload(((TL_keyboard.TL_inlineButtonTypeCallback) type).data));
                    } else if (type instanceof TL_keyboard.TL_inlineButtonTypeSwitchInline) {
                        String q = ((TL_keyboard.TL_inlineButtonTypeSwitchInline) type).query;
                        b.add(label, "@ " + (q == null ? "" : q));
                    } else if (type instanceof TL_keyboard.TL_inlineButtonTypeCopy) {
                        String c = ((TL_keyboard.TL_inlineButtonTypeCopy) type).copy_text;
                        b.add(label, "copy: " + (c == null ? "" : c));
                    } else {
                        String url = null;
                        try {
                            url = button.getUrl();
                        } catch (Throwable ignore) {
                        }
                        addLink(links, label, url);
                    }
                }
            }
        }
        for (Map.Entry<String, LinkedHashSet<String>> e : links.entrySet()) {
            b.add(s(R.string.MsgInsLinkTarget) + ": " + TextUtils.join(" · ", e.getValue()), e.getKey());
        }

        if (media != null && media.alt_documents != null && !media.alt_documents.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (TLRPC.Document d : media.alt_documents) {
                if (d == null) continue;
                TLRPC.TL_documentAttributeVideo v = null;
                if (d.attributes != null) {
                    for (TLRPC.DocumentAttribute a : d.attributes) {
                        if (a instanceof TLRPC.TL_documentAttributeVideo) {
                            v = (TLRPC.TL_documentAttributeVideo) a;
                            break;
                        }
                    }
                }
                if (sb.length() > 0) sb.append('\n');
                sb.append(v != null ? v.w + "×" + v.h : "?").append("  ").append(AndroidUtilities.formatFileSize(d.size));
            }
            b.add(s(R.string.MsgInsQualities), sb.toString());
        }

        if (owner.restriction_reason != null) {
            for (TLGen_RestrictionReason r : owner.restriction_reason) {
                if (r == null) continue;
                String v = r.platform + ": " + r.reason + (TextUtils.isEmpty(r.text) ? "" : "\n" + r.text);
                b.add(s(R.string.MsgInsRestriction), v);
            }
        }
        if (owner.factcheck != null) {
            String body = owner.factcheck.text != null && owner.factcheck.text.text != null ? owner.factcheck.text.text : "";
            String country = owner.factcheck.country == null ? "" : owner.factcheck.country;
            b.add(s(R.string.MsgInsFactCheck), (country + "  " + body).trim());
        }
        if (owner.via_business_bot_id != 0) b.add(s(R.string.MsgInsBusinessBot), peerLabel(account, owner.via_business_bot_id));
        if (owner.saved_peer_id != null) b.add(s(R.string.MsgInsSavedPeer), peerLabel(account, MessageObject.getPeerId(owner.saved_peer_id)));
        if (owner.from_boosts_applied > 0) b.add(s(R.string.MsgInsBoosts), owner.from_boosts_applied);
        if (owner.invert_media) b.add(s(R.string.MsgInsInvertMedia), s(R.string.MsgInsYes));
        if (owner.video_processing_pending) b.add(s(R.string.MsgInsProcessing), s(R.string.MsgInsYes));
    }

    private static String entityLabel(String text, TLRPC.MessageEntity e, String fallback) {
        int start = Math.max(0, Math.min(e.offset, text.length()));
        int end = Math.max(start, Math.min(e.offset + e.length, text.length()));
        String label = text.substring(start, end);
        return label.trim().isEmpty() ? fallback : label;
    }

    private static void addLink(LinkedHashMap<String, LinkedHashSet<String>> links, String label, String url) {
        if (url == null) return;
        String target = url.trim();
        if (target.isEmpty()) return;
        LinkedHashSet<String> set = links.get(target);
        if (set == null) {
            set = new LinkedHashSet<>();
            links.put(target, set);
        }
        set.add(label);
    }

    private static String payload(byte[] data) {
        if (data == null || data.length == 0) return "—";
        String text = new String(data, StandardCharsets.UTF_8);
        boolean printable = text.indexOf('\uFFFD') < 0;
        if (printable) {
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c != '\n' && c != '\t' && Character.isISOControl(c)) {
                    printable = false;
                    break;
                }
            }
        }
        if (printable) return text;
        StringBuilder sb = new StringBuilder();
        for (byte x : data) sb.append(String.format(Locale.US, "%02x", x));
        return sb.append(" (hex)").toString();
    }

    private static String duration(int sec) {
        if (sec >= 86400) return (sec / 86400) + "d";
        if (sec >= 3600) return (sec / 3600) + "h";
        if (sec >= 60) return (sec / 60) + "m";
        return sec + "s";
    }

    // ------------------------------------------------------------------ view once / timed media

    private static void viewOnce(MessageObject message, TLRPC.MessageMedia media, Builder b) {
        int ttl = media != null ? media.ttl_seconds : 0;
        boolean once = ttl == 0x7FFFFFFF || message.isVoiceOnce() || message.isRoundOnce();
        boolean timed = ttl > 0 && ttl < 0x7FFFFFFF;
        if (!once && !timed) return;
        b.add(s(R.string.MsgInsViewMode), once ? s(R.string.MsgInsViewOnce) : s(R.string.MsgInsTimedView) + " " + duration(ttl));
        b.add(s(R.string.MsgInsOpened), s(!message.isContentUnread() ? R.string.MsgInsYes : R.string.MsgInsNo));
    }

    // ------------------------------------------------------------------ location / venue / live location

    private static void location(TLRPC.Message owner, TLRPC.MessageMedia m, Builder b) {
        if (m == null) return;
        boolean isVenue = m instanceof TLRPC.TL_messageMediaVenue;
        boolean isLive = m instanceof TLRPC.TL_messageMediaGeoLive;
        if (!(m instanceof TLRPC.TL_messageMediaGeo) && !isVenue && !isLive) return;
        if (m.geo instanceof TLGen_GeoPoint_geoPoint) {
            TLGen_GeoPoint g = m.geo;
            b.add(s(R.string.AttachLocation), String.format(Locale.US, "%.6f, %.6f", g.lat, g._long));
            if (g.accuracy_radius > 0) b.add(s(R.string.MsgInsAccuracy), "±" + g.accuracy_radius + " m");
        }
        if (isVenue) {
            b.add(TextUtils.isEmpty(m.title) ? "—" : m.title, m.address);
            StringBuilder sb = new StringBuilder();
            for (String part : new String[]{m.provider, m.venue_id, m.venue_type}) {
                if (!TextUtils.isEmpty(part)) {
                    if (sb.length() > 0) sb.append("  ");
                    sb.append(part);
                }
            }
            b.add("Venue id", sb.toString());
        }
        if (isLive) {
            if (m.heading > 0) b.add(s(R.string.MsgInsHeading), m.heading + "°");
            if (m.period > 0) b.add(s(R.string.MsgInsLivePeriod), duration(m.period));
            if (m.proximity_notification_radius > 0) b.add(s(R.string.MsgInsProximity), m.proximity_notification_radius + " m");
            int last = owner.edit_date > 0 ? owner.edit_date : owner.date;
            int now = (int) (System.currentTimeMillis() / 1000L);
            boolean active = m.period > 0 && now < owner.date + m.period;
            String stamp = new SimpleDateFormat("yyyy-MM-dd  HH:mm", Locale.US).format(new Date(last * 1000L));
            b.add(s(R.string.MsgInsLiveStatus), s(active ? R.string.MsgInsLiveActive : R.string.MsgInsLiveExpired) + "  " + stamp);
        }
    }

    // ------------------------------------------------------------------ data centers

    private static void avatarDc(int account, MessageObject message, TLRPC.MessageMedia media, Builder b) {
        long senderId = message.getFromChatId();
        if (senderId <= 0) return;
        TLGen_User user = MessagesController.getInstance(account).getUser(senderId);
        int avatarDc = user != null && user.photo != null ? user.photo.dc_id : 0;
        if (avatarDc <= 0) return;
        b.add(s(R.string.MsgInsAvatarDc), "DC" + avatarDc);
    }

    // ------------------------------------------------------------------ metadata of the downloaded file

    private static boolean supports(String mime) {
        return mime.startsWith("image/") || mime.startsWith("audio/") || mime.startsWith("video/");
    }

    private static void fileMetadata(int account, MessageObject message, TLRPC.MessageMedia media, Builder b) {
        TLRPC.Message owner = message.messageOwner;
        boolean attachment = media != null && (media.document != null || media.photo != null);
        if (!attachment) return;
        if (message.isAnyKindOfSticker()) return;
        File localFile = null;
        try {
            File f = FileLoader.getInstance(account).getPathToMessage(owner);
            if (f != null && f.isFile()) localFile = f;
        } catch (Exception ignore) {
        }
        if (localFile == null && !TextUtils.isEmpty(owner.attachPath)) {
            File f = new File(owner.attachPath);
            if (f.isFile()) localFile = f;
        }
        String mime = message.getMimeType();
        if (TextUtils.isEmpty(mime) && media.document != null) mime = media.document.mime_type;
        mime = mime == null ? "" : mime.toLowerCase(Locale.US);
        boolean audio = message.isVoice() || message.isMusic();
        boolean video = message.isVideo() || message.isRoundVideo() || message.isGif();
        if (localFile == null) {
            if (audio || video || supports(mime)) {
                b.add(s(R.string.MsgInsFileMeta), s(R.string.MsgInsDownloadForMeta));
            }
            return;
        }
        String type = mime;
        if (!audio && !video && !supports(mime)) {
            String name = localFile.getName();
            int dot = name.lastIndexOf('.');
            String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.US);
            if ("heic".equals(ext) || "dng".equals(ext)) {
                type = "image/" + ext;
            } else {
                String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                type = m == null ? "" : m;
            }
        }
        int before = b.out.size();
        if (!audio && !video && type.startsWith("image/")) {
            readExif(localFile, b);
        } else if (audio || video || supports(type)) {
            readMedia(localFile, audio, video, b);
            String brand = brand(localFile);
            if (brand != null && !brand.trim().isEmpty()) b.add("Container", brand.trim());
        }
        if (b.out.size() == before && media.photo != null && media.document == null) {
            b.add(s(R.string.MsgInsFileMeta), s(R.string.MsgInsCompressedNoMeta));
        }
    }

    private static void readExif(File file, Builder b) {
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            String[][] tags = {
                    {"Make", ExifInterface.TAG_MAKE},
                    {"Model", ExifInterface.TAG_MODEL},
                    {"Software", ExifInterface.TAG_SOFTWARE},
                    {"Lens", ExifInterface.TAG_LENS_MODEL},
                    {"Taken", ExifInterface.TAG_DATETIME_ORIGINAL},
                    {"Offset", ExifInterface.TAG_OFFSET_TIME_ORIGINAL},
                    {"Exposure", ExifInterface.TAG_EXPOSURE_TIME},
                    {"F-number", ExifInterface.TAG_F_NUMBER},
                    {"ISO", ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY},
                    {"Focal length", ExifInterface.TAG_FOCAL_LENGTH},
                    {"Artist", ExifInterface.TAG_ARTIST},
                    {"Copyright", ExifInterface.TAG_COPYRIGHT},
                    {"Description", ExifInterface.TAG_IMAGE_DESCRIPTION},
            };
            for (String[] t : tags) {
                String v = exif.getAttribute(t[1]);
                if (v != null && !v.trim().isEmpty()) b.add(t[0], v.trim());
            }
            double[] latLong = exif.getLatLong();
            if (latLong != null && latLong.length >= 2) {
                b.add("GPS", String.format(Locale.US, "%.6f, %.6f", latLong[0], latLong[1]));
            }
            double alt = exif.getAltitude(Double.NaN);
            if (!Double.isNaN(alt)) b.add("Altitude", String.format(Locale.US, "%.1f m", alt));
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static String read(MediaMetadataRetriever r, int key) {
        try {
            String v = r.extractMetadata(key);
            return v == null || v.trim().isEmpty() ? null : v.trim();
        } catch (Throwable e) {
            return null;
        }
    }

    private static void readMedia(File file, boolean audio, boolean video, Builder b) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(file.getAbsolutePath());
            if (audio) {
                b.add("Title", read(r, MediaMetadataRetriever.METADATA_KEY_TITLE));
                String artist = read(r, MediaMetadataRetriever.METADATA_KEY_ARTIST);
                if (artist == null) artist = read(r, MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST);
                b.add("Artist", artist);
                String bitrate = read(r, MediaMetadataRetriever.METADATA_KEY_BITRATE);
                if (bitrate != null) {
                    try {
                        long bps = Long.parseLong(bitrate);
                        if (bps > 0) b.add("Bitrate", (bps / 1000) + " kbps");
                    } catch (NumberFormatException ignore) {
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    String sr = read(r, MediaMetadataRetriever.METADATA_KEY_SAMPLERATE);
                    if (sr != null) b.add("Sample rate", sr + " Hz");
                    String bits = read(r, MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE);
                    if (bits != null) b.add("Bit depth", bits + " bit");
                }
            } else {
                b.add("Title", read(r, MediaMetadataRetriever.METADATA_KEY_TITLE));
                b.add("Artist", read(r, MediaMetadataRetriever.METADATA_KEY_ARTIST));
            }
            if (video) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    try {
                        String frames = read(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT);
                        String dur = read(r, MediaMetadataRetriever.METADATA_KEY_DURATION);
                        if (frames != null && dur != null) {
                            long fc = Long.parseLong(frames);
                            long d = Long.parseLong(dur);
                            if (fc > 0 && d > 0) b.add("Frame rate", Math.round(fc * 1000.0 / d) + " FPS");
                        }
                    } catch (NumberFormatException ignore) {
                    }
                }
                String capture = read(r, MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
                if (capture != null) {
                    try {
                        float c = Float.parseFloat(capture);
                        if (c > 0 && !Float.isInfinite(c)) b.add("Capture frame rate", Math.round(c) + " FPS");
                    } catch (NumberFormatException ignore) {
                    }
                }
            } else {
                b.add("Frame rate", read(r, MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE));
            }
            b.add("Created", read(r, MediaMetadataRetriever.METADATA_KEY_DATE));
            b.add("Location", read(r, MediaMetadataRetriever.METADATA_KEY_LOCATION));
            b.add("Album", read(r, MediaMetadataRetriever.METADATA_KEY_ALBUM));
            b.add("Author", read(r, MediaMetadataRetriever.METADATA_KEY_AUTHOR));
            b.add("Composer", read(r, MediaMetadataRetriever.METADATA_KEY_COMPOSER));
            b.add("Writer", read(r, MediaMetadataRetriever.METADATA_KEY_WRITER));
            b.add("Genre", read(r, MediaMetadataRetriever.METADATA_KEY_GENRE));
            b.add("Year", read(r, MediaMetadataRetriever.METADATA_KEY_YEAR));
        } catch (Throwable e) {
            FileLog.e(e);
        } finally {
            try {
                r.release();
            } catch (Throwable ignore) {
            }
        }
    }

    private static String brand(File file) {
        try (InputStream input = new FileInputStream(file)) {
            byte[] head = new byte[12];
            if (input.read(head) < 12) return null;
            if (!"ftyp".equals(new String(head, 4, 4, StandardCharsets.US_ASCII))) return null;
            return new String(head, 8, 4, StandardCharsets.US_ASCII);
        } catch (Throwable e) {
            return null;
        }
    }
}
