/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package xyz.nextalone.nagram.messageexport.render;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;

import xyz.nextalone.nagram.messageexport.MessageExportConfig;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.ServiceFill;
import org.telegram.ui.ActionBar.ServiceType;
import org.telegram.ui.ActionBar.Theme;
import xyz.nextalone.nagram.messageexport.appearance.MessageExportService;

// Nagram: exteraGram draws a single wordmark drawable (extera_watermark) in a service pill.
// Nagram's wordmark drawable (nagram_logo) has empty space on its right and below the baseline,
// which put the pill off-centre and made the letters tiny, so the mark is drawn here as a lockup:
// the Nagram "N" (geometry of nagram_notification, drawn as round-capped strokes so it stays
// sharp at any export scale) followed by "Nagram" in Telegram's medium typeface, like a date pill.
// The lockup is a brand name, so it is never mirrored in RTL locales.
public final class MessageExportWatermark {

    private static final String LABEL = "Nagram";

    private static final int TOP_GAP = 8;
    private static final int BOTTOM_GAP = 12;
    private static final int PILL_HEIGHT = 26;
    private static final float TEXT_SIZE = 13.5f;
    private static final float MARK_HEIGHT = 12.5f;
    private static final float PADDING_LEFT = 9f;
    private static final float PADDING_RIGHT = 10.5f;
    private static final float MARK_GAP = 5.5f;
    private static final int CONTENT_PADDING = 8;

    // The "N" of nagram_notification in its 512 unit viewport: two rounded bars and a rounded
    // diagonal, all capsules of radius 43.49 between these centre points.
    private static final float MARK_LEFT = 139.25f;
    private static final float MARK_TOP = 118.57f;
    private static final float MARK_WIDTH = 372.70f - MARK_LEFT;
    private static final float MARK_VIEW_HEIGHT = 393.43f - MARK_TOP;
    private static final float MARK_STROKE = 43.49f * 2;
    private static final float BAR_LEFT_X = 182.73f;
    private static final float BAR_RIGHT_X = 329.22f;
    private static final float BAR_TOP_Y = 162.06f;
    private static final float BAR_BOTTOM_Y = 349.95f;
    private static final int BAR_ALPHA = 0xAD;

    private final RectF pill = new RectF();
    private final ServiceFill serviceFill = new ServiceFill(null);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG);
    private final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics fontMetrics = new Paint.FontMetrics();
    private float labelWidth;
    private float textSize;

    public MessageExportWatermark(Context context) {
        markPaint.setStyle(Paint.Style.STROKE);
        markPaint.setStrokeCap(Paint.Cap.ROUND);
        textPaint.setTypeface(AndroidUtilities.bold());
        textPaint.setTextAlign(Paint.Align.LEFT);
        updateMetrics();
    }

    public static boolean isEnabled() {
        return MessageExportConfig.getMessageExportWatermark();
    }

    public static int getBottomInset() {
        return dp(isEnabled() ? TOP_GAP + PILL_HEIGHT + BOTTOM_GAP : CONTENT_PADDING);
    }

    public void draw(Canvas canvas, int width, float contentBottom, Theme.ResourcesProvider provider) {
        if (!isEnabled()) {
            pill.setEmpty();
            return;
        }
        float left = (width - getPillWidth()) / 2f;
        float top = Math.round(contentBottom) + dp(TOP_GAP);
        if (provider != null && provider.hasGradientService()) {
            MessageExportService.prepare(provider, width);
            canvas.save();
            canvas.translate(left, top);
            serviceFill.setResourcesProvider(provider);
            serviceFill.setPosition(width, MessageExportService.height(provider, 0), left, MessageExportService.top(provider, top));
            drawPill(canvas, 0, 0, provider);
            canvas.restore();
            pill.offset(left, top);
        } else {
            serviceFill.setResourcesProvider(provider);
            serviceFill.setPosition(width, 0, 0, 0);
            drawPill(canvas, left, top, provider);
        }
    }

    public void drawPill(Canvas canvas, float left, float top, Theme.ResourcesProvider provider) {
        updateMetrics();
        int color = Theme.getColor(Theme.key_chat_serviceText, provider);
        float pillHeight = getPillHeight();
        pill.set(left, top, left + getPillWidth(), top + pillHeight);
        float radius = pillHeight / 2f;
        // 13.5.0: the darken layer is baked into the ServiceBackground, the fill carries it
        canvas.drawRoundRect(pill, radius, radius, serviceFill.getPaint(ServiceType.ACTION, 1f));

        float centerY = pill.centerY();
        float markHeight = dpf2(MARK_HEIGHT);
        float markScale = markHeight / MARK_VIEW_HEIGHT;
        float markLeft = pill.left + dpf2(PADDING_LEFT);
        float markTop = centerY - markHeight / 2f;
        canvas.save();
        canvas.translate(markLeft, markTop);
        canvas.scale(markScale, markScale);
        canvas.translate(-MARK_LEFT, -MARK_TOP);
        markPaint.setStrokeWidth(MARK_STROKE);
        markPaint.setColor(color);
        markPaint.setAlpha(Math.round(Color.alpha(color) * BAR_ALPHA / 255f));
        canvas.drawLine(BAR_LEFT_X, BAR_TOP_Y, BAR_LEFT_X, BAR_BOTTOM_Y, markPaint);
        canvas.drawLine(BAR_RIGHT_X, BAR_TOP_Y, BAR_RIGHT_X, BAR_BOTTOM_Y, markPaint);
        markPaint.setAlpha(Color.alpha(color));
        canvas.drawLine(BAR_LEFT_X, BAR_TOP_Y, BAR_RIGHT_X, BAR_BOTTOM_Y, markPaint);
        canvas.restore();

        textPaint.setColor(color);
        float textLeft = markLeft + getMarkWidth() + dpf2(MARK_GAP);
        float baseline = centerY - (fontMetrics.ascent + fontMetrics.descent) / 2f;
        canvas.drawText(LABEL, textLeft, baseline, textPaint);
    }

    public RectF getBounds() {
        return pill;
    }

    public int getPillWidth() {
        updateMetrics();
        return (int) Math.ceil(dpf2(PADDING_LEFT) + getMarkWidth() + dpf2(MARK_GAP) + labelWidth + dpf2(PADDING_RIGHT));
    }

    public int getPillHeight() {
        return dp(PILL_HEIGHT);
    }

    private float getMarkWidth() {
        return dpf2(MARK_HEIGHT) * MARK_WIDTH / MARK_VIEW_HEIGHT;
    }

    private void updateMetrics() {
        float size = dpf2(TEXT_SIZE);
        if (size != textSize || textPaint.getTypeface() != AndroidUtilities.bold()) {
            textSize = size;
            textPaint.setTypeface(AndroidUtilities.bold());
            textPaint.setTextSize(size);
            textPaint.getFontMetrics(fontMetrics);
            labelWidth = textPaint.measureText(LABEL);
        }
    }

}
