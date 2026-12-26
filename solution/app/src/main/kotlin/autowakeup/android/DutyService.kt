package autowakeup.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import autowakeup.core.WakeTrigger

class DutyService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable {
        DutyController(this).run(WakeTrigger.ALARM)
        scheduleInProcessWake()
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        HeartbeatStore(this).applyLaunchExtras(
            installId = intent?.getStringExtra("install_id"),
            intervalSeconds = intent?.getIntExtra("check_in_interval_seconds", -1)?.takeIf { it > 0 },
            toleranceSeconds = intent?.getIntExtra("tolerance_seconds", -1)?.takeIf { it > 0 },
            detectionWindowSeconds = intent?.getIntExtra("detection_window_seconds", -1)?.takeIf { it > 0 },
            wakeBudget = intent?.getIntExtra("wake_budget_per_day", -1)?.takeIf { it > 0 }
        )
        val trigger = intent?.getStringExtra(EXTRA_TRIGGER)?.let {
            runCatching { WakeTrigger.valueOf(it) }.getOrNull()
        } ?: WakeTrigger.CHECK
        DutyController(this).run(trigger)
        scheduleInProcessWake()
        return START_STICKY
    }

    private fun scheduleInProcessWake() {
        handler.removeCallbacks(tick)
        val next = HeartbeatStore(this).nextExpectedAt() ?: return
        val delay = (next.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0L)
        handler.postDelayed(tick, delay)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(CHANNEL_ID, "Duty", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("AutoWakeup")
            .setContentText("Keeping the hourly duty")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "duty"
        const val NOTIFICATION_ID = 1
        const val EXTRA_TRIGGER = "trigger"
    }
}
