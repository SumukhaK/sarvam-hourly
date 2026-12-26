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
        if (source == WakeSource.JOB) {
            scheduleJob(context, at)
            // Also arm an inexact alarm: on some versions the job is batched
            // past the tolerance window, while the alarm still fires in time.
            scheduleInexactAlarm(context, at)
            return
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, CheckInReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val millis = at.toEpochMilli()
        try {
            if (source == WakeSource.ALARM && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        }
    }

    private fun scheduleInexactAlarm(context: Context, at: Instant) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, CheckInReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), pi)
        } catch (e: Exception) {
            // Ignore; the job remains as the fallback.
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
            // Fall back to an inexact alarm if the job cannot be scheduled.
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, CheckInReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), pi)
        }
    }
}
