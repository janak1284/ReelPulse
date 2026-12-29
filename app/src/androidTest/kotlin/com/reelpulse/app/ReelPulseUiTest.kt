package com.reelpulse.app

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reelpulse.app.domain.model.CalendarDaySummary
import com.reelpulse.app.domain.model.DayDetail
import com.reelpulse.app.domain.model.DayStatus
import com.reelpulse.app.domain.model.DwellDistribution
import com.reelpulse.app.domain.model.IslandMode
import com.reelpulse.app.domain.model.MonthDayBarPoint
import com.reelpulse.app.domain.model.MonthInsights
import com.reelpulse.app.domain.model.MonthSummary
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.ReelSurfaceType
import com.reelpulse.app.domain.model.SessionDetailRecord
import com.reelpulse.app.domain.model.ThemeMode
import com.reelpulse.app.service.BatteryHealthStatus
import com.reelpulse.app.ui.history.HistoryScreen
import com.reelpulse.app.ui.home.HomeScreen
import com.reelpulse.app.ui.main.ReelPulseUiState
import com.reelpulse.app.ui.onboarding.MindfulSnoozeSheet
import com.reelpulse.app.ui.onboarding.SetupGuideBottomSheet
import com.reelpulse.app.ui.settings.SettingsScreen
import com.reelpulse.app.ui.theme.DarkReelPulseColors
import com.reelpulse.app.ui.theme.LightReelPulseColors
import com.reelpulse.app.ui.theme.ReelPulseTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
class ReelPulseUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun theme_providesExactLightAndDarkMonochromeEditorialTokens() {
        var lightBg = androidx.compose.ui.graphics.Color.Unspecified
        var lightAccent = androidx.compose.ui.graphics.Color.Unspecified
        var lightIsDark = true

        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = false) {
                lightBg = ReelPulseTheme.colors.bgCanvas
                lightAccent = ReelPulseTheme.colors.accent
                lightIsDark = ReelPulseTheme.isDark
            }
        }

        composeRule.runOnIdle {
            assertFalse(lightIsDark)
            assertEquals(LightReelPulseColors.bgCanvas, lightBg)
            assertEquals(LightReelPulseColors.accent, lightAccent)
        }
    }

    @Test
    fun theme_darkModeProvidesExactEditorialTokens() {
        var darkBg = androidx.compose.ui.graphics.Color.Unspecified
        var darkAccent = androidx.compose.ui.graphics.Color.Unspecified
        var darkIsDark = false

        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = true) {
                darkBg = ReelPulseTheme.colors.bgCanvas
                darkAccent = ReelPulseTheme.colors.accent
                darkIsDark = ReelPulseTheme.isDark
            }
        }

        composeRule.runOnIdle {
            assertTrue(darkIsDark)
            assertEquals(DarkReelPulseColors.bgCanvas, darkBg)
            assertEquals(DarkReelPulseColors.accent, darkAccent)
        }
    }

    @Test
    fun homeScreen_isPureTodayWithoutCalendarOrUnderLimitPill() {
        val today = LocalDate.of(2026, 12, 29)
        var historyClicked = false
        var settingsClicked = false
        var setupClicked = false

        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = true) {
                HomeScreen(
                    today = today,
                    dayDetail = DayDetail(
                        date = today,
                        reelCount = 14,
                        effectiveLimit = 25,
                        isUncapped = false,
                        status = DayStatus.HEALTHY,
                        level = QuotaLevel.UNDER_LIMIT,
                        totalDwellMs = 252_000L,
                        avgDwellMs = 18_000L,
                        streakUpToDay = 6,
                        snoozeUsed = false,
                        enforceBlock = true,
                        sessions = listOf(
                            SessionDetailRecord(
                                sessionId = "s1",
                                logicalDay = today,
                                startedAtEpochMs = 1_767_000_000_000L,
                                endedAtEpochMs = 1_767_000_180_000L,
                                reelCount = 8,
                                totalDwellMs = 144_000L,
                                primarySurface = ReelSurfaceType.REELS_TAB,
                            ),
                        ),
                        isToday = true,
                    ),
                    accessibilityEnabled = false,
                    batteryHealth = BatteryHealthStatus(true, false, "Android"),
                    resetHour = 4,
                    contentPadding = PaddingValues(),
                    onOpenHistory = { historyClicked = true },
                    onOpenSettings = { settingsClicked = true },
                    onOpenSetup = { setupClicked = true },
                    onOpenSnooze = {},
                )
            }
        }

        composeRule.onNodeWithText("Tue, 29 Dec").assertIsDisplayed()
        composeRule.onNodeWithText("14").assertIsDisplayed()
        composeRule.onNodeWithText(" / 25").assertIsDisplayed()
        composeRule.onNodeWithText("Today's sessions").assertIsDisplayed()
        composeRule.onNodeWithText("8 reels").assertIsDisplayed()
        composeRule.onNodeWithText("Reels tab").assertIsDisplayed()

        // No Under limit pill, no calendar weekday header on Home
        assertTrue(composeRule.onAllNodesWithText("Under limit").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("December 2026").fetchSemanticsNodes().isEmpty())

        // Whisper-quiet paused strip
        composeRule.onNodeWithText("Tracking paused").assertIsDisplayed()
        composeRule.onNodeWithText("Enable →").performClick()
        assertTrue(setupClicked)

        // Top-right borderless icons
        composeRule.onNodeWithContentDescription("History").assertHeightIsAtLeast(44.dp).performClick()
        assertTrue(historyClicked)
        composeRule.onNodeWithContentDescription("Settings").assertHeightIsAtLeast(44.dp).performClick()
        assertTrue(settingsClicked)
    }

    @Test
    fun historyScreen_selectsCalendarDateAndSwitchesMonthAndYear() {
        val today = LocalDate.of(2026, 12, 29)
        val ym = YearMonth.from(today)
        var pickedDate: LocalDate? = null
        var receiptClicked = false
        var backClicked = false

        val days = (1..ym.lengthOfMonth()).map { day ->
            val date = ym.atDay(day)
            CalendarDaySummary(
                date = date,
                reelCount = when (day) { 28 -> 22; 29 -> 14; else -> 0 },
                totalDwellMs = 120_000L,
                sessionCount = if (day in 28..29) 1 else 0,
                effectiveLimit = 25,
                isUncapped = false,
                status = when (day) { 28 -> DayStatus.WARNING; 29 -> DayStatus.HEALTHY; else -> DayStatus.EMPTY },
                isFuture = date.isAfter(today),
            )
        }
        val bars = (1..31).map { d ->
            MonthDayBarPoint(d, ym.atDay(d), 10 + (d % 16), 25, 150_000L, if (d % 7 == 0) DayStatus.OVER_LIMIT else DayStatus.HEALTHY)
        }
        val yearSummaries = (1..12).map { m ->
            MonthSummary(YearMonth.of(2026, m), 300 + m * 10, 10f + m, 20, 25, 3_600_000L)
        }

        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = true) {
                HistoryScreen(
                    today = today,
                    selectedDate = today,
                    displayedMonth = ym,
                    displayedYear = 2026,
                    availableYears = listOf(2026),
                    selectedDayDetail = DayDetail(
                        date = today,
                        reelCount = 14,
                        effectiveLimit = 25,
                        isUncapped = false,
                        status = DayStatus.HEALTHY,
                        level = QuotaLevel.UNDER_LIMIT,
                        totalDwellMs = 60_000L,
                        avgDwellMs = 4_200L,
                        streakUpToDay = 2,
                        snoozeUsed = false,
                        enforceBlock = true,
                        sessions = emptyList(),
                        isToday = true,
                    ),
                    monthInsights = MonthInsights(
                        yearMonth = ym,
                        dailyAvg = 14.6f,
                        prevMonthDailyAvg = 13.8f,
                        deltaPctVsPrevMonth = 6,
                        totalReels = 424,
                        totalDwellMs = 7_200_000L,
                        peakHour = 22,
                        lateNightSharePct = 40,
                        dailyBars = bars,
                        hourlyDistribution = List(24) { if (it in 22..23) 40 else 10 },
                        surfaceBreakdown = mapOf(ReelSurfaceType.REELS_TAB to 280, ReelSurfaceType.DM_SHARED to 120),
                        dwellDistribution = DwellDistribution(60, 260, 104),
                        daysUnderLimit = 22,
                        trackedDays = 29,
                    ),
                    yearSummaries = yearSummaries,
                    monthDaysProvider = { days },
                    contentPadding = PaddingValues(),
                    onBack = { backClicked = true },
                    onSelectDate = { pickedDate = it },
                    onDisplayedMonthChange = {},
                    onSelectYear = {},
                    onExportMonthlyReceipt = { receiptClicked = true },
                )
            }
        }

        composeRule.onNodeWithText("Dec 2026").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Day 28, 22 reels").performClick()
        assertEquals(LocalDate.of(2026, 12, 28), pickedDate)

        composeRule.onNodeWithText("Share monthly receipt").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertTrue(receiptClicked)

        composeRule.onNodeWithText("Year").performClick()
        composeRule.onNodeWithText("Reels watched in 2026").assertIsDisplayed()
        composeRule.onNodeWithText("365-day rhythm").assertIsDisplayed()
        composeRule.onNodeWithText("Months").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back").performClick()
        assertTrue(backClicked)
    }

    @Test
    fun settingsScreen_switchesLimitIslandThemeResetHourAndClearDialog() {
        var requestedLimit = -1
        var selectedTheme: ThemeMode? = null
        var selectedIsland: IslandMode? = null
        var selectedResetHour = -1
        var selectedDwellMs = -1L
        var backClicked = false

        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = true) {
                SettingsScreen(
                    state = ReelPulseUiState(
                        isLoading = false,
                        settings = QuotaSettings(dailyLimit = 25, resetHour = 4, quotaMode = QuotaMode.FIXED_LIMIT),
                    ),
                    contentPadding = PaddingValues(),
                    onBack = { backClicked = true },
                    onRequestLimitChange = { requestedLimit = it },
                    onUpdateResetHour = { selectedResetHour = it },
                    onUpdateDwellThresholdMs = { selectedDwellMs = it },
                    onUpdateIslandMode = { selectedIsland = it },
                    onUpdateEnforceBlock = {},
                    onUpdateThemeMode = { selectedTheme = it },
                    onExport = {},
                    onClearHistory = {},
                    onOpenSetup = {},
                )
            }
        }

        composeRule.onNodeWithText("Limits & Settings").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        assertTrue(backClicked)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("25 reels / day"))
        composeRule.onNodeWithContentDescription("Decrease limit").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(24, requestedLimit)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("04:00"))
        composeRule.onNodeWithContentDescription("Increase reset hour").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(5, selectedResetHour)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("1.5s"))
        composeRule.onNodeWithText("1.5s").performClick()
        assertEquals(1500L, selectedDwellMs)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Cutout"))
        composeRule.onNodeWithText("Cutout").performClick()
        assertEquals(IslandMode.CUTOUT_ISLAND, selectedIsland)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Light"))
        composeRule.onNodeWithText("Light").performClick()
        assertEquals(ThemeMode.LIGHT, selectedTheme)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Wipe History"))
        composeRule.onNodeWithText("Wipe History").assertHeightIsAtLeast(48.dp).performClick()
        composeRule.onNodeWithText("Clear all Reel history?").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
    }

    @Test
    fun onboardingSetupSheet_displaysStepsAndDismisses() {
        var dismissed = false
        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = false) {
                SetupGuideBottomSheet(
                    accessibilityEnabled = false,
                    postNotificationsGranted = false,
                    promotedLiveUpdatesAllowed = false,
                    notificationListenerEnabled = false,
                    onRefreshPermissions = {},
                    onDismiss = { dismissed = true },
                )
            }
        }

        composeRule.onNodeWithText("Enable Instagram-Only Tracking").assertIsDisplayed()
        composeRule.onNodeWithText("1. Allow restricted settings").assertIsDisplayed()
        composeRule.onNodeWithText("Open Accessibility").performScrollTo().assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss for Now").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun snoozeSheet_countsDown30SecondsAndEnablesUnlockWithIntention() {
        composeRule.mainClock.autoAdvance = false
        var grantedElapsedMs = -1L
        var grantedIntention = ""

        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = true) {
                MindfulSnoozeSheet(
                    snoozeUsedToday = false,
                    onGrantSnooze = { elapsed, text ->
                        grantedElapsedMs = elapsed
                        grantedIntention = text
                    },
                    onDismiss = {},
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Cooldown: 00:30").assertIsDisplayed()
        composeRule.onNodeWithText("Unlock +5").assertIsNotEnabled()

        composeRule.onNodeWithText("Reason (min 8 characters)").performTextInput("Check friend video")
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Cooldown: 00:25").assertIsDisplayed()
        composeRule.onNodeWithText("Unlock +5").assertIsNotEnabled()

        composeRule.mainClock.advanceTimeBy(26_000L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Cooldown complete").assertIsDisplayed()
        composeRule.onNodeWithText("Unlock +5").assertHeightIsAtLeast(48.dp).assertIsEnabled().performClick()

        assertTrue(grantedElapsedMs >= 30_000L)
        assertEquals("Check friend video", grantedIntention)
    }

    @Test
    fun snoozeSheet_whenAlreadyUsedShowsPausedMessage() {
        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = true) {
                MindfulSnoozeSheet(
                    snoozeUsedToday = true,
                    onGrantSnooze = { _, _ -> },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Daily Snooze Used").assertIsDisplayed()
    }
}
