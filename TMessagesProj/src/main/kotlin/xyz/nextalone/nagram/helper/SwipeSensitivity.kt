package xyz.nextalone.nagram.helper

import xyz.nextalone.nagram.NaConfig

/** Halves the distance a swipe needs to complete when the option is on. */
object SwipeSensitivity {
    @JvmStatic
    fun isEnabled(): Boolean = NaConfig.shorterSwipeGestures.Bool()

    @JvmStatic
    fun adjustDpCompletion(stockValue: Int): Int =
        if (isEnabled()) stockValue / 2 else stockValue

    @JvmStatic
    fun adjustFractionCompletion(stockValue: Float): Float =
        if (isEnabled()) stockValue * 0.5f else stockValue

    @JvmStatic
    fun adjustPixelCompletion(stockValue: Float): Float =
        if (isEnabled()) stockValue * 0.5f else stockValue
}
