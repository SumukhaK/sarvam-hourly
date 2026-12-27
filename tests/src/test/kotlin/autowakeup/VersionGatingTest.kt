package autowakeup

import autowakeup.core.DutyEngine
import autowakeup.core.ForceStopState
import autowakeup.core.JobDiagnosis
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VersionGatingTest {
    private val engine = DutyEngine("install-1")

    @Test
    fun `T16 api 34 does not call wasForceStopped`() {
        val ports = FakePlatformPorts(sdkInt = 34)
        val decision = engine.decide(ports)
        assertFalse(ports.calls.contains("wasForceStopped"), "API 34 has no wasForceStopped()")
        assertEquals(ForceStopState.UNKNOWN, decision.forceStopState)
    }

    @Test
    fun `T17 api 36 uses pending job reasons history`() {
        val ports = FakePlatformPorts(sdkInt = 36)
        engine.decide(ports)
        assertTrue(ports.calls.contains("pendingJobReasonsHistory"), "API 36 must use getPendingJobReasonsHistory()")
    }

    @Test
    fun `T18 api 37 uses pending job reason stats`() {
        val ports = FakePlatformPorts(sdkInt = 37)
        engine.decide(ports)
        assertTrue(ports.calls.contains("pendingJobReasonStats"), "API 37 must use getPendingJobReasonStats()")
    }

    @Test
    fun `T19 absent tool returns unknown`() {
        val api36Null = FakePlatformPorts(sdkInt = 36, jobReasonsHistory = null)
        assertEquals(JobDiagnosis.UNKNOWN, engine.decide(api36Null).jobDiagnosis)

        val api34 = FakePlatformPorts(sdkInt = 34)
        assertEquals(JobDiagnosis.UNKNOWN, engine.decide(api34).jobDiagnosis)
    }
}
