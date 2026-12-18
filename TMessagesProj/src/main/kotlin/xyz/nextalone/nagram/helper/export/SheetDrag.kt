package xyz.nextalone.nagram.helper.export

/**
 * Pure rules for dragging the export sheet down to close it. Kept free of Android types so they
 * can be unit tested. Distances are in px, velocities in px/s (positive = downwards).
 */
internal object SheetDrag {

    /** Part of the sheet's height it must be pulled down before letting go closes it. */
    const val DISMISS_FRACTION = 0.28f

    /** A downward fling at least this fast (dp/s) closes the sheet even when pulled less far. */
    const val FLING_DP_PER_S = 1200f

    /** ...but only after it has moved at least this far (dp), so a tap with a twitch can't close it. */
    const val FLING_MIN_DP = 24f

    /** A drag starts only for a clearly downward, mostly vertical move past the touch slop. */
    fun isDragStart(dx: Float, dy: Float, touchSlop: Float): Boolean =
        dy > touchSlop && dy > 2f * Math.abs(dx)

    /** The finger went up or sideways first: this touch belongs to the content, not the sheet. */
    fun isOtherGesture(dx: Float, dy: Float, touchSlop: Float): Boolean =
        dy < -touchSlop || Math.abs(dx) > touchSlop && Math.abs(dx) >= Math.abs(dy) / 2f

    fun shouldDismiss(translation: Float, sheetHeight: Float, velocityY: Float, density: Float): Boolean {
        if (sheetHeight <= 0f || translation <= 0f) return false
        if (velocityY < -FLING_DP_PER_S * density / 3f) return false // flung back up: keep it open
        if (translation >= sheetHeight * DISMISS_FRACTION) return true
        return velocityY >= FLING_DP_PER_S * density && translation >= FLING_MIN_DP * density
    }

    /** 150..300 ms, longer the further it has to travel back. */
    fun springBackDuration(translation: Float, density: Float): Long =
        (150f + translation / density * 0.6f).toLong().coerceIn(150L, 300L)
}
