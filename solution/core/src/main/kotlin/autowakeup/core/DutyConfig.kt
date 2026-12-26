package autowakeup.core

import java.time.Duration

data class DutyConfig(
    val checkInInterval: Duration = Duration.ofHours(1),
    val tolerance: Duration = Duration.ofMinutes(15),
    val detectionWindow: Duration = Duration.ofHours(3),
    val wakeBudgetPerDay: Int = 240,
    val supportedMinSdk: Int = 34,
    val supportedMaxSdk: Int = 37
)
