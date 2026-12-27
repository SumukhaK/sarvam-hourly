package autowakeup.sample

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import autowakeup.android.AutoWakeupManager
import autowakeup.core.DutyConfig
import autowakeup.core.WakeTrigger
import java.time.Duration

/**
 * Minimal sample host app. The SDK library itself has zero UI activities;
 * this activity shows how a host app initializes [AutoWakeupManager] and
 * inspects the resulting status and heartbeat.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = AutoWakeupManager.initialize(
            context = this,
            installId = "sample-install",
            config = DutyConfig(
                checkInInterval = Duration.ofHours(1),
                tolerance = Duration.ofMinutes(15),
                detectionWindow = Duration.ofHours(3),
                wakeBudgetPerDay = 240
            )
        )
        val decision = manager.checkIn(WakeTrigger.USER)
        val status = manager.status()
        val heartbeat = manager.lastHeartbeat()
        val text = TextView(this).apply {
            text = buildString {
                appendLine("status=$status")
                appendLine("nextWakeAt=${decision.nextWakeAt}")
                appendLine("nextWakeSource=${decision.nextWakeSource}")
                appendLine("heartbeat=${heartbeat?.toJson()}")
            }
        }
        setContentView(text)
    }
}
