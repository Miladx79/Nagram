/*
 * Ported from entinyGram (https://github.com/entinyGram/android), commit 2e260092,
 * src/fork/helpers/media/MediaSendHelper.kt: cleanUpload (FE198 "remove media metadata").
 * Copyright (c) 2026 Oleksii Kulinich, see the entinyGram LICENSE.
 * Nagram: a failed clean sends the original instead of refusing to send.
 */
package xyz.nextalone.nagram.helper

import androidx.exifinterface.media.ExifInterface
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import java.io.File

object MediaSendHelper {
    /**
     * Returns the path of a new temporary copy of [path] (in the media cache directory) with location,
     * camera and date tags removed. Returns [path] itself when the file is not a JPEG/PNG/WebP/HEIC/HEIF/
     * AVIF/MP4/MOV, and also when cleaning fails for any reason, so sending never breaks because of this
     * option. The file at [path] is only read, never modified. Called on send worker threads only.
     */
    @JvmStatic
    fun cleanUpload(path: String?): String? {
        if (path.isNullOrEmpty()) return path
        return try {
            val source = File(path)
            if (!source.isFile) return path
            // an unreadable orientation throws here, so the original is sent rather than a turned picture
            val copy = MediaMetadataCleaner.copy(source, FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE)) {
                ExifInterface(source.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
            }
            when {
                copy === source -> path
                copy.length() <= 0L -> { copy.delete(); path }
                else -> copy.absolutePath
            }
        } catch (e: Throwable) {
            FileLog.e(e)
            path
        }
    }
}
