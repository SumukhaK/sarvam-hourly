package autowakeup.android

import android.content.Context
import autowakeup.core.DutyEngine
import autowakeup.core.EngineDecision
import autowakeup.core.WakeSource
import autowakeup.core.WakeTrigger

class DutyController(private val context: Context) {
    private val store = HeartbeatStore(context)

    fun run(trigger: WakeTrigger): EngineDecision {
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
        // Wave 1: schedule the next wake so the check-in chain continues
        // across process death, reboot, and exact-alarm revocation.
        decision.nextWakeAt?.let { at ->
            AlarmScheduler.schedule(context, at, decision.nextWakeSource ?: WakeSource.ALARM)
        }
        return decision
    }
}
