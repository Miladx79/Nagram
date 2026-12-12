/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package xyz.nextalone.nagram.messageexport.render;

import android.content.Context;
import android.view.View;

import xyz.nextalone.nagram.messageexport.model.MessageExportSession;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;

import java.io.File;

public final class MessageExporter {

    public interface Callback {
        // Nagram: breakRows are the pixel rows of the image where a message block starts, so the
        // image can be cut between messages (see MessageExportDelivery.splitForPhotos)
        void onExported(File file, int[] breakRows);

        void onFailed(boolean noSpace);
    }

    // Nagram: exteraGram renders at a fixed 1080px width. Nagram renders at 1440px (about 4x the
    // density of a phone preview, never below the preview's own width, capped at 2048px). The PNG is
    // streamed in strips, so the image height does not change memory use; if the strips still do
    // not fit in memory, the export is retried at the next smaller width.
    private static final int[] OUTPUT_WIDTHS = {1440, 1080, 720};
    private static final int MAX_OUTPUT_WIDTH = 2048;
    private static final long KEEP_EXPORTS_MS = 24L * 60 * 60 * 1000;

    private final MessageExportSession session;
    private final MessageExportRenderHost host;
    private final MessageExportWatermark watermark;

    private MessageExportLayout pendingLayout;
    private MessageExportJob job;
    private File exportedFile;
    private int[] exportedBreaks;
    private String exportedKey;

    public MessageExporter(Context context, MessageExportSession session) {
        this.session = session;
        this.host = new MessageExportRenderHost(context, session);
        this.watermark = new MessageExportWatermark(context);
        cleanupOldExports();
    }

    public View getHostView() {
        return host;
    }

    public boolean isBusy() {
        return job != null || pendingLayout != null;
    }

    public boolean isExporting() {
        return job != null;
    }

    public void export(int width, int backgroundPeriod, boolean transparent, Callback callback) {
        if (isBusy()) {
            return;
        }
        String key = session.document.getRevision() + ":" + session.getProviderGeneration() + ":" + width + ":" + MessageExportWatermark.isEnabled() + ":" + transparent;
        if (exportedFile != null && key.equals(exportedKey) && exportedFile.exists()) {
            callback.onExported(exportedFile, exportedBreaks);
            return;
        }
        host.clear();
        pendingLayout = MessageExportLayout.measure(session.document.blocks, host, width, layout -> {
            pendingLayout = null;
            startJob(layout, 0, key, backgroundPeriod, transparent, callback);
        });
    }

    private void startJob(MessageExportLayout layout, int attempt, String key, int backgroundPeriod, boolean transparent, Callback callback) {
        int outputWidth = getOutputWidth(layout.width, attempt);
        float scale = outputWidth / (float) layout.width;
        int[] breaks = getBreakRows(layout, scale);
        File file = new File(getDirectory(), "messages_" + System.currentTimeMillis() + ".png");
        job = new MessageExportJob(layout, host, transparent ? null : session.appearance.getBackground(), watermark, session.appearance.getProvider(), backgroundPeriod, scale, file, new MessageExportJob.Callback() {
            @Override
            public void onDone(File file) {
                job = null;
                host.clear();
                exportedFile = file;
                exportedBreaks = breaks;
                exportedKey = key;
                callback.onExported(file, breaks);
            }

            @Override
            public void onError(boolean noSpace, boolean outOfMemory) {
                job = null;
                if (outOfMemory && !noSpace && attempt + 1 < OUTPUT_WIDTHS.length && getOutputWidth(layout.width, attempt + 1) < outputWidth) {
                    startJob(layout, attempt + 1, key, backgroundPeriod, transparent, callback);
                    return;
                }
                host.clear();
                callback.onFailed(noSpace);
            }
        });
        job.start();
    }

    private static int getOutputWidth(int layoutWidth, int attempt) {
        int target = OUTPUT_WIDTHS[Math.min(attempt, OUTPUT_WIDTHS.length - 1)];
        if (attempt == 0) {
            // a preview wider than the target (tablets) is not scaled down on the first try
            target = Math.max(target, Math.min(layoutWidth, MAX_OUTPUT_WIDTH));
        }
        return Math.max(1, target);
    }

    private static int[] getBreakRows(MessageExportLayout layout, float scale) {
        int count = Math.max(0, layout.blocks.size() - 1);
        int[] rows = new int[count];
        for (int i = 0; i < count; i++) {
            rows[i] = (int) Math.min(Integer.MAX_VALUE, Math.round(layout.tops[i + 1] * (double) scale));
        }
        return rows;
    }

    public void cancel() {
        if (job != null) {
            job.cancel();
            job = null;
        }
        if (pendingLayout != null) {
            pendingLayout.cancel();
            pendingLayout = null;
        }
        host.clear();
    }

    private static File getDirectory() {
        return new File(AndroidUtilities.getCacheDir(), "message_export");
    }

    private static void cleanupOldExports() {
        File dir = getDirectory();
        Utilities.globalQueue.postRunnable(() -> {
            File[] files = dir.listFiles();
            if (files == null) {
                return;
            }
            long now = System.currentTimeMillis();
            for (File file : files) {
                if (now - file.lastModified() > KEEP_EXPORTS_MS) {
                    file.delete();
                }
            }
        });
    }
}
