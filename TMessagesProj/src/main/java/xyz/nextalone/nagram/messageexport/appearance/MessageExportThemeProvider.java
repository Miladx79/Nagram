/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package xyz.nextalone.nagram.messageexport.appearance;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.util.SparseIntArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.ActionBar.ServiceBackground;
import org.telegram.ui.ActionBar.ServiceType;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.utils.glass.source.GlassSourceBitmap;

import java.util.HashMap;
import java.util.Map;

final class MessageExportThemeProvider implements Theme.ResourcesProvider {

    private final SparseIntArray colors;
    private final boolean dark;
    private final HashMap<String, Drawable> drawables = new HashMap<>();
    private final HashMap<String, Paint> paints = new HashMap<>();
    private final Matrix serviceMatrix = new Matrix();
    // 13.5.0: service fills come from a ServiceBackground of the provider (Theme.ResourcesProvider#getServiceBackground)
    private final ServiceBackground serviceBackground = new ServiceBackground();
    /** The service source covers the place given to the fill: two periods of the export, see MessageExportService. */
    private static final GlassSourceBitmap.Placement STRETCH = (bitmapWidth, bitmapHeight, width, height, out) ->
            out.setScale(width / bitmapWidth, height / bitmapHeight);
    private static final int TILE_MAX_SIDE = 60;
    private MessageExportBackground background;
    private Bitmap serviceSource;
    private Bitmap serviceTiles;
    private int serviceTilesWidth = -1, serviceTilesPeriod = -1;
    private int servicePeriod;

    MessageExportThemeProvider(SparseIntArray colors, boolean dark) {
        this.colors = colors;
        this.dark = dark;
    }

    void init(MessageExportBackground background) {
        boolean gradient = background.isGradient();
        if (gradient || colors.get(Theme.key_chat_serviceBackground, 0) == 0) {
            int[] service = background.calcServiceColors();
            colors.put(Theme.key_chat_serviceBackground, service[0]);
            colors.put(Theme.key_chat_serviceBackgroundSelected, service[1]);
        }
        if (gradient) {
            colors.put(Theme.key_chat_serviceText, 0xffffffff);
            colors.put(Theme.key_chat_serviceLink, 0xffffffff);
            colors.put(Theme.key_chat_serviceIcon, 0xffffffff);
        }
        initDrawables();
        initPaints();
        initServiceShader(background);
    }

    void setServicePeriod(int period) {
        servicePeriod = period;
    }

    private void initServiceShader(MessageExportBackground background) {
        this.background = background;
        serviceBackground.setColor(ServiceType.ACTION, getColor(Theme.key_chat_serviceBackground));
        serviceBackground.setColor(ServiceType.ACTION_SELECTED, getColor(Theme.key_chat_serviceBackgroundSelected));
        serviceBackground.setColor(ServiceType.MESSAGE_SELECTED, getColor(Theme.key_chat_selectedBackground));
        serviceBackground.setSource(null, null);
        if (SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_LOW) {
            return;
        }
        serviceSource = background.createServiceSource();
        if (serviceSource == null || serviceSource.isRecycled()) {
            serviceSource = null;
            return;
        }
        ColorMatrix colorMatrix = new ColorMatrix();
        if (background.isGradient()) {
            if (background.getMotionIntensity() >= 0) {
                colorMatrix.setSaturation(1.6f);
                AndroidUtilities.multiplyBrightnessColorMatrix(colorMatrix, dark ? .97f : .92f);
                AndroidUtilities.adjustBrightnessColorMatrix(colorMatrix, dark ? +.12f : -.06f);
            } else {
                colorMatrix.setSaturation(1.1f);
                AndroidUtilities.multiplyBrightnessColorMatrix(colorMatrix, dark ? .4f : .8f);
                AndroidUtilities.adjustBrightnessColorMatrix(colorMatrix, dark ? +.08f : -.06f);
            }
        } else {
            colorMatrix.setSaturation(1.6f);
            AndroidUtilities.multiplyBrightnessColorMatrix(colorMatrix, dark ? .9f : .84f);
            AndroidUtilities.adjustBrightnessColorMatrix(colorMatrix, dark ? +.04f : +.06f);
        }
        serviceBackground.setMatrix(ServiceType.ACTION, colorMatrix, 0xFF);
        ColorMatrix selectedMatrix = new ColorMatrix(colorMatrix);
        AndroidUtilities.adjustSaturationColorMatrix(selectedMatrix, +.26f);
        AndroidUtilities.multiplyBrightnessColorMatrix(selectedMatrix, .92f);
        serviceBackground.setMatrix(ServiceType.ACTION_SELECTED, selectedMatrix, 0xFF);
    }

    /** The wallpaper copy for the fills at this width: one period and its mirror, as the export lays its wallpaper. */
    void prepareService(int width) {
        if (serviceSource == null || servicePeriod <= 0 || width <= 0) {
            return;
        }
        if (serviceTiles != null && serviceTilesWidth == width && serviceTilesPeriod == servicePeriod) {
            return;
        }
        float scale = Math.min(1f, TILE_MAX_SIDE / (float) Math.max(width, servicePeriod));
        int tileWidth = Math.max(1, Math.round(width * scale));
        int tileHeight = Math.max(1, Math.round(servicePeriod * scale));
        Bitmap tiles = Bitmap.createBitmap(tileWidth, tileHeight * 2, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(tiles);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        background.mapServiceShader(serviceMatrix, serviceSource, width, servicePeriod);
        serviceMatrix.postScale(tileWidth / (float) width, tileHeight / (float) servicePeriod);
        canvas.drawBitmap(serviceSource, serviceMatrix, paint);
        canvas.save();
        canvas.translate(0, tileHeight);
        canvas.scale(1, -1, 0, tileHeight / 2f);
        canvas.drawBitmap(serviceSource, serviceMatrix, paint);
        canvas.restore();
        serviceTiles = tiles;
        serviceTilesWidth = width;
        serviceTilesPeriod = servicePeriod;
        serviceBackground.setSource(tiles, STRETCH);
    }

    float serviceTop(float top) {
        if (servicePeriod <= 0) {
            return top;
        }
        float twoPeriods = servicePeriod * 2f;
        float local = top % twoPeriods;
        return local < 0 ? local + twoPeriods : local;
    }

    int serviceHeight(int fallback) {
        return servicePeriod > 0 ? servicePeriod * 2 : fallback;
    }

    @Override
    public ServiceBackground getServiceBackground() {
        return serviceBackground;
    }

    @Override
    public int getColor(int key) {
        if (key == Theme.key_chat_outBubbleGradientAnimated) {
            return 0;
        }
        int index = colors.indexOfKey(key);
        if (index >= 0) {
            return colors.valueAt(index);
        }
        int fallbackKey = Theme.getFallbackKey(key);
        if (fallbackKey >= 0) {
            index = colors.indexOfKey(fallbackKey);
            if (index >= 0) {
                return colors.valueAt(index);
            }
        }
        return Theme.getColor(key);
    }

    @Override
    public int getCurrentColor(int key) {
        return getColor(key);
    }

    @Override
    public Drawable getDrawable(String drawableKey) {
        return drawables.get(drawableKey);
    }

    @Override
    public Paint getPaint(String paintKey) {
        final ServiceType serviceType = Theme.getServiceType(paintKey);
        return serviceType != null ? serviceBackground.getKeyPaint(serviceType) : paints.get(paintKey);
    }

    @Override
    public boolean isDark() {
        return dark;
    }

    @Override
    public boolean hasGradientService() {
        return serviceSource != null;
    }

    private void initDrawables() {
        for (Map.Entry<String, Drawable> entry : Theme.getThemeDrawablesMap().entrySet()) {
            Drawable drawable;
            switch (entry.getKey()) {
                case Theme.key_drawable_msgIn:
                    drawable = new MessageDrawable(MessageDrawable.TYPE_TEXT, false, false, this);
                    break;
                case Theme.key_drawable_msgInSelected:
                    drawable = new MessageDrawable(MessageDrawable.TYPE_TEXT, false, true, this);
                    break;
                case Theme.key_drawable_msgInMedia:
                    drawable = new MessageDrawable(MessageDrawable.TYPE_MEDIA, false, false, this);
                    break;
                case Theme.key_drawable_msgInMediaSelected:
                    drawable = new MessageDrawable(MessageDrawable.TYPE_MEDIA, false, true, this);
                    break;
                case Theme.key_drawable_msgOut:
                    drawable = new MessageDrawable(MessageDrawable.TYPE_TEXT, true, false, this);
                    break;
                case Theme.key_drawable_msgOutSelected:
                    drawable = new MessageDrawable(MessageDrawable.TYPE_TEXT, true, true, this);
                    break;
                case Theme.key_drawable_msgOutMedia:
                    drawable = new MessageDrawable(MessageDrawable.TYPE_MEDIA, true, false, this);
                    break;
                case Theme.key_drawable_msgOutMediaSelected:
                    drawable = new MessageDrawable(MessageDrawable.TYPE_MEDIA, true, true, this);
                    break;
                default:
                    Drawable.ConstantState state = entry.getValue() != null ? entry.getValue().getConstantState() : null;
                    drawable = state != null ? state.newDrawable().mutate() : null;
                    if (drawable != null) {
                        int colorKey = Theme.getThemeDrawableColorKey(entry.getKey());
                        if (colorKey >= 0) {
                            Theme.setDrawableColor(drawable, getColor(colorKey));
                        }
                    }
            }
            if (drawable != null) {
                drawables.put(entry.getKey(), drawable);
            }
        }
    }

    private void initPaints() {
        for (Map.Entry<String, Paint> entry : Theme.getThemePaintsMap().entrySet()) {
            Paint oldPaint = entry.getValue();
            Paint newPaint;
            if (oldPaint instanceof TextPaint) {
                newPaint = new TextPaint();
                newPaint.setTextSize(oldPaint.getTextSize());
                newPaint.setTypeface(oldPaint.getTypeface());
            } else {
                newPaint = new Paint();
            }
            if ((oldPaint.getFlags() & Paint.ANTI_ALIAS_FLAG) != 0) {
                newPaint.setFlags(Paint.ANTI_ALIAS_FLAG);
            }
            int colorKey = Theme.getThemePaintColorKey(entry.getKey());
            if (colorKey >= 0) {
                newPaint.setColor(getColor(colorKey));
            }
            paints.put(entry.getKey(), newPaint);
        }
    }
}
