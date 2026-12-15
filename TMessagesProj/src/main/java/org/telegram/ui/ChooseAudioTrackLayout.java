package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.PopupSwipeBackLayout;
import org.telegram.ui.Components.VideoPlayer;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Nagram: "Audio track" submenu of the in-app video player settings menu, listing the
 * audio tracks of a multi-audio video (e.g. MKV with original + dubbed audio).
 * Built like {@link ChooseDownloadQualityLayout}, items look like the quality list.
 */
public class ChooseAudioTrackLayout {

    public final ActionBarPopupWindow.ActionBarPopupWindowLayout layout;
    public final LinearLayout buttonsLayout;
    private final Callback callback;

    public ChooseAudioTrackLayout(Context context, PopupSwipeBackLayout swipeBackLayout, Callback callback) {
        this.callback = callback;
        layout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, null);
        layout.setFitItems(true);

        ActionBarMenuSubItem backItem = ActionBarMenuItem.addItem(layout, R.drawable.msg_arrow_back, getString(R.string.Back), false, null);
        backItem.setOnClickListener(view -> {
            if (swipeBackLayout != null) {
                swipeBackLayout.closeForeground();
            }
        });
        backItem.setColors(0xfffafafa, 0xfffafafa);
        backItem.setSelectorColor(0x0fffffff);

        FrameLayout gap = new FrameLayout(context);
        gap.setMinimumWidth(dp(196));
        gap.setBackgroundColor(0xff181818);
        layout.addView(gap);
        LinearLayout.LayoutParams layoutParams = (LinearLayout.LayoutParams) gap.getLayoutParams();
        if (LocaleController.isRTL) {
            layoutParams.gravity = Gravity.RIGHT;
        }
        layoutParams.width = LayoutHelper.MATCH_PARENT;
        layoutParams.height = dp(8);
        gap.setLayoutParams(layoutParams);

        buttonsLayout = new LinearLayout(context);
        buttonsLayout.setOrientation(LinearLayout.VERTICAL);
        layout.addView(buttonsLayout);
    }

    public void update(ArrayList<VideoPlayer.AudioTrack> tracks) {
        buttonsLayout.removeAllViews();
        if (tracks == null) return;
        for (int i = 0; i < tracks.size(); ++i) {
            final VideoPlayer.AudioTrack track = tracks.get(i);
            ActionBarMenuSubItem item = ActionBarMenuItem.addItem(buttonsLayout, 0, getTitle(track, i), true, null);
            CharSequence subtext = getSubtitle(track);
            item.setSubtext(subtext == null ? "" : subtext);
            item.setChecked(track.selected);
            item.setColors(0xfffafafa, 0xfffafafa);
            item.setSelectorColor(0x0fffffff);
            if (track.supported) {
                item.setOnClickListener(view -> callback.onAudioTrackSelected(track));
            } else {
                item.setAlpha(0.5f);
                item.setEnabled(false);
            }
        }
    }

    public static String getLanguageName(Format format) {
        if (format == null || TextUtils.isEmpty(format.language) || "und".equalsIgnoreCase(format.language)) {
            return null;
        }
        try {
            Locale locale = Locale.forLanguageTag(format.language);
            Locale displayLocale = LocaleController.getInstance().getCurrentLocale();
            String name = displayLocale != null ? locale.getDisplayName(displayLocale) : locale.getDisplayName();
            if (!TextUtils.isEmpty(name) && !name.equalsIgnoreCase(format.language)) {
                return name.substring(0, 1).toUpperCase() + name.substring(1);
            }
        } catch (Exception ignore) {}
        return format.language;
    }

    public static String getTrackName(VideoPlayer.AudioTrack track, int position) {
        Format format = track.format;
        if (format != null && !TextUtils.isEmpty(format.label)) {
            return format.label;
        }
        String language = getLanguageName(format);
        if (language != null) {
            return language;
        }
        return LocaleController.formatString(R.string.VideoPlayerAudioTrackNumber, position + 1);
    }

    private static CharSequence getTitle(VideoPlayer.AudioTrack track, int position) {
        SpannableStringBuilder title = new SpannableStringBuilder(getTrackName(track, position));
        Format format = track.format;
        String language = getLanguageName(format);
        if (format != null && !TextUtils.isEmpty(format.label) && language != null && !format.label.toLowerCase().contains(language.toLowerCase())) {
            title.append(" ");
            int start = title.length();
            title.append(language);
            title.setSpan(new ForegroundColorSpan(Theme.multAlpha(0xFFFFFFFF, .5f)), start, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return title;
    }

    private static CharSequence getSubtitle(VideoPlayer.AudioTrack track) {
        Format format = track.format;
        if (format == null) return null;
        StringBuilder sb = new StringBuilder();
        String codec = getCodecName(format.sampleMimeType);
        if (codec != null) {
            sb.append(codec);
        }
        String channels = getChannelsName(format.channelCount);
        if (channels != null) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(channels);
        }
        if (!track.supported) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(getString(R.string.VideoPlayerAudioTrackUnsupported));
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    private static String getChannelsName(int channelCount) {
        switch (channelCount) {
            case Format.NO_VALUE:
            case 0:
                return null;
            case 1:
                return "1.0";
            case 2:
                return "2.0";
            case 6:
                return "5.1";
            case 8:
                return "7.1";
            default:
                return channelCount + "ch";
        }
    }

    private static String getCodecName(String mime) {
        if (TextUtils.isEmpty(mime)) return null;
        switch (mime) {
            case MimeTypes.AUDIO_AAC:
                return "AAC";
            case MimeTypes.AUDIO_AC3:
                return "AC3";
            case MimeTypes.AUDIO_E_AC3:
            case MimeTypes.AUDIO_E_AC3_JOC:
                return "E-AC3";
            case MimeTypes.AUDIO_AC4:
                return "AC4";
            case MimeTypes.AUDIO_DTS:
            case MimeTypes.AUDIO_DTS_EXPRESS:
            case MimeTypes.AUDIO_DTS_HD:
                return "DTS";
            case MimeTypes.AUDIO_TRUEHD:
                return "TrueHD";
            case MimeTypes.AUDIO_OPUS:
                return "Opus";
            case MimeTypes.AUDIO_VORBIS:
                return "Vorbis";
            case MimeTypes.AUDIO_FLAC:
                return "FLAC";
            case MimeTypes.AUDIO_MPEG:
                return "MP3";
            case MimeTypes.AUDIO_MPEG_L2:
                return "MP2";
            case MimeTypes.AUDIO_RAW:
                return "PCM";
            default:
                String s = mime.startsWith("audio/") ? mime.substring(6) : mime;
                return s.toUpperCase();
        }
    }

    public interface Callback {
        void onAudioTrackSelected(VideoPlayer.AudioTrack track);
    }
}
