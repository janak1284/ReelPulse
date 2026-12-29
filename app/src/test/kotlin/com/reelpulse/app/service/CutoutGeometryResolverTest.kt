package com.reelpulse.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CutoutGeometryResolverTest {

    @Test
    fun cph2717CenteredCutout_resolvesBridgeAndVerticalCentering() {
        val geometry = CutoutGeometryResolver.resolveFromRawBounds(
            screenWidthPx = 1080,
            statusBarHeightPx = 120,
            topCutout = CutoutBounds(left = 505, top = 0, right = 575, bottom = 120),
            density = 3.0f,
        )

        assertTrue(geometry.hasTopCutout)
        assertEquals(1080, geometry.screenWidthPx)
        assertEquals(120, geometry.statusBarHeightPx)
        assertEquals(505, geometry.cutoutLeftPx)
        assertEquals(575, geometry.cutoutRightPx)
        assertEquals(0, geometry.cutoutTopPx)
        assertEquals(120, geometry.cutoutBottomPx)
        assertEquals(94, geometry.bridgeWidthPx)
        assertEquals(540, geometry.islandCenterX)
        assertEquals(90, geometry.islandHeightPx)
        assertEquals(20, geometry.islandTopPx)
    }

    @Test
    fun offCenterCutout_centersIslandOnCutoutBounds() {
        val geometry = CutoutGeometryResolver.resolveFromRawBounds(
            screenWidthPx = 1080,
            statusBarHeightPx = 100,
            topCutout = CutoutBounds(left = 80, top = 0, right = 160, bottom = 100),
            density = 2.5f,
        )

        assertTrue(geometry.hasTopCutout)
        assertEquals(100, geometry.bridgeWidthPx)
        assertEquals(120, geometry.islandCenterX)
        assertEquals(75, geometry.islandHeightPx)
        assertEquals(16, geometry.islandTopPx)
    }

    @Test
    fun shallowTopCutout_clampsHeightAndTopToMinimumBounds() {
        val geometry = CutoutGeometryResolver.resolveFromRawBounds(
            screenWidthPx = 1080,
            statusBarHeightPx = 80,
            topCutout = CutoutBounds(left = 500, top = 0, right = 580, bottom = 78),
            density = 3.0f,
        )

        assertTrue(geometry.hasTopCutout)
        // maxHeight = max(78 - 18, 72) = 72; min(90, 72) = 72
        assertEquals(72, geometry.islandHeightPx)
        // ((0 + 78 - 72) / 2) = 3, clamped to min 4dp = 12
        assertEquals(12, geometry.islandTopPx)
    }

    @Test
    fun nullCutout_fallsBackToCenteredStatusBarOffset() {
        val geometry = CutoutGeometryResolver.resolveFromRawBounds(
            screenWidthPx = 1080,
            statusBarHeightPx = 84,
            topCutout = null,
            density = 3.0f,
        )

        assertFalse(geometry.hasTopCutout)
        assertEquals(1080, geometry.screenWidthPx)
        assertEquals(84, geometry.statusBarHeightPx)
        assertEquals(0, geometry.cutoutLeftPx)
        assertEquals(0, geometry.cutoutRightPx)
        assertEquals(0, geometry.cutoutTopPx)
        assertEquals(0, geometry.cutoutBottomPx)
        assertEquals(0, geometry.bridgeWidthPx)
        assertEquals(540, geometry.islandCenterX)
        assertEquals(96, geometry.islandHeightPx)
        assertEquals(102, geometry.islandTopPx)
    }

    @Test
    fun nullCutoutWithZeroStatusBarHeight_usesMinimum24DpBase() {
        val geometry = CutoutGeometryResolver.resolveFromRawBounds(
            screenWidthPx = 1080,
            statusBarHeightPx = 0,
            topCutout = null,
            density = 3.0f,
        )

        assertFalse(geometry.hasTopCutout)
        assertEquals(540, geometry.islandCenterX)
        assertEquals(96, geometry.islandHeightPx)
        // 24dp * 3 + 6dp * 3 = 72 + 18 = 90
        assertEquals(90, geometry.islandTopPx)
    }
}
