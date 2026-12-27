package autowakeup.android

import android.app.job.JobParameters
import android.app.job.JobService
import autowakeup.core.WakeTrigger

/**
 * Fallback wake path when exact alarms are revoked (P6). The job is scheduled
 * with a minimum latency and an override deadline so it fires inside the
 * check-in tolerance window even when the alarm manager is throttled.
 */
class DutyJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        DutyController(this).run(WakeTrigger.JOB)
        jobFinished(params, false)
        return false
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}
