package com.reelpulse.app.debug

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.reelpulse.app.domain.model.ReelSurfaceType
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Debug-only BroadcastReceiver enabling deterministic Reel simulation over ADB:
 *
 * ```
 * adb shell am broadcast \
 *   -a com.reelpulse.app.DEBUG_SIMULATE_REEL \
 *   -n com.reelpulse.app/.debug.ReelEventSimulatorReceiver \
 *   --es scenario normal_watch --ei count 3 --el dwell_ms 8000
 * ```
 */
@AndroidEntryPoint
class ReelEventSimulatorReceiver : BroadcastReceiver() {

    @Inject
    lateinit var simulator: ReelEventSimulator

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReelEventSimulator.ACTION_SIMULATE_REEL) return

        val pendingResult = goAsync()
        val scenario = intent.getStringExtra(ReelEventSimulator.EXTRA_SCENARIO)
            ?: ReelEventSimulator.SCENARIO_NORMAL_WATCH
        val count = intent.getIntExtra(ReelEventSimulator.EXTRA_COUNT, 1)
        val dwellMs = intent.getLongExtra(ReelEventSimulator.EXTRA_DWELL_MS, 8_000L)
        val surfaceName = intent.getStringExtra(ReelEventSimulator.EXTRA_SURFACE)
        val surface = surfaceName?.let { name ->
            runCatching { ReelSurfaceType.valueOf(name.uppercase()) }.getOrNull()
        } ?: ReelSurfaceType.REELS_TAB
        val limitOverride = if (intent.hasExtra(ReelEventSimulator.EXTRA_LIMIT)) {
            intent.getIntExtra(ReelEventSimulator.EXTRA_LIMIT, 25)
        } else {
            null
        }
        val fingerprint = intent.getStringExtra(ReelEventSimulator.EXTRA_FINGERPRINT)

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val result = simulator.runScenario(
                    scenario = scenario,
                    count = count,
                    dwellMs = dwellMs,
                    surface = surface,
                    limitOverride = limitOverride,
                    fingerprint = fingerprint,
                )
                Log.i(TAG, "Simulated [$scenario]: ${result.toJson()}")
                pendingResult.resultCode = if (result.ok) Activity.RESULT_OK else Activity.RESULT_CANCELED
                pendingResult.resultData = result.toJson()
            } catch (t: Throwable) {
                Log.e(TAG, "Simulator error for scenario=$scenario", t)
                pendingResult.resultCode = Activity.RESULT_CANCELED
                pendingResult.resultData = "{\"ok\":false,\"error\":\"${t.message?.replace("\"", "'")}\"}"
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ReelEventSimReceiver"
    }
}
