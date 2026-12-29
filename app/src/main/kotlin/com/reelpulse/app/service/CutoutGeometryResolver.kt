package com.reelpulse.app.service

import android.content.Context
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager
import com.reelpulse.app.domain.model.IslandAnchor
import com.reelpulse.app.domain.model.IslandCalibration

data class CutoutBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

data class CutoutIslandGeometry(
    val hasTopCutout: Boolean,
    val screenWidthPx: Int,
    val statusBarHeightPx: Int,
    val cutoutLeftPx: Int,
    val cutoutRightPx: Int,
    val cutoutTopPx: Int,
    val cutoutBottomPx: Int,
    val bridgeWidthPx: Int,
    val islandCenterX: Int,
    val islandTopPx: Int,
    val islandHeightPx: Int,
)

object CutoutGeometryResolver {

    fun resolveFromRawBounds(
        screenWidthPx: Int,
        statusBarHeightPx: Int,
        topCutout: CutoutBounds?,
        density: Float,
    ): CutoutIslandGeometry {
        val safeDensity = density.coerceAtLeast(1f)
        if (topCutout != null) {
            val cutoutWidth = (topCutout.right - topCutout.left).coerceAtLeast(0)
            val cutoutHeight = (topCutout.bottom - topCutout.top).coerceAtLeast(0)
            val bridgeWidthPx = cutoutWidth + (8 * safeDensity).toInt()
            val islandCenterX = (topCutout.left + topCutout.right) / 2
            val minIslandHeight = (24 * safeDensity).toInt()
            val maxIslandHeight = (topCutout.bottom - (6 * safeDensity).toInt()).coerceAtLeast(minIslandHeight)
            val islandHeightPx = (30 * safeDensity).toInt().coerceAtMost(maxIslandHeight)
            val verticalSlack = (cutoutHeight - islandHeightPx).coerceAtLeast(0)
            val islandTopPx = (topCutout.top + (verticalSlack * 2) / 3)
                .coerceAtLeast((4 * safeDensity).toInt())

            return CutoutIslandGeometry(
                hasTopCutout = true,
                screenWidthPx = screenWidthPx,
                statusBarHeightPx = statusBarHeightPx,
                cutoutLeftPx = topCutout.left,
                cutoutRightPx = topCutout.right,
                cutoutTopPx = topCutout.top,
                cutoutBottomPx = topCutout.bottom,
                bridgeWidthPx = bridgeWidthPx,
                islandCenterX = islandCenterX,
                islandTopPx = islandTopPx,
                islandHeightPx = islandHeightPx,
            )
        }

        val islandHeightPx = (32 * safeDensity).toInt()
        val islandTopPx = statusBarHeightPx.coerceAtLeast((24 * safeDensity).toInt()) +
            (6 * safeDensity).toInt()

        return CutoutIslandGeometry(
            hasTopCutout = false,
            screenWidthPx = screenWidthPx,
            statusBarHeightPx = statusBarHeightPx,
            cutoutLeftPx = 0,
            cutoutRightPx = 0,
            cutoutTopPx = 0,
            cutoutBottomPx = 0,
            bridgeWidthPx = 0,
            islandCenterX = screenWidthPx / 2,
            islandTopPx = islandTopPx,
            islandHeightPx = islandHeightPx,
        )
    }

    fun applyCalibration(
        base: CutoutIslandGeometry,
        calibration: IslandCalibration,
        density: Float,
    ): CutoutIslandGeometry {
        val safeDensity = density.coerceAtLeast(1f)
        val dxPx = (calibration.offsetXdp * safeDensity).toInt()
        val dyPx = (calibration.offsetYdp * safeDensity).toInt()
        val dwPx = (calibration.widthOffsetDp * safeDensity).toInt()
        val anchoredCenterX = when (calibration.anchor) {
            IslandAnchor.AUTO_CUTOUT -> base.islandCenterX
            IslandAnchor.LEFT -> (base.screenWidthPx * 0.22f).toInt()
            IslandAnchor.CENTER -> base.screenWidthPx / 2
            IslandAnchor.RIGHT -> (base.screenWidthPx * 0.78f).toInt()
        }
        val minY = (2 * safeDensity).toInt()
        val maxY = (base.statusBarHeightPx + (48 * safeDensity).toInt()).coerceAtLeast(minY)
        return base.copy(
            islandCenterX = (anchoredCenterX + dxPx).coerceIn((40 * safeDensity).toInt(), (base.screenWidthPx - (40 * safeDensity).toInt()).coerceAtLeast((40 * safeDensity).toInt())),
            islandTopPx = (base.islandTopPx + dyPx).coerceIn(minY, maxY),
            bridgeWidthPx = if (base.hasTopCutout) (base.bridgeWidthPx + dwPx).coerceAtLeast(0) else 0,
        )
    }

    fun resolve(
        context: Context,
        windowManager: WindowManager,
        calibration: IslandCalibration = IslandCalibration(),
    ): CutoutIslandGeometry {
        val density = context.resources.displayMetrics.density
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val screenWidthPx = metrics.bounds.width()
            val windowInsets = metrics.windowInsets
            val statusBarHeightPx = windowInsets.getInsets(WindowInsets.Type.statusBars()).top
            val topRect = windowInsets.displayCutout?.boundingRectTop
            val topCutout = topRect
                ?.takeIf { !it.isEmpty && it.width() > 0 && it.height() > 0 }
                ?.let { CutoutBounds(it.left, it.top, it.right, it.bottom) }

            val base = resolveFromRawBounds(
                screenWidthPx = screenWidthPx,
                statusBarHeightPx = statusBarHeightPx,
                topCutout = topCutout,
                density = density,
            )
            return applyCalibration(base, calibration, density)
        }

        val displayMetrics = context.resources.displayMetrics
        val statusBarResId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val statusBarHeightPx = if (statusBarResId > 0) {
            context.resources.getDimensionPixelSize(statusBarResId)
        } else {
            (24 * density).toInt()
        }

        val base = resolveFromRawBounds(
            screenWidthPx = displayMetrics.widthPixels,
            statusBarHeightPx = statusBarHeightPx,
            topCutout = null,
            density = density,
        )
        return applyCalibration(base, calibration, density)
    }
}
