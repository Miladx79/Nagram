package xyz.nextalone.nagram.helper

// "Send as one photo" (send-as-collage) — Ported from Forkgram
// (https://github.com/Forkgram/TelegramAndroid, GPL-2.0,
// TMessagesProj/src/main/java/org/telegram/messenger/forkgram/PhotoCollage.kt).
// collect() and create(photos) are the donor code as is (album layout, the same arrangement
// the attach preview draws). The layout chooser (vertical / horizontal / grid) is a Nagram
// extension: it reuses the donor's drawing (center-crop into each cell, black background,
// photo-size scaling, JPEG 90) and the stock story collage layouts and icons
// (org.telegram.ui.Stories.recorder.CollageLayout / CollageLayoutButton.CollageLayoutDrawable).

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup

import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.ChatAttachAlertPhotoLayoutPreview
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Stories.recorder.CollageLayout
import org.telegram.ui.Stories.recorder.CollageLayoutButton

import java.io.File
import java.io.FileOutputStream

object PhotoCollage {

    private const val MAX_PHOTOS = 10
    private const val MAX_SIZE_HEIGHT = 814.0f
    private const val QUALITY = 90

    // Nagram: layout chooser
    const val LAYOUT_ALBUM = 0
    const val LAYOUT_VERTICAL = 1
    const val LAYOUT_HORIZONTAL = 2
    const val LAYOUT_GRID = 3

    // Telegram rejects photos whose sides differ more than 20 times (PHOTO_INVALID_DIMENSIONS)
    private const val MAX_RATIO = 20f

    fun interface LayoutCallback {
        fun onLayout(layout: Int, grid: CollageLayout?)
    }

    @JvmStatic
    fun collect(
        selectedPhotos: HashMap<Any?, Any?>?,
        selectedPhotosOrder: ArrayList<Any?>?
    ): ArrayList<MediaController.PhotoEntry>? {
        if (selectedPhotos == null || selectedPhotosOrder == null) {
            return null
        }
        if (selectedPhotosOrder.size < 2 || selectedPhotosOrder.size > MAX_PHOTOS) {
            return null
        }
        val photos = ArrayList<MediaController.PhotoEntry>(selectedPhotosOrder.size)
        for (key in selectedPhotosOrder) {
            val photoEntry = selectedPhotos[key]
            if (photoEntry !is MediaController.PhotoEntry) {
                return null
            }
            if (photoEntry.isVideo || photoEntry.ttl != 0 || sourcePath(photoEntry).isNullOrEmpty()) {
                return null
            }
            photos.add(photoEntry)
        }
        return photos
    }

    @JvmStatic
    fun create(photos: ArrayList<MediaController.PhotoEntry>?): MediaController.PhotoEntry? {
        if (photos == null || photos.size < 2) {
            return null
        }
        val group = ChatAttachAlertPhotoLayoutPreview.GroupCalculator(photos, 0)
        if (group.width <= 0 || group.height <= 0f) {
            return null
        }
        val highQuality = photos.any { it.isHighQuality() }
        val sizeWidth = group.width.toFloat()
        val sizeHeight = group.height * MAX_SIZE_HEIGHT
        val scale = AndroidUtilities.getPhotoSize(highQuality) / Math.max(sizeWidth, sizeHeight)
        val resultWidth = Math.max(1, Math.round(sizeWidth * scale))
        val resultHeight = Math.max(1, Math.round(sizeHeight * scale))

        var result: Bitmap? = null
        try {
            val collage = Bitmap.createBitmap(resultWidth, resultHeight, Bitmap.Config.ARGB_8888)
            result = collage
            val canvas = Canvas(collage)
            canvas.drawColor(Color.BLACK)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            val src = Rect()
            val dst = Rect()
            for (photoEntry in photos) {
                val position = group.positions[photoEntry] ?: continue
                dst.set(
                    Math.round(position.left / group.width * resultWidth),
                    Math.round(position.top / group.height * resultHeight),
                    Math.round((position.left + position.pw) / group.width * resultWidth),
                    Math.round((position.top + position.ph) / group.height * resultHeight)
                )
                if (dst.isEmpty) {
                    continue
                }
                val bitmap = ImageLoader.loadBitmap(
                    sourcePath(photoEntry), null, dst.width().toFloat(), dst.height().toFloat(), true
                ) ?: continue
                val cropScale = Math.max(
                    dst.width() / bitmap.width.toFloat(),
                    dst.height() / bitmap.height.toFloat()
                )
                val srcWidth = Math.min(bitmap.width, Math.max(1, Math.round(dst.width() / cropScale)))
                val srcHeight = Math.min(bitmap.height, Math.max(1, Math.round(dst.height() / cropScale)))
                val srcLeft = (bitmap.width - srcWidth) / 2
                val srcTop = (bitmap.height - srcHeight) / 2
                src.set(srcLeft, srcTop, srcLeft + srcWidth, srcTop + srcHeight)
                canvas.drawBitmap(bitmap, src, dst, paint)
                bitmap.recycle()
            }
            val file = File(
                FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE),
                "${SharedConfig.getLastLocalId()}_collage.jpg"
            )
            FileOutputStream(file).use { stream ->
                collage.compress(Bitmap.CompressFormat.JPEG, QUALITY, stream)
            }
            val photoEntry = MediaController.PhotoEntry(
                0, SharedConfig.getLastLocalId(), 0L, file.absolutePath, 0, false,
                resultWidth, resultHeight, file.length()
            )
            photoEntry.canDeleteAfter = true
            photoEntry.highQuality = highQuality
            return photoEntry
        } catch (e: Throwable) {
            FileLog.e(e)
            return null
        } finally {
            result?.recycle()
        }
    }

    private fun sourcePath(photoEntry: MediaController.PhotoEntry): String? {
        return photoEntry.imagePath ?: photoEntry.path
    }

    // ---- Nagram: layout chooser (vertical / horizontal / grid) ----

    /** Creates the collage in the chosen layout; LAYOUT_ALBUM is the donor's [create]. Call off the UI thread. */
    @JvmStatic
    fun create(photos: ArrayList<MediaController.PhotoEntry>?, layout: Int, grid: CollageLayout?): MediaController.PhotoEntry? {
        if (layout == LAYOUT_ALBUM) {
            return create(photos)
        }
        if (photos == null || photos.size < 2) {
            return null
        }
        val cells = cells(photos, layout, grid) ?: return null
        val sizeWidth = cells.width
        val sizeHeight = cells.height
        if (sizeWidth <= 0f || sizeHeight <= 0f || Math.max(sizeWidth, sizeHeight) / Math.min(sizeWidth, sizeHeight) > MAX_RATIO) {
            return null
        }
        val highQuality = photos.any { it.isHighQuality() }
        val scale = AndroidUtilities.getPhotoSize(highQuality) / Math.max(sizeWidth, sizeHeight)
        val resultWidth = Math.max(1, Math.round(sizeWidth * scale))
        val resultHeight = Math.max(1, Math.round(sizeHeight * scale))

        var result: Bitmap? = null
        try {
            val collage = Bitmap.createBitmap(resultWidth, resultHeight, Bitmap.Config.ARGB_8888)
            result = collage
            val canvas = Canvas(collage)
            canvas.drawColor(Color.BLACK)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            val src = Rect()
            val dst = Rect()
            for (i in photos.indices) {
                val cell = cells.rects.getOrNull(i) ?: continue
                val photoEntry = photos[i]
                dst.set(
                    Math.round(cell.left / sizeWidth * resultWidth),
                    Math.round(cell.top / sizeHeight * resultHeight),
                    Math.round(cell.right / sizeWidth * resultWidth),
                    Math.round(cell.bottom / sizeHeight * resultHeight)
                )
                if (dst.isEmpty) {
                    continue
                }
                val bitmap = ImageLoader.loadBitmap(
                    sourcePath(photoEntry), null, dst.width().toFloat(), dst.height().toFloat(), true
                ) ?: continue
                val cropScale = Math.max(
                    dst.width() / bitmap.width.toFloat(),
                    dst.height() / bitmap.height.toFloat()
                )
                val srcWidth = Math.min(bitmap.width, Math.max(1, Math.round(dst.width() / cropScale)))
                val srcHeight = Math.min(bitmap.height, Math.max(1, Math.round(dst.height() / cropScale)))
                val srcLeft = (bitmap.width - srcWidth) / 2
                val srcTop = (bitmap.height - srcHeight) / 2
                src.set(srcLeft, srcTop, srcLeft + srcWidth, srcTop + srcHeight)
                canvas.drawBitmap(bitmap, src, dst, paint)
                bitmap.recycle()
            }
            val file = File(
                FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE),
                "${SharedConfig.getLastLocalId()}_collage.jpg"
            )
            FileOutputStream(file).use { stream ->
                collage.compress(Bitmap.CompressFormat.JPEG, QUALITY, stream)
            }
            val photoEntry = MediaController.PhotoEntry(
                0, SharedConfig.getLastLocalId(), 0L, file.absolutePath, 0, false,
                resultWidth, resultHeight, file.length()
            )
            photoEntry.canDeleteAfter = true
            photoEntry.highQuality = highQuality
            return photoEntry
        } catch (e: Throwable) {
            FileLog.e(e)
            return null
        } finally {
            result?.recycle()
        }
    }

    /** True when a vertical / horizontal stitch would be too long to send as a photo. Reads image headers: call off the UI thread. */
    @JvmStatic
    fun isTooLong(photos: ArrayList<MediaController.PhotoEntry>?, layout: Int, grid: CollageLayout?): Boolean {
        if (photos == null || (layout != LAYOUT_VERTICAL && layout != LAYOUT_HORIZONTAL)) {
            return false
        }
        val cells = cells(photos, layout, grid) ?: return false
        if (cells.width <= 0f || cells.height <= 0f) {
            return false
        }
        return Math.max(cells.width, cells.height) / Math.min(cells.width, cells.height) > MAX_RATIO
    }

    private class Cells(val width: Float, val height: Float, val rects: ArrayList<RectF>)

    private fun cells(photos: ArrayList<MediaController.PhotoEntry>, layout: Int, grid: CollageLayout?): Cells? {
        val rects = ArrayList<RectF>(photos.size)
        when (layout) {
            LAYOUT_VERTICAL -> {
                // every photo keeps its own aspect ratio, one under another, all the same width
                val width = 1000f
                var top = 0f
                for (photoEntry in photos) {
                    val ratio = aspectRatio(photoEntry) ?: return null
                    val height = width / ratio
                    rects.add(RectF(0f, top, width, top + height))
                    top += height
                }
                return Cells(width, top, rects)
            }
            LAYOUT_HORIZONTAL -> {
                // every photo keeps its own aspect ratio, side by side, all the same height
                val height = 1000f
                var left = 0f
                for (photoEntry in photos) {
                    val ratio = aspectRatio(photoEntry) ?: return null
                    val width = height * ratio
                    rects.add(RectF(left, 0f, left + width, height))
                    left += width
                }
                return Cells(left, height, rects)
            }
            LAYOUT_GRID -> {
                if (grid == null || grid.parts.size != photos.size) {
                    return null
                }
                // a cell of the widest row is square; the photos are center-cropped into the cells
                val unit = 1000f
                val width = unit * grid.w
                val height = unit * grid.h
                for (part in grid.parts) {
                    rects.add(RectF(part.l(width), part.t(height), part.r(width), part.b(height)))
                }
                return Cells(width, height, rects)
            }
        }
        return null
    }

    private fun aspectRatio(photoEntry: MediaController.PhotoEntry): Float? {
        val path = sourcePath(photoEntry) ?: return null
        var w: Int
        var h: Int
        try {
            val options = BitmapFactory.Options()
            options.inJustDecodeBounds = true
            BitmapFactory.decodeFile(path, options)
            w = options.outWidth
            h = options.outHeight
        } catch (e: Throwable) {
            FileLog.e(e)
            return null
        }
        if (w <= 0 || h <= 0) {
            return null
        }
        try {
            val rotation = AndroidUtilities.getImageOrientation(path).first
            if (rotation == 90 || rotation == 270) {
                val wasW = w
                w = h
                h = wasW
            }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
        return w / h.toFloat()
    }

    /** The grid layouts for [count] photos: the stock story collage layouts plus an even grid. */
    @JvmStatic
    fun gridLayouts(count: Int): ArrayList<CollageLayout> {
        val result = ArrayList<CollageLayout>()
        for (layout in CollageLayout.getLayouts()) {
            // single row / single column are the vertical and horizontal stitches
            if (layout.parts.size == count && layout.w > 1 && layout.h > 1 && !result.contains(layout)) {
                result.add(layout)
            }
        }
        if (count >= 4) {
            val cols = Math.ceil(Math.sqrt(count.toDouble())).toInt()
            val rows = (count + cols - 1) / cols
            val base = count / rows
            val extra = count % rows
            val schema = StringBuilder()
            for (y in 0 until rows) {
                if (y > 0) schema.append('/')
                repeat(base + if (y < extra) 1 else 0) { schema.append('.') }
            }
            val even = CollageLayout(schema.toString())
            if (even.w > 1 && even.h > 1 && !result.contains(even)) {
                result.add(even)
            }
        }
        return result
    }

    /** The stock story collage icon, sized like the other 24dp menu icons. */
    private fun layoutIcon(layout: CollageLayout): CollageLayoutButton.CollageLayoutDrawable {
        return object : CollageLayoutButton.CollageLayoutDrawable(layout) {
            override fun getIntrinsicWidth(): Int = AndroidUtilities.dp(24f)
            override fun getIntrinsicHeight(): Int = AndroidUtilities.dp(24f)
        }
    }

    /** Shows the layout chooser next to [anchor]: album, vertical, horizontal and the grids for this many photos. */
    @JvmStatic
    fun showLayoutChooser(
        container: ViewGroup,
        resourcesProvider: Theme.ResourcesProvider?,
        anchor: View,
        count: Int,
        callback: LayoutCallback
    ) {
        val options = ItemOptions.makeOptions(container, resourcesProvider, anchor)
        options.add(R.drawable.msg_photos, LocaleController.getString(R.string.SendAsSinglePhotoAlbum)) {
            callback.onLayout(LAYOUT_ALBUM, null)
        }
        options.add(
            layoutIcon(CollageLayout("././.")),
            LocaleController.getString(R.string.SendAsSinglePhotoVertical)
        ) {
            callback.onLayout(LAYOUT_VERTICAL, null)
        }
        options.add(
            layoutIcon(CollageLayout("...")),
            LocaleController.getString(R.string.SendAsSinglePhotoHorizontal)
        ) {
            callback.onLayout(LAYOUT_HORIZONTAL, null)
        }
        for (grid in gridLayouts(count)) {
            val rows = StringBuilder()
            for (y in grid.columns.indices) {
                if (y > 0) rows.append(" + ")
                rows.append(grid.columns[y])
            }
            options.add(
                layoutIcon(grid),
                LocaleController.formatString(R.string.SendAsSinglePhotoGrid, rows.toString())
            ) {
                callback.onLayout(LAYOUT_GRID, grid)
            }
        }
        options.setGravity(Gravity.RIGHT).show()
    }
}
