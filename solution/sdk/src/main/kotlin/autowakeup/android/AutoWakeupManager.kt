package autowakeup.android

import android.content.Context
import android.content.Intent
import autowakeup.core.DutyConfig
import autowakeup.core.EngineDecision
import autowakeup.core.Heartbeat
import autowakeup.core.ProtectionStatus
import autowakeup.core.WakeSource
import autowakeup.core.WakeTrigger
import java.time.Instant

/**
 * Single public entry point for host apps.
 *
 * Call [initialize] once (for example from your Application or launcher
 * Activity), then use [checkIn], [status], and [lastHeartbeat].
 */
class AutoWakeupManager internal constructor(
    private val runner: (WakeTrigger) -> EngineDecision,
    private val statusReader: () -> ProtectionStatus,
    private val heartbeatReader: () -> Heartbeat?,
    private val scheduler: (Instant, WakeSource) -> Unit
) {
    /** Runs one duty cycle and returns the decision. */
    fun checkIn(trigger: WakeTrigger = WakeTrigger.CHECK): EngineDecision = runner(trigger)

    /** Returns the last persisted protection status, or UNKNOWN if none exists. */
    fun status(): ProtectionStatus = statusReader()

    /** Returns the last persisted heartbeat, or null if none exists. */
    fun lastHeartbeat(): Heartbeat? = heartbeatReader()

    /** Re-arms the next wake through [AlarmScheduler]. */
    fun scheduleNextWake(at: Instant, source: WakeSource = WakeSource.ALARM) = scheduler(at, source)

    companion object {
        @Volatile
        private var instance: AutoWakeupManager? = null

        /**
         * Initializes the SDK, persists [installId] and [config], starts the
         * foreground duty service, and returns the singleton manager.
         */
        fun initialize(
            context: Context,
            installId: String? = null,
            config: DutyConfig = DutyConfig()
        ): AutoWakeupManager {
            val appContext = context.applicationContext ?: context
            val store = HeartbeatStore(appContext)
            store.applyConfig(installId, config)
            val manager = AutoWakeupManager(
                runner = { trigger -> DutyController(appContext).run(trigger) },
                statusReader = { store.readStatus() },
                heartbeatReader = { store.readHeartbeat() },
                scheduler = { at, source -> AlarmScheduler.schedule(appContext, at, source) }
            )
            instance = manager
            try {
                val serviceIntent = Intent(appContext, DutyService::class.java)
                    .putExtra(DutyService.EXTRA_TRIGGER, WakeTrigger.USER.name)
                appContext.startForegroundService(serviceIntent)
            } catch (e: Exception) {
                // The alarm scheduled by checkIn() remains the durable path.
            }
            return manager
        }

        /** Returns the initialized manager or throws if [initialize] was not called. */
        fun getInstance(): AutoWakeupManager =
            instance ?: error("AutoWakeupManager.initialize(context) must be called before use")

        /** Returns true after [initialize] has been called. */
        fun isInitialized(): Boolean = instance != null

        internal fun setInstanceForTesting(manager: AutoWakeupManager) {
            instance = manager
        }

        internal fun resetForTesting() {
            instance = null
        }
    }
}
