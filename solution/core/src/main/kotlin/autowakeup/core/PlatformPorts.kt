package autowakeup.core

import java.time.Instant

/**
 * Ports the strategy engine uses to read platform state. The Android app
 * implements this with real framework calls; tests use a fake.
 */
interface PlatformPorts {
    val sdkInt: Int
    fun now(): Instant
    fun standbyBucket(): StandbyBucket
    fun isDoze(): Boolean
    fun exactAlarmGranted(): Boolean
    fun backgroundRestricted(): Boolean
    fun fingerprint(): String
    fun storedFingerprint(): String?
    fun permissions(): Map<String, Boolean>
    fun storedPermissions(): Map<String, Boolean>
    fun lastCheckInAt(): Instant?
    fun nextExpectedAt(): Instant?

    /** Documented: wasForceStopped() was added in Android 15 (API 35). Call only when sdkInt >= 35. */
    fun wasForceStopped(): Boolean?

    /** Documented: getPendingJobReasonsHistory() was added in Android 16 (API 36). Call only when sdkInt >= 36. */
    fun pendingJobReasonsHistory(): List<String>?

    /** Documented: getPendingJobReasonStats() was added in Android 17 (API 37). Call only when sdkInt >= 37. */
    fun pendingJobReasonStats(): Map<String, Long>?
}
