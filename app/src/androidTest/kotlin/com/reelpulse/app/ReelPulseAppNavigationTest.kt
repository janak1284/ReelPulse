package com.reelpulse.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReelPulseAppNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appShell_separatesHomeTodayFromHistoryAndSettingsWithoutBottomBar() {
        composeRule.waitForIdle()

        val dismissNodes = composeRule.onAllNodesWithText("Dismiss for Now").fetchSemanticsNodes()
        if (dismissNodes.isNotEmpty()) {
            composeRule.onNodeWithText("Dismiss for Now").performClick()
            composeRule.waitForIdle()
        }

        // Home is pure Today: no bottom bar, no "Under limit" pill, no calendar grid
        assertTrue(composeRule.onAllNodesWithText("Today").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Analysis").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Limits").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Under limit").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Today's sessions").assertIsDisplayed()

        // Navigate to History (Calendar + Analytics) via top-right Calendar icon
        composeRule.onNodeWithContentDescription("History").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Month").assertIsDisplayed()
        composeRule.onNodeWithText("Year").assertIsDisplayed()

        // Switch to Year view and verify yearly stats
        composeRule.onNodeWithText("Year").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Best month").assertIsDisplayed()
        composeRule.onNodeWithText("Daily avg").assertIsDisplayed()

        // Open Month picker after switching back to Month
        composeRule.onNodeWithText("Month").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Choose month and year").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Jump to month").assertIsDisplayed()
        composeRule.onNodeWithText("Jan").performClick()
        composeRule.waitForIdle()

        // Return Home via Back
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Today's sessions").assertIsDisplayed()

        // Navigate to Settings via top-right Settings icon
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Limits & Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Quota").assertIsDisplayed()

        val settingsList = SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        composeRule.onNode(settingsList).performScrollToNode(hasText("ReelPulse · Offline & open source"))
        composeRule.onNodeWithText("ReelPulse · Offline & open source").assertIsDisplayed()

        // Return Home via Back
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Today's sessions").assertIsDisplayed()
    }
}
