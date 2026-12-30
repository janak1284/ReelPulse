package com.reelpulse.app

import android.content.Intent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.reelpulse.app.core.time.LogicalDayCalculator
import com.reelpulse.app.debug.DebugIslandPreviewSlot
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.ui.history.HistoryScreen
import com.reelpulse.app.ui.home.HomeScreen
import com.reelpulse.app.ui.main.ReelPulseViewModel
import com.reelpulse.app.ui.onboarding.MindfulSnoozeSheet
import com.reelpulse.app.ui.onboarding.SetupGuideBottomSheet
import com.reelpulse.app.ui.settings.InAppIslandPreviewPill
import com.reelpulse.app.ui.settings.SettingsScreen
import com.reelpulse.app.ui.theme.ReelPulseTheme
import com.reelpulse.app.ui.theme.rememberReducedMotion
import kotlinx.coroutines.launch
import java.time.YearMonth

@Composable
fun ReelPulseAppShell(
    openSnoozeInitially: Boolean,
    onConsumeOpenSnooze: () -> Unit,
    openAnalyticsInitially: Boolean = false,
    onConsumeOpenAnalytics: () -> Unit = {},
    viewModel: ReelPulseViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val todayDetail by viewModel.todayDetail.collectAsStateWithLifecycle()
    val selectedDate by viewModel.selectedDate.collectAsStateWithLifecycle()
    val displayedMonth by viewModel.displayedMonth.collectAsStateWithLifecycle()
    val availableYears by viewModel.availableYears.collectAsStateWithLifecycle()
    val selectedDayDetail by viewModel.selectedDayDetail.collectAsStateWithLifecycle()
    val displayedMonthInsights by viewModel.displayedMonthInsights.collectAsStateWithLifecycle()
    val insightsYear by viewModel.insightsYear.collectAsStateWithLifecycle()
    val insightsYearData by viewModel.insightsYearData.collectAsStateWithLifecycle()
    val insightsYearDays by viewModel.insightsYearDays.collectAsStateWithLifecycle()

    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val backStack = rememberNavBackStack(ReelPulseRoute.Home)
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showSetupSheet by remember { mutableStateOf(false) }
    var showSnoozeSheet by remember { mutableStateOf(openSnoozeInitially) }
    var showIslandCalibrationPreview by remember { mutableStateOf(false) }
    var calibrationPreviewCaution by remember { mutableStateOf(false) }

    val today = remember(state.settings.resetHour, state.todaySummary.quotaState.logicalDay) {
        LogicalDayCalculator.logicalDayFor(
            System.currentTimeMillis(),
            state.settings.resetHour,
        )
    }

    LaunchedEffect(openSnoozeInitially) {
        if (openSnoozeInitially) {
            showSnoozeSheet = true
            onConsumeOpenSnooze()
        }
    }

    LaunchedEffect(openAnalyticsInitially) {
        if (openAnalyticsInitially) {
            val ym = YearMonth.from(today)
            viewModel.setDisplayedMonth(ym)
            viewModel.setInsightsYear(ym.year)
            backStack.add(ReelPulseRoute.History(ym.year, ym.monthValue))
            onConsumeOpenAnalytics()
        }
    }

    LaunchedEffect(state.isLoading, state.settings.onboardingCompleted, state.accessibilityEnabled) {
        if (!state.isLoading && !state.settings.onboardingCompleted && !state.accessibilityEnabled) {
            showSetupSheet = true
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAppResumed()
    }

    val isDarkTheme = ReelPulseTheme.isDark

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas),
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            containerColor = colors.bgCanvas,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = colors.surfaceElevated,
                        contentColor = colors.textPrimary,
                    )
                }
            },
        ) { innerPadding ->
            NavDisplay(
                backStack = backStack,
                onBack = {
                    if (backStack.size > 1) {
                        backStack.removeAt(backStack.lastIndex)
                    }
                },
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (slideInHorizontally(tween(240)) { it / 6 } + fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(200)) { -it / 8 } + fadeOut(tween(150)))
                    }
                },
                popTransitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (slideInHorizontally(tween(220)) { -it / 8 } + fadeIn(tween(180))) togetherWith
                            (slideOutHorizontally(tween(200)) { it / 6 } + fadeOut(tween(150)))
                    }
                },
                predictivePopTransitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (slideInHorizontally(tween(220)) { -it / 8 } + fadeIn(tween(180))) togetherWith
                            (slideOutHorizontally(tween(200)) { it / 6 } + fadeOut(tween(150)))
                    }
                },
                entryProvider = entryProvider {
                    entry<ReelPulseRoute.Home> {
                        HomeScreen(
                            today = today,
                            dayDetail = todayDetail,
                            accessibilityEnabled = state.accessibilityEnabled,
                            batteryHealth = state.batteryHealth,
                            resetHour = state.settings.resetHour,
                            contentPadding = innerPadding,
                            onOpenHistory = {
                                val ym = YearMonth.from(today)
                                viewModel.setDisplayedMonth(ym)
                                viewModel.setInsightsYear(ym.year)
                                backStack.add(ReelPulseRoute.History(ym.year, ym.monthValue))
                            },
                            onOpenSettings = {
                                backStack.add(ReelPulseRoute.Settings)
                            },
                            onOpenSetup = { showSetupSheet = true },
                            onOpenSnooze = { showSnoozeSheet = true },
                        )
                    }

                    entry<ReelPulseRoute.History> { route ->
                        LaunchedEffect(route.year, route.month) {
                            val ym = YearMonth.of(route.year, route.month)
                            viewModel.setDisplayedMonth(ym)
                            viewModel.setInsightsYear(route.year)
                        }
                        HistoryScreen(
                            today = today,
                            selectedDate = selectedDate,
                            displayedMonth = displayedMonth,
                            displayedYear = insightsYear,
                            availableYears = availableYears,
                            selectedDayDetail = selectedDayDetail,
                            monthInsights = displayedMonthInsights,
                            yearSummaries = insightsYearData,
                            yearDays = insightsYearDays,
                            monthDaysProvider = { ym ->
                                val daysFlow = remember(ym) { viewModel.observeMonthDays(ym) }
                                val days by daysFlow.collectAsStateWithLifecycle()
                                days
                            },
                            contentPadding = innerPadding,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.removeAt(backStack.lastIndex)
                                }
                            },
                            onSelectDate = viewModel::selectDate,
                            onDisplayedMonthChange = { ym ->
                                viewModel.setDisplayedMonth(ym)
                                viewModel.setInsightsYear(ym.year)
                            },
                            onSelectYear = viewModel::setInsightsYear,
                            onExportMonthlyReceipt = { insights ->
                                viewModel.exportMonthlyReceipt(insights, isDarkTheme) { shareIntent ->
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, "Share Monthly Receipt")
                                    )
                                }
                            },
                        )
                    }

                    entry<ReelPulseRoute.Settings> {
                        SettingsScreen(
                            state = state,
                            contentPadding = innerPadding,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.removeAt(backStack.lastIndex)
                                }
                            },
                            onRequestLimitChange = viewModel::requestDailyLimitChange,
                            onUpdateQuotaMode = viewModel::updateQuotaMode,
                            onUpdateTaperPace = viewModel::updateTaperPace,
                            onUpdateGoalFloorLimit = viewModel::updateGoalFloorLimit,
                            onRestartBaselineCalibration = {
                                viewModel.restartBaselineCalibration()
                                scope.launch {
                                    snackbarHostState.showSnackbar("Started fresh 7-day baseline week")
                                }
                            },
                            onUpdateResetHour = viewModel::updateResetHour,
                            onUpdateDwellThresholdMs = viewModel::updateDwellThresholdMs,
                            onUpdateIslandMode = viewModel::updateIslandMode,
                            onUpdateIslandSmartYield = viewModel::updateIslandSmartYield,
                            onUpdateIslandCalibration = viewModel::updateIslandCalibration,
                            onIslandPreviewVisibilityChange = { showIslandCalibrationPreview = it },
                            onIslandPreviewCautionChange = { calibrationPreviewCaution = it },
                            onUpdateEnforceBlock = viewModel::updateEnforceBlock,
                            onUpdateThemeMode = viewModel::updateThemeMode,
                            onUpdatePulseAt50Enabled = viewModel::updatePulseAt50Enabled,
                            onUpdateBreathingPauseAt80Enabled = viewModel::updateBreathingPauseAt80Enabled,
                            onUpdateDiagnosticLoggingEnabled = viewModel::updateDiagnosticLoggingEnabled,
                            onExportDiagnostics = {
                                viewModel.exportDiagnostics { shareIntent ->
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, "Export Diagnostic Log")
                                    )
                                }
                            },
                            onRefreshPermissions = viewModel::refreshAccessibilityStatus,
                            onExport = { format ->
                                viewModel.exportData(format) { shareIntent ->
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, "Export ReelPulse Data")
                                    )
                                }
                            },
                            onClearHistory = {
                                viewModel.clearHistory()
                                scope.launch {
                                    snackbarHostState.showSnackbar("Local history cleared")
                                }
                            },
                            onOpenSetup = { showSetupSheet = true },
                        )
                    }
                },
            )
        }

        if (showIslandCalibrationPreview) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f)),
            )
            InAppIslandPreviewPill(
                calibration = state.settings.islandCalibration,
                watchedCount = todayDetail.reelCount.takeIf { it > 0 } ?: 14,
                effectiveLimit = todayDetail.effectiveLimit.coerceAtLeast(1),
                isCaution = calibrationPreviewCaution ||
                    todayDetail.level == QuotaLevel.APPROACHING_WARNING ||
                    todayDetail.level == QuotaLevel.LIMIT_REACHED,
            )
        }

        DebugIslandPreviewSlot()
    }

    if (showSetupSheet) {
        SetupGuideBottomSheet(
            accessibilityEnabled = state.accessibilityEnabled,
            postNotificationsGranted = state.postNotificationsGranted,
            promotedLiveUpdatesAllowed = state.promotedLiveUpdatesAllowed,
            notificationListenerEnabled = state.notificationListenerEnabled,
            batteryHealth = state.batteryHealth,
            onRefreshPermissions = viewModel::refreshAccessibilityStatus,
            onDismiss = {
                showSetupSheet = false
                viewModel.completeOnboarding()
            },
        )
    }

    if (showSnoozeSheet) {
        MindfulSnoozeSheet(
            snoozeUsedToday = state.todaySummary.quotaState.snoozeUsedToday,
            onGrantSnooze = { elapsedMs, intention ->
                viewModel.grantEmergencySnooze(elapsedMs, intention) { granted ->
                    showSnoozeSheet = false
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            if (granted) "Granted +5 emergency reels for today" else "Unable to grant snooze"
                        )
                    }
                }
            },
            onDismiss = { showSnoozeSheet = false },
        )
    }
}
