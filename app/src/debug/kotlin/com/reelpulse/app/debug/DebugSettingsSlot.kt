package com.reelpulse.app.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelpulse.app.ui.components.DestructiveButton
import com.reelpulse.app.ui.components.HairlineDivider
import com.reelpulse.app.ui.components.PrimaryButton
import com.reelpulse.app.ui.components.SecondaryButton
import com.reelpulse.app.ui.theme.ReelPulseTheme
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch

/**
 * Debug-only Settings section exposing [ReelEventSimulator] and [CalendarHistorySeeder].
 * Borderless editorial layout; strictly excluded from release builds.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebugSettingsSlot(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val simulator = remember(context) {
        runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                DebugHarnessEntryPoint::class.java,
            ).reelEventSimulator()
        }.getOrNull()
    } ?: return

    val seeder = remember(context) {
        runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                SeederHarnessEntryPoint::class.java,
            ).calendarHistorySeeder()
        }.getOrNull()
    }

    val colors = ReelPulseTheme.colors
    val status by simulator.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Reel Event Simulator",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            Text(
                text = "Debug only",
                style = MaterialTheme.typography.labelSmall,
                color = colors.accent,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = status.lastMessage,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Watches ${status.totalSimulatedWatches} · Skips ${status.rapidSkipsRejected} · Back-scrolls ${status.backScrollsDeduped} · Conflict ${if (status.conflictActive) "on" else "off"}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
        )

        Spacer(modifier = Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SecondaryButton(
                text = "Rapid Skip",
                onClick = { scope.launch { simulator.runScenario(ReelEventSimulator.SCENARIO_RAPID_SKIP) } },
            )
            SecondaryButton(
                text = "Watch +1",
                onClick = { scope.launch { simulator.runScenario(ReelEventSimulator.SCENARIO_NORMAL_WATCH, count = 1) } },
            )
            SecondaryButton(
                text = "Back-Scroll",
                onClick = { scope.launch { simulator.runScenario(ReelEventSimulator.SCENARIO_BACK_SCROLL) } },
            )
            SecondaryButton(
                text = "80% Warning",
                onClick = { scope.launch { simulator.runScenario(ReelEventSimulator.SCENARIO_WARNING_80) } },
                contentColor = colors.accent,
            )
            SecondaryButton(
                text = "100% Block",
                onClick = { scope.launch { simulator.runScenario(ReelEventSimulator.SCENARIO_BLOCK_100) } },
                contentColor = colors.accent,
            )
            SecondaryButton(
                text = if (status.conflictActive) "Clear Conflict" else "Island Conflict",
                onClick = {
                    val target = if (status.conflictActive) {
                        ReelEventSimulator.SCENARIO_CLEAR_CONFLICT
                    } else {
                        ReelEventSimulator.SCENARIO_ISLAND_CONFLICT
                    }
                    scope.launch { simulator.runScenario(target) }
                },
            )
        }
        if (seeder != null) {
            HairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
            SecondaryButton(
                text = "Seed 60-Day Calendar History",
                onClick = { scope.launch { seeder.seed60Days() } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HairlineDivider(modifier = Modifier.padding(vertical = 4.dp))
        DestructiveButton(
            text = "Reset Simulated History",
            onClick = { scope.launch { simulator.runScenario(ReelEventSimulator.SCENARIO_RESET_TODAY) } },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Debug-only in-app preview overlay driven by `com.reelpulse.app.DEBUG_SIMULATE_REEL`
 * scenarios: `COLLAPSED_PILL`, `EXPANDED_CARD`, `YIELDED`, `BLOCKED`, `CLEAR_PREVIEW`.
 */
@Composable
fun DebugIslandPreviewSlot(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val simulator = remember(context) {
        runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                DebugHarnessEntryPoint::class.java,
            ).reelEventSimulator()
        }.getOrNull()
    } ?: return

    val status by simulator.status.collectAsStateWithLifecycle()
    val preview = status.previewState ?: return
    val colors = ReelPulseTheme.colors
    val scope = rememberCoroutineScope()
    val dismiss = {
        scope.launch { simulator.runScenario(ReelEventSimulator.SCENARIO_CLEAR_PREVIEW) }
        Unit
    }

    when (preview) {
        "COLLAPSED_PILL" -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF09090B))
                        .border(1.dp, Color(0xFF222226), RoundedCornerShape(999.dp))
                        .clickable(onClick = dismiss)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "14",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                        color = Color(0xFFF4F4F5),
                    )
                    Spacer(modifier = Modifier.width(28.dp))
                    Text(
                        text = "reels",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                        color = Color(0xFFF4F4F5),
                    )
                }
            }
        }

        "EXPANDED_CARD" -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF141417))
                        .border(0.5.dp, Color(0xFF222226), RoundedCornerShape(18.dp))
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "22 / 25 reels",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color(0xFFE5484D),
                        )
                        Text(
                            text = "Close",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF8E8E93),
                            modifier = Modifier.clickable(onClick = dismiss),
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "5 in session (2m 10s) · Goal 15/day",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF8E8E93),
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(Color(0xFF222226))) {
                        Box(modifier = Modifier.fillMaxWidth(0.88f).height(2.dp).background(Color(0xFFE5484D)))
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(Color(0xFF222226)))
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Text("Open Analytics", style = MaterialTheme.typography.labelLarge, color = Color(0xFFF4F4F5))
                        Text("Exit Reels", style = MaterialTheme.typography.labelLarge, color = Color(0xFF8E8E93))
                    }
                }
            }
        }

        "YIELDED" -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 8.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Text(
                    text = "Island yielded to active call/alert",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceElevated)
                        .clickable(onClick = dismiss)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        "BLOCKED" -> {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .background(colors.bgCanvas)
                    .padding(horizontal = 28.dp, vertical = 40.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "25 / 25",
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 48.sp, lineHeight = 52.sp),
                    color = colors.accent,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Daily Reels limit reached",
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "DMs, Feed, and Stories remain open until 04:00.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(28.dp))
                HairlineDivider()
                Spacer(modifier = Modifier.height(24.dp))
                PrimaryButton(
                    text = "Exit Reels",
                    onClick = dismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                SecondaryButton(
                    text = "Open History",
                    onClick = dismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
                DestructiveButton(
                    text = "Emergency +5 Snooze →",
                    onClick = dismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
