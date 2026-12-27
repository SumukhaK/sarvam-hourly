# AutoWakeup SDK

A standalone Android library (`.aar`) and pure-Kotlin decision engine for keeping an hourly duty alive across Android 14, 15, 16, and 17 (API 34-37) within the platform's rules, with outside detection when the app cannot wake.

This branch (`sdk`) is the reusable SDK distribution. The research benchmark and evaluation scaffolding live on `main`; this branch removes that scaffolding and packages the engine and Android integration as a library.

## Modules

| Module | Type | Package | Output |
| --- | --- | --- | --- |
| `solution/core` | Kotlin/JVM library | `autowakeup.core` | Pure decision engine (no Android imports). |
| `solution/sdk` | Android library (`com.android.library`) | `autowakeup.android` | `sdk-release.aar` (zero UI activities). |
| `sample` | Android application (`com.android.application`) | `autowakeup.sample` | Minimal sample app using `AutoWakeupManager`. |
| `tests` | Kotlin/JVM tests | `autowakeup` | 21 acceptance tests plus SDK contract tests. |

## Features

- Pure-Kotlin decision engine (`DutyEngine`, `DutyConfig`, `EngineDecision`, `Heartbeat`, `PlatformPorts`).
- Android integration (`DutyController`, `DutyService`, `DutyJobService`, `AlarmScheduler`, `AndroidPlatformPorts`, `HeartbeatStore`, `CheckInReceiver`, `BootReceiver`).
- Single public façade: `AutoWakeupManager` (`initialize`, `checkIn`, `status`, `lastHeartbeat`, `scheduleNextWake`).
- Wake chain: `setAlarmClock` primary with exact and inexact fallbacks, `JobScheduler` fallback, in-process foreground-service timer, and boot rescheduling.
- Honest status: `PROTECTED`, `DEGRADED`, `UNKNOWN`, `FORCE_STOPPED`, `UNSUPPORTED`; maps `RESTRICTED`, `NEVER`, and API 37 `EXEMPTED` buckets to `RESTRICTED`.
- Version gating: `wasForceStopped()` (API 35+), `getPendingJobReasonsHistory()` (API 36+), `getPendingJobReasonStats()` (API 37+).
- Zero UI activities in the library manifest; host apps provide their own UI.

## Gradle dependency setup

### Option 1: Include the module in a multi-project build

```kotlin
// settings.gradle.kts
include(":solution:core")
include(":solution:sdk")

// app/build.gradle.kts
dependencies {
    implementation(project(":solution:sdk"))
}
```

### Option 2: Consume the built `.aar`

```bash
./gradlew :solution:sdk:assembleRelease
# -> solution/sdk/build/outputs/aar/sdk-release.aar
```

Copy `sdk-release.aar` into your app's `libs/` directory and add:

```kotlin
dependencies {
    implementation(files("libs/sdk-release.aar"))
}
```

`AutoWakeupManager`'s public API uses types from `autowakeup.core` (`DutyConfig`, `EngineDecision`, `Heartbeat`, `ProtectionStatus`, `WakeTrigger`, `WakeSource`). When consuming the `.aar` as a file dependency, also include the `:solution:core` module or its JAR.

## Manifest merging

The library manifest (`solution/sdk/src/main/AndroidManifest.xml`) declares:

- Permissions: `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `INTERNET`, `ACCESS_NETWORK_STATE`.
- Components: `DutyService` (`foregroundServiceType="dataSync"`), `DutyJobService` (`BIND_JOB_SERVICE`), `BootReceiver` (`BOOT_COMPLETED`, `LOCKED_BOOT_COMPLETED`), and `CheckInReceiver`.
- No `<activity>` and no custom `Application` class.

Android manifest merging adds these permissions and components to the host app automatically. The host app should request `POST_NOTIFICATIONS` and `SCHEDULE_EXACT_ALARM` at runtime (or guide the user to grant them) and can add its own launcher activity.

## AutoWakeupManager usage

```kotlin
import autowakeup.android.AutoWakeupManager
import autowakeup.core.DutyConfig
import autowakeup.core.WakeSource
import autowakeup.core.WakeTrigger
import java.time.Duration

val manager = AutoWakeupManager.initialize(
    context = applicationContext,
    installId = "install-123",
    config = DutyConfig(
        checkInInterval = Duration.ofHours(1),
        tolerance = Duration.ofMinutes(15),
        detectionWindow = Duration.ofHours(3),
        wakeBudgetPerDay = 240
    )
)

// Run a check-in now and schedule the next wake.
val decision = manager.checkIn(WakeTrigger.CHECK)

// Inspect persisted state.
val status = manager.status()             // ProtectionStatus
val heartbeat = manager.lastHeartbeat()   // Heartbeat?

// Re-arm explicitly if needed.
decision.nextWakeAt?.let { at ->
    manager.scheduleNextWake(at, decision.nextWakeSource ?: WakeSource.ALARM)
}
```

`AutoWakeupManager.getInstance()` returns the initialized singleton; `AutoWakeupManager.isInitialized()` reports whether `initialize` has been called.

## Build and test

```bash
./gradlew test                  # all JVM unit and acceptance tests
./gradlew assembleRelease       # builds sdk-release.aar and the sample APK
./gradlew :solution:sdk:assembleRelease
```

The CI workflow (`.github/workflows/sdk-ci.yml`) runs on `ubuntu-latest` with JDK 17 and the Android SDK (compileSdk 37), runs `./gradlew test` and `./gradlew assembleRelease`, and uploads the `.aar` artifact.

## Validation

The engine passed the 21 acceptance tests and the 4-API benchmark at 100.00 across Android 14-17 (API 34-37) with both hard gates passing. The fast loop is a candidate, not a claim; see the `main` branch for the full research history and next steps.

## License

This project is licensed under the [Apache License, Version 2.0](LICENSE).
