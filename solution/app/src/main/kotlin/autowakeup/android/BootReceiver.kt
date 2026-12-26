package autowakeup.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import autowakeup.core.WakeTrigger

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DutyController(context).run(WakeTrigger.BOOT)
        try {
            val serviceIntent = Intent(context, DutyService::class.java)
                .putExtra(DutyService.EXTRA_TRIGGER, WakeTrigger.BOOT.name)
            context.startForegroundService(serviceIntent)
        } catch (e: Exception) {
            // Android 15+ may reject starting a dataSync FGS from boot; the alarm scheduled above remains.
        }
    }
}
