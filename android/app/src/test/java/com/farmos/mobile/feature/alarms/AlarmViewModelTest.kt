package com.farmos.mobile.feature.alarms

import com.farmos.mobile.data.alarms.AlarmCheck
import com.farmos.mobile.data.alarms.AlarmSource
import com.farmos.mobile.data.alarms.HubAlarm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AlarmViewModelTest {
    private class FakeSource(
        var answer: AlarmCheck = AlarmCheck.Offline,
        var ackResult: Result<Unit> = Result.success(Unit)
    ) : AlarmSource {
        var acked = mutableListOf<Int>()
        override suspend fun check(): AlarmCheck = answer
        override suspend fun acknowledge(id: Int): Result<Unit> {
            acked.add(id)
            return ackResult
        }
    }

    private fun alarm(id: Int) = HubAlarm(
        id = id, serial = "KIT1", point = "do_falling", value = 1.8, severity = "critical",
        message = "Pond oxygen low", firstStep = "Turn on the aerator", place = "Pond 2", rings = true,
        acknowledgedBy = null, triggeredAt = 0L
    )

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun goingStopsRingingButKeepsTheBar_andItRingsAgainAfterTenMinutes() = runTest {
        val source = FakeSource(AlarmCheck.Active(listOf(alarm(1))))
        val vm = AlarmViewModel(source)
        var time = 1_000_000L
        vm.now = { time }

        vm.refresh()
        assertEquals(1, vm.state.value.ringing?.id)

        vm.acknowledge()
        assertNull("ringing stops after I'm going", vm.state.value.ringing)
        assertEquals("the bar stays until resolved", 1, vm.state.value.bar.size)

        vm.refresh()
        assertNull("it does not ring again immediately", vm.state.value.ringing)

        time += AlarmViewModel.RESUPPRESS_MS + 1
        vm.refresh()
        assertEquals("it rings again after ten minutes", 1, vm.state.value.ringing?.id)
    }

    @Test
    fun aFailedGoingKeepsRingingAndSaysItWasNotSaved() = runTest {
        val source = FakeSource(AlarmCheck.Active(listOf(alarm(1))), Result.failure(IllegalStateException("offline")))
        val vm = AlarmViewModel(source)
        vm.refresh()
        vm.acknowledge()
        assertEquals(1, vm.state.value.ringing?.id)
        assertTrue(vm.state.value.ackError)
    }

    @Test
    fun noContactIsNotAllClear() = runTest {
        val vm = AlarmViewModel(FakeSource(AlarmCheck.Offline))
        vm.refresh()
        assertEquals(AlarmCheck.Offline, vm.state.value.check)
        assertNull(vm.state.value.ringing)
        assertFalse("offline is never shown as clear", vm.state.value.check is AlarmCheck.Clear)
    }

    @Test
    fun goingOfflineWhileRingingDoesNotSilenceIt() = runTest {
        val source = FakeSource(AlarmCheck.Active(listOf(alarm(1))))
        val vm = AlarmViewModel(source)
        vm.refresh()
        source.answer = AlarmCheck.Offline
        vm.refresh()
        assertEquals(1, vm.state.value.ringing?.id)
    }

    @Test
    fun aResolvedAlarmClearsTheBar() = runTest {
        val source = FakeSource(AlarmCheck.Active(listOf(alarm(1))))
        val vm = AlarmViewModel(source)
        vm.refresh()
        source.answer = AlarmCheck.Clear
        vm.refresh()
        assertTrue(vm.state.value.bar.isEmpty())
        assertNull(vm.state.value.ringing)
        assertEquals(AlarmCheck.Clear, vm.state.value.check)
    }

    @Test
    fun twoAlarmsAtOnceBothCountInTheBarAndRingOneAfterTheOther() = runTest {
        val source = FakeSource(AlarmCheck.Active(listOf(alarm(1), alarm(2))))
        val vm = AlarmViewModel(source)
        vm.refresh()
        assertEquals("the red bar counts both alarms", 2, vm.state.value.bar.size)
        assertEquals("the first one takes over the screen", 1, vm.state.value.ringing?.id)

        vm.acknowledge()
        assertNull("the answered alarm stops ringing", vm.state.value.ringing)
        vm.refresh()
        assertEquals("the second alarm rings next", 2, vm.state.value.ringing?.id)
        assertEquals("the bar still counts both until they are resolved", 2, vm.state.value.bar.size)
    }
}
