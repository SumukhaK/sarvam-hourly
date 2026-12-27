package autowakeup.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import autowakeup.core.WakeTrigger

class CheckInReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            val serviceIntent = Intent(context, DutyService::class.java)
                .putExtra(DutyService.EXTRA_TRIGGER, WakeTrigger.ALARM.name)
            context.startForegroundService(serviceIntent)
        } catch (e: Exception) {
            DutyController(context).run(WakeTrigger.ALARM)
        }
    }
}
