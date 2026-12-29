package com.reelpulse.app.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelpulse.app.domain.model.DayDetail
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.ReelSurfaceType
import com.reelpulse.app.domain.model.SessionDetailRecord
import com.reelpulse.app.domain.model.TrackingMode
import com.reelpulse.app.service.AccessibilityServiceStatus
import com.reelpulse.app.service.BatteryHealthStatus
import com.reelpulse.app.service.ServiceHealthMonitor
import com.reelpulse.app.service.UsageStatsInstagramTracker
import com.reelpulse.app.ui.components.HairlineDivider
import com.reelpulse.app.ui.components.formatDwellCompact
import com.reelpulse.app.ui.theme.HeroCountStyle
import com.reelpulse.app.ui.theme.ReelPulseMotion
import com.reelpulse.app.ui.theme.ReelPulseTheme
import com.reelpulse.app.ui.theme.RollingCounterText
import com.reelpulse.app.ui.theme.rememberReducedMotion
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Pure, calm "Today" screen — zero calendar grid, zero analytics cards,
 * zero card borders, zero "Under limit" pill.
 * Answers one question: how is today going right now?
 */
@Composable
fun HomeScreen(
    today: LocalDate,
    dayDetail: DayDetail,
    accessibilityEnabled: Boolean,
    batteryHealth: BatteryHealthStatus,
    resetHour: Int,
    contentPadding: PaddingValues,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenSnooze: () -> Unit,
    trackingMode: TrackingMode = TrackingMode.PRECISION_ACCESSIBILITY,
    usageAccessGranted: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = ReelPulseTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, d MMM") }
    val isLiteMode = trackingMode == TrackingMode.LITE_USAGE_STATS
    val showPausedStrip = if (isLiteMode) {
        !usageAccessGranted
    } else {
        !accessibilityEnabled || batteryHealth.needsAttention
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas),
        contentPadding = PaddingValues(
            bottom = contentPadding.calculateBottomPadding() + 32.dp,
        ),
    ) {
        // 1. Borderless Top Bar (56dp, 20dp horizontal padding)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = today.format(dateFormatter),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.textSecondary,
                    maxLines = 1,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenHistory,
                        modifier = Modifier
                            .size(44.dp)
                            .semantics { contentDescription = "History" },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarToday,
                            contentDescription = "History",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(44.dp)
                            .semantics { contentDescription = "Settings" },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Settings",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
            }
        }

        // 2. Whisper-Quiet Paused Strip (conditional, borderless + 0.5dp hairline below)
        if (showPausedStrip) {
            item {
                val (label, actionText, onAction) = when {
                    isLiteMode -> Triple(
                        "Usage access needed",
                        "Enable →",
                        {
                            AccessibilityServiceStatus.launchSafely(
                                context,
                                UsageStatsInstagramTracker.openUsageAccessSettings(context),
                            )
                        },
                    )
                    !accessibilityEnabled -> Triple("Tracking paused", "Enable →", onOpenSetup)
                    else -> Triple(
                        "Battery restricted",
                        "Fix →",
                        { ServiceHealthMonitor.launchBatterySettingsSafely(context) },
                    )
                }

                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = actionText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = colors.textPrimary,
                            modifier = Modifier
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onAction,
                                )
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        )
                    }
                    HairlineDivider()
                }
            }
        }

        // 3. Hero Centerpiece (44dp top / 36dp bottom breathing room)
        item {
            val isOverLimit = !dayDetail.isUncapped && dayDetail.effectiveLimit > 0 &&
                dayDetail.reelCount >= dayDetail.effectiveLimit
            val isWarning = !dayDetail.isUncapped && !isOverLimit &&
                dayDetail.level == QuotaLevel.APPROACHING_WARNING
            val heroCountText = if (isLiteMode) "${dayDetail.reelCount}m" else dayDetail.reelCount.toString()
            val suffix = when {
                isLiteMode -> " / ${dayDetail.effectiveLimit}m"
                dayDetail.isUncapped -> " reels"
                else -> " / ${dayDetail.effectiveLimit}"
            }
            val progressFraction = when {
                !isLiteMode && dayDetail.isUncapped -> ((dayDetail.baselineDayIndex ?: 1).toFloat() / 7f).coerceIn(0f, 1f)
                dayDetail.effectiveLimit <= 0 -> 0f
                else -> (dayDetail.reelCount.toFloat() / dayDetail.effectiveLimit.toFloat()).coerceIn(0f, 1f)
            }
            val metaParts = mutableListOf<String>()
            if (isLiteMode) {
                val sCount = dayDetail.sessions.size
                if (sCount > 0) {
                    metaParts.add(if (sCount == 1) "1 session" else "$sCount sessions")
                } else {
                    metaParts.add("Resets ${formatResetHourShort(resetHour)}")
                }
                metaParts.add("Lite mode")
            } else if (dayDetail.reelCount > 0) {
                metaParts.add(formatWatchMinutes(dayDetail.totalDwellMs))
                metaParts.add("${(dayDetail.avgDwellMs / 1000L).coerceAtLeast(0L)}s avg")
            } else {
                metaParts.add("Resets ${formatResetHourShort(resetHour)}")
            }
            if (dayDetail.streakUpToDay > 0) {
                metaParts.add("${dayDetail.streakUpToDay}d streak")
            }
            val metaLine = metaParts.joinToString(" · ")

            val thresholdNote = when {
                !isLiteMode && dayDetail.isUncapped -> "Baseline day ${dayDetail.baselineDayIndex ?: 1} of 7"
                dayDetail.level == QuotaLevel.SNOOZE_ACTIVE -> "Snooze active (+5)"
                isOverLimit -> "Daily limit reached"
                isWarning -> "80% of daily limit"
                else -> null
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 44.dp, bottom = 36.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = when {
                            isLiteMode -> "${dayDetail.reelCount} of ${dayDetail.effectiveLimit} minutes today"
                            dayDetail.isUncapped -> "${dayDetail.reelCount} reels today"
                            else -> "${dayDetail.reelCount} of ${dayDetail.effectiveLimit} reels today"
                        }
                    },
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                ) {
                    RollingCounterText(
                        text = heroCountText,
                        style = HeroCountStyle,
                        color = if (isOverLimit) colors.accent else colors.textPrimary,
                    )
                    Text(
                        text = suffix,
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = colors.textSecondary,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                RazorProgressBar(
                    fraction = progressFraction,
                    fillColor = if (isOverLimit) colors.accent else colors.textPrimary,
                    showWarningTick = !dayDetail.isUncapped && dayDetail.effectiveLimit > 0,
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (thresholdNote != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = thresholdNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isOverLimit || isWarning) colors.accent else colors.textSecondary,
                    )
                }

                if (dayDetail.isBlocked && !dayDetail.snoozeUsed) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Emergency +5 snooze →",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.accent,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onOpenSnooze,
                            )
                            .padding(vertical = 6.dp),
                    )
                }
            }
        }

        // 4. 0.5dp Hairline Divider
        item {
            HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))
        }

        // 5. Today's Sessions Feed
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 24.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Today's sessions",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
                Text(
                    text = dayDetail.sessions.size.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
        }

        if (dayDetail.sessions.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 64.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No sessions yet today",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textMuted,
                    )
                }
            }
        } else {
            items(dayDetail.sessions, key = { it.sessionId }) { session ->
                EditorialSessionRow(
                    session = session,
                    isLiteMode = isLiteMode,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}

@Composable
private fun RazorProgressBar(
    fraction: Float,
    fillColor: androidx.compose.ui.graphics.Color,
    showWarningTick: Boolean,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }

    val animatedFill by animateFloatAsState(
        targetValue = if (started) fraction.coerceIn(0f, 1f) else 0f,
        animationSpec = if (reducedMotion) snap() else ReelPulseMotion.SmoothSpring,
        label = "razorProgress",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(7.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 3dp track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(colors.dividerHairline),
        )
        if (animatedFill > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFill.coerceIn(0.01f, 1f))
                    .height(3.dp)
                    .background(fillColor),
            )
        }
        if (showWarningTick) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.weight(0.8f))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(7.dp)
                        .background(colors.textSecondary.copy(alpha = 0.65f)),
                )
                Spacer(modifier = Modifier.weight(0.2f))
            }
        }
    }
}

@Composable
private fun EditorialSessionRow(
    session: SessionDetailRecord,
    isLiteMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = ReelPulseTheme.colors
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    }
    val startLabel = timeFormatter.format(Instant.ofEpochMilli(session.startedAtEpochMs))
    val titleText = if (isLiteMode) {
        "Instagram"
    } else {
        val reelWord = if (session.reelCount == 1) "reel" else "reels"
        "${session.reelCount} $reelWord"
    }
    val subtitleText = if (isLiteMode) "Lite session" else surfaceDisplayLabel(session.primarySurface)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = startLabel,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            modifier = Modifier.width(52.dp),
        )
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = titleText,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 1,
            )
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = colors.textSecondary,
                maxLines = 1,
            )
        }
        Text(
            text = formatDwellCompact(session.durationMs),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            maxLines = 1,
        )
    }
}

private fun formatWatchMinutes(dwellMs: Long): String {
    val totalSec = (dwellMs / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    return if (mins > 0L) "${mins}m watched" else "${totalSec}s watched"
}

private fun formatResetHourShort(hour: Int): String = when {
    hour == 0 -> "12:00 AM"
    hour < 12 -> "$hour:00 AM"
    hour == 12 -> "12:00 PM"
    else -> "${hour - 12}:00 PM"
}

private fun surfaceDisplayLabel(surface: ReelSurfaceType): String = when (surface) {
    ReelSurfaceType.REELS_TAB -> "Reels tab"
    ReelSurfaceType.DM_SHARED -> "DM shared"
    ReelSurfaceType.EXPLORE_OR_FEED -> "Explore"
    ReelSurfaceType.UNKNOWN -> "Reels tab"
}
