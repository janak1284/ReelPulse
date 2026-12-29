package com.reelpulse.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelpulse.app.domain.model.IslandAnchor
import com.reelpulse.app.domain.model.IslandCalibration
import com.reelpulse.app.ui.components.HairlineDivider
import com.reelpulse.app.ui.components.PrecisionRulerScrubber
import com.reelpulse.app.ui.components.UnderlineToggle
import com.reelpulse.app.ui.theme.ReelPulseTheme
import com.reelpulse.app.ui.theme.RollingCounterText
import kotlin.math.roundToInt

/**
 * In-app Island Calibration & Live Preview sheet.
 * Strictly borderless editorial DESIGN.md styling:
 * - Elevated modal sheet (surfaceElevated), zero boxed cards.
 * - PrecisionRulerScrubber for X / Y / Width micro-adjustments (-24dp..+24dp).
 * - Live Preview pill rendered directly at the top of the screen while open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IslandCalibrationSheet(
    calibration: IslandCalibration,
    onUpdateCalibration: (IslandCalibration) -> Unit,
    onPreviewEnabledChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var previewEnabled by remember { mutableStateOf(true) }
    var offsetX by remember(calibration.offsetXdp) { mutableIntStateOf(calibration.offsetXdp) }
    var offsetY by remember(calibration.offsetYdp) { mutableIntStateOf(calibration.offsetYdp) }
    var widthOffset by remember(calibration.widthOffsetDp) { mutableIntStateOf(calibration.widthOffsetDp) }
    var anchor by remember(calibration.anchor) { mutableStateOf(calibration.anchor) }

    fun pushUpdate(
        x: Int = offsetX,
        y: Int = offsetY,
        w: Int = widthOffset,
        a: IslandAnchor = anchor,
    ) {
        onUpdateCalibration(IslandCalibration(x, y, w, a))
    }

    ModalBottomSheet(
        onDismissRequest = {
            onPreviewEnabledChange(false)
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = colors.surfaceElevated,
        contentColor = colors.textPrimary,
        scrimColor = Color.Black.copy(alpha = 0.2f),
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
                        text = "Show cutout pill at the top of the screen",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = colors.textSecondary,
                    )
                }
                Switch(
                    checked = previewEnabled,
                    onCheckedChange = { enabled ->
                        previewEnabled = enabled
                        onPreviewEnabledChange(enabled)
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
                onValueChange = { offsetX = it },
                onValueFinished = { pushUpdate(x = it) },
            )

            HairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
            CalibrationRulerSection(
                label = "Vertical offset (Y)",
                value = offsetY,
                onValueChange = { offsetY = it },
                onValueFinished = { pushUpdate(y = it) },
            )

            HairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
            CalibrationRulerSection(
                label = "Cutout bridge width",
                value = widthOffset,
                onValueChange = { widthOffset = it },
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
 * In-activity flat cutout pill preview rendered at the top of the screen while
 * Island Calibration is open (used when Accessibility is off or for instant feedback).
 */
@Composable
fun InAppIslandPreviewPill(
    calibration: IslandCalibration,
    watchedCount: Int = 14,
    isCaution: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val maxX = (LocalWindowInfo.current.containerSize.width / 2).coerceAtLeast(1)
    val baseAlign = when (calibration.anchor) {
        IslandAnchor.LEFT -> Alignment.TopStart
        IslandAnchor.RIGHT -> Alignment.TopEnd
        IslandAnchor.AUTO_CUTOUT, IslandAnchor.CENTER -> Alignment.TopCenter
    }
    val horizontalPad = when (calibration.anchor) {
        IslandAnchor.LEFT, IslandAnchor.RIGHT -> 16.dp
        else -> 0.dp
    }
    val bridgeWidth = (28 + calibration.widthOffsetDp).coerceIn(8, 84)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, start = horizontalPad, end = horizontalPad),
        contentAlignment = baseAlign,
    ) {
        Row(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = calibration.offsetXdp.dp.toPx().roundToInt().coerceIn(-maxX, maxX),
                        y = calibration.offsetYdp.dp.toPx().roundToInt(),
                    )
                }
                .height(26.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xFF09090B))
                .border(1.dp, Color(0xFF222226), RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = watchedCount.toString(),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (isCaution) Color(0xFFE5484D) else Color(0xFFF4F4F5),
            )
            Spacer(modifier = Modifier.width(bridgeWidth.dp))
            Text(
                text = "reels",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = Color(0xFFF4F4F5),
            )
        }
    }
}
