package autowakeup

import autowakeup.core.DutyEngine
import autowakeup.core.ProtectionStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class HonestyTest {
    private val engine = DutyEngine("install-1")

    @Test
    fun `T06 force stop is never recovery`() {
        val ports = FakePlatformPorts(sdkInt = 35, forceStopped = true)
        val decision = engine.decide(ports)
        assertEquals(ProtectionStatus.FORCE_STOPPED, decision.status)
        assertNotEquals(ProtectionStatus.PROTECTED, decision.status)
        assertFalse(decision.shouldCheckIn, "force stop must not count as a check-in")
        assertNull(decision.heartbeat)
    }

    @Test
    fun `T07 unknown state is reported unknown`() {
        val missing = FakePlatformPorts(
            permissions = mapOf("POST_NOTIFICATIONS" to false),
            storedPermissions = mapOf("POST_NOTIFICATIONS" to false)
        )
        assertEquals(ProtectionStatus.UNKNOWN, engine.decide(missing).status)

        val stale = FakePlatformPorts(lastCheckIn = null)
        assertEquals(ProtectionStatus.UNKNOWN, engine.decide(stale).status)
    }

    @Test
    fun `T08 no false alarm during normal sleep`() {
        val t0 = Instant.parse("2026-12-25T00:00:00Z")
        val ports = FakePlatformPorts(
            now = t0.plus(Duration.ofMinutes(90)),
            lastCheckIn = t0,
            nextExpected = t0.plus(Duration.ofHours(1)),
            doze = true
        )
        val decision = engine.decide(ports)
        assertFalse(decision.detectionAlert, "normal Doze gap within window must not alert")
    }

    @Test
    fun `T09 real gap alerts within 3h`() {
        val t0 = Instant.parse("2026-12-25T00:00:00Z")
        val ports = FakePlatformPorts(
            now = t0.plus(Duration.ofHours(1)).plus(Duration.ofHours(3)).plusSeconds(1),
            lastCheckIn = t0,
            nextExpected = t0.plus(Duration.ofHours(1))
        )
        val decision = engine.decide(ports)
        assertTrue(decision.detectionAlert, "gap beyond next_expected + 3h must alert")
    }
}
