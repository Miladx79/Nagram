package tw.nekomimi.nekogram.ui.pdf;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.graphics.pdf.content.PdfPageTextContent;
import android.graphics.pdf.models.PageMatchBounds;
import android.graphics.pdf.models.selection.PageSelection;
import android.graphics.pdf.models.selection.SelectionBoundary;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Owns the {@link PdfRenderer} of one document. Every renderer call runs on a single private
 * worker thread (the renderer allows only one open page at a time and is not thread safe);
 * results are delivered on the UI thread.
 */
public class PdfDocumentLoader {

    public static final int ERROR_NONE = 0;
    public static final int ERROR_GENERIC = 1;
    public static final int ERROR_PASSWORD = 2;

    /** Text search and text selection of the platform renderer exist since Android 15. */
    public static boolean isTextSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM;
    }

    public interface OpenCallback {
        void onOpened(float[] widths, float[] heights);

        void onError(int error);
    }

    public interface BitmapCallback {
        void onBitmap(Bitmap bitmap);
    }

    public interface StillNeeded {
        boolean check();
    }

    public static class Match {
        public final int page;
        public final ArrayList<RectF> bounds;

        public Match(int page, ArrayList<RectF> bounds) {
            this.page = page;
            this.bounds = bounds;
        }
    }

    public interface SearchCallback {
        /** Matches found on one more page; called in page order. */
        void onPageMatches(int page, ArrayList<Match> matches);

        void onFinished();
    }

    public static class Selection {
        public final int page;
        public final String text;
        public final ArrayList<RectF> bounds;
        public final Point start;
        public final Point stop;

        public Selection(int page, String text, ArrayList<RectF> bounds, Point start, Point stop) {
            this.page = page;
            this.text = text;
            this.bounds = bounds;
            this.start = start;
            this.stop = stop;
        }
    }

    public interface SelectionCallback {
        void onSelection(Selection selection);
    }

    private final HandlerThread thread;
    private final Handler handler;
    private ParcelFileDescriptor descriptor;
    private PdfRenderer renderer;
    private volatile boolean closed;
    private volatile int searchGeneration;

    public PdfDocumentLoader() {
        thread = new HandlerThread("pdfRenderer");
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    public void open(File file, OpenCallback callback) {
        handler.post(() -> {
            if (closed) {
                return;
            }
            int error = ERROR_NONE;
            float[] widths = null;
            float[] heights = null;
            try {
                descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                renderer = new PdfRenderer(descriptor);
                int count = renderer.getPageCount();
                if (count <= 0) {
                    error = ERROR_GENERIC;
                } else {
                    widths = new float[count];
                    heights = new float[count];
                    for (int i = 0; i < count; i++) {
                        try (PdfRenderer.Page page = renderer.openPage(i)) {
                            widths[i] = Math.max(1, page.getWidth());
                            heights[i] = Math.max(1, page.getHeight());
                        }
                    }
                }
            } catch (SecurityException e) {
                FileLog.e(e);
                error = ERROR_PASSWORD;
            } catch (Throwable e) {
                FileLog.e(e);
                error = ERROR_GENERIC;
            }
            if (error != ERROR_NONE) {
                closeRenderer();
            }
            final int finalError = error;
            final float[] w = widths;
            final float[] h = heights;
            AndroidUtilities.runOnUIThread(() -> {
                if (closed) {
                    return;
                }
                if (finalError != ERROR_NONE) {
                    callback.onError(finalError);
                } else {
                    callback.onOpened(w, h);
                }
            });
        });
    }

    /**
     * Renders a part of a page. {@code scale} is bitmap pixels per page point, (left, top) is the
     * offset of the bitmap inside the scaled page, in pixels.
     */
    public void render(int index, float scale, int left, int top, int width, int height, StillNeeded stillNeeded, BitmapCallback callback) {
        handler.post(() -> {
            if (closed || renderer == null || stillNeeded != null && !stillNeeded.check()) {
                AndroidUtilities.runOnUIThread(() -> callback.onBitmap(null));
                return;
            }
            Bitmap bitmap = null;
            try {
                bitmap = Bitmap.createBitmap(Math.max(1, width), Math.max(1, height), Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(Color.WHITE);
                Matrix matrix = new Matrix();
                matrix.setScale(scale, scale);
                matrix.postTranslate(-left, -top);
                try (PdfRenderer.Page page = renderer.openPage(index)) {
                    page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                }
            } catch (Throwable e) {
                FileLog.e(e);
                if (bitmap != null) {
                    bitmap.recycle();
                }
                bitmap = null;
            }
            final Bitmap result = bitmap;
            AndroidUtilities.runOnUIThread(() -> {
                if (closed) {
                    if (result != null) {
                        result.recycle();
                    }
                    return;
                }
                callback.onBitmap(result);
            });
        });
    }

    public void cancelSearch() {
        searchGeneration++;
    }

    /** Searches page by page so rendering requests can run between pages. */
    public void search(String query, int pageCount, SearchCallback callback) {
        final int generation = ++searchGeneration;
        if (!isTextSupported()) {
            AndroidUtilities.runOnUIThread(callback::onFinished);
            return;
        }
        handler.post(new Runnable() {
            int page = 0;

            @Override
            public void run() {
                if (closed || generation != searchGeneration) {
                    return;
                }
                if (renderer == null || page >= pageCount) {
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!closed && generation == searchGeneration) {
                            callback.onFinished();
                        }
                    });
                    return;
                }
                final int current = page++;
                final ArrayList<Match> matches = searchPage(current, query);
                AndroidUtilities.runOnUIThread(() -> {
                    if (!closed && generation == searchGeneration && !matches.isEmpty()) {
                        callback.onPageMatches(current, matches);
                    }
                });
                handler.post(this);
            }
        });
    }

    private ArrayList<Match> searchPage(int index, String query) {
        ArrayList<Match> result = new ArrayList<>();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return result;
        }
        try (PdfRenderer.Page page = renderer.openPage(index)) {
            TextApi.search(page, index, query, result);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        return result;
    }

    /** Selects the text between two points of a page (same point twice = the word there). */
    public void select(int index, Point start, Point stop, SelectionCallback callback) {
        handler.post(() -> {
            Selection selection = null;
            if (!closed && renderer != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                try (PdfRenderer.Page page = renderer.openPage(index)) {
                    selection = TextApi.select(page, index, start, stop);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
            final Selection result = selection;
            AndroidUtilities.runOnUIThread(() -> {
                if (!closed) {
                    callback.onSelection(result);
                }
            });
        });
    }

    /** Calls into the text API of the platform renderer; only touched on Android 15+. */
    @RequiresApi(api = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private static final class TextApi {

        static void search(PdfRenderer.Page page, int index, String query, ArrayList<Match> out) {
            List<PageMatchBounds> list = page.searchText(query);
            for (PageMatchBounds match : list) {
                ArrayList<RectF> bounds = new ArrayList<>();
                List<RectF> source = match.getBounds();
                if (source != null) {
                    for (RectF r : source) {
                        bounds.add(new RectF(r));
                    }
                }
                if (!bounds.isEmpty()) {
                    out.add(new Match(index, bounds));
                }
            }
        }

        static Selection select(PdfRenderer.Page page, int index, Point start, Point stop) {
            PageSelection selection = page.selectContent(new SelectionBoundary(start), new SelectionBoundary(stop));
            if (selection == null) {
                return null;
            }
            StringBuilder text = new StringBuilder();
            ArrayList<RectF> bounds = new ArrayList<>();
            List<PdfPageTextContent> contents = selection.getSelectedTextContents();
            if (contents != null) {
                for (PdfPageTextContent content : contents) {
                    if (content.getText() != null) {
                        text.append(content.getText());
                    }
                    if (content.getBounds() != null) {
                        for (RectF r : content.getBounds()) {
                            bounds.add(new RectF(r));
                        }
                    }
                }
            }
            if (text.toString().trim().length() == 0 || bounds.isEmpty()) {
                return null;
            }
            Point resolvedStart = selection.getStart() != null && selection.getStart().getPoint() != null ? selection.getStart().getPoint() : start;
            Point resolvedStop = selection.getStop() != null && selection.getStop().getPoint() != null ? selection.getStop().getPoint() : stop;
            return new Selection(index, text.toString(), bounds, resolvedStart, resolvedStop);
        }
    }

    public void close() {
        closed = true;
        searchGeneration++;
        handler.removeCallbacksAndMessages(null);
        handler.post(() -> {
            closeRenderer();
            thread.quitSafely();
        });
    }

    private void closeRenderer() {
        try {
            if (renderer != null) {
                renderer.close();
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        renderer = null;
        try {
            if (descriptor != null) {
                descriptor.close();
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        descriptor = null;
    }
}
