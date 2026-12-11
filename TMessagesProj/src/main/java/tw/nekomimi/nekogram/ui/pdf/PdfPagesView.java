package tw.nekomimi.nekogram.ui.pdf;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.SparseArray;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.OverScroller;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Vertically scrolling list of PDF pages with pinch / double-tap zoom, panning and fling.
 * Pages are rendered at the fitted width; when zoomed in, the visible part of each page is
 * rendered again at screen resolution once the motion settles. Search matches and the current
 * text selection are drawn on top of the pages.
 */
@SuppressLint("ViewConstructor")
public class PdfPagesView extends View {

    public interface Delegate {
        void onPageChanged(int page);

        void onSelectionChanged(PdfDocumentLoader.Selection selection);

        void onSelectionRectChanged(RectF screenRect);

        void onZoomChanged(float zoom);
    }

    private static final float MAX_ZOOM = 5f;
    private static final float DOUBLE_TAP_ZOOM = 2.5f;
    private static final int MAX_TILES = 4;

    private final PdfDocumentLoader loader;
    private final Delegate delegate;
    private final Theme.ResourcesProvider resourcesProvider;

    private float[] pageWidths;
    private float[] pageHeights;
    private int pageCount;

    private float[] pageTops;
    private float[] pageScales; // fitted pixels per point for each page at zoom 1
    private float contentWidth;
    private float totalHeight;
    private int layoutWidth;

    private float zoom = 1f;
    private float scrollX;
    private float scrollY;

    private final OverScroller scroller;
    private final GestureDetector gestureDetector;
    private final ScaleGestureDetector scaleDetector;
    private ValueAnimator zoomAnimator;
    private boolean scaling;

    // fitted renders, least recently used first
    private final LinkedHashMap<Integer, Bitmap> pageBitmaps = new LinkedHashMap<>(16, 0.75f, true);
    private final ArrayList<Integer> pendingPages = new ArrayList<>();
    private long pageBitmapsBytes;
    private final long pageBitmapsBudget;
    private int renderGeneration;

    // sharp renders of the visible area while zoomed in
    private static class Tile {
        int page;
        RectF rect; // content coordinates at zoom 1
        Bitmap bitmap;
    }

    private final ArrayList<Tile> tiles = new ArrayList<>();
    private int tileGeneration;
    private final Runnable tileRunnable = this::requestTiles;

    private volatile int visibleFirst = 0;
    private volatile int visibleLast = -1;
    private int currentPage = -1;

    private final SparseArray<ArrayList<PdfDocumentLoader.Match>> matchesByPage = new SparseArray<>();
    private PdfDocumentLoader.Match currentMatch;

    private PdfDocumentLoader.Selection selection;
    private int draggingHandle; // 0 none, 1 start, 2 stop
    private Point dragFixedPoint;
    private boolean selectionRequestRunning;
    private Point pendingDragPoint;

    private final Paint pagePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint matchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint currentMatchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();
    private final RectF tmpRect2 = new RectF();
    private final Rect tmpSrc = new Rect();
    private final Path handlePath = new Path();

    public PdfPagesView(Context context, PdfDocumentLoader loader, Theme.ResourcesProvider resourcesProvider, Delegate delegate) {
        super(context);
        this.loader = loader;
        this.delegate = delegate;
        this.resourcesProvider = resourcesProvider;
        pageBitmapsBudget = Math.max(24L * 1024 * 1024, Math.min(Runtime.getRuntime().maxMemory() / 6, 96L * 1024 * 1024));

        pagePaint.setColor(0xffffffff);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(1, AndroidUtilities.dp(0.66f)));
        borderPaint.setColor(0x1f000000);
        matchPaint.setColor(0x66ffd33d);
        currentMatchPaint.setColor(0x99ff9500);
        int selectionColor = Theme.getColor(Theme.key_chat_TextSelectionCursor, resourcesProvider);
        selectionPaint.setColor((selectionColor & 0x00ffffff) | 0x55000000);
        handlePaint.setColor(selectionColor);

        scroller = new OverScroller(context);
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                if (!scroller.isFinished()) {
                    scroller.forceFinished(true);
                }
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (scaling || draggingHandle != 0) {
                    return false;
                }
                panBy(distanceX, distanceY);
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (scaling || draggingHandle != 0) {
                    return false;
                }
                scroller.fling((int) scrollX, (int) scrollY, (int) -velocityX, (int) -velocityY, 0, (int) maxScrollX(), 0, (int) maxScrollY());
                postInvalidateOnAnimation();
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (selection != null) {
                    clearSelection();
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                float target = zoom > 1.2f ? 1f : DOUBLE_TAP_ZOOM;
                animateZoomTo(target, e.getX(), e.getY());
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (scaling || draggingHandle != 0 || !PdfDocumentLoader.isTextSupported()) {
                    return;
                }
                int page = pageAt(e.getX(), e.getY());
                if (page < 0) {
                    return;
                }
                Point point = toPagePoint(page, e.getX(), e.getY());
                loader.select(page, point, point, result -> {
                    if (result != null) {
                        try {
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        } catch (Exception ignore) {
                        }
                        setSelection(result);
                    }
                });
            }
        });
        gestureDetector.setIsLongpressEnabled(true);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                if (draggingHandle != 0) {
                    return false;
                }
                scaling = true;
                cancelZoomAnimation();
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                setZoom(zoom * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector detector) {
                scaling = false;
                scheduleTiles();
            }
        });
    }

    public void setPages(float[] widths, float[] heights) {
        pageWidths = widths;
        pageHeights = heights;
        pageCount = widths.length;
        layoutWidth = 0;
        requestLayoutPages();
        invalidate();
    }

    public int getPageCount() {
        return pageCount;
    }

    public int getCurrentPage() {
        return Math.max(0, currentPage);
    }

    public float getZoom() {
        return zoom;
    }

    public boolean hasSelection() {
        return selection != null;
    }

    // ---------------------------------------------------------------- layout

    private void requestLayoutPages() {
        int w = getWidth();
        if (w <= 0 || pageCount == 0) {
            return;
        }
        if (layoutWidth == w && pageTops != null) {
            return;
        }
        float relative = totalHeight > 0 ? (scrollY + getHeight() / 2f) / (totalHeight * zoom) : 0;
        boolean hadLayout = pageTops != null && totalHeight > 0;

        int pad = AndroidUtilities.dp(8);
        layoutWidth = w;
        contentWidth = Math.max(1, w - pad * 2);
        pageTops = new float[pageCount];
        pageScales = new float[pageCount];
        float y = pad;
        for (int i = 0; i < pageCount; i++) {
            pageScales[i] = contentWidth / pageWidths[i];
            pageTops[i] = y;
            y += pageHeights[i] * pageScales[i] + pad;
        }
        totalHeight = y;
        clearBitmaps();
        if (hadLayout) {
            scrollY = relative * totalHeight * zoom - getHeight() / 2f;
        }
        clampScroll();
        updateVisible();
    }

    private float pageLeft() {
        return (layoutWidth - contentWidth) / 2f;
    }

    private float pageHeightPx(int i) {
        return pageHeights[i] * pageScales[i];
    }

    private float offsetY() {
        return Math.max(0, (getHeight() - totalHeight * zoom) / 2f);
    }

    private float maxScrollX() {
        return Math.max(0, layoutWidth * zoom - getWidth());
    }

    private float maxScrollY() {
        return Math.max(0, totalHeight * zoom - getHeight());
    }

    private void clampScroll() {
        scrollX = Math.max(0, Math.min(scrollX, maxScrollX()));
        scrollY = Math.max(0, Math.min(scrollY, maxScrollY()));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw) {
            layoutWidth = 0;
        }
        requestLayoutPages();
        clampScroll();
        updateVisible();
        notifySelectionRect();
    }

    // ---------------------------------------------------------------- scroll / zoom

    private void panBy(float dx, float dy) {
        scrollX += dx;
        scrollY += dy;
        clampScroll();
        onViewportChanged();
    }

    private void setZoom(float newZoom, float focusX, float focusY) {
        newZoom = Math.max(1f, Math.min(MAX_ZOOM, newZoom));
        float oy = offsetY();
        float cx = (focusX + scrollX) / zoom;
        float cy = (focusY + scrollY - oy) / zoom;
        zoom = newZoom;
        float noy = offsetY();
        scrollX = cx * zoom - focusX;
        scrollY = cy * zoom - focusY + noy;
        clampScroll();
        if (delegate != null) {
            delegate.onZoomChanged(zoom);
        }
        onViewportChanged();
    }

    private void cancelZoomAnimation() {
        if (zoomAnimator != null) {
            zoomAnimator.cancel();
            zoomAnimator = null;
        }
    }

    private void animateZoomTo(float target, float focusX, float focusY) {
        cancelZoomAnimation();
        scroller.forceFinished(true);
        final float from = zoom;
        zoomAnimator = ValueAnimator.ofFloat(0f, 1f);
        zoomAnimator.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            setZoom(from + (target - from) * t, focusX, focusY);
        });
        zoomAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (zoomAnimator == animation) {
                    zoomAnimator = null;
                    scheduleTiles();
                }
            }
        });
        zoomAnimator.setDuration(220);
        zoomAnimator.setInterpolator(CubicBezierInterpolator.DEFAULT);
        zoomAnimator.start();
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = scroller.getCurrX();
            scrollY = scroller.getCurrY();
            clampScroll();
            onViewportChanged();
            if (scroller.isFinished()) {
                scheduleTiles();
            } else {
                postInvalidateOnAnimation();
            }
        }
    }

    private void onViewportChanged() {
        updateVisible();
        notifySelectionRect();
        invalidate();
        if (!scaling && zoomAnimator == null && scroller.isFinished()) {
            scheduleTiles();
        } else {
            AndroidUtilities.cancelRunOnUIThread(tileRunnable);
        }
    }

    private void updateVisible() {
        if (pageTops == null || pageCount == 0) {
            return;
        }
        float oy = offsetY();
        float top = (scrollY - oy) / zoom;
        float bottom = (scrollY - oy + getHeight()) / zoom;
        int first = -1;
        int last = -1;
        float center = (top + bottom) / 2f;
        int centerPage = 0;
        for (int i = 0; i < pageCount; i++) {
            float pt = pageTops[i];
            float pb = pt + pageHeightPx(i);
            if (pb >= top && pt <= bottom) {
                if (first < 0) {
                    first = i;
                }
                last = i;
            }
            if (pt <= center) {
                centerPage = i;
            }
            if (pt > bottom) {
                break;
            }
        }
        if (first < 0) {
            first = last = centerPage;
        }
        visibleFirst = first;
        visibleLast = last;
        if (centerPage != currentPage) {
            currentPage = centerPage;
            if (delegate != null) {
                delegate.onPageChanged(centerPage);
            }
        }
    }

    public void scrollToPage(int page) {
        if (pageTops == null || page < 0 || page >= pageCount) {
            return;
        }
        scroller.forceFinished(true);
        cancelZoomAnimation();
        scrollY = (pageTops[page] - AndroidUtilities.dp(8) / 2f) * zoom + offsetY();
        clampScroll();
        onViewportChanged();
    }

    private void scrollToPageRect(int page, RectF pointsRect) {
        if (pageTops == null || page < 0 || page >= pageCount) {
            return;
        }
        toContent(page, pointsRect, tmpRect);
        scroller.forceFinished(true);
        cancelZoomAnimation();
        float oy = offsetY();
        float screenTop = tmpRect.top * zoom - scrollY + oy;
        float screenBottom = tmpRect.bottom * zoom - scrollY + oy;
        int margin = AndroidUtilities.dp(64);
        if (screenTop < margin || screenBottom > getHeight() - margin) {
            scrollY = tmpRect.centerY() * zoom + oy - getHeight() / 2f;
        }
        float screenLeft = tmpRect.left * zoom - scrollX;
        float screenRight = tmpRect.right * zoom - scrollX;
        if (screenLeft < 0 || screenRight > getWidth()) {
            scrollX = tmpRect.centerX() * zoom - getWidth() / 2f;
        }
        clampScroll();
        onViewportChanged();
    }

    // ---------------------------------------------------------------- coordinates

    private void toContent(int page, RectF pointsRect, RectF out) {
        float s = pageScales[page];
        float left = pageLeft();
        out.set(left + pointsRect.left * s, pageTops[page] + pointsRect.top * s, left + pointsRect.right * s, pageTops[page] + pointsRect.bottom * s);
    }

    private int pageAt(float x, float y) {
        if (pageTops == null) {
            return -1;
        }
        float cx = (x + scrollX) / zoom;
        float cy = (y + scrollY - offsetY()) / zoom;
        float left = pageLeft();
        if (cx < left || cx > left + contentWidth) {
            return -1;
        }
        for (int i = visibleFirst; i <= visibleLast && i < pageCount; i++) {
            if (i < 0) {
                continue;
            }
            if (cy >= pageTops[i] && cy <= pageTops[i] + pageHeightPx(i)) {
                return i;
            }
        }
        return -1;
    }

    private Point toPagePoint(int page, float x, float y) {
        float cx = (x + scrollX) / zoom;
        float cy = (y + scrollY - offsetY()) / zoom;
        float s = pageScales[page];
        float px = (cx - pageLeft()) / s;
        float py = (cy - pageTops[page]) / s;
        px = Math.max(0, Math.min(pageWidths[page] - 1, px));
        py = Math.max(0, Math.min(pageHeights[page] - 1, py));
        return new Point(Math.round(px), Math.round(py));
    }

    // ---------------------------------------------------------------- rendering

    private void clearBitmaps() {
        renderGeneration++;
        for (Bitmap b : pageBitmaps.values()) {
            if (b != null) {
                b.recycle();
            }
        }
        pageBitmaps.clear();
        pageBitmapsBytes = 0;
        pendingPages.clear();
        clearTiles();
    }

    private void clearTiles() {
        tileGeneration++;
        for (Tile t : tiles) {
            if (t.bitmap != null) {
                t.bitmap.recycle();
            }
        }
        tiles.clear();
    }

    private void ensurePageBitmap(int page) {
        if (pageBitmaps.containsKey(page) || pendingPages.contains(page)) {
            return;
        }
        float scale = pageScales[page];
        int width = Math.round(pageWidths[page] * scale);
        int height = Math.round(pageHeights[page] * scale);
        int maxSide = 4096;
        if (height > maxSide || width > maxSide) {
            float f = maxSide / (float) Math.max(width, height);
            scale *= f;
            width = Math.round(width * f);
            height = Math.round(height * f);
        }
        if (width <= 0 || height <= 0) {
            return;
        }
        pendingPages.add(page);
        final int generation = renderGeneration;
        loader.render(page, scale, 0, 0, width, height,
                () -> page >= visibleFirst - 2 && page <= visibleLast + 2,
                bitmap -> {
                    if (generation != renderGeneration) {
                        if (bitmap != null) {
                            bitmap.recycle();
                        }
                        return;
                    }
                    pendingPages.remove((Integer) page);
                    if (bitmap == null) {
                        return;
                    }
                    pageBitmaps.put(page, bitmap);
                    pageBitmapsBytes += bitmap.getByteCount();
                    trimPageBitmaps();
                    invalidate();
                });
    }

    private void trimPageBitmaps() {
        Iterator<Map.Entry<Integer, Bitmap>> it = pageBitmaps.entrySet().iterator();
        while (pageBitmapsBytes > pageBitmapsBudget && it.hasNext()) {
            Map.Entry<Integer, Bitmap> e = it.next();
            int page = e.getKey();
            if (page >= visibleFirst && page <= visibleLast) {
                continue;
            }
            Bitmap b = e.getValue();
            it.remove();
            if (b != null) {
                pageBitmapsBytes -= b.getByteCount();
                b.recycle();
            }
        }
    }

    private void scheduleTiles() {
        AndroidUtilities.cancelRunOnUIThread(tileRunnable);
        AndroidUtilities.runOnUIThread(tileRunnable, 160);
    }

    private void requestTiles() {
        if (pageTops == null || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        if (zoom <= 1.05f) {
            if (!tiles.isEmpty()) {
                clearTiles();
                invalidate();
            }
            return;
        }
        final int generation = ++tileGeneration;
        float oy = offsetY();
        float vl = scrollX / zoom;
        float vt = (scrollY - oy) / zoom;
        float vr = (scrollX + getWidth()) / zoom;
        float vb = (scrollY - oy + getHeight()) / zoom;
        float left = pageLeft();
        for (int i = Math.max(0, visibleFirst); i <= visibleLast && i < pageCount; i++) {
            RectF pageRect = new RectF(left, pageTops[i], left + contentWidth, pageTops[i] + pageHeightPx(i));
            RectF visible = new RectF(vl, vt, vr, vb);
            if (!visible.intersect(pageRect)) {
                continue;
            }
            final int page = i;
            final float z = zoom;
            int w = Math.round(visible.width() * z);
            int h = Math.round(visible.height() * z);
            if (w <= 0 || h <= 0) {
                continue;
            }
            int offX = Math.round((visible.left - pageRect.left) * z);
            int offY = Math.round((visible.top - pageRect.top) * z);
            float scale = pageScales[i] * z;
            final RectF rect = new RectF(visible);
            loader.render(page, scale, offX, offY, w, h,
                    () -> generation == tileGeneration,
                    bitmap -> {
                        if (bitmap == null) {
                            return;
                        }
                        if (generation != tileGeneration) {
                            bitmap.recycle();
                            return;
                        }
                        for (int k = tiles.size() - 1; k >= 0; k--) {
                            Tile t = tiles.get(k);
                            if (t.page == page) {
                                tiles.remove(k);
                                t.bitmap.recycle();
                            }
                        }
                        Tile tile = new Tile();
                        tile.page = page;
                        tile.rect = rect;
                        tile.bitmap = bitmap;
                        tiles.add(tile);
                        while (tiles.size() > MAX_TILES) {
                            Tile old = tiles.remove(0);
                            old.bitmap.recycle();
                        }
                        invalidate();
                    });
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (pageTops == null) {
            requestLayoutPages();
            if (pageTops == null) {
                return;
            }
            updateVisible();
        }
        canvas.save();
        canvas.translate(-scrollX, -scrollY + offsetY());
        canvas.scale(zoom, zoom);
        float left = pageLeft();
        for (int i = Math.max(0, visibleFirst); i <= visibleLast && i < pageCount; i++) {
            tmpRect.set(left, pageTops[i], left + contentWidth, pageTops[i] + pageHeightPx(i));
            canvas.drawRect(tmpRect, pagePaint);
            Bitmap bitmap = pageBitmaps.get(i);
            if (bitmap != null && !bitmap.isRecycled()) {
                canvas.drawBitmap(bitmap, null, tmpRect, bitmapPaint);
            } else {
                ensurePageBitmap(i);
            }
            canvas.drawRect(tmpRect, borderPaint);
        }
        if (zoom > 1.05f) {
            for (int k = 0; k < tiles.size(); k++) {
                Tile t = tiles.get(k);
                if (t.page >= visibleFirst && t.page <= visibleLast && !t.bitmap.isRecycled()) {
                    tmpSrc.set(0, 0, t.bitmap.getWidth(), t.bitmap.getHeight());
                    canvas.drawBitmap(t.bitmap, tmpSrc, t.rect, bitmapPaint);
                }
            }
        }
        // prefetch the neighbours
        if (visibleLast + 1 < pageCount && visibleLast >= 0) {
            ensurePageBitmap(visibleLast + 1);
        }
        if (visibleFirst - 1 >= 0) {
            ensurePageBitmap(visibleFirst - 1);
        }
        for (int i = Math.max(0, visibleFirst); i <= visibleLast && i < pageCount; i++) {
            ArrayList<PdfDocumentLoader.Match> list = matchesByPage.get(i);
            if (list == null) {
                continue;
            }
            for (int m = 0; m < list.size(); m++) {
                PdfDocumentLoader.Match match = list.get(m);
                Paint paint = match == currentMatch ? currentMatchPaint : matchPaint;
                for (int r = 0; r < match.bounds.size(); r++) {
                    toContent(i, match.bounds.get(r), tmpRect);
                    float inset = -1f / zoom;
                    tmpRect.inset(inset, inset);
                    canvas.drawRoundRect(tmpRect, 2f / zoom, 2f / zoom, paint);
                }
            }
        }
        if (selection != null && selection.page >= visibleFirst - 1 && selection.page <= visibleLast + 1) {
            for (int r = 0; r < selection.bounds.size(); r++) {
                toContent(selection.page, selection.bounds.get(r), tmpRect);
                canvas.drawRect(tmpRect, selectionPaint);
            }
        }
        canvas.restore();

        if (selection != null) {
            drawHandle(canvas, true);
            drawHandle(canvas, false);
        }
    }

    // ---------------------------------------------------------------- selection

    private boolean handleAnchor(boolean start, float[] out) {
        if (selection == null || selection.bounds.isEmpty() || pageTops == null) {
            return false;
        }
        RectF r = selection.bounds.get(start ? 0 : selection.bounds.size() - 1);
        toContent(selection.page, r, tmpRect2);
        float oy = offsetY();
        out[0] = (start ? tmpRect2.left : tmpRect2.right) * zoom - scrollX;
        out[1] = tmpRect2.bottom * zoom - scrollY + oy;
        return true;
    }

    private final float[] tmpPoint = new float[2];

    private void drawHandle(Canvas canvas, boolean start) {
        if (!handleAnchor(start, tmpPoint)) {
            return;
        }
        float x = tmpPoint[0];
        float y = tmpPoint[1];
        float size = AndroidUtilities.dp(10);
        handlePath.rewind();
        if (start) {
            handlePath.addCircle(x - size, y + size, size, Path.Direction.CW);
            handlePath.addRect(x - size, y, x, y + size, Path.Direction.CW);
        } else {
            handlePath.addCircle(x + size, y + size, size, Path.Direction.CW);
            handlePath.addRect(x, y, x + size, y + size, Path.Direction.CW);
        }
        canvas.drawPath(handlePath, handlePaint);
    }

    private int handleAt(float x, float y) {
        if (selection == null) {
            return 0;
        }
        float radius = AndroidUtilities.dp(24);
        float size = AndroidUtilities.dp(10);
        if (handleAnchor(true, tmpPoint)) {
            float hx = tmpPoint[0] - size;
            float hy = tmpPoint[1] + size;
            if (Math.hypot(x - hx, y - hy) < radius) {
                return 1;
            }
        }
        if (handleAnchor(false, tmpPoint)) {
            float hx = tmpPoint[0] + size;
            float hy = tmpPoint[1] + size;
            if (Math.hypot(x - hx, y - hy) < radius) {
                return 2;
            }
        }
        return 0;
    }

    private void setSelection(PdfDocumentLoader.Selection newSelection) {
        selection = newSelection;
        invalidate();
        if (delegate != null) {
            delegate.onSelectionChanged(selection);
        }
        notifySelectionRect();
    }

    public void clearSelection() {
        if (selection == null) {
            return;
        }
        draggingHandle = 0;
        pendingDragPoint = null;
        setSelection(null);
    }

    public PdfDocumentLoader.Selection getSelection() {
        return selection;
    }

    private void notifySelectionRect() {
        if (delegate == null) {
            return;
        }
        if (selection == null || pageTops == null) {
            delegate.onSelectionRectChanged(null);
            return;
        }
        RectF union = null;
        for (int r = 0; r < selection.bounds.size(); r++) {
            toContent(selection.page, selection.bounds.get(r), tmpRect2);
            if (union == null) {
                union = new RectF(tmpRect2);
            } else {
                union.union(tmpRect2);
            }
        }
        if (union == null) {
            delegate.onSelectionRectChanged(null);
            return;
        }
        float oy = offsetY();
        union.set(union.left * zoom - scrollX, union.top * zoom - scrollY + oy, union.right * zoom - scrollX, union.bottom * zoom - scrollY + oy);
        delegate.onSelectionRectChanged(union);
    }

    private static boolean isBefore(Point a, Point b) {
        if (Math.abs(a.y - b.y) > 4) {
            return a.y < b.y;
        }
        return a.x <= b.x;
    }

    private void onHandleMoved(float x, float y) {
        if (selection == null) {
            return;
        }
        // keep the point a bit above the finger so the text being selected stays visible
        Point point = toPagePoint(selection.page, x, y - AndroidUtilities.dp(20));
        pendingDragPoint = point;
        runSelectionRequest();
    }

    private void runSelectionRequest() {
        if (selectionRequestRunning || pendingDragPoint == null || selection == null || dragFixedPoint == null) {
            return;
        }
        final Point moving = pendingDragPoint;
        pendingDragPoint = null;
        final int page = selection.page;
        Point start;
        Point stop;
        if (isBefore(dragFixedPoint, moving)) {
            start = dragFixedPoint;
            stop = moving;
        } else {
            start = moving;
            stop = dragFixedPoint;
        }
        selectionRequestRunning = true;
        loader.select(page, start, stop, result -> {
            selectionRequestRunning = false;
            if (draggingHandle != 0 && result != null && selection != null && result.page == page) {
                selection = result;
                invalidate();
                notifySelectionRect();
            }
            runSelectionRequest();
        });
    }

    // ---------------------------------------------------------------- search

    public void clearMatches() {
        matchesByPage.clear();
        currentMatch = null;
        invalidate();
    }

    public void addMatches(int page, ArrayList<PdfDocumentLoader.Match> matches) {
        matchesByPage.put(page, matches);
        if (page >= visibleFirst && page <= visibleLast) {
            invalidate();
        }
    }

    public void setCurrentMatch(PdfDocumentLoader.Match match) {
        currentMatch = match;
        if (match != null && !match.bounds.isEmpty()) {
            RectF union = new RectF(match.bounds.get(0));
            for (int i = 1; i < match.bounds.size(); i++) {
                union.union(match.bounds.get(i));
            }
            scrollToPageRect(match.page, union);
        }
        invalidate();
    }

    // ---------------------------------------------------------------- touch

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (pageTops == null) {
            return false;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(zoom > 1.01f);
            int handle = handleAt(event.getX(), event.getY());
            if (handle != 0 && selection != null) {
                draggingHandle = handle;
                Point a = anchorPoint(true);
                Point b = anchorPoint(false);
                dragFixedPoint = handle == 1 ? b : a;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
        }
        if (draggingHandle != 0) {
            if (action == MotionEvent.ACTION_MOVE) {
                onHandleMoved(event.getX(), event.getY());
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                draggingHandle = 0;
                dragFixedPoint = null;
                pendingDragPoint = null;
                if (delegate != null) {
                    delegate.onSelectionChanged(selection);
                }
                notifySelectionRect();
            }
            return true;
        }
        scaleDetector.onTouchEvent(event);
        if (event.getPointerCount() > 1) {
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        gestureDetector.onTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (scroller.isFinished() && zoomAnimator == null) {
                scheduleTiles();
            }
        }
        return true;
    }

    /** Point (in page points) of the start or the stop of the current selection. */
    private Point anchorPoint(boolean start) {
        if (selection == null || selection.bounds.isEmpty()) {
            return new Point();
        }
        RectF r = selection.bounds.get(start ? 0 : selection.bounds.size() - 1);
        int x = Math.round(start ? r.left + 0.5f : r.right - 0.5f);
        int y = Math.round(r.centerY());
        return new Point(x, y);
    }

    @Override
    public boolean canScrollHorizontally(int direction) {
        if (zoom <= 1.01f) {
            return false;
        }
        return direction < 0 ? scrollX > 0 : scrollX < maxScrollX();
    }

    @Override
    public boolean canScrollVertically(int direction) {
        return direction < 0 ? scrollY > 0 : scrollY < maxScrollY();
    }

    public void release() {
        AndroidUtilities.cancelRunOnUIThread(tileRunnable);
        cancelZoomAnimation();
        scroller.forceFinished(true);
        clearBitmaps();
    }
}
