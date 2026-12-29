package com.reelpulse.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.reelpulse.app.ui.theme.ReelPulseMotion
import com.reelpulse.app.ui.theme.ReelPulseTheme
import com.reelpulse.app.ui.theme.pressScale
import com.reelpulse.app.ui.theme.rememberReducedMotion

/** Crisp 0.5dp horizontal hairline divider on the flat canvas. */
@Composable
fun HairlineDivider(
    modifier: Modifier = Modifier,
    color: Color = ReelPulseTheme.colors.dividerHairline,
) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 0.5.dp,
        color = color,
    )
}

/**
 * Editorial monochrome text/underline toggle (zero bulky pill box).
 * Great for Month | Year, Adaptive | Fixed, and System | Light | Dark.
 */
@Composable
fun <T> UnderlineToggle(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    equalWidth: Boolean = false,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val haptics = LocalHapticFeedback.current
    val selectedIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)

    if (equalWidth) {
        BoxWithConstraints(modifier = modifier.height(44.dp)) {
            val count = options.size.coerceAtLeast(1)
            val segWidth = maxWidth / count
            val targetOffset = segWidth * selectedIndex
            val animatedOffset by animateDpAsState(
                targetValue = targetOffset,
                animationSpec = if (reducedMotion) snap() else ReelPulseMotion.snappySpringSpec(),
                label = "underlineOffset",
            )
            // Bottom hairline track
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.dividerHairline),
            )
            Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                options.forEach { (item, label) ->
                    val isSelected = item == selected
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) colors.textPrimary else colors.textSecondary,
                        animationSpec = if (reducedMotion) snap() else ReelPulseMotion.snappySpringSpec(),
                        label = "underlineTextColor",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                if (!isSelected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(item)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(animatedOffset.roundToPx(), 0) }
                    .width(segWidth)
                    .height(1.5.dp)
                    .background(colors.textPrimary),
            )
        }
    } else {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { (item, label) ->
                val isSelected = item == selected
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) colors.textPrimary else colors.textMuted,
                    animationSpec = if (reducedMotion) snap() else ReelPulseMotion.snappySpringSpec(),
                    label = "inlineToggleColor",
                )
                Column(
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            if (!isSelected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(item)
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = textColor,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .width(20.dp)
                            .height(1.5.dp)
                            .background(if (isSelected) colors.textPrimary else Color.Transparent),
                    )
                }
            }
        }
    }
}

/** Borderless text-style inline option chip (monochrome ink underline/bold when active). */
@Composable
fun EditorialOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ReelPulseTheme.colors
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) colors.textPrimary else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(18.dp)
                .height(1.5.dp)
                .background(if (selected) colors.textPrimary else Color.Transparent),
        )
    }
}

/**
 * Quiet monochrome primary button (used in sheets & key confirmations).
 * Flat fill, zero border, zero shadow.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = ReelPulseTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Button(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale(interactionSource),
        shape = RoundedCornerShape(10.dp),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.brandPrimary,
            contentColor = colors.onBrandPrimary,
            disabledContainerColor = colors.surfaceSecondary,
            disabledContentColor = colors.textMuted,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            textAlign = TextAlign.Center,
        )
    }
}

/** Borderless ghost button for secondary actions. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = ReelPulseTheme.colors.textPrimary,
) {
    val colors = ReelPulseTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale(interactionSource),
        shape = RoundedCornerShape(10.dp),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = contentColor,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = colors.textMuted,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            textAlign = TextAlign.Center,
        )
    }
}

/** Quiet single-accent text button for destructive actions. */
@Composable
fun DestructiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    SecondaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        contentColor = ReelPulseTheme.colors.accent,
    )
}

fun formatDwellCompact(dwellMs: Long): String {
    val secs = (dwellMs / 1000L).coerceAtLeast(0L)
    return when {
        secs >= 3600L -> "${secs / 3600L}h ${(secs % 3600L) / 60L}m"
        secs >= 60L -> "${secs / 60L}m ${secs % 60L}s"
        else -> "${secs}s"
    }
}
