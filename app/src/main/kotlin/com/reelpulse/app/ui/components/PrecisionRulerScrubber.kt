package com.reelpulse.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.reelpulse.app.R
import com.reelpulse.app.ui.theme.ReelPulseMotion
import com.reelpulse.app.ui.theme.ReelPulseTheme
import com.reelpulse.app.ui.theme.rememberReducedMotion
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Borderless precision graduated tick-ruler scrubber inspired by mechanical dials.
 * - Thin 1dp vertical ticks (minor: 10dp, medium/5: 16dp, major/10: 22dp + tabular labels)
 * - Stationary 2dp center needle in Primary Ink
 * - Subtle tick/label alpha fade near far edges (zero gradient panels)
 * - Horizontal drag + decay fling + snap to nearest integer + haptic tick per integer step
 */
@Composable
fun PrecisionRulerScrubber(
    value: Int,
    minValue: Int,
    maxValue: Int,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accessibilityLabel: String = "Limit ruler scrubber",
) {
    val colors = ReelPulseTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val decaySpec = rememberSplineBasedDecay<Float>()

    val tickSpacingPx = with(density) { 12.dp.toPx() }
    val minorH = with(density) { 10.dp.toPx() }
    val mediumH = with(density) { 16.dp.toPx() }
    val majorH = with(density) { 22.dp.toPx() }
    val needleH = with(density) { 30.dp.toPx() }
    val tickStrokePx = with(density) { 1.dp.toPx() }
    val needleStrokePx = with(density) { 2.dp.toPx() }
    val topBaselineY = with(density) { 6.dp.toPx() }
    val labelBaselineY = with(density) { 44.dp.toPx() }
    val labelSizePx = with(density) { 10.sp.toPx() }

    val interMedium = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.inter_medium) }.getOrNull() ?: Typeface.DEFAULT
    }
    val labelPaint = remember(interMedium, labelSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = interMedium
            textSize = labelSizePx
            textAlign = Paint.Align.CENTER
            fontFeatureSettings = "tnum"
        }
    }

    val clampedValue = value.coerceIn(minValue, maxValue)
    val animatedPos = remember { Animatable(clampedValue.toFloat()) }
    var lastHapticValue by remember { mutableIntStateOf(clampedValue) }
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)

    LaunchedEffect(clampedValue) {
        if (!animatedPos.isRunning && animatedPos.value.roundToInt() != clampedValue) {
            lastHapticValue = clampedValue
            if (reducedMotion) {
                animatedPos.snapTo(clampedValue.toFloat())
            } else {
                animatedPos.animateTo(clampedValue.toFloat(), ReelPulseMotion.snappySpringSpec())
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .semantics {
                contentDescription = "$accessibilityLabel, current value $clampedValue"
            }
            .pointerInput(minValue, maxValue, tickSpacingPx) {
                val velocityTracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        scope.launch { animatedPos.stop() }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val nextPos = (animatedPos.value - (dragAmount / tickSpacingPx))
                            .coerceIn(minValue.toFloat(), maxValue.toFloat())
                        scope.launch {
                            animatedPos.snapTo(nextPos)
                            val rounded = nextPos.roundToInt().coerceIn(minValue, maxValue)
                            if (rounded != lastHapticValue) {
                                lastHapticValue = rounded
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestOnValueChange(rounded)
                            }
                        }
                    },
                    onDragEnd = {
                        val velocityPxPerSec = velocityTracker.calculateVelocity().x
                        val velocityUnitsPerSec = -velocityPxPerSec / tickSpacingPx
                        scope.launch {
                            animatedPos.updateBounds(minValue.toFloat(), maxValue.toFloat())
                            if (!reducedMotion && abs(velocityUnitsPerSec) > 2f) {
                                animatedPos.animateDecay(velocityUnitsPerSec, decaySpec) {
                                    val rounded = this.value.roundToInt().coerceIn(minValue, maxValue)
                                    if (rounded != lastHapticValue) {
                                        lastHapticValue = rounded
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        latestOnValueChange(rounded)
                                    }
                                }
                            }
                            val target = animatedPos.value.roundToInt().coerceIn(minValue, maxValue)
                            if (reducedMotion) {
                                animatedPos.snapTo(target.toFloat())
                            } else {
                                animatedPos.animateTo(target.toFloat(), ReelPulseMotion.snappySpringSpec())
                            }
                            if (target != lastHapticValue) {
                                lastHapticValue = target
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            latestOnValueChange(target)
                            latestOnValueChangeFinished(target)
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            val target = animatedPos.value.roundToInt().coerceIn(minValue, maxValue)
                            animatedPos.animateTo(target.toFloat(), if (reducedMotion) snap() else ReelPulseMotion.snappySpringSpec())
                            latestOnValueChange(target)
                            latestOnValueChangeFinished(target)
                        }
                    },
                )
            },
    ) {
        val centerX = size.width / 2f
        val halfSpanUnits = (centerX / tickSpacingPx)
        val currentPos = animatedPos.value
        val firstVisible = floor(currentPos - halfSpanUnits).toInt().coerceAtLeast(minValue)
        val lastVisible = ceil(currentPos + halfSpanUnits).toInt().coerceAtMost(maxValue)

        // Subtle per-tick alpha fade near far left/right edges (no gradient overlay panels)
        val fadeStartPx = centerX * 0.62f
        val fadeSpanPx = (centerX - fadeStartPx).coerceAtLeast(1f)

        val minorColor = colors.textMuted
        val mediumColor = colors.textSecondary
        val majorColor = colors.textPrimary

        for (tickValue in firstVisible..lastVisible) {
            val x = centerX + (tickValue - currentPos) * tickSpacingPx
            val dist = abs(x - centerX)
            val edgeAlpha = if (dist <= fadeStartPx) {
                1f
            } else {
                (1f - ((dist - fadeStartPx) / fadeSpanPx)).coerceIn(0f, 1f)
            }
            if (edgeAlpha <= 0.02f) continue

            val isMajor = tickValue % 10 == 0
            val isMedium = !isMajor && tickValue % 5 == 0
            val tickH = when {
                isMajor -> majorH
                isMedium -> mediumH
                else -> minorH
            }
            val baseColor = when {
                isMajor -> majorColor
                isMedium -> mediumColor
                else -> minorColor
            }
            val alphaScale = if (isMajor) 0.92f else if (isMedium) 0.75f else 0.45f
            val finalAlpha = edgeAlpha * alphaScale

            drawLine(
                color = baseColor.copy(alpha = finalAlpha),
                start = Offset(x, topBaselineY),
                end = Offset(x, topBaselineY + tickH),
                strokeWidth = tickStrokePx,
            )

            if (isMajor) {
                labelPaint.color = mediumColor.copy(alpha = edgeAlpha * 0.9f).toArgb()
                drawContext.canvas.nativeCanvas.drawText(
                    tickValue.toString(),
                    x,
                    labelBaselineY,
                    labelPaint,
                )
            }
        }

        // Stationary 2dp center needle in Primary Ink
        drawLine(
            color = colors.textPrimary,
            start = Offset(centerX, 0f),
            end = Offset(centerX, needleH),
            strokeWidth = needleStrokePx,
        )
    }
}
