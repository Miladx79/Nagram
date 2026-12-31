/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package xyz.nextalone.nagram.messageexport.ui;

import org.telegram.tlgen.*;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;

import androidx.collection.LongSparseArray;
import androidx.core.content.FileProvider;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ShareAlert;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

final class MessageExportDelivery {

    private static final int STICKER_SIZE = 512;

    // Nagram: Telegram keeps at most 2560px on the long side of a photo sent in HD (1280px
    // otherwise), so one tall export sent as a photo arrives a few hundred pixels wide. Such an
    // image is cut between messages into pieces of at most 2560px height and sent as an album.
    private static final int PHOTO_MAX_SIDE = 2560;
    // a single photo is kept when Telegram's downscale still leaves at least this width
    private static final int PHOTO_MIN_READABLE_WIDTH = 1080;
    // more pieces than this (two albums) is sent as a full-quality file instead
    static final int MAX_PHOTO_PARTS = 20;

    private MessageExportDelivery() {
    }

    @SuppressWarnings("deprecation")
    static void createSticker(File source, Utilities.Callback<File> callback) {
        Utilities.globalQueue.postRunnable(() -> {
            File result = null;
            Bitmap decoded = null;
            Bitmap scaled = null;
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(source.getAbsolutePath(), options);
                int max = Math.max(options.outWidth, options.outHeight);
                if (max > 0) {
                    int sample = 1;
                    while (max / (sample * 2) >= STICKER_SIZE * 2) {
                        sample *= 2;
                    }
                    options.inJustDecodeBounds = false;
                    options.inSampleSize = sample;
                    decoded = BitmapFactory.decodeFile(source.getAbsolutePath(), options);
                }
                if (decoded != null) {
                    Bitmap trimmed = trimTransparent(decoded);
                    if (trimmed != decoded) {
                        decoded.recycle();
                        decoded = trimmed;
                    }
                    float scale = Math.min(1f, STICKER_SIZE / (float) Math.max(decoded.getWidth(), decoded.getHeight()));
                    int width = Math.max(1, Math.round(decoded.getWidth() * scale));
                    int height = Math.max(1, Math.round(decoded.getHeight() * scale));
                    scaled = width == decoded.getWidth() && height == decoded.getHeight() ? decoded : Bitmap.createScaledBitmap(decoded, width, height, true);
                    File target = new File(source.getParentFile(), source.getName().replace(".png", "") + "_sticker.webp");
                    try (FileOutputStream out = new FileOutputStream(target)) {
                        Bitmap.CompressFormat format = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
                        if (scaled.compress(format, 95, out)) {
                            result = target;
                        }
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            } finally {
                if (scaled != null && scaled != decoded) {
                    scaled.recycle();
                }
                if (decoded != null) {
                    decoded.recycle();
                }
            }
            File file = result;
            AndroidUtilities.runOnUIThread(() -> callback.run(file));
        });
    }

    /**
     * Nagram: prepares the export for sending as photo. The callback gets the images to send in
     * order: the export itself when it fits in one readable photo (or when cutting it failed), the
     * pieces when it is taller, or null when it would take more than {@link #MAX_PHOTO_PARTS}
     * pieces (send it as a file instead).
     */
    @SuppressWarnings("deprecation")
    static void splitForPhotos(File source, int[] breakRows, Utilities.Callback<ArrayList<File>> callback) {
        Utilities.globalQueue.postRunnable(() -> {
            ArrayList<File> result = null;
            boolean tooMany = false;
            BitmapRegionDecoder decoder = null;
            ArrayList<File> written = new ArrayList<>();
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(source.getAbsolutePath(), bounds);
                int width = bounds.outWidth;
                int height = bounds.outHeight;
                if (width > 0 && height > 0) {
                    long singleLimit = (long) PHOTO_MAX_SIDE * width / Math.min(width, PHOTO_MIN_READABLE_WIDTH);
                    if (width <= PHOTO_MAX_SIDE && height > singleLimit) {
                        ArrayList<int[]> pieces = cutPieces(height, breakRows);
                        if (pieces.size() > MAX_PHOTO_PARTS) {
                            tooMany = true;
                        } else {
                            decoder = BitmapRegionDecoder.newInstance(source.getAbsolutePath(), false);
                            BitmapFactory.Options options = new BitmapFactory.Options();
                            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                            String base = source.getName().replace(".png", "") + "_" + System.currentTimeMillis() + "_";
                            for (int i = 0; i < pieces.size(); i++) {
                                int[] piece = pieces.get(i);
                                Bitmap bitmap = decoder.decodeRegion(new Rect(0, piece[0], width, piece[1]), options);
                                if (bitmap == null) {
                                    throw new IllegalStateException("Cannot decode part " + i);
                                }
                                File target = new File(source.getParentFile(), base + (i + 1) + ".jpg");
                                written.add(target);
                                boolean ok;
                                try (FileOutputStream out = new FileOutputStream(target)) {
                                    ok = bitmap.compress(Bitmap.CompressFormat.JPEG, 100, out);
                                } finally {
                                    bitmap.recycle();
                                }
                                if (!ok) {
                                    throw new IllegalStateException("Cannot write part " + i);
                                }
                            }
                            result = written;
                        }
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
                for (File file : written) {
                    file.delete();
                }
                result = null;
            } finally {
                if (decoder != null) {
                    decoder.recycle();
                }
            }
            if (result == null && !tooMany) {
                // fits in one photo, or cutting failed: send the export itself as before
                result = new ArrayList<>();
                result.add(source);
            }
            ArrayList<File> files = result;
            AndroidUtilities.runOnUIThread(() -> callback.run(files));
        });
    }

    // Cuts [0, height) into pieces of at most PHOTO_MAX_SIDE rows, preferring the start of a
    // message block as the cut so no bubble is split; a block taller than a piece is cut anyway.
    static ArrayList<int[]> cutPieces(int height, int[] breakRows) {
        ArrayList<int[]> pieces = new ArrayList<>();
        int minPiece = PHOTO_MAX_SIDE / 3;
        int top = 0;
        while (height - top > PHOTO_MAX_SIDE) {
            int limit = top + PHOTO_MAX_SIDE;
            // leave at least minPiece rows for what follows, so the last photo is not a sliver
            int upper = Math.min(limit, height - minPiece);
            int cut = findBreak(breakRows, top + minPiece, upper);
            if (cut < 0) {
                cut = findBreak(breakRows, top + minPiece, limit);
            }
            if (cut < 0) {
                cut = upper;
            }
            pieces.add(new int[]{top, cut});
            top = cut;
        }
        pieces.add(new int[]{top, height});
        return pieces;
    }

    private static int findBreak(int[] breakRows, int from, int to) {
        int cut = -1;
        if (breakRows != null) {
            for (int row : breakRows) {
                if (row >= from && row <= to) {
                    cut = Math.max(cut, row);
                }
            }
        }
        return cut;
    }

    static boolean copyToClipboard(Context context, File file) {
        try {
            Uri uri = FileProvider.getUriForFile(context, ApplicationLoader.getApplicationId() + ".provider", file);
            ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) {
                return false;
            }
            clipboard.setPrimaryClip(ClipData.newUri(context.getContentResolver(), "image", uri));
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    static boolean ensureSavePermission(Activity activity) {
        if (Build.VERSION.SDK_INT >= 29 || activity == null) {
            return true;
        }
        if (activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        activity.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 4);
        return false;
    }

    static void saveToGallery(Context context, File file, Runnable onSaved) {
        MediaController.saveFile(file.getAbsolutePath(), context, 0, file.getName(), "image/png", uri -> onSaved.run(), false);
    }

    private static Bitmap trimTransparent(Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] row = new int[width];
        int left = width, right = -1, top = height, bottom = -1;
        for (int y = 0; y < height; y++) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x++) {
                if ((row[x] >>> 24) != 0) {
                    if (x < left) {
                        left = x;
                    }
                    if (x > right) {
                        right = x;
                    }
                    if (y < top) {
                        top = y;
                    }
                    bottom = y;
                }
            }
        }
        if (right < left || bottom < top || left == 0 && top == 0 && right == width - 1 && bottom == height - 1) {
            return bitmap;
        }
        return Bitmap.createBitmap(bitmap, left, top, right - left + 1, bottom - top + 1);
    }

    static void shareInApp(ChatActivity fragment, File file, boolean asPhoto, boolean asSticker, Utilities.Callback<LongSparseArray<TLGen_Dialog>> onSent) {
        shareInApp(fragment, file, null, asPhoto, asSticker, onSent);
    }

    // Nagram: photoParts, when not null, are sent (as one album per 10) instead of the file itself
    static void shareInApp(ChatActivity fragment, File file, ArrayList<File> photoParts, boolean asPhoto, boolean asSticker, Utilities.Callback<LongSparseArray<TLGen_Dialog>> onSent) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        ArrayList<String> photoPaths;
        if (asPhoto && photoParts != null && !photoParts.isEmpty()) {
            photoPaths = new ArrayList<>();
            for (File part : photoParts) {
                photoPaths.add(part.getAbsolutePath());
            }
        } else {
            photoPaths = null;
        }
        ShareAlert alert = new ShareAlert(fragment.getParentActivity(), fragment, null, file.getAbsolutePath(), null, null, false, null, null, false, false, false, null, fragment.getResourceProvider()) {
            @Override
            protected boolean sendFileWithCaption() {
                return true;
            }

            @Override
            protected boolean sendFileAsPhoto() {
                return asPhoto || asSticker;
            }

            @Override
            protected boolean sendFileCommentSeparately() {
                return asSticker;
            }

            @Override
            protected boolean sendFileAsHighQualityPhoto() {
                return asPhoto;
            }

            @Override
            protected ArrayList<String> sendFilePhotoPaths() {
                return photoPaths;
            }

            @Override
            protected void onSend(LongSparseArray<TLGen_Dialog> dids, int count, TLRPC.TL_forumTopic topic, boolean showToast) {
                super.onSend(dids, count, topic, showToast);
                onSent.run(dids);
            }
        };
        alert.show();
    }
}
