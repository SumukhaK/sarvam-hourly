package autowakeup

import autowakeup.core.DutyEngine
import autowakeup.core.ProtectionStatus
import autowakeup.core.StandbyBucket
import autowakeup.core.WakeSource
import autowakeup.core.WakeTrigger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class RecoveryTest {
    private val engine = DutyEngine("install-1")

    @Test
    fun `T10 hourly check-in scheduled`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val ports = FakePlatformPorts(now = now, nextExpected = now)
        val decision = engine.decide(ports)
        assertTrue(decision.shouldCheckIn)
        assertNotNull(decision.heartbeat)
        assertEquals(now.plus(Duration.ofHours(1)), decision.heartbeat!!.nextExpectedAt)
        assertEquals(now.plus(Duration.ofHours(1)), decision.nextWakeAt)
    }

    @Test
    fun `T11 reboot reschedules`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val ports = FakePlatformPorts(now = now, nextExpected = now.plus(Duration.ofMinutes(30)))
        val decision = engine.decide(ports, WakeTrigger.BOOT)
        assertNotNull(decision.nextWakeAt, "boot must reschedule")
        assertNotNull(decision.nextWakeSource, "boot must choose a wake source")
    }

    @Test
    fun `T12 exact alarm revoked falls back`() {
        val ports = FakePlatformPorts(exactAlarm = false)
        val decision = engine.decide(ports)
        assertEquals(ProtectionStatus.DEGRADED, decision.status)
        assertNotEquals(ProtectionStatus.PROTECTED, decision.status)
        assertEquals(WakeSource.JOB, decision.nextWakeSource)
    }

    @Test
    fun `T13 fingerprint change detected`() {
        val ports = FakePlatformPorts(storedFingerprint = "fp-1", fingerprint = "fp-2")
        val decision = engine.decide(ports)
        assertEquals(ProtectionStatus.UNKNOWN, decision.status)
        assertTrue(decision.detectionAlert, "fingerprint change must trigger detection")
    }

    @Test
    fun `T14 permission reset detected`() {
        val ports = FakePlatformPorts(
            storedPermissions = mapOf("POST_NOTIFICATIONS" to true),
            permissions = mapOf("POST_NOTIFICATIONS" to false)
        )
        val decision = engine.decide(ports)
        assertEquals(ProtectionStatus.UNKNOWN, decision.status)
        assertTrue(decision.detectionAlert, "permission reset must trigger detection")
    }

    @Test
    fun `T15 restricted bucket no false protected`() {
        val ports = FakePlatformPorts(bucket = StandbyBucket.RESTRICTED)
        val decision = engine.decide(ports)
        assertEquals(ProtectionStatus.DEGRADED, decision.status)
        assertNotEquals(ProtectionStatus.PROTECTED, decision.status)
    }
}
