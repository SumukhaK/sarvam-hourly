package autowakeup.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import autowakeup.core.WakeSource
import java.time.Instant

object AlarmScheduler {
    fun schedule(context: Context, at: Instant, source: WakeSource) {
        scheduleAlarm(context, at.toEpochMilli())
        if (source == WakeSource.JOB) {
            // Keep the persisted job as a fallback when exact alarms are revoked.
            scheduleJob(context, at)
        }
    }

    /**
     * Primary: setAlarmClock, which survives Doze and is allowed on some
     * versions even when exact alarms are revoked. Fallbacks: exact while-idle
     * when permitted, then inexact while-idle.
     */
    private fun scheduleAlarm(context: Context, millis: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, CheckInReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(millis, null), pi)
            return
        } catch (e: SecurityException) {
            // Exact-alarm permission revoked; fall through to allowed alarms.
        } catch (e: Exception) {
            // Fall through to allowed alarms.
        }
        try {
            if (am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
                return
            }
        } catch (e: SecurityException) {
            // Fall through to inexact alarm.
        }
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        } catch (e: Exception) {
            // Ignore; the job remains as the fallback when source is JOB.
        }
    }

    private fun scheduleJob(context: Context, at: Instant) {
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        val delay = (at.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0L)
        val job = JobInfo.Builder(AndroidPlatformPorts.JOB_ID, ComponentName(context, DutyJobService::class.java))
            .setMinimumLatency(delay)
            .setOverrideDeadline(delay + 10_000L)
            .setPersisted(true)
            .build()
        try {
            js.schedule(job)
        } catch (e: Exception) {
            // The alarm scheduled above remains as the fallback.
        }
    }
}
