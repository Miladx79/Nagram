package tw.nekomimi.nekogram.settings.cell;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.view.Gravity;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SeekBarView;

import xyz.nextalone.nagram.NaConfig;

/** GIF size in chat, 50%..100% in steps of 5 (ported from Nnngram's gifSize). */
public class GifSizeSeekBar extends FrameLayout {
    public static final int MIN = 50;
    public static final int MAX = 100;
    private static final int STEP = 5;
    private static final int STEPS = (MAX - MIN) / STEP;

    private final SeekBarView bar;
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    public GifSizeSeekBar(Context context) {
        super(context);
        setWillNotDraw(false);
        textPaint.setTextSize(AndroidUtilities.dp(14));
        bar = new SeekBarView(context);
        bar.setReportChanges(true);
        bar.setDelegate((stop, progress) -> {
            int value = MIN + Math.round(progress * STEPS) * STEP;
            if (value != value()) {
                NaConfig.INSTANCE.getGifSize().setConfigInt(value);
            }
            if (stop) bar.setProgress((value() - MIN) / (float) (MAX - MIN));
            updateDescription();
            invalidate();
        });
        addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 38, Gravity.TOP, 12, 23, 12, 0));
        updateDescription();
    }

    public static int value() {
        return Math.max(MIN, Math.min(MAX, NaConfig.INSTANCE.getGifSize().Int()));
    }

    private void updateDescription() {
        bar.setContentDescription(LocaleController.getString(R.string.GifSize) + ": " + value() + "%");
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float margin = AndroidUtilities.dp(21);
        textPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        canvas.drawText(LocaleController.getString(R.string.GifSize), margin, AndroidUtilities.dp(20), textPaint);
        textPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteValueText));
        String value = value() + "%";
        canvas.drawText(value, getWidth() - margin - textPaint.measureText(value), AndroidUtilities.dp(20), textPaint);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(66), MeasureSpec.EXACTLY));
        bar.setProgress((value() - MIN) / (float) (MAX - MIN));
    }
}
