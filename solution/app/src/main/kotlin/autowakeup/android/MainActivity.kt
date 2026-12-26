package autowakeup.android

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launchIntent = intent
        HeartbeatStore(this).applyLaunchExtras(
            installId = launchIntent?.getStringExtra("install_id"),
            intervalSeconds = launchIntent?.getIntExtra("check_in_interval_seconds", -1)?.takeIf { it > 0 },
            toleranceSeconds = launchIntent?.getIntExtra("tolerance_seconds", -1)?.takeIf { it > 0 },
            detectionWindowSeconds = launchIntent?.getIntExtra("detection_window_seconds", -1)?.takeIf { it > 0 },
            wakeBudget = launchIntent?.getIntExtra("wake_budget_per_day", -1)?.takeIf { it > 0 }
        )
        val serviceIntent = Intent(this, DutyService::class.java)
            .putExtra(DutyService.EXTRA_TRIGGER, "USER")
        startForegroundService(serviceIntent)
    }
}
