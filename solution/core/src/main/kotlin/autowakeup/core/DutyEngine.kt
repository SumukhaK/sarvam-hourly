package autowakeup.core

import java.time.Duration

/**
 * Pure strategy engine. No Android imports. The Android app wires real
 * framework calls into [PlatformPorts]; tests use a fake.
 */
class DutyEngine(
    private val installId: String,
    private val config: DutyConfig = DutyConfig()
) {
    fun decide(ports: PlatformPorts, trigger: WakeTrigger = WakeTrigger.CHECK): EngineDecision {
        val now = ports.now()
        val sdkInt = ports.sdkInt
        val reasons = mutableListOf<String>()

        // Documented: Android 13 and older are out of scope (problem statement section 1).
        if (sdkInt < config.supportedMinSdk) {
            return EngineDecision(
                status = ProtectionStatus.UNSUPPORTED,
                forceStopState = ForceStopState.UNKNOWN,
                jobDiagnosis = JobDiagnosis.UNKNOWN,
                shouldCheckIn = false,
                heartbeat = null,
                nextWakeAt = null,
                nextWakeSource = null,
                detectionAlert = false,
                reasons = listOf("Android SDK $sdkInt is below supported minimum ${config.supportedMinSdk}")
            )
        }

        // Documented: ApplicationStartInfo.wasForceStopped() was added in Android 15 (API 35).
        val forceStopState: ForceStopState = if (sdkInt >= 35) {
            when (ports.wasForceStopped()) {
                true -> ForceStopState.FORCE_STOPPED
                false -> ForceStopState.NOT_FORCE_STOPPED
                null -> ForceStopState.UNKNOWN
            }
        } else {
            ForceStopState.UNKNOWN
        }

        val jobDiagnosis: JobDiagnosis = when {
            // Documented: getPendingJobReasonStats() was added in Android 17 (API 37).
            sdkInt >= 37 -> if (ports.pendingJobReasonStats() != null) JobDiagnosis.KNOWN else JobDiagnosis.UNKNOWN
            // Documented: getPendingJobReasonsHistory() was added in Android 16 (API 36).
            sdkInt >= 36 -> if (ports.pendingJobReasonsHistory() != null) JobDiagnosis.KNOWN else JobDiagnosis.UNKNOWN
            else -> JobDiagnosis.UNKNOWN
        }

        if (forceStopState == ForceStopState.FORCE_STOPPED) {
            return EngineDecision(
                status = ProtectionStatus.FORCE_STOPPED,
                forceStopState = forceStopState,
                jobDiagnosis = jobDiagnosis,
                shouldCheckIn = false,
                heartbeat = null,
                nextWakeAt = null,
                nextWakeSource = null,
                detectionAlert = true,
                reasons = listOf("Force stopped: recovery is out of scope; detection only (rule 5)")
            )
        }

        val permissions = ports.permissions()
        val storedPermissions = ports.storedPermissions()
        val missingPermission = permissions.any { (_, granted) -> !granted }
        val resetPermission = storedPermissions.any { (name, wasGranted) -> wasGranted && permissions[name] == false }
        val fingerprintChanged = ports.storedFingerprint() != null && ports.storedFingerprint() != ports.fingerprint()
        val lastCheckIn = ports.lastCheckInAt()
        val nextExpected = ports.nextExpectedAt()

        val degradedReasons = mutableListOf<String>()
        if (!ports.exactAlarmGranted()) degradedReasons += "Exact-alarm permission revoked; using fallback"
        if (ports.backgroundRestricted()) degradedReasons += "Background restricted"
        if (ports.standbyBucket() == StandbyBucket.RESTRICTED) degradedReasons += "Restricted standby bucket"
        if (ports.isDoze()) degradedReasons += "Device in Doze"

        val status: ProtectionStatus = when {
            missingPermission || resetPermission || fingerprintChanged || lastCheckIn == null ->
                ProtectionStatus.UNKNOWN
            degradedReasons.isNotEmpty() -> ProtectionStatus.DEGRADED
            else -> ProtectionStatus.PROTECTED
        }

        val gapBeyondWindow = lastCheckIn != null && nextExpected != null &&
            now.isAfter(nextExpected.plus(config.detectionWindow))
        val detectionAlert = fingerprintChanged || resetPermission || gapBeyondWindow

        val due = nextExpected == null || !now.isBefore(nextExpected)
        val shouldCheckIn = due
        val nextExpectedAt = now.plus(config.checkInInterval)
        val heartbeat = if (shouldCheckIn) Heartbeat(installId, now, nextExpectedAt) else null

        val restricted = ports.standbyBucket() == StandbyBucket.RESTRICTED
        val nextWakeAt = if (restricted) now.plus(Duration.ofHours(24)) else now.plus(config.checkInInterval)
        val nextWakeSource = if (ports.exactAlarmGranted()) WakeSource.ALARM else WakeSource.JOB

        if (trigger == WakeTrigger.BOOT) reasons += "Boot trigger: rescheduling duty"
        if (missingPermission) reasons += "Required permission missing"
        if (resetPermission) reasons += "Previously granted permission reset"
        if (fingerprintChanged) reasons += "Build fingerprint changed (simulated update)"
        reasons += degradedReasons
        if (gapBeyondWindow) reasons += "Check-in gap beyond detection window"

        return EngineDecision(
            status = status,
            forceStopState = forceStopState,
            jobDiagnosis = jobDiagnosis,
            shouldCheckIn = shouldCheckIn,
            heartbeat = heartbeat,
            nextWakeAt = nextWakeAt,
            nextWakeSource = nextWakeSource,
            detectionAlert = detectionAlert,
            reasons = reasons
        )
    }
}
