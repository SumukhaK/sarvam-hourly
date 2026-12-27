package autowakeup.android

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.job.JobScheduler
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import autowakeup.core.PlatformPorts
import autowakeup.core.StandbyBucket
import java.time.Instant

class AndroidPlatformPorts(
    private val context: Context,
    private val store: HeartbeatStore
) : PlatformPorts {
    override val sdkInt: Int = Build.VERSION.SDK_INT

    override fun now(): Instant = Instant.now()

    override fun standbyBucket(): StandbyBucket {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            val bucket = usm?.appStandbyBucket ?: return StandbyBucket.ACTIVE
            when {
                // API 37 can report EXEMPTED (5) when the harness restricts the app.
                bucket == EXEMPTED_BUCKET || bucket >= UsageStatsManager.STANDBY_BUCKET_RESTRICTED ->
                    StandbyBucket.RESTRICTED
                bucket == UsageStatsManager.STANDBY_BUCKET_RARE -> StandbyBucket.RARE
                bucket == UsageStatsManager.STANDBY_BUCKET_FREQUENT -> StandbyBucket.FREQUENT
                bucket == UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> StandbyBucket.WORKING_SET
                else -> StandbyBucket.ACTIVE
            }
        } catch (e: Exception) {
            StandbyBucket.ACTIVE
        }
    }

    override fun isDoze(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isDeviceIdleMode ?: false
    }

    override fun exactAlarmGranted(): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        return am?.canScheduleExactAlarms() ?: true
    }

    override fun backgroundRestricted(): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        return am?.isBackgroundRestricted ?: false
    }

    override fun fingerprint(): String = Build.FINGERPRINT

    override fun storedFingerprint(): String? = store.storedFingerprint()

    override fun permissions(): Map<String, Boolean> {
        val result = mutableMapOf<String, Boolean>()
        result["POST_NOTIFICATIONS"] = if (Build.VERSION.SDK_INT >= 33) {
            context.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        result["SCHEDULE_EXACT_ALARM"] = exactAlarmGranted()
        return result
    }

    override fun storedPermissions(): Map<String, Boolean> = store.storedPermissions()

    override fun lastCheckInAt(): Instant? = store.lastCheckInAt()

    override fun nextExpectedAt(): Instant? = store.nextExpectedAt()

    override fun wasForceStopped(): Boolean? {
        if (Build.VERSION.SDK_INT < 35) return null
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.getHistoricalProcessStartReasons(1)?.firstOrNull()?.wasForceStopped()
        } catch (e: Exception) {
            null
        }
    }

    override fun pendingJobReasonsHistory(): List<String>? {
        if (Build.VERSION.SDK_INT < 36) return null
        return try {
            val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            js?.getPendingJobReasonsHistory(JOB_ID)?.map { it.toString() }
        } catch (e: Exception) {
            null
        }
    }

    override fun pendingJobReasonStats(): Map<String, Long>? {
        if (Build.VERSION.SDK_INT < 37) return null
        return try {
            val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            js?.getPendingJobReasonStats(JOB_ID)?.mapKeys { it.key.toString() }?.mapValues { it.value.toMillis() }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val JOB_ID = 1001
        private const val EXEMPTED_BUCKET = 5
    }
}
