package com.reelpulse.app.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelpulse.app.data.export.ExportFormat
import com.reelpulse.app.debug.DebugSettingsSlot
import com.reelpulse.app.domain.model.IslandCalibration
import com.reelpulse.app.domain.model.IslandMode
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.TaperPace
import com.reelpulse.app.domain.model.ThemeMode
import com.reelpulse.app.domain.model.TrackingMode
import com.reelpulse.app.service.AccessibilityServiceStatus
import com.reelpulse.app.service.BankingPauseTileService
import com.reelpulse.app.service.ServiceHealthMonitor
import com.reelpulse.app.service.UsageStatsInstagramTracker
import com.reelpulse.app.ui.components.DestructiveButton
import com.reelpulse.app.ui.components.EditorialOption
import com.reelpulse.app.ui.components.HairlineDivider
import com.reelpulse.app.ui.components.PrecisionRulerScrubber
import com.reelpulse.app.ui.components.SecondaryButton
import com.reelpulse.app.ui.components.UnderlineToggle
import com.reelpulse.app.ui.main.ReelPulseUiState
import com.reelpulse.app.ui.theme.ReelPulseMotion
import com.reelpulse.app.ui.theme.ReelPulseTheme
import com.reelpulse.app.ui.theme.RollingCounterText
import com.reelpulse.app.ui.theme.rememberReducedMotion
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Borderless editorial Settings & Limits screen.
 * Full-width rows separated by 0.5dp hairlines and 28dp group rhythm.
 * Zero card boxes, zero 1dp borders, zero traffic-light rainbow.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: ReelPulseUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit = {},
    onRequestLimitChange: (Int) -> Unit,
    onUpdateQuotaMode: (QuotaMode) -> Unit = {},
    onUpdateTaperPace: (TaperPace) -> Unit = {},
    onUpdateGoalFloorLimit: (Int) -> Unit = {},
    onRestartBaselineCalibration: () -> Unit = {},
    onUpdateResetHour: (Int) -> Unit,
    onUpdateDwellThresholdMs: (Long) -> Unit,
    onUpdateIslandMode: (IslandMode) -> Unit,
    onUpdateIslandSmartYield: (Boolean) -> Unit = {},
    onUpdateIslandCalibration: (IslandCalibration) -> Unit = {},
    onIslandPreviewVisibilityChange: (Boolean) -> Unit = {},
    onUpdateEnforceBlock: (Boolean) -> Unit,
    onUpdateThemeMode: (ThemeMode) -> Unit = {},
    onUpdatePulseAt50Enabled: (Boolean) -> Unit = {},
    onUpdateBreathingPauseAt80Enabled: (Boolean) -> Unit = {},
    onUpdateTrackingMode: (TrackingMode) -> Unit = {},
    onUpdateLiteDailyMinutesLimit: (Int) -> Unit = {},
    onUpdateDiagnosticLoggingEnabled: (Boolean) -> Unit = {},
    onExportDiagnostics: () -> Unit = {},
    onRefreshPermissions: () -> Unit = {},
    onExport: (ExportFormat) -> Unit,
    onClearHistory: () -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val context = LocalContext.current
    val settings = state.settings
    val quota = state.todaySummary.quotaState

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { onRefreshPermissions() }

    var sliderLimit by remember(settings.dailyLimit, settings.pendingDailyLimit) {
        mutableIntStateOf(settings.pendingDailyLimit ?: settings.dailyLimit)
    }
    LaunchedEffect(settings.dailyLimit, settings.pendingDailyLimit) {
        sliderLimit = settings.pendingDailyLimit ?: settings.dailyLimit
    }
    var goalFloorSlider by remember(settings.goalFloorLimit) {
        mutableIntStateOf(settings.goalFloorLimit)
    }
    LaunchedEffect(settings.goalFloorLimit) {
        goalFloorSlider = settings.goalFloorLimit
    }
    var liteMinutesValue by remember(settings.liteDailyMinutesLimit) {
        mutableIntStateOf(settings.liteDailyMinutesLimit)
    }
    LaunchedEffect(settings.liteDailyMinutesLimit) {
        liteMinutesValue = settings.liteDailyMinutesLimit
    }
    var showClearDialog by remember { mutableStateOf(false) }
    var showLimitInputDialog by remember { mutableStateOf(false) }
    var showGoalFloorInputDialog by remember { mutableStateOf(false) }
    var showLiteMinutesInputDialog by remember { mutableStateOf(false) }
    var showCalibrationSheet by remember { mutableStateOf(false) }
    var tileHintText by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas),
    ) {
        // Pinned Borderless Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(colors.bgCanvas)
                .padding(start = 6.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(44.dp)
                    .semantics { contentDescription = "Back" },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Limits & Settings",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colors.textPrimary,
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 16.dp,
                bottom = contentPadding.calculateBottomPadding() + 40.dp,
            ),
        ) {
            // ── 0. TRACKING & BANKING ─────────────────────────────────────
            item {
                SectionLabel("Tracking & Banking")
                val isLite = settings.trackingMode == TrackingMode.LITE_USAGE_STATS
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(
                            animationSpec = if (reducedMotion) snap() else ReelPulseMotion.smoothSpringSpec(),
                        ),
                ) {
                    Text(
                        text = "Tracking engine",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = if (isLite) {
                            "Usage Access time budget · banking-safe"
                        } else {
                            "Accessibility Reel counter"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = colors.textSecondary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    UnderlineToggle(
                        options = listOf(
                            TrackingMode.PRECISION_ACCESSIBILITY to "Precision",
                            TrackingMode.LITE_USAGE_STATS to "Lite",
                        ),
                        selected = settings.trackingMode,
                        onSelect = onUpdateTrackingMode,
                        equalWidth = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (isLite) {
                        if (!state.usageAccessGranted) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Usage access needed",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.accent,
                                )
                                Text(
                                    text = "Enable →",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = colors.textPrimary,
                                    modifier = Modifier
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) {
                                            AccessibilityServiceStatus.launchSafely(
                                                context,
                                                UsageStatsInstagramTracker.openUsageAccessSettings(context),
                                            )
                                        }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                )
                            }
                        }
                        HairlineDivider(modifier = Modifier.padding(vertical = 8.dp))
                        EditorialStepperRow(
                            valueText = "$liteMinutesValue min / day",
                            label = "Daily Instagram budget · tap to type",
                            decreaseDesc = "Decrease daily minutes",
                            increaseDesc = "Increase daily minutes",
                            animateValue = true,
                            onValueClick = { showLiteMinutesInputDialog = true },
                            onDecrease = {
                                val next = (liteMinutesValue - 5).coerceAtLeast(QuotaSettings.MIN_LITE_MINUTES_LIMIT)
                                liteMinutesValue = next
                                onUpdateLiteDailyMinutesLimit(next)
                            },
                            onIncrease = {
                                val next = (liteMinutesValue + 5).coerceAtMost(QuotaSettings.MAX_LITE_MINUTES_LIMIT)
                                liteMinutesValue = next
                                onUpdateLiteDailyMinutesLimit(next)
                            },
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        PrecisionRulerScrubber(
                            value = liteMinutesValue,
                            minValue = QuotaSettings.MIN_LITE_MINUTES_LIMIT,
                            maxValue = QuotaSettings.MAX_LITE_MINUTES_LIMIT,
                            onValueChange = { liteMinutesValue = it },
                            onValueChangeFinished = { onUpdateLiteDailyMinutesLimit(it) },
                            accessibilityLabel = "Lite daily minutes ruler",
                        )
                    }

                    HairlineDivider(modifier = Modifier.padding(top = 12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Banking / UPI quick pause",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = "Disable Accessibility in 1 tap from Quick Settings",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                color = colors.textSecondary,
                            )
                        }
                        Text(
                            text = "Add tile",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = colors.textPrimary,
                            modifier = Modifier
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    val launched = BankingPauseTileService.requestAddTile(context) { result ->
                                        tileHintText = if (result == 2) { // TILE_ADD_REQUEST_RESULT_TILE_ADDED
                                            "Pause ReelPulse added to Quick Settings"
                                        } else {
                                            "Pull down Quick Settings → Edit → add Pause ReelPulse"
                                        }
                                    }
                                    if (!launched) {
                                        tileHintText = "Pull down Quick Settings → Edit → add Pause ReelPulse"
                                    }
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        )
                    }
                    if (tileHintText != null) {
                        Text(
                            text = tileHintText!!,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            color = colors.textMuted,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(28.dp))
            }

            // ── 1. QUOTA ──────────────────────────────────────────────────
            item {
                SectionLabel("Quota")
                val isAdaptiveSelected = settings.quotaMode != QuotaMode.FIXED_LIMIT
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(
                            animationSpec = if (reducedMotion) snap() else ReelPulseMotion.smoothSpringSpec(),
                        ),
                ) {
                    UnderlineToggle(
                        options = listOf(
                            true to "Adaptive Taper",
                            false to "Fixed Limit",
                        ),
                        selected = isAdaptiveSelected,
                        onSelect = { adaptive ->
                            if (adaptive) {
                                val target = if (settings.baselineAvgReels != null) {
                                    QuotaMode.ADAPTIVE_TAPER
                                } else {
                                    QuotaMode.BASELINE_OBSERVATION
                                }
                                onUpdateQuotaMode(target)
                            } else {
                                onUpdateQuotaMode(QuotaMode.FIXED_LIMIT)
                            }
                        },
                        equalWidth = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    if (isAdaptiveSelected) {
                        val phaseText = if (quota.isUncapped || settings.quotaMode == QuotaMode.BASELINE_OBSERVATION) {
                            "Baseline Day ${quota.baselineDayIndex ?: 1} of 7"
                        } else {
                            "${quota.effectiveLimit} reels / day"
                        }
                        val phaseSub = if (quota.isUncapped || settings.quotaMode == QuotaMode.BASELINE_OBSERVATION) {
                            "Uncapped week measures your natural habit"
                        } else {
                            val baseline = settings.baselineAvgReels ?: quota.runningBaselineAvg ?: settings.dailyLimit
                            "Tapering from $baseline/day toward $goalFloorSlider/day"
                        }
                        Text(
                            text = phaseText,
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = phaseSub,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )

                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TaperPace.entries.forEach { pace ->
                                val selected = settings.taperPace == pace
                                val title = pace.name.lowercase().replaceFirstChar { it.uppercase() }
                                val colWeight = when (pace) {
                                    TaperPace.GENTLE -> 0.88f
                                    TaperPace.BALANCED -> 1.0f
                                    TaperPace.AGGRESSIVE -> 1.18f
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(colWeight)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) { onUpdateTaperPace(pace) }
                                        .padding(top = 6.dp, start = 2.dp, end = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = if (selected) colors.textPrimary else colors.textSecondary,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = pace.shortLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = if (selected) colors.textSecondary else colors.textMuted,
                                        maxLines = 1,
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(if (selected) 1.5.dp else 0.5.dp)
                                            .background(if (selected) colors.textPrimary else colors.dividerHairline),
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        EditorialStepperRow(
                            valueText = "$goalFloorSlider / day",
                            label = "Final target floor (5–150) · tapers down from your baseline",
                            decreaseDesc = "Decrease goal floor",
                            increaseDesc = "Increase goal floor",
                            animateValue = true,
                            onValueClick = { showGoalFloorInputDialog = true },
                            onDecrease = {
                                val next = (goalFloorSlider - 1).coerceAtLeast(QuotaSettings.MIN_GOAL_FLOOR_LIMIT)
                                goalFloorSlider = next
                                onUpdateGoalFloorLimit(next)
                            },
                            onIncrease = {
                                val next = (goalFloorSlider + 1).coerceAtMost(QuotaSettings.MAX_GOAL_FLOOR_LIMIT)
                                goalFloorSlider = next
                                onUpdateGoalFloorLimit(next)
                            },
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        PrecisionRulerScrubber(
                            value = goalFloorSlider,
                            minValue = QuotaSettings.MIN_GOAL_FLOOR_LIMIT,
                            maxValue = QuotaSettings.MAX_GOAL_FLOOR_LIMIT,
                            onValueChange = { goalFloorSlider = it },
                            onValueChangeFinished = { onUpdateGoalFloorLimit(it) },
                            accessibilityLabel = "Goal floor ruler",
                        )
                        SecondaryButton(
                            text = "Restart 7-day baseline",
                            onClick = onRestartBaselineCalibration,
                            modifier = Modifier.fillMaxWidth(),
                            contentColor = colors.textSecondary,
                        )
                    } else {
                        EditorialStepperRow(
                            valueText = "$sliderLimit reels / day",
                            label = if (settings.pendingDailyLimit != null) {
                                "Active ${settings.dailyLimit} · Pending ${settings.pendingDailyLimit} on ${settings.pendingEffectiveLogicalDay}"
                            } else {
                                "Tap value to type · lowering applies now"
                            },
                            decreaseDesc = "Decrease limit",
                            increaseDesc = "Increase limit",
                            animateValue = true,
                            onValueClick = { showLimitInputDialog = true },
                            onDecrease = {
                                val next = (sliderLimit - 1).coerceAtLeast(QuotaSettings.MIN_DAILY_LIMIT)
                                sliderLimit = next
                                onRequestLimitChange(next)
                            },
                            onIncrease = {
                                val next = (sliderLimit + 1).coerceAtMost(QuotaSettings.MAX_DAILY_LIMIT)
                                sliderLimit = next
                                onRequestLimitChange(next)
                            },
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        PrecisionRulerScrubber(
                            value = sliderLimit,
                            minValue = QuotaSettings.MIN_DAILY_LIMIT,
                            maxValue = QuotaSettings.MAX_DAILY_LIMIT,
                            onValueChange = { sliderLimit = it },
                            onValueChangeFinished = { onRequestLimitChange(it) },
                            accessibilityLabel = "Daily limit ruler",
                        )
                    }

                    HairlineDivider(modifier = Modifier.padding(vertical = 8.dp))
                    EditorialSwitchRow(
                        title = "50% pulse",
                        subtitle = "Gentle pill pulse halfway through quota",
                        checked = settings.pulseAt50Enabled,
                        onCheckedChange = onUpdatePulseAt50Enabled,
                    )
                    HairlineDivider()
                    EditorialSwitchRow(
                        title = "80% breathing pause",
                        subtitle = "3-second pause when approaching limit",
                        checked = settings.breathingPauseAt80Enabled,
                        onCheckedChange = onUpdateBreathingPauseAt80Enabled,
                    )
                    HairlineDivider()
                    EditorialSwitchRow(
                        title = "100% Reels-only block",
                        subtitle = "Keeps DMs, Feed, and Stories open",
                        checked = settings.enforceReelsBlock,
                        onCheckedChange = onUpdateEnforceBlock,
                    )
                    HairlineDivider()
                    EditorialStepperRow(
                        valueText = String.format(java.util.Locale.US, "%02d:00", settings.resetHour),
                        label = "Daily reset hour",
                        decreaseDesc = "Decrease reset hour",
                        increaseDesc = "Increase reset hour",
                        onDecrease = { onUpdateResetHour((settings.resetHour + 23) % 24) },
                        onIncrease = { onUpdateResetHour((settings.resetHour + 1) % 24) },
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                    HairlineDivider()
                    Column(modifier = Modifier.padding(vertical = 12.dp)) {
                        Text(
                            text = "Dwell threshold",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "Ignore fast skips shorter than this",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            listOf(600L to "0.6s", 1000L to "1.0s", 1500L to "1.5s", 2000L to "2.0s").forEach { (ms, label) ->
                                EditorialOption(
                                    label = label,
                                    selected = settings.dwellThresholdMs == ms,
                                    onClick = { onUpdateDwellThresholdMs(ms) },
                                )
                            }
                        }
                    }
                }
            }

            // ── 2. DYNAMIC ISLAND ─────────────────────────────────────────
            item {
                Spacer(modifier = Modifier.height(28.dp))
                SectionLabel("Dynamic Island")
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    listOf(
                        IslandMode.AUTO to "Auto",
                        IslandMode.CUTOUT_ISLAND to "Cutout",
                        IslandMode.NATIVE_LIVE_UPDATE to "Native",
                        IslandMode.OFF to "Off",
                    ).forEach { (mode, label) ->
                        EditorialOption(
                            label = label,
                            selected = settings.islandMode == mode,
                            onClick = { onUpdateIslandMode(mode) },
                        )
                    }
                }
                if (settings.islandMode == IslandMode.AUTO || settings.islandMode == IslandMode.NATIVE_LIVE_UPDATE) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!state.postNotificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            SecondaryButton(
                                text = "Allow notifications",
                                onClick = {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                contentColor = colors.accent,
                            )
                        }
                        SecondaryButton(
                            text = if (state.promotedLiveUpdatesAllowed) "Live Alerts active" else "Live Alerts settings",
                            onClick = {
                                AccessibilityServiceStatus.launchSafely(
                                    context,
                                    AccessibilityServiceStatus.openPromotedNotificationSettings(context),
                                )
                            },
                            contentColor = colors.textSecondary,
                        )
                    }
                }
                HairlineDivider(modifier = Modifier.padding(top = 8.dp))
                EditorialSwitchRow(
                    title = "Smart yield",
                    subtitle = "Hide during calls, timers, or media Live Alerts",
                    checked = settings.islandSmartYieldEnabled,
                    onCheckedChange = onUpdateIslandSmartYield,
                )
                HairlineDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            showCalibrationSheet = true
                            onIslandPreviewVisibilityChange(true)
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Calibrate island",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        val cal = settings.islandCalibration
                        Text(
                            text = "Anchor ${cal.anchor.label} · X ${cal.offsetXdp}dp · Y ${cal.offsetYdp}dp",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            color = colors.textSecondary,
                        )
                    }
                    Text(
                        text = "Adjust →",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = colors.textPrimary,
                    )
                }
            }

            // ── 3. APPEARANCE ─────────────────────────────────────────────
            item {
                Spacer(modifier = Modifier.height(28.dp))
                SectionLabel("Appearance")
                UnderlineToggle(
                    options = listOf(
                        ThemeMode.SYSTEM to "System",
                        ThemeMode.LIGHT to "Light",
                        ThemeMode.DARK to "Dark",
                    ),
                    selected = settings.themeMode,
                    onSelect = onUpdateThemeMode,
                    equalWidth = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // ── 4. DATA ───────────────────────────────────────────────────
            item {
                Spacer(modifier = Modifier.height(28.dp))
                SectionLabel("Data")
                val lastEventLabel = state.todaySummary.lastInstagramEventEpochMs?.let { ts ->
                    DateTimeFormatter.ofPattern("MMM d, HH:mm")
                        .withZone(ZoneId.systemDefault())
                        .format(Instant.ofEpochMilli(ts))
                } ?: "None yet"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.accessibilityEnabled) "Service active" else "Service paused",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (state.accessibilityEnabled) colors.textPrimary else colors.accent,
                        )
                        Text(
                            text = "${state.totalEventCount} reels · Last: $lastEventLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                    Text(
                        text = "Setup →",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onOpenSetup,
                            )
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                    )
                }

                HairlineDivider()
                EditorialSwitchRow(
                    title = "Opt-in diagnostic log",
                    subtitle = "Local buffer of last 50 transitions (${state.diagnosticTransitionCount}/50)",
                    checked = settings.diagnosticLoggingEnabled,
                    onCheckedChange = onUpdateDiagnosticLoggingEnabled,
                )
                HairlineDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SecondaryButton(
                        text = "Export JSON",
                        onClick = { onExport(ExportFormat.JSON) },
                        modifier = Modifier.weight(1f),
                    )
                    SecondaryButton(
                        text = "Export CSV",
                        onClick = { onExport(ExportFormat.CSV) },
                        modifier = Modifier.weight(1f),
                    )
                }

                if (state.batteryHealth.needsAttention || settings.diagnosticLoggingEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        if (state.batteryHealth.needsAttention) {
                            SecondaryButton(
                                text = "Battery settings",
                                onClick = { ServiceHealthMonitor.launchBatterySettingsSafely(context) },
                                contentColor = colors.accent,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (settings.diagnosticLoggingEnabled) {
                            SecondaryButton(
                                text = "Export log",
                                onClick = onExportDiagnostics,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                HairlineDivider()
                DestructiveButton(
                    text = "Wipe History",
                    onClick = { showClearDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Debug-only slot (no-op in release builds)
            item {
                HairlineDivider(modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                DebugSettingsSlot()
            }

            // Quiet single-line footer
            item {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "ReelPulse · Offline & open source",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = colors.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = colors.surfaceElevated,
            title = {
                Text(
                    text = "Clear all Reel history?",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
            },
            text = {
                Text(
                    text = "This permanently deletes all recorded Reel events, sessions, and streaks from this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearHistory()
                    },
                ) {
                    Text("Delete", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel", color = colors.textPrimary)
                }
            },
        )
    }
    if (showLimitInputDialog) {
        NumericLimitDialog(
            title = "Daily limit",
            initialValue = sliderLimit,
            minValue = QuotaSettings.MIN_DAILY_LIMIT,
            maxValue = QuotaSettings.MAX_DAILY_LIMIT,
            onConfirm = { newValue ->
                sliderLimit = newValue
                onRequestLimitChange(newValue)
                showLimitInputDialog = false
            },
            onDismiss = { showLimitInputDialog = false },
        )
    }

    if (showGoalFloorInputDialog) {
        NumericLimitDialog(
            title = "Goal floor",
            initialValue = goalFloorSlider,
            minValue = QuotaSettings.MIN_GOAL_FLOOR_LIMIT,
            maxValue = QuotaSettings.MAX_GOAL_FLOOR_LIMIT,
            onConfirm = { newValue ->
                goalFloorSlider = newValue
                onUpdateGoalFloorLimit(newValue)
                showGoalFloorInputDialog = false
            },
            onDismiss = { showGoalFloorInputDialog = false },
        )
    }

    if (showLiteMinutesInputDialog) {
        NumericLimitDialog(
            title = "Daily Instagram budget (min)",
            initialValue = liteMinutesValue,
            minValue = QuotaSettings.MIN_LITE_MINUTES_LIMIT,
            maxValue = QuotaSettings.MAX_LITE_MINUTES_LIMIT,
            onConfirm = { newValue ->
                liteMinutesValue = newValue
                onUpdateLiteDailyMinutesLimit(newValue)
                showLiteMinutesInputDialog = false
            },
            onDismiss = { showLiteMinutesInputDialog = false },
        )
    }

    if (showCalibrationSheet) {
        IslandCalibrationSheet(
            calibration = settings.islandCalibration,
            onUpdateCalibration = onUpdateIslandCalibration,
            onPreviewEnabledChange = onIslandPreviewVisibilityChange,
            onDismiss = {
                showCalibrationSheet = false
                onIslandPreviewVisibilityChange(false)
            },
        )
    }
}

@Composable
private fun NumericLimitDialog(
    title: String,
    initialValue: Int,
    minValue: Int,
    maxValue: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ReelPulseTheme.colors
    var text by remember(initialValue) { mutableStateOf(initialValue.toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed in minValue..maxValue

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = colors.textPrimary,
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { raw ->
                    text = raw.filter { it.isDigit() }.take(3)
                },
                singleLine = true,
                label = { Text("Enter $minValue–$maxValue") },
                isError = text.isNotEmpty() && !valid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.textPrimary,
                    unfocusedBorderColor = colors.dividerHairline,
                    errorBorderColor = colors.accent,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                    focusedLabelColor = colors.textPrimary,
                    unfocusedLabelColor = colors.textSecondary,
                    focusedContainerColor = colors.bgCanvas,
                    unfocusedContainerColor = colors.bgCanvas,
                ),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onConfirm) },
                enabled = valid,
            ) {
                Text("Set", color = if (valid) colors.textPrimary else colors.textMuted)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.textSecondary)
            }
        },
    )
}

@Composable
private fun SectionLabel(text: String) {
    val colors = ReelPulseTheme.colors
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = colors.textSecondary,
        modifier = Modifier.padding(bottom = 10.dp),
    )
}

@Composable
private fun EditorialStepperRow(
    valueText: String,
    label: String,
    decreaseDesc: String,
    increaseDesc: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    modifier: Modifier = Modifier,
    animateValue: Boolean = false,
    onValueClick: (() -> Unit)? = null,
) {
    val colors = ReelPulseTheme.colors
    val valueModifier = if (onValueClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onValueClick,
        )
    } else {
        Modifier
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp).then(valueModifier)) {
            if (animateValue) {
                RollingCounterText(
                    text = valueText,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
            } else {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = colors.textSecondary,
            )
        }
        Row {
            IconButton(
                onClick = onDecrease,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = decreaseDesc, tint = colors.textPrimary)
            }
            IconButton(
                onClick = onIncrease,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = increaseDesc, tint = colors.textPrimary)
            }
        }
    }
}

@Composable
private fun EditorialSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = ReelPulseTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = colors.textSecondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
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
}
