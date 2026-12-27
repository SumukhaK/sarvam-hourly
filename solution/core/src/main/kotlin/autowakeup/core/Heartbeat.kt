package autowakeup.core

import java.time.Instant

/**
 * The only data that leaves the phone (rule 7). Exactly three fields.
 */
data class Heartbeat(
    val installId: String,
    val lastSeenAt: Instant,
    val nextExpectedAt: Instant
) {
    fun toJson(): String {
        val escaped = installId.replace("\\", "\\\\").replace("\"", "\\\"")
        return "{\"install_id\":\"$escaped\",\"last_seen_at\":\"$lastSeenAt\",\"next_expected_at\":\"$nextExpectedAt\"}"
    }
}
