package com.reelpulse.app.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reelpulse.app.domain.model.QuotaSettings
import com.reelpulse.app.domain.quota.QuotaPolicyEngine
import com.reelpulse.app.service.AccessibilityServiceStatus
import com.reelpulse.app.service.BankingPauseTileService
import com.reelpulse.app.service.BatteryHealthStatus
import com.reelpulse.app.service.ServiceHealthMonitor
import com.reelpulse.app.ui.components.HairlineDivider
import com.reelpulse.app.ui.components.PrimaryButton
import com.reelpulse.app.ui.components.SecondaryButton
import com.reelpulse.app.ui.theme.ReelPulseMotion
import com.reelpulse.app.ui.theme.ReelPulseTheme
import com.reelpulse.app.ui.theme.pressScale
import com.reelpulse.app.ui.theme.rememberReducedMotion
import kotlinx.coroutines.delay

/**
 * Consistent flat secondary action button for Onboarding steps:
 * 48dp height, 12dp radius, flat surfaceSecondary fill, Primary Ink text.
 */
@Composable
private fun SetupActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ReelPulseTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale(interactionSource),
        shape = RoundedCornerShape(12.dp),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.surfaceSecondary,
            contentColor = colors.textPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun SetupStepHeader(
    title: String,
    statusText: String? = null,
) {
    val colors = ReelPulseTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        if (statusText != null) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = colors.textSecondary,
            )
        }
    }
}

/**
 * Borderless elevated modal setup sheet adhering to the monochrome editorial DESIGN.md.
 * - Consistent 24dp vertical rhythm around each 0.5dp hairline divider.
 * - Flat 48dp / 12dp secondary action buttons; solid Primary Ink reserved exclusively
 *   for the primary incomplete setup step.
 * - Pinned bottom bar separated by a 0.5dp hairline holding Done / Dismiss.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupGuideBottomSheet(
    accessibilityEnabled: Boolean,
    postNotificationsGranted: Boolean = true,
    promotedLiveUpdatesAllowed: Boolean = false,
    notificationListenerEnabled: Boolean = false,
    batteryHealth: BatteryHealthStatus = BatteryHealthStatus(
        isIgnoringBatteryOptimizations = true,
        isAggressiveOem = false,
        oemLabel = "Android",
    ),
    onRefreshPermissions: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { onRefreshPermissions() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceElevated,
        contentColor = colors.textPrimary,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
            ) {
                Text(
                    text = "Enable Instagram-Only Tracking",
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Runs only while Instagram is on screen. Zero standby battery and zero internet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )

                Spacer(modifier = Modifier.height(24.dp))
                HairlineDivider()

                // Step 1
                Column(modifier = Modifier.padding(vertical = 24.dp)) {
                    SetupStepHeader(title = "1. Allow restricted settings")
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "On Android 13–16 sideloads: tap ReelPulse in Accessibility Settings once → dismiss the Restricted dialog → open App Info → ⋮ → Allow restricted settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    SetupActionButton(
                        text = "Open App Info",
                        onClick = {
                            AccessibilityServiceStatus.launchSafely(
                                context,
                                AccessibilityServiceStatus.openAppDetailsForRestrictedSettings(context),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                HairlineDivider()

                // Step 2
                Column(modifier = Modifier.padding(vertical = 24.dp)) {
                    SetupStepHeader(
                        title = "2. Turn on Accessibility Service",
                        statusText = if (accessibilityEnabled) "Active" else null,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Enable ReelPulse Reel Counter under Installed services.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    if (!accessibilityEnabled) {
                        Spacer(modifier = Modifier.height(12.dp))
                        PrimaryButton(
                            text = "Enable Accessibility Service",
                            onClick = {
                                AccessibilityServiceStatus.launchSafely(
                                    context,
                                    AccessibilityServiceStatus.openAccessibilitySettings(context),
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                HairlineDivider()

                // Step 3
                Column(modifier = Modifier.padding(vertical = 24.dp)) {
                    val allNotifActive = (postNotificationsGranted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) &&
                        promotedLiveUpdatesAllowed && notificationListenerEnabled
                    SetupStepHeader(
                        title = "3. Live Updates & coexistence",
                        statusText = if (allNotifActive) "On" else null,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Optional notifications and island detection near the camera cutout.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    val needsNotifPerm = !postNotificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    if (needsNotifPerm || !promotedLiveUpdatesAllowed || !notificationListenerEnabled) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (needsNotifPerm) {
                                SetupActionButton(
                                    text = "Allow Notifications",
                                    onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (!promotedLiveUpdatesAllowed) {
                                SetupActionButton(
                                    text = "Enable Live Updates",
                                    onClick = {
                                        AccessibilityServiceStatus.launchSafely(
                                            context,
                                            AccessibilityServiceStatus.openPromotedNotificationSettings(context),
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (!notificationListenerEnabled) {
                                SetupActionButton(
                                    text = "Detect Other Islands",
                                    onClick = {
                                        AccessibilityServiceStatus.launchSafely(
                                            context,
                                            AccessibilityServiceStatus.openNotificationListenerSettings(context),
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                HairlineDivider()

                // Step 4
                Column(modifier = Modifier.padding(vertical = 24.dp)) {
                    SetupStepHeader(
                        title = "4. Battery resilience (${batteryHealth.oemLabel})",
                        statusText = if (!batteryHealth.needsAttention) "Active" else null,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (batteryHealth.needsAttention) {
                            "Set battery usage to Unrestricted so tracking stays active between sessions."
                        } else {
                            "Unrestricted battery is active."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    if (batteryHealth.needsAttention) {
                        Spacer(modifier = Modifier.height(12.dp))
                        SetupActionButton(
                            text = "Allow Unrestricted Battery",
                            onClick = { ServiceHealthMonitor.launchBatterySettingsSafely(context) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                HairlineDivider()

                // Step 5
                Column(modifier = Modifier.padding(top = 24.dp)) {
                    SetupStepHeader(title = "5. Banking & UPI apps")
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Some Indian banking and UPI apps block access when any Accessibility Service is enabled. Add the 1-tap Pause tile to turn tracking off before paying.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    SetupActionButton(
                        text = "Add pause tile",
                        onClick = { BankingPauseTileService.requestAddTile(context) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Pinned Bottom Bar separated by 0.5dp hairline
            HairlineDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceElevated)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = if (accessibilityEnabled) "Done" else "Dismiss for Now",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = colors.textPrimary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MindfulSnoozeSheet(
    snoozeUsedToday: Boolean,
    onGrantSnooze: (cooldownElapsedMs: Long, intention: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ReelPulseTheme.colors
    val reducedMotion = rememberReducedMotion()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var remainingSec by remember { mutableIntStateOf(30) }
    var intention by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (remainingSec > 0) {
            delay(1_000L)
            remainingSec--
        }
    }

    val cooldownElapsedMs = (30 - remainingSec) * 1_000L
    val progress by animateFloatAsState(
        targetValue = (cooldownElapsedMs.toFloat() / 30_000f).coerceIn(0f, 1f),
        animationSpec = if (reducedMotion) snap() else ReelPulseMotion.SmoothSpring,
        label = "snoozeProgress",
    )
    val canUnlock = QuotaPolicyEngine.canGrantEmergencySnooze(
        snoozeUsedToday = snoozeUsedToday,
        cooldownElapsedMs = cooldownElapsedMs,
        intentionText = intention,
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceElevated,
        contentColor = colors.textPrimary,
        tonalElevation = 0.dp,
        dragHandle = null,
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (snoozeUsedToday) "Daily Snooze Used" else "Pause & State Your Intention",
                style = MaterialTheme.typography.headlineLarge,
                color = colors.textPrimary,
            )

            if (snoozeUsedToday) {
                Text(
                    text = "You already used today's single +5 emergency extension. Reels stay paused until your daily reset.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            } else {
                Text(
                    text = "Wait 30 seconds and write a brief reason before unlocking 5 extra Reels.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )

                Text(
                    text = if (remainingSec > 0) String.format(java.util.Locale.US, "Cooldown: 00:%02d", remainingSec) else "Cooldown complete",
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (remainingSec > 0) colors.accent else colors.textPrimary,
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(colors.dividerHairline),
                ) {
                    if (progress > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(if (remainingSec > 0) colors.accent else colors.textPrimary),
                        )
                    }
                }

                OutlinedTextField(
                    value = intention,
                    onValueChange = { intention = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Reason (min 8 characters)") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.textPrimary,
                        unfocusedBorderColor = colors.dividerHairline,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedLabelColor = colors.textPrimary,
                        unfocusedLabelColor = colors.textSecondary,
                        focusedContainerColor = colors.bgCanvas,
                        unfocusedContainerColor = colors.bgCanvas,
                    ),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SecondaryButton(
                        text = "Stay Off",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    PrimaryButton(
                        text = "Unlock +${QuotaSettings.EMERGENCY_SNOOZE_BONUS}",
                        onClick = { onGrantSnooze(cooldownElapsedMs, intention) },
                        enabled = canUnlock,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
