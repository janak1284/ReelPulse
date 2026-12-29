package com.reelpulse.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reelpulse.app.debug.DebugHarnessEntryPoint
import com.reelpulse.app.debug.ReelEventSimulator
import com.reelpulse.app.domain.model.QuotaLevel
import com.reelpulse.app.service.ActiveLiveAlertRegistry
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReelEventSimulatorInstrumentedTest {

    private lateinit var simulator: ReelEventSimulator

    @Before
    fun setUp() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            simulator = EntryPointAccessors.fromApplication(
                context,
                DebugHarnessEntryPoint::class.java,
            ).reelEventSimulator()
            simulator.runScenario(ReelEventSimulator.SCENARIO_RESET_TODAY)
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            simulator.runScenario(ReelEventSimulator.SCENARIO_RESET_TODAY)
        }
    }

    @Test
    fun simulator_coversAllDeterministicScenarios() {
        runBlocking {
        // 1. Rapid skip (< dwell threshold) must NOT count
        val skipRes = simulator.runScenario(ReelEventSimulator.SCENARIO_RAPID_SKIP, dwellMs = 300L)
        assertTrue(skipRes.ok)
        assertEquals(0, skipRes.deltaCounted)
        assertEquals(0, skipRes.watchedCount)

        // 2. Normal watch must increment by 1
        val watchRes = simulator.runScenario(
            scenario = ReelEventSimulator.SCENARIO_NORMAL_WATCH,
            count = 1,
            dwellMs = 8_000L,
            fingerprint = "inst_fp_001",
        )
        assertTrue(watchRes.ok)
        assertEquals(1, watchRes.deltaCounted)
        assertEquals(1, watchRes.watchedCount)

        // 3. Back-scroll duplicate must NOT double-count
        val backRes = simulator.runScenario(
            scenario = ReelEventSimulator.SCENARIO_BACK_SCROLL,
            fingerprint = "inst_fp_001",
        )
        assertTrue(backRes.ok)
        assertEquals(0, backRes.deltaCounted)
        assertEquals(1, backRes.watchedCount)

        // 4. 80% warning trigger (limit = 10 -> watched = 8)
        val warnRes = simulator.runScenario(
            scenario = ReelEventSimulator.SCENARIO_WARNING_80,
            limitOverride = 10,
        )
        assertTrue(warnRes.ok)
        assertEquals(8, warnRes.watchedCount)
        assertEquals(QuotaLevel.APPROACHING_WARNING.name, warnRes.quotaLevel)
        assertFalse(warnRes.isBlocked)

        // 5. 100% block trigger (limit = 10 -> watched = 10)
        val blockRes = simulator.runScenario(
            scenario = ReelEventSimulator.SCENARIO_BLOCK_100,
            limitOverride = 10,
        )
        assertTrue(blockRes.ok)
        assertEquals(10, blockRes.watchedCount)
        assertTrue(blockRes.isBlocked)

        // 6. Island conflict state toggle
        val conflictOn = simulator.runScenario(ReelEventSimulator.SCENARIO_ISLAND_CONFLICT)
        assertTrue(conflictOn.ok)
        assertTrue(conflictOn.conflictActive)
        assertTrue(ActiveLiveAlertRegistry.hasExternalAlert())

        val conflictOff = simulator.runScenario(ReelEventSimulator.SCENARIO_CLEAR_CONFLICT)
        assertTrue(conflictOff.ok)
        assertFalse(conflictOff.conflictActive)
        assertFalse(ActiveLiveAlertRegistry.hasExternalAlert())
        }
    }
}
