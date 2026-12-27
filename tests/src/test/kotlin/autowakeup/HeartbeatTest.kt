package autowakeup

import autowakeup.core.DutyEngine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class HeartbeatTest {
    private val engine = DutyEngine("install-1")

    @Test
    fun `T21 heartbeat emits next expected at`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val ports = FakePlatformPorts(now = now, nextExpected = now)
        val decision = engine.decide(ports)
        assertTrue(decision.shouldCheckIn)
        val heartbeat = decision.heartbeat
        assertNotNull(heartbeat)
        assertEquals(now.plus(Duration.ofHours(1)), heartbeat!!.nextExpectedAt)
        assertTrue(heartbeat.toJson().contains("\"next_expected_at\""))
    }
}
