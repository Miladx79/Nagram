package xyz.nextalone.nagram.helper.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetDragTest {

    private val d = 3f // density
    private val h = 2000f // sheet height, px
    private val slop = 24f

    @Test
    fun dragStartsOnlyForClearDownwardMoves() {
        assertTrue(SheetDrag.isDragStart(0f, 30f, slop))
        assertFalse(SheetDrag.isDragStart(0f, 20f, slop)) // within slop
        assertFalse(SheetDrag.isDragStart(0f, -40f, slop)) // upward = content scroll
        assertFalse(SheetDrag.isDragStart(30f, 40f, slop)) // diagonal, e.g. moving a chip row
        assertTrue(SheetDrag.isDragStart(10f, 40f, slop))
    }

    @Test
    fun otherGesturesReleaseTheCandidate() {
        assertTrue(SheetDrag.isOtherGesture(0f, -30f, slop))
        assertTrue(SheetDrag.isOtherGesture(40f, 10f, slop))
        assertFalse(SheetDrag.isOtherGesture(5f, 10f, slop))
    }

    @Test
    fun smallSlowPullSpringsBack() {
        assertFalse(SheetDrag.shouldDismiss(h * 0.2f, h, 0f, d))
        assertFalse(SheetDrag.shouldDismiss(0f, h, 9000f, d))
    }

    @Test
    fun longPullCloses() {
        assertTrue(SheetDrag.shouldDismiss(h * 0.3f, h, 0f, d))
    }

    @Test
    fun flingClosesOnlyWhenFastAndMoved() {
        assertTrue(SheetDrag.shouldDismiss(30f * d, h, 1500f * d, d))
        assertFalse(SheetDrag.shouldDismiss(10f * d, h, 1500f * d, d)) // twitch
        assertFalse(SheetDrag.shouldDismiss(30f * d, h, 800f * d, d)) // too slow
    }

    @Test
    fun flingBackUpKeepsItOpen() {
        assertFalse(SheetDrag.shouldDismiss(h * 0.5f, h, -1000f * d, d))
    }

    @Test
    fun springBackDurationIsBounded() {
        assertEquals(150L, SheetDrag.springBackDuration(0f, d))
        assertEquals(300L, SheetDrag.springBackDuration(h, d))
    }
}
