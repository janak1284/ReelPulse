package com.reelpulse.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelpulse.app.domain.model.ThemeMode
import com.reelpulse.app.ui.main.ReelPulseViewModel
import com.reelpulse.app.ui.theme.ReelPulseTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var openSnoozeState by mutableStateOf(false)
    private var openAnalyticsState by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        openSnoozeState = intent?.getBooleanExtra(EXTRA_OPEN_SNOOZE, false) ?: false
        openAnalyticsState = intent?.getBooleanExtra(EXTRA_OPEN_ANALYTICS, false) ?: false
        if (openSnoozeState) intent?.removeExtra(EXTRA_OPEN_SNOOZE)
        if (openAnalyticsState) intent?.removeExtra(EXTRA_OPEN_ANALYTICS)

        setContent {
            val viewModel: ReelPulseViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val useDark = when (state.settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            LaunchedEffect(useDark) {
                val barStyle = if (useDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
            }

            ReelPulseTheme(
                themeMode = state.settings.themeMode,
                darkThemeOverride = useDark,
            ) {
                ReelPulseAppShell(
                    openSnoozeInitially = openSnoozeState,
                    onConsumeOpenSnooze = { openSnoozeState = false },
                    openAnalyticsInitially = openAnalyticsState,
                    onConsumeOpenAnalytics = { openAnalyticsState = false },
                    viewModel = viewModel,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_SNOOZE, false)) {
            openSnoozeState = true
            intent.removeExtra(EXTRA_OPEN_SNOOZE)
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_ANALYTICS, false)) {
            openAnalyticsState = true
            intent.removeExtra(EXTRA_OPEN_ANALYTICS)
        }
    }

    companion object {
        const val EXTRA_OPEN_SNOOZE = "com.reelpulse.app.EXTRA_OPEN_SNOOZE"
        const val EXTRA_OPEN_ANALYTICS = "com.reelpulse.app.EXTRA_OPEN_ANALYTICS"
    }
}
