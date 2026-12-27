package autowakeup.android

import autowakeup.core.EngineDecision
import autowakeup.core.ForceStopState
import autowakeup.core.Heartbeat
import autowakeup.core.JobDiagnosis
import autowakeup.core.ProtectionStatus
import autowakeup.core.WakeSource
import autowakeup.core.WakeTrigger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class AutoWakeupManagerTest {
    private val now = Instant.parse("2026-12-25T00:00:00Z")
    private val heartbeat = Heartbeat("install-1", now, now.plusSeconds(3600))
    private val decision = EngineDecision(
        status = ProtectionStatus.PROTECTED,
        forceStopState = ForceStopState.NOT_FORCE_STOPPED,
        jobDiagnosis = JobDiagnosis.KNOWN,
        shouldCheckIn = true,
        heartbeat = heartbeat,
        nextWakeAt = now.plusSeconds(3600),
        nextWakeSource = WakeSource.ALARM,
        detectionAlert = false,
        reasons = listOf("ok")
    )

    private fun manager(
        runner: (WakeTrigger) -> EngineDecision = { decision },
        statusReader: () -> ProtectionStatus = { ProtectionStatus.PROTECTED },
        heartbeatReader: () -> Heartbeat? = { heartbeat },
        scheduler: (Instant, WakeSource) -> Unit = { _, _ -> }
    ) = AutoWakeupManager(runner, statusReader, heartbeatReader, scheduler)

    @Test
    fun `checkIn delegates to runner`() {
        var seen: WakeTrigger? = null
        val result = manager(runner = { trigger -> seen = trigger; decision }).checkIn(WakeTrigger.ALARM)
        assertEquals(WakeTrigger.ALARM, seen)
        assertEquals(decision, result)
    }

    @Test
    fun `status and lastHeartbeat read persisted state`() {
        val manager = manager(
            statusReader = { ProtectionStatus.DEGRADED },
            heartbeatReader = { heartbeat }
        )
        assertEquals(ProtectionStatus.DEGRADED, manager.status())
        assertEquals(heartbeat, manager.lastHeartbeat())
    }

    @Test
    fun `status and lastHeartbeat handle missing state`() {
        val manager = manager(
            statusReader = { ProtectionStatus.UNKNOWN },
            heartbeatReader = { null }
        )
        assertEquals(ProtectionStatus.UNKNOWN, manager.status())
        assertNull(manager.lastHeartbeat())
    }

    @Test
    fun `scheduleNextWake delegates to scheduler`() {
        var scheduledAt: Instant? = null
        var scheduledSource: WakeSource? = null
        val manager = manager(scheduler = { at, source ->
            scheduledAt = at
            scheduledSource = source
        })
        manager.scheduleNextWake(now, WakeSource.JOB)
        assertEquals(now, scheduledAt)
        assertEquals(WakeSource.JOB, scheduledSource)
    }

    @Test
    fun `singleton lifecycle`() {
        AutoWakeupManager.resetForTesting()
        assertFalse(AutoWakeupManager.isInitialized())
        assertThrows(IllegalStateException::class.java) { AutoWakeupManager.getInstance() }

        val manager = manager()
        AutoWakeupManager.setInstanceForTesting(manager)
        assertTrue(AutoWakeupManager.isInitialized())
        assertEquals(manager, AutoWakeupManager.getInstance())

        AutoWakeupManager.resetForTesting()
        assertFalse(AutoWakeupManager.isInitialized())
    }
}
