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
import com.reelpulse.app.domain.model.IslandMode
import com.reelpulse.app.domain.model.QuotaMode
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.model.TaperPace
import com.reelpulse.app.domain.model.ThemeMode
import com.reelpulse.app.ui.main.ReelPulseUiState
import com.reelpulse.app.ui.settings.SettingsScreen
import com.reelpulse.app.ui.theme.ReelPulseTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReelPulseFullSettingsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun fullSettings_decreasesLimitSelectsThemeCutoutIslandAndHasZeroLiteToggle() {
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

        // No Precision | Lite engine toggle in full flavor
        assertTrue(composeRule.onAllNodesWithText("Precision").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Lite").fetchSemanticsNodes().isEmpty())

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
    fun fullSettings_updatesAdaptiveTaperPaceGoalFloorAndShowsDiagnostics200Cap() {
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

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Opt-in diagnostic log"))
        composeRule.onNodeWithText("Local buffer of last 200 transitions (0/200)").assertIsDisplayed()
    }
}
