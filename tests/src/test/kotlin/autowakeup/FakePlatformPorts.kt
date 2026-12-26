package autowakeup

import autowakeup.core.PlatformPorts
import autowakeup.core.StandbyBucket
import java.time.Instant

class FakePlatformPorts(
    override val sdkInt: Int = 35,
    var now: Instant = Instant.parse("2026-12-25T00:00:00Z"),
    var bucket: StandbyBucket = StandbyBucket.ACTIVE,
    var doze: Boolean = false,
    var exactAlarm: Boolean = true,
    var backgroundRestricted: Boolean = false,
    var fingerprint: String = "fp-1",
    var storedFingerprint: String? = "fp-1",
    var permissions: Map<String, Boolean> = mapOf("POST_NOTIFICATIONS" to true),
    var storedPermissions: Map<String, Boolean> = mapOf("POST_NOTIFICATIONS" to true),
    var lastCheckIn: Instant? = now.minusSeconds(3600),
    var nextExpected: Instant? = now,
    var forceStopped: Boolean? = false,
    var jobReasonsHistory: List<String>? = listOf("quota"),
    var jobReasonStats: Map<String, Long>? = mapOf("quota" to 1L)
) : PlatformPorts {
    val calls = mutableListOf<String>()

    override fun now(): Instant = now
    override fun standbyBucket(): StandbyBucket = bucket
    override fun isDoze(): Boolean = doze
    override fun exactAlarmGranted(): Boolean = exactAlarm
    override fun backgroundRestricted(): Boolean = backgroundRestricted
    override fun fingerprint(): String = fingerprint
    override fun storedFingerprint(): String? = storedFingerprint
    override fun permissions(): Map<String, Boolean> = permissions
    override fun storedPermissions(): Map<String, Boolean> = storedPermissions
    override fun lastCheckInAt(): Instant? = lastCheckIn
    override fun nextExpectedAt(): Instant? = nextExpected

    override fun wasForceStopped(): Boolean? {
        calls += "wasForceStopped"
        return forceStopped
    }

    override fun pendingJobReasonsHistory(): List<String>? {
        calls += "pendingJobReasonsHistory"
        return jobReasonsHistory
    }

    override fun pendingJobReasonStats(): Map<String, Long>? {
        calls += "pendingJobReasonStats"
        return jobReasonStats
    }
}
