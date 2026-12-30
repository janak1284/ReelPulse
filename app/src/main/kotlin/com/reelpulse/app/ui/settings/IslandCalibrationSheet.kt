package com.reelpulse.app.ui.settings

import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.reelpulse.app.domain.model.IslandAnchor
import com.reelpulse.app.domain.model.IslandCalibration
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.service.AccessibilityOverlayController
import com.reelpulse.app.service.CutoutGeometryResolver
import com.reelpulse.app.service.IslandOverlayState
import com.reelpulse.app.service.ReelPulseAccessibilityService
import com.reelpulse.app.ui.components.HairlineDivider
import com.reelpulse.app.ui.components.PrecisionRulerScrubber
import com.reelpulse.app.ui.components.UnderlineToggle
import com.reelpulse.app.ui.theme.ReelPulseTheme
import com.reelpulse.app.ui.theme.RollingCounterText

/**
 * In-app Island Calibration & Live Preview sheet.
 * Strictly borderless editorial DESIGN.md styling:
 * - Elevated modal sheet (surfaceElevated), zero boxed cards.
 * - PrecisionRulerScrubber for X / Y / Width micro-adjustments (-24dp..+24dp).
 * - Delegates live preview directly to [AccessibilityOverlayController]'s shared pill factory
 *   (and real TYPE_ACCESSIBILITY_OVERLAY when Accessibility is active) so preview matches
 *   the in-Reels Dynamic Island pixel-for-pixel.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IslandCalibrationSheet(
    calibration: IslandCalibration,
    watchedCount: Int = 14,
    effectiveLimit: Int = 25,
    initialCaution: Boolean = false,
    onUpdateCalibration: (IslandCalibration) -> Unit,
    onPreviewEnabledChange: (Boolean) -> Unit,
    onPreviewCautionChange: (Boolean) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var previewEnabled by remember { mutableStateOf(true) }
    var previewCaution by remember { mutableStateOf(initialCaution) }
    var usingSystemOverlay by remember { mutableStateOf(false) }
    var offsetX by remember(calibration.offsetXdp) { mutableIntStateOf(calibration.offsetXdp) }
    var offsetY by remember(calibration.offsetYdp) { mutableIntStateOf(calibration.offsetYdp) }
    var widthOffset by remember(calibration.widthOffsetDp) { mutableIntStateOf(calibration.widthOffsetDp) }
    var anchor by remember(calibration.anchor) { mutableStateOf(calibration.anchor) }

    fun currentCalibration() = IslandCalibration(offsetX, offsetY, widthOffset, anchor)

    fun syncOverlayPreview(
        enabled: Boolean = previewEnabled,
        cal: IslandCalibration = currentCalibration(),
        caution: Boolean = previewCaution,
    ) {
        if (!enabled) {
            ReelPulseAccessibilityService.hideIslandCalibrationPreview()
            usingSystemOverlay = false
            onPreviewEnabledChange(false)
            return
        }
        val state = IslandOverlayState(
            watchedCount = watchedCount,
            effectiveLimit = effectiveLimit,
            level = if (caution) QuotaLevel.APPROACHING_WARNING else QuotaLevel.UNDER_LIMIT,
            is80PercentWarning = caution,
            calibration = cal,
        )
        val liveShown = ReelPulseAccessibilityService.showIslandCalibrationPreview(state)
        usingSystemOverlay = liveShown
        // When the real WindowManager overlay is active, avoid double-rendering the in-app fallback
        onPreviewEnabledChange(!liveShown)
    }

    LaunchedEffect(Unit) {
        syncOverlayPreview(enabled = true)
    }

    DisposableEffect(Unit) {
        onDispose {
            ReelPulseAccessibilityService.hideIslandCalibrationPreview()
            onPreviewEnabledChange(false)
        }
    }

    fun pushUpdate(
        x: Int = offsetX,
        y: Int = offsetY,
        w: Int = widthOffset,
        a: IslandAnchor = anchor,
    ) {
        val next = IslandCalibration(x, y, w, a)
        onUpdateCalibration(next)
        syncOverlayPreview(cal = next)
    }

    ModalBottomSheet(
        onDismissRequest = {
            ReelPulseAccessibilityService.hideIslandCalibrationPreview()
            onPreviewEnabledChange(false)
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = colors.surfaceElevated,
        contentColor = colors.textPrimary,
        scrimColor = Color.Transparent,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Calibrate island",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "Reset alignment",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            offsetX = 0
                            offsetY = 0
                            widthOffset = 0
                            anchor = IslandAnchor.AUTO_CUTOUT
                            pushUpdate(0, 0, 0, IslandAnchor.AUTO_CUTOUT)
                        }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Live preview",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = if (usingSystemOverlay) {
                            "Showing live cutout overlay"
                        } else {
                            "Exact pill geometry at top of screen"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = colors.textSecondary,
                    )
                }
                Switch(
                    checked = previewEnabled,
                    onCheckedChange = { enabled ->
                        previewEnabled = enabled
                        syncOverlayPreview(enabled = enabled)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onBrandPrimary,
                        checkedTrackColor = colors.textPrimary,
                        checkedBorderColor = colors.textPrimary,
                        uncheckedThumbColor = colors.textSecondary,
                        uncheckedTrackColor = Color.Transparent,
                        uncheckedBorderColor = colors.borderStrong,
                    ),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Preview 80% caution",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Verify coral accent contrast at threshold",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = colors.textSecondary,
                    )
                }
                Switch(
                    checked = previewCaution,
                    onCheckedChange = { caution ->
                        previewCaution = caution
                        onPreviewCautionChange(caution)
                        syncOverlayPreview(caution = caution)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onBrandPrimary,
                        checkedTrackColor = colors.textPrimary,
                        checkedBorderColor = colors.textPrimary,
                        uncheckedThumbColor = colors.textSecondary,
                        uncheckedTrackColor = Color.Transparent,
                        uncheckedBorderColor = colors.borderStrong,
                    ),
                )
            }

            HairlineDivider(modifier = Modifier.padding(vertical = 10.dp))

            Text(
                text = "Anchor",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textSecondary,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            UnderlineToggle(
                options = IslandAnchor.entries.map { it to it.label },
                selected = anchor,
                onSelect = { next ->
                    anchor = next
                    pushUpdate(a = next)
                },
                equalWidth = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(14.dp))
            CalibrationRulerSection(
                label = "Horizontal offset (X)",
                value = offsetX,
                onValueChange = {
                    offsetX = it
                    syncOverlayPreview(cal = IslandCalibration(it, offsetY, widthOffset, anchor))
                },
                onValueFinished = { pushUpdate(x = it) },
            )

            HairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
            CalibrationRulerSection(
                label = "Vertical offset (Y)",
                value = offsetY,
                onValueChange = {
                    offsetY = it
                    syncOverlayPreview(cal = IslandCalibration(offsetX, it, widthOffset, anchor))
                },
                onValueFinished = { pushUpdate(y = it) },
            )

            HairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
            CalibrationRulerSection(
                label = "Cutout bridge width",
                value = widthOffset,
                onValueChange = {
                    widthOffset = it
                    syncOverlayPreview(cal = IslandCalibration(offsetX, offsetY, it, anchor))
                },
                onValueFinished = { pushUpdate(w = it) },
            )
        }
    }
}

@Composable
private fun CalibrationRulerSection(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    onValueFinished: (Int) -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val formatted = if (value > 0) "+${value}dp" else "${value}dp"
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary,
            )
            RollingCounterText(
                text = formatted,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
            )
        }
        PrecisionRulerScrubber(
            value = value,
            minValue = IslandCalibration.MIN_OFFSET_DP,
            maxValue = IslandCalibration.MAX_OFFSET_DP,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueFinished,
            accessibilityLabel = label,
        )
    }
}

/**
 * Unified in-app Dynamic Island preview fallback rendered when the Accessibility Service is off.
 * Delegates directly to [AccessibilityOverlayController.createCompactPillParts] and
 * [CutoutGeometryResolver.resolve] so dimensions, corner radius, typography, padding,
 * bridge width, border, fill, X/Y offset, anchor, and coral accent match the real in-Reels pill 1:1.
 */
@Composable
fun InAppIslandPreviewPill(
    calibration: IslandCalibration,
    watchedCount: Int = 14,
    effectiveLimit: Int = 25,
    isCaution: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val overlayState = remember(calibration, watchedCount, effectiveLimit, isCaution) {
        IslandOverlayState(
            watchedCount = watchedCount,
            effectiveLimit = effectiveLimit,
            level = if (isCaution) QuotaLevel.APPROACHING_WARNING else QuotaLevel.UNDER_LIMIT,
            is80PercentWarning = isCaution,
            calibration = calibration,
        )
    }

    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            FrameLayout(ctx).apply {
                clipChildren = false
                clipToPadding = false
            }
        },
        update = { container ->
            val wm = container.context.getSystemService(WindowManager::class.java) ?: return@AndroidView
            val geometry = CutoutGeometryResolver.resolve(container.context, wm, calibration)
            val density = container.context.resources.displayMetrics.density
            val parts = AccessibilityOverlayController.createCompactPillParts(
                context = container.context,
                state = overlayState,
                geometry = geometry,
            )
            parts.capsule.measure(
                View.MeasureSpec.makeMeasureSpec(geometry.screenWidthPx, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(geometry.islandHeightPx, View.MeasureSpec.EXACTLY),
            )
            val minWidthPx = (AccessibilityOverlayController.MIN_PILL_WIDTH_DP * density.coerceAtLeast(1f)).toInt()
            val measuredWidth = parts.capsule.measuredWidth.coerceAtLeast(minWidthPx)
            val startX = AccessibilityOverlayController.computePillStartX(geometry, measuredWidth, density)

            container.removeAllViews()
            val lp = FrameLayout.LayoutParams(measuredWidth, geometry.islandHeightPx).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = startX
                topMargin = geometry.islandTopPx
            }
            container.addView(parts.capsule, lp)
            container.minimumHeight = geometry.islandTopPx + geometry.islandHeightPx + (8 * density).toInt()
        },
    )
}
