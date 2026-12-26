package autowakeup.android

import android.content.Context
import autowakeup.core.DutyConfig
import autowakeup.core.EngineDecision
import autowakeup.core.Heartbeat
import org.json.JSONObject
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID

class HeartbeatStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("autowakeup", Context.MODE_PRIVATE)

    private fun dir(): File = context.filesDir

    fun applyLaunchExtras(
        installId: String?,
        intervalSeconds: Int?,
        toleranceSeconds: Int?,
        detectionWindowSeconds: Int?,
        wakeBudget: Int?
    ) {
        val editor = prefs.edit()
        if (!installId.isNullOrBlank()) editor.putString("install_id", installId)
        if (intervalSeconds != null) editor.putInt("check_in_interval_seconds", intervalSeconds)
        if (toleranceSeconds != null) editor.putInt("tolerance_seconds", toleranceSeconds)
        if (detectionWindowSeconds != null) editor.putInt("detection_window_seconds", detectionWindowSeconds)
        if (wakeBudget != null) editor.putInt("wake_budget_per_day", wakeBudget)
        editor.apply()
    }

    fun installId(): String {
        prefs.getString("install_id", null)?.takeIf { it.isNotBlank() }?.let { return it }
        val file = File(dir(), "install_id.txt")
        if (file.exists()) {
            val id = file.readText().trim()
            if (id.isNotEmpty()) return id
        }
        val id = UUID.randomUUID().toString()
        file.writeText(id)
        return id
    }

    fun readConfig(): DutyConfig {
        if (prefs.contains("check_in_interval_seconds")) {
            return DutyConfig(
                checkInInterval = Duration.ofSeconds(prefs.getInt("check_in_interval_seconds", 3600).toLong()),
                tolerance = Duration.ofSeconds(prefs.getInt("tolerance_seconds", 900).toLong()),
                detectionWindow = Duration.ofSeconds(prefs.getInt("detection_window_seconds", 10800).toLong()),
                wakeBudgetPerDay = prefs.getInt("wake_budget_per_day", 240)
            )
        }
        val file = File(dir(), "config.json")
        if (!file.exists()) return DutyConfig()
        return try {
            val json = JSONObject(file.readText())
            DutyConfig(
                checkInInterval = Duration.ofSeconds(json.optLong("check_in_interval_seconds", 3600)),
                tolerance = Duration.ofSeconds(json.optLong("tolerance_seconds", 900)),
                detectionWindow = Duration.ofSeconds(json.optLong("detection_window_seconds", 10800)),
                wakeBudgetPerDay = json.optInt("wake_budget_per_day", 240)
            )
        } catch (e: Exception) {
            DutyConfig()
        }
    }

    fun writeHeartbeat(heartbeat: Heartbeat) {
        File(dir(), "heartbeat.json").writeText(heartbeat.toJson())
    }

    fun writeStatus(decision: EngineDecision) {
        val json = JSONObject()
        json.put("status", decision.status.name)
        json.put("force_stop_state", decision.forceStopState.name)
        json.put("job_diagnosis", decision.jobDiagnosis.name)
        json.put("detection_alert", decision.detectionAlert)
        json.put("should_check_in", decision.shouldCheckIn)
        json.put("reasons", decision.reasons.joinToString("; "))
        File(dir(), "status.json").writeText(json.toString())
    }

    fun lastCheckInAt(): Instant? =
        prefs.getLong("last_check_in_at", -1L).takeIf { it > 0 }?.let { Instant.ofEpochMilli(it) }

    fun nextExpectedAt(): Instant? =
        prefs.getLong("next_expected_at", -1L).takeIf { it > 0 }?.let { Instant.ofEpochMilli(it) }

    fun storedFingerprint(): String? = prefs.getString("stored_fingerprint", null)

    fun storedPermissions(): Map<String, Boolean> {
        val raw = prefs.getString("stored_permissions", null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            json.keys().asSequence().associateWith { json.getBoolean(it) }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun saveAfterCheckIn(
        now: Instant,
        nextExpected: Instant,
        fingerprint: String,
        permissions: Map<String, Boolean>
    ) {
        prefs.edit()
            .putLong("last_check_in_at", now.toEpochMilli())
            .putLong("next_expected_at", nextExpected.toEpochMilli())
            .putString("stored_fingerprint", fingerprint)
            .putString("stored_permissions", JSONObject(permissions).toString())
            .apply()
    }
}
