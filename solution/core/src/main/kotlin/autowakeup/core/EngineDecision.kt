package autowakeup.core

import java.time.Instant

data class EngineDecision(
    val status: ProtectionStatus,
    val forceStopState: ForceStopState,
    val jobDiagnosis: JobDiagnosis,
    val shouldCheckIn: Boolean,
    val heartbeat: Heartbeat?,
    val nextWakeAt: Instant?,
    val nextWakeSource: WakeSource?,
    val detectionAlert: Boolean,
    val reasons: List<String>
)
