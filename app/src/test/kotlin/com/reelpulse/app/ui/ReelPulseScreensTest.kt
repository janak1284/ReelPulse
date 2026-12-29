package com.reelpulse.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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
import com.reelpulse.app.domain.model.TaperPace
import com.reelpulse.app.domain.model.ThemeMode
import com.reelpulse.app.service.BatteryHealthStatus
import com.reelpulse.app.ui.history.HistoryScreen
import com.reelpulse.app.ui.home.HomeScreen
import com.reelpulse.app.ui.main.ReelPulseUiState
import com.reelpulse.app.ui.settings.SettingsScreen
import com.reelpulse.app.ui.theme.ReelPulseTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
class ReelPulseScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeScreen_displaysQuietPausedStripAndZeroUnderLimitPill() {
        val today = LocalDate.of(2026, 12, 29)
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
                        totalDwellMs = 120_000L,
                        avgDwellMs = 8_500L,
                        streakUpToDay = 2,
                        snoozeUsed = false,
                        enforceBlock = true,
                        sessions = emptyList(),
                        isToday = true,
                    ),
                    accessibilityEnabled = false,
                    batteryHealth = BatteryHealthStatus(true, false, "Android"),
                    resetHour = 4,
                    contentPadding = PaddingValues(),
                    onOpenHistory = {},
                    onOpenSettings = {},
                    onOpenSetup = {},
                    onOpenSnooze = {},
                )
            }
        }

        composeRule.onNodeWithText("Tue, 29 Dec").assertIsDisplayed()
        composeRule.onNodeWithText("Tracking paused").assertIsDisplayed()
        composeRule.onNodeWithText("Enable →").assertIsDisplayed()
        composeRule.onNodeWithText("Today's sessions").assertIsDisplayed()
        composeRule.onNodeWithText("No sessions yet today").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Under limit").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun historyScreen_switchesBetweenMonthAndYearViews() {
        val today = LocalDate.of(2026, 12, 29)
        val ym = YearMonth.from(today)
        val days = (1..ym.lengthOfMonth()).map { d ->
            CalendarDaySummary(ym.atDay(d), if (d == 29) 14 else 0, 0L, 0, 25, false, if (d == 29) DayStatus.HEALTHY else DayStatus.EMPTY, d > 29)
        }
        val bars = (1..31).map { d ->
            MonthDayBarPoint(d, ym.atDay(d), 12, 25, 60_000L, DayStatus.HEALTHY)
        }
        val yearSummaries = (1..12).map { m ->
            MonthSummary(YearMonth.of(2026, m), 250 + m * 5, 9f, 20, 25, 1_000_000L)
        }

        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = false) {
                HistoryScreen(
                    today = today,
                    selectedDate = today,
                    displayedMonth = ym,
                    displayedYear = 2026,
                    availableYears = listOf(2026),
                    selectedDayDetail = DayDetail(today, 14, 25, false, DayStatus.HEALTHY, QuotaLevel.UNDER_LIMIT, 60_000L, 4_200L, 2, false, true, isToday = true),
                    monthInsights = MonthInsights(ym, 12.0f, 14.0f, -14, 372, 1_860_000L, 22, 42, bars, List(24) { 2 }, mapOf(ReelSurfaceType.REELS_TAB to 20), DwellDistribution(5, 15, 5), 25, 31),
                    yearSummaries = yearSummaries,
                    monthDaysProvider = { days },
                    contentPadding = PaddingValues(),
                    onBack = {},
                    onSelectDate = {},
                    onDisplayedMonthChange = {},
                    onSelectYear = {},
                    onExportMonthlyReceipt = {},
                )
            }
        }

        composeRule.onNodeWithText("Dec 2026").assertIsDisplayed()
        composeRule.onNodeWithText("Year").performClick()
        composeRule.onNodeWithText("Reels watched in 2026").assertIsDisplayed()
    }

    @Test
    fun settingsScreen_decreasesLimitSelectsThemeAndCutoutIsland() {
        var requestedLimit = -1
        var selectedIslandMode: IslandMode? = null
        var selectedThemeMode: ThemeMode? = null
        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = true) {
                SettingsScreen(
                    state = ReelPulseUiState(
                        isLoading = false,
                        settings = QuotaSettings(dailyLimit = 25, quotaMode = QuotaMode.FIXED_LIMIT),
                    ),
                    contentPadding = PaddingValues(),
                    onRequestLimitChange = { requestedLimit = it },
                    onUpdateResetHour = {},
                    onUpdateDwellThresholdMs = {},
                    onUpdateIslandMode = { selectedIslandMode = it },
                    onUpdateEnforceBlock = {},
                    onUpdateThemeMode = { selectedThemeMode = it },
                    onExport = {},
                    onClearHistory = {},
                    onOpenSetup = {},
                )
            }
        }

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("25 reels / day"))
        composeRule.onNodeWithContentDescription("Decrease limit").performClick()
        assertEquals(24, requestedLimit)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Cutout"))
        composeRule.onNodeWithText("Cutout").performClick()
        assertEquals(IslandMode.CUTOUT_ISLAND, selectedIslandMode)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Light"))
        composeRule.onNodeWithText("Light").performClick()
        assertEquals(ThemeMode.LIGHT, selectedThemeMode)
    }

    @Test
    fun settingsScreen_updatesAdaptiveTaperPaceAndGoalFloor() {
        var selectedPace: TaperPace? = null
        var updatedFloor = -1
        composeRule.setContent {
            ReelPulseTheme(darkThemeOverride = true) {
                SettingsScreen(
                    state = ReelPulseUiState(
                        isLoading = false,
                        settings = QuotaSettings(quotaMode = QuotaMode.BASELINE_OBSERVATION, goalFloorLimit = 15, taperPace = TaperPace.BALANCED),
                    ),
                    contentPadding = PaddingValues(),
                    onRequestLimitChange = {},
                    onUpdateTaperPace = { selectedPace = it },
                    onUpdateGoalFloorLimit = { updatedFloor = it },
                    onUpdateResetHour = {},
                    onUpdateDwellThresholdMs = {},
                    onUpdateIslandMode = {},
                    onUpdateEnforceBlock = {},
                    onExport = {},
                    onClearHistory = {},
                    onOpenSetup = {},
                )
            }
        }

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Gentle"))
        composeRule.onNodeWithText("Gentle").performClick()
        assertEquals(TaperPace.GENTLE, selectedPace)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("15 / day"))
        composeRule.onNodeWithContentDescription("Increase goal floor").performClick()
        assertEquals(16, updatedFloor)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Smart yield"))
        composeRule.onNodeWithText("Smart yield").assertIsDisplayed()
    }
}
