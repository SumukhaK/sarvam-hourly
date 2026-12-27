package autowakeup

import autowakeup.core.DutyEngine
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class CostTest {
    private val engine = DutyEngine("install-1")

    @Test
    fun `T20 wake budget`() {
        var now = Instant.parse("2026-12-25T00:00:00Z")
        val end = now.plus(Duration.ofHours(24))
        var lastCheckIn: Instant? = null
        var nextExpected: Instant? = null
        var wakes = 0

        while (now.isBefore(end)) {
            val ports = FakePlatformPorts(
                now = now,
                lastCheckIn = lastCheckIn,
                nextExpected = nextExpected
            )
            val decision = engine.decide(ports)
            if (decision.shouldCheckIn) {
                wakes++
                lastCheckIn = now
                nextExpected = decision.heartbeat?.nextExpectedAt
            }
            val next = decision.nextWakeAt ?: break
            now = next
        }

        assertTrue(wakes <= 240, "wakes per day must be <= 240, was $wakes")
    }
}
