package io.github.npv2k1.openskpower.automation

import io.github.npv2k1.openskpower.data.SweepStepConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutomationControllerTest {
    @Test
    fun countdownExecutesAndStopsOnDisconnect() = runTest {
        var connected = true
        val outputCalls = mutableListOf<Boolean>()
        val alerts = mutableListOf<String>()

        val controller = TimerController(
            scope = this,
            isConnected = { connected },
            setOutput = { on -> outputCalls += on; true },
            getSchedules = { emptyList() },
            onStoppedAlert = { title, _ -> alerts += title },
            tickIntervalMs = 100L
        )

        // Normal countdown completes and calls setOutput(false)
        controller.startCountdown(durationSeconds = 3, turnOn = false)
        advanceTimeBy(350L)
        runCurrent()
        assertEquals(listOf(false), outputCalls)
        assertFalse(controller.state.value.countdownActive)
        assertTrue(alerts.isEmpty())

        // Disconnect aborts countdown without sending command and emits alert
        outputCalls.clear()
        controller.startCountdown(durationSeconds = 5, turnOn = true)
        advanceTimeBy(150L)
        runCurrent()
        connected = false
        advanceTimeBy(200L)
        runCurrent()
        assertTrue(outputCalls.isEmpty())
        assertFalse(controller.state.value.countdownActive)
        assertEquals(1, alerts.size)
    }

    @Test
    fun cycleStopsImmediatelyWhenConnectionLost() = runTest {
        var connected = true
        val outputCalls = mutableListOf<Boolean>()
        val alerts = mutableListOf<String>()

        val controller = TimerController(
            scope = this,
            isConnected = { connected },
            setOutput = { on -> outputCalls += on; true },
            getSchedules = { emptyList() },
            onStoppedAlert = { title, _ -> alerts += title },
            tickIntervalMs = 100L
        )

        controller.startCycle(onSeconds = 2, offSeconds = 2, totalCycles = 3)
        runCurrent()
        assertEquals(listOf(true), outputCalls)
        connected = false
        advanceTimeBy(150L)
        runCurrent()
        assertFalse(controller.state.value.cycleActive)
        assertEquals(1, alerts.size)
    }

    @Test
    fun sweepRunsAllStepsWithRepeatAndAbortsOnDisconnect() = runTest {
        var connected = true
        val applied = mutableListOf<Pair<Double, Double>>()
        val alerts = mutableListOf<String>()

        val sweep = SweepController(
            scope = this,
            isConnected = { connected },
            applyStep = { v, i -> applied += (v to i); true },
            setOutputOff = { true },
            onStoppedAlert = { title, _ -> alerts += title },
            tickIntervalMs = 100L
        )

        val steps = listOf(
            SweepStepConfig(5.0, 1.0, 1),
            SweepStepConfig(12.0, 2.0, 1)
        )
        sweep.start(steps, repeatCount = 2)
        advanceTimeBy(600L)
        runCurrent()
        assertEquals(SweepRunStatus.COMPLETED, sweep.state.value.status)
        assertEquals(listOf(5.0 to 1.0, 12.0 to 2.0, 5.0 to 1.0, 12.0 to 2.0), applied)
        assertTrue(alerts.isEmpty())

        // Now test disconnect abort
        applied.clear()
        sweep.start(steps, repeatCount = 2)
        runCurrent()
        assertEquals(listOf(5.0 to 1.0), applied)
        connected = false
        advanceTimeBy(150L)
        runCurrent()
        assertEquals(SweepRunStatus.STOPPED_ERROR, sweep.state.value.status)
        assertEquals(1, alerts.size)
    }
}
