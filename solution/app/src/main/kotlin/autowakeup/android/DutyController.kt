package autowakeup.android

import android.content.Context
import autowakeup.core.DutyEngine
import autowakeup.core.WakeTrigger

class DutyController(private val context: Context) {
    private val store = HeartbeatStore(context)

    fun run(trigger: WakeTrigger) {
        val config = store.readConfig()
        val engine = DutyEngine(store.installId(), config)
        val ports = AndroidPlatformPorts(context, store)
        val decision = engine.decide(ports, trigger)
        store.writeStatus(decision)
        if (decision.shouldCheckIn) {
            val heartbeat = decision.heartbeat
            if (heartbeat != null) {
                store.writeHeartbeat(heartbeat)
                store.saveAfterCheckIn(
                    heartbeat.lastSeenAt,
                    heartbeat.nextExpectedAt,
                    ports.fingerprint(),
                    ports.permissions()
                )
            }
        }
        // B0 baseline: foreground service + boot receiver only; no alarm chain yet.
    }
}
