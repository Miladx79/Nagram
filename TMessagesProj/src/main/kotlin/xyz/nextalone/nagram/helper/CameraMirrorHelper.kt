package xyz.nextalone.nagram.helper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.Utilities
import xyz.nextalone.nagram.NaConfig
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Horizontal mirroring of the front camera: attach camera preview / photo,
 * and the round video message recorder.
 */
object CameraMirrorHelper {
    @JvmStatic
    fun shouldMirrorAttachFront(isFrontface: Boolean): Boolean =
        isFrontface && NaConfig.cameraMirrorFrontAttach.Bool()

    @JvmStatic
    fun shouldMirrorRoundFront(isFrontface: Boolean): Boolean =
        isFrontface && NaConfig.roundVideoMirrorFront.Bool()

    /** Flips the X axis of a GL vertex (MVP) matrix. */
    @JvmStatic
    fun mirroredVertexMatrix(m: FloatArray): FloatArray {
        val out = m.clone()
        out[0] = -out[0]
        out[4] = -out[4]
        out[8] = -out[8]
        out[12] = -out[12]
        return out
    }

    /** Rewrites a captured JPEG mirrored horizontally and refreshes its cached thumbnail. */
    @JvmStatic
    fun mirrorPhotoFile(file: File): Boolean {
        try {
            val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return false
            val matrix = Matrix().apply { postScale(-1f, 1f) }
            val mirrored = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (mirrored !== bitmap) bitmap.recycle()
            FileOutputStream(file).use { out ->
                mirrored.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.flush()
                out.fd.sync()
            }
            val size = (AndroidUtilities.getPhotoSize() / AndroidUtilities.density).toInt()
            val key = String.format(Locale.US, "%s@%d_%d", Utilities.MD5(file.absolutePath), size, size)
            ImageLoader.getInstance().putImageToCache(BitmapDrawable(mirrored), key, false)
            return true
        } catch (t: Throwable) {
            FileLog.e(t)
            return false
        }
    }
}
