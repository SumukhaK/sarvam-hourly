# API Reference

Complete class, interface, data class, object, and enum reference for the standalone AutoWakeup SDK (`solution/core`, `solution/sdk`, and `sample`).

## Module overview

| Module | Gradle type | Package | Role |
| --- | --- | --- | --- |
| `solution/core` | Kotlin/JVM library (`jvmToolchain(17)`) | `autowakeup.core` | Pure decision engine. No Android imports. |
| `solution/sdk` | Android library (`com.android.library`, `compileSdk = 37`, `minSdk = 26`) | `autowakeup.android` | Reusable `.aar` integration: alarms, jobs, foreground service, receivers, heartbeat store, and `AutoWakeupManager`. Zero UI activities. |
| `sample` | Android application (`com.android.application`, `compileSdk = 37`, `targetSdk = 37`, `minSdk = 26`) | `autowakeup.sample` | Minimal sample host app using `AutoWakeupManager`. |
| `tests` | Kotlin/JVM tests | `autowakeup` | 21 acceptance tests plus SDK contract tests. |

The library module is `solution/sdk`; `sample` depends on it through `implementation(project(":solution:sdk"))`. The release AAR is written to `solution/sdk/build/outputs/aar/sdk-release.aar`.

## Table of contents

- [Core module (`autowakeup.core`)](#core-module-autowakeupcore)
  - [DutyConfig](#dutyconfig)
  - [DutyEngine](#dutyengine)
  - [EngineDecision](#enginedecision)
  - [Heartbeat](#heartbeat)
  - [PlatformPorts](#platformports)
  - [Enums](#enums)
- [SDK module (`autowakeup.android`)](#sdk-module-autowakeupandroid)
  - [AutoWakeupManager](#autowakeupmanager)
  - [DutyController](#dutycontroller)
  - [DutyService](#dutyservice)
  - [DutyJobService](#dutyjobservice)
  - [AlarmScheduler](#alarmscheduler)
  - [AndroidPlatformPorts](#androidplatformports)
  - [HeartbeatStore](#heartbeatstore)
  - [CheckInReceiver](#checkinreceiver)
  - [BootReceiver](#bootreceiver)
- [Sample module (`autowakeup.sample`)](#sample-module-autowakeupsample)
  - [MainActivity](#mainactivity)
- [Manifest and permissions](#manifest-and-permissions)
- [Standby bucket and OS lifecycle interactions](#standby-bucket-and-os-lifecycle-interactions)

## Core module (`autowakeup.core`)

### DutyConfig

- **Package:** `autowakeup.core`
- **File:** `solution/core/src/main/kotlin/autowakeup/core/DutyConfig.kt`
- **Kind:** `data class`
- **Role:** Immutable configuration for the decision engine: check-in cadence, tolerance, detection window, wake budget, and supported SDK range.

**Constructor / properties**

| Property | Type | Default | Meaning |
| --- | --- | --- | --- |
| `checkInInterval` | `java.time.Duration` | `Duration.ofHours(1)` | Expected interval between check-ins. |
| `tolerance` | `java.time.Duration` | `Duration.ofMinutes(15)` | On-time tolerance window. |
| `detectionWindow` | `java.time.Duration` | `Duration.ofHours(3)` | Gap beyond `next_expected_at` that triggers a detection alert. |
| `wakeBudgetPerDay` | `Int` | `240` | Maximum wakes per day (Cost gate). |
| `supportedMinSdk` | `Int` | `34` | Minimum supported API level (Android 14). |
| `supportedMaxSdk` | `Int` | `37` | Maximum supported API level (Android 17). |

**Public methods:** data class generated `equals`, `hashCode`, `toString`, `copy`, and `componentN` only.

**Android OS / Standby Bucket interactions:** `DutyEngine` uses `checkInInterval` to compute `nextExpectedAt` and `nextWakeAt` (24 hours when the bucket is `RESTRICTED`), `detectionWindow` for gap detection, and `supportedMinSdk` to return `UNSUPPORTED` below API 34. `wakeBudgetPerDay` is carried for cost accounting.

### DutyEngine

- **Package:** `autowakeup.core`
- **File:** `solution/core/src/main/kotlin/autowakeup/core/DutyEngine.kt`
- **Kind:** `class`
- **Role:** Pure strategy engine. No Android imports. Evaluates platform state through `PlatformPorts` and returns an `EngineDecision`.

**Constructor**

```kotlin
class DutyEngine(
    private val installId: String,
    private val config: DutyConfig = DutyConfig()
)
```

- `installId`: written into heartbeats.
- `config`: cadence, detection, and SDK range.

**Public methods**

```kotlin
fun decide(ports: PlatformPorts, trigger: WakeTrigger = WakeTrigger.CHECK): EngineDecision
```

Behavior:

1. Reads `now` and `sdkInt` from `ports`.
2. If `sdkInt < config.supportedMinSdk`, returns `ProtectionStatus.UNSUPPORTED` with `shouldCheckIn = false`, `heartbeat = null`, `nextWakeAt = null`, `nextWakeSource = null`, `detectionAlert = false`, and a reason.
3. Resolves `forceStopState`: on API 35+ calls `ports.wasForceStopped()` and maps `true -> FORCE_STOPPED`, `false -> NOT_FORCE_STOPPED`, `null -> UNKNOWN`. On API < 35 returns `UNKNOWN` without calling `wasForceStopped()`.
4. Resolves `jobDiagnosis`: API 37+ uses `ports.pendingJobReasonStats()`; API 36 uses `ports.pendingJobReasonsHistory()`; older APIs return `UNKNOWN`. Returns `KNOWN` when the call returns non-null.
5. If `forceStopState == FORCE_STOPPED`, returns `ProtectionStatus.FORCE_STOPPED` with `shouldCheckIn = false`, `heartbeat = null`, `nextWakeAt = null`, `nextWakeSource = null`, `detectionAlert = true`, and a reason (recovery is out of scope; detection only).
6. Reads `permissions()`, `storedPermissions()`, `fingerprint()`, `storedFingerprint()`, `lastCheckInAt()`, and `nextExpectedAt()`.
7. Computes `missingPermission` (any permission false), `resetPermission` (previously granted permission now false), and `fingerprintChanged` (stored fingerprint exists and differs).
8. Builds `degradedReasons` for revoked exact alarm, background restriction, `StandbyBucket.RESTRICTED`, and Doze.
9. Computes `status`: `UNKNOWN` if a permission is missing or reset, the fingerprint changed, or there is no previous check-in; else `DEGRADED` if any degraded reason exists; else `PROTECTED`.
10. Computes `gapBeyondWindow` (`now > nextExpected + detectionWindow`) and `detectionAlert` (`fingerprintChanged || resetPermission || gapBeyondWindow`).
11. Computes `due = nextExpected == null || now >= nextExpected`; `shouldCheckIn = due`; `nextExpectedAt = now + checkInInterval`; `heartbeat = Heartbeat(installId, now, nextExpectedAt)` when `shouldCheckIn`, else `null`.
12. Computes `nextWakeAt`: `now + 24 hours` when `standbyBucket() == StandbyBucket.RESTRICTED`, else `now + checkInInterval`. `nextWakeSource`: `WakeSource.ALARM` when `exactAlarmGranted()`, else `WakeSource.JOB`.
13. Appends reasons for a boot trigger, missing permission, reset permission, fingerprint change, degraded reasons, and a gap beyond the detection window.
14. Returns `EngineDecision`.

**Android OS / Standby Bucket interactions:** uses `StandbyBucket.RESTRICTED` to report `DEGRADED` and to stretch the next wake to 24 hours (matching the Restricted bucket's 1 alarm/day allowance). Uses `isDoze()` to report `DEGRADED`. Version-gates `wasForceStopped()` (API 35+), `pendingJobReasonsHistory()` (API 36+), and `pendingJobReasonStats()` (API 37+).

### EngineDecision

- **Package:** `autowakeup.core`
- **File:** `solution/core/src/main/kotlin/autowakeup/core/EngineDecision.kt`
- **Kind:** `data class`
- **Role:** Immutable result of `DutyEngine.decide`; consumed by `DutyController` to write status/heartbeat and schedule the next wake.

**Constructor / properties**

| Property | Type | Meaning |
| --- | --- | --- |
| `status` | `ProtectionStatus` | Overall protection status. |
| `forceStopState` | `ForceStopState` | Force-stop diagnosis. |
| `jobDiagnosis` | `JobDiagnosis` | Whether job diagnostics were available. |
| `shouldCheckIn` | `Boolean` | Whether a check-in is due. |
| `heartbeat` | `Heartbeat?` | Heartbeat to persist when `shouldCheckIn` is true. |
| `nextWakeAt` | `java.time.Instant?` | Next wake time to schedule, or `null` when no wake should be scheduled (force-stopped or unsupported). |
| `nextWakeSource` | `WakeSource?` | Preferred wake source (`ALARM` or `JOB`), or `null`. |
| `detectionAlert` | `Boolean` | Whether an outside checker should be alerted. |
| `reasons` | `List<String>` | Human-readable explanations. |

**Public methods:** data class generated methods only.

**Android OS / Standby Bucket interactions:** `nextWakeAt` is 24 hours out when the standby bucket is `RESTRICTED`; `nextWakeSource` is `JOB` when exact alarms are revoked.

### Heartbeat

- **Package:** `autowakeup.core`
- **File:** `solution/core/src/main/kotlin/autowakeup/core/Heartbeat.kt`
- **Kind:** `data class`
- **Role:** The only data that leaves the phone (rule 7). Exactly three fields.

**Constructor / properties**

| Property | Type | Meaning |
| --- | --- | --- |
| `installId` | `String` | Install identifier. |
| `lastSeenAt` | `java.time.Instant` | Time of the successful check-in. |
| `nextExpectedAt` | `java.time.Instant` | Expected time of the next check-in. |

**Public methods**

```kotlin
fun toJson(): String
```

Serializes to JSON with exactly `install_id`, `last_seen_at`, and `next_expected_at`. Escapes backslashes and quotes in `installId`.

**Android OS / Standby Bucket interactions:** `nextExpectedAt` is computed from `DutyConfig.checkInInterval`, so an outside checker can distinguish expected silence from a silent stop; when the bucket is `RESTRICTED`, the next wake is stretched to 24 hours.

### PlatformPorts

- **Package:** `autowakeup.core`
- **File:** `solution/core/src/main/kotlin/autowakeup/core/PlatformPorts.kt`
- **Kind:** `interface`
- **Role:** Ports the strategy engine uses to read platform state. Implemented by `AndroidPlatformPorts` in the SDK and by a fake in tests.

**Properties**

| Property | Type | Meaning |
| --- | --- | --- |
| `sdkInt` | `Int` | Device API level. |

**Public methods**

| Method | Return type | Meaning |
| --- | --- | --- |
| `now()` | `java.time.Instant` | Current time. |
| `standbyBucket()` | `StandbyBucket` | Normalized app standby bucket. |
| `isDoze()` | `Boolean` | Whether the device is in Doze. |
| `exactAlarmGranted()` | `Boolean` | Whether exact alarms are permitted. |
| `backgroundRestricted()` | `Boolean` | Whether background execution is restricted. |
| `fingerprint()` | `String` | Current build fingerprint. |
| `storedFingerprint()` | `String?` | Previously stored build fingerprint. |
| `permissions()` | `Map<String, Boolean>` | Current permission state. |
| `storedPermissions()` | `Map<String, Boolean>` | Previously stored permission state. |
| `lastCheckInAt()` | `java.time.Instant?` | Last successful check-in time. |
| `nextExpectedAt()` | `java.time.Instant?` | Expected next check-in time. |
| `wasForceStopped()` | `Boolean?` | Force-stop state. Call only when `sdkInt >= 35`. |
| `pendingJobReasonsHistory()` | `List<String>?` | Pending job reasons history. Call only when `sdkInt >= 36`. |
| `pendingJobReasonStats()` | `Map<String, Long>?` | Pending job reason stats in milliseconds. Call only when `sdkInt >= 37`. |

**Android OS / Standby Bucket interactions:** each method maps to a platform signal; version-gated methods must not be called below their documented API level.

### Enums

All enums live in `solution/core/src/main/kotlin/autowakeup/core/Enums.kt`, package `autowakeup.core`.

#### ProtectionStatus

```kotlin
enum class ProtectionStatus { PROTECTED, DEGRADED, UNKNOWN, FORCE_STOPPED, UNSUPPORTED }
```

- `PROTECTED`: no degraded reason and no missing/reset permission, fingerprint change, or missing check-in.
- `DEGRADED`: restricted bucket, Doze, revoked exact alarm, or background restriction.
- `UNKNOWN`: missing or reset permission, changed fingerprint, or no previous check-in.
- `FORCE_STOPPED`: force stop detected on API 35+.
- `UNSUPPORTED`: SDK below `DutyConfig.supportedMinSdk`.

#### StandbyBucket

```kotlin
enum class StandbyBucket { ACTIVE, WORKING_SET, FREQUENT, RARE, RESTRICTED }
```

Normalized app standby bucket. `RESTRICTED` maps from `STANDBY_BUCKET_RESTRICTED` (45), `STANDBY_BUCKET_NEVER` (50), and API 37's `STANDBY_BUCKET_EXEMPTED` (5).

#### WakeSource

```kotlin
enum class WakeSource { ALARM, JOB, BOOT, PUSH, WIDGET, USER }
```

Preferred next wake source. `DutyEngine` returns `ALARM` when exact alarms are granted, else `JOB`.

#### WakeTrigger

```kotlin
enum class WakeTrigger { CHECK, BOOT, ALARM, JOB, PUSH, WIDGET, USER }
```

Why `DutyEngine.decide` was invoked. `BOOT` adds a reason; `DutyService` parses it from the `trigger` extra, defaulting to `CHECK`.

#### ForceStopState

```kotlin
enum class ForceStopState { NOT_FORCE_STOPPED, FORCE_STOPPED, UNKNOWN }
```

Force-stop diagnosis. `UNKNOWN` on API < 35 or when the platform call fails.

#### JobDiagnosis

```kotlin
enum class JobDiagnosis { KNOWN, UNKNOWN }
```

Whether job diagnostic history or stats were available for the device version.

## SDK module (`autowakeup.android`)

### AutoWakeupManager

- **Package:** `autowakeup.android`
- **File:** `solution/sdk/src/main/kotlin/autowakeup/android/AutoWakeupManager.kt`
- **Kind:** `class` (public façade)
- **Role:** Single public entry point for host apps. Wraps `DutyController`, `HeartbeatStore`, and `AlarmScheduler` behind `initialize`, `checkIn`, `status`, `lastHeartbeat`, and `scheduleNextWake`.

**Constructor:** `internal constructor(runner, statusReader, heartbeatReader, scheduler)`; host apps obtain an instance through `AutoWakeupManager.initialize(...)`.

**Public methods**

| Method | Return type | Behavior |
| --- | --- | --- |
| `initialize(context: Context, installId: String? = null, config: DutyConfig = DutyConfig())` | `AutoWakeupManager` | Companion method. Uses `context.applicationContext ?: context`, persists `installId` and `config` through `HeartbeatStore.applyConfig`, creates the manager, starts `DutyService` with `EXTRA_TRIGGER = USER`, and stores the singleton. |
| `checkIn(trigger: WakeTrigger = WakeTrigger.CHECK)` | `EngineDecision` | Runs `DutyController(context).run(trigger)`, which writes status/heartbeat and schedules the next wake. |
| `status()` | `ProtectionStatus` | Reads the last persisted `status.json` through `HeartbeatStore.readStatus()`; returns `UNKNOWN` if missing or invalid. |
| `lastHeartbeat()` | `Heartbeat?` | Reads the last persisted `heartbeat.json` through `HeartbeatStore.readHeartbeat()`; returns `null` if missing or invalid. |
| `scheduleNextWake(at: Instant, source: WakeSource = WakeSource.ALARM)` | `Unit` | Re-arms the next wake through `AlarmScheduler.schedule`. |
| `getInstance()` | `AutoWakeupManager` | Companion method. Returns the initialized singleton or throws `IllegalStateException` if `initialize` was not called. |
| `isInitialized()` | `Boolean` | Companion method. Returns `true` after `initialize` has been called. |

**Android OS / Standby Bucket interactions:** `initialize` starts the `dataSync` foreground service; `checkIn` delegates to `DutyController`, which schedules `setAlarmClock`/exact/inexact alarms and the `JobScheduler` fallback. The engine stretches the next wake to 24 hours when the bucket is `RESTRICTED` and selects `JOB` when exact alarms are revoked.

### DutyController

- **Package:** `autowakeup.android`
- **File:** `solution/sdk/src/main/kotlin/autowakeup/android/DutyController.kt`
- **Kind:** `class`
- **Role:** Android coordinator. Wires `HeartbeatStore`, `DutyEngine`, `AndroidPlatformPorts`, and `AlarmScheduler`.

**Constructor**

```kotlin
class DutyController(private val context: Context)
```

Creates a private `HeartbeatStore(context)`.

**Public methods**

```kotlin
fun run(trigger: WakeTrigger): EngineDecision
```

Behavior:

1. Reads `DutyConfig` through `store.readConfig()`.
2. Builds `DutyEngine(store.installId(), config)` and `AndroidPlatformPorts(context, store)`.
3. Calls `engine.decide(ports, trigger)`.
4. Writes `status.json` through `store.writeStatus(decision)`.
5. If `decision.shouldCheckIn` and `decision.heartbeat != null`, writes `heartbeat.json` through `store.writeHeartbeat(heartbeat)` and persists `last_check_in_at`, `next_expected_at`, `stored_fingerprint`, and `stored_permissions` through `store.saveAfterCheckIn(...)`.
6. If `decision.nextWakeAt != null`, calls `AlarmScheduler.schedule(context, at, decision.nextWakeSource ?: WakeSource.ALARM)`.
7. Returns the `EngineDecision`.

**Android OS / Standby Bucket interactions:** schedules the next wake through `AlarmScheduler`; the engine stretches the next wake to 24 hours when the bucket is `RESTRICTED` and selects `JOB` when exact alarms are revoked.

### DutyService

- **Package:** `autowakeup.android`
- **File:** `solution/sdk/src/main/kotlin/autowakeup/android/DutyService.kt`
- **Kind:** `class` extending `android.app.Service`
- **Role:** Foreground service (`foregroundServiceType="dataSync"`) that runs duty cycles and keeps an in-process timer as a last-resort wake path.

**Lifecycle methods**

| Method | Behavior |
| --- | --- |
| `onCreate()` | Creates the notification channel (`duty`, `IMPORTANCE_LOW`), builds the notification, and calls `startForeground(NOTIFICATION_ID, notification, FOREGROUND_SERVICE_TYPE_DATA_SYNC)` on API 29+ (or `startForeground(NOTIFICATION_ID, notification)` below API 29). |
| `onStartCommand(intent: Intent?, flags: Int, startId: Int): Int` | Applies launch extras (`install_id`, `check_in_interval_seconds`, `tolerance_seconds`, `detection_window_seconds`, `wake_budget_per_day`) to `HeartbeatStore`; parses the `trigger` extra into `WakeTrigger` (default `CHECK`); calls `DutyController(this).run(trigger)`; schedules an in-process wake; returns `START_STICKY`. |
| `onDestroy()` | Removes pending handler callbacks. |
| `onBind(intent: Intent?): IBinder?` | Returns `null` (started service only). |

**Private methods:** `scheduleInProcessWake()` (posts `tick` at `nextExpectedAt`), `createChannel()`, `buildNotification()`.

**Companion constants:** `CHANNEL_ID = "duty"`, `NOTIFICATION_ID = 1`, `EXTRA_TRIGGER = "trigger"`.

**Android OS / Standby Bucket interactions:** the foreground service keeps the process alive; `START_STICKY` allows restart after process death; the in-process `Handler` timer is a fallback when alarms or jobs are throttled. On Android 15+, `dataSync` FGS has a 6-hour/24-hour limit and boot receivers cannot start it; `BootReceiver` catches that failure and relies on the scheduled alarm.

### DutyJobService

- **Package:** `autowakeup.android`
- **File:** `solution/sdk/src/main/kotlin/autowakeup/android/DutyJobService.kt`
- **Kind:** `class` extending `android.app.job.JobService`
- **Role:** `JobScheduler` fallback wake path when exact alarms are revoked (P6).

**Lifecycle methods**

| Method | Behavior |
| --- | --- |
| `onStartJob(params: JobParameters): Boolean` | Runs `DutyController(this).run(WakeTrigger.JOB)`, calls `jobFinished(params, false)`, and returns `false`. |
| `onStopJob(params: JobParameters): Boolean` | Returns `false`. |

**Android OS / Standby Bucket interactions:** scheduled by `AlarmScheduler.scheduleJob` with `setMinimumLatency(delay)`, `setOverrideDeadline(delay + 10_000L)`, and `setPersisted(true)`; job ID is `AndroidPlatformPorts.JOB_ID` (1001). Jobs are subject to bucket quotas (Active 20 min/60 min, Working set 10 min/4 h, Frequent 10 min/12 h, Rare 10 min/24 h, Restricted once/day).

### AlarmScheduler

- **Package:** `autowakeup.android`
- **File:** `solution/sdk/src/main/kotlin/autowakeup/android/AlarmScheduler.kt`
- **Kind:** `object` (singleton)
- **Role:** Schedules the next wake through `AlarmManager` and optionally `JobScheduler`.

**Public methods**

```kotlin
fun schedule(context: Context, at: Instant, source: WakeSource)
```

Calls `scheduleAlarm(context, at.toEpochMilli())`; if `source == WakeSource.JOB`, also calls `scheduleJob(context, at)`.

**Private methods**

- `scheduleAlarm(context: Context, millis: Long)`: primary `setAlarmClock(AlarmClockInfo(millis, null), pi)`; on `SecurityException` or another exception, falls back to `setExactAndAllowWhileIdle` when `canScheduleExactAlarms()` is true, then to `setAndAllowWhileIdle`. Uses `PendingIntent.getBroadcast` targeting `CheckInReceiver` with `FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE`.
- `scheduleJob(context: Context, at: Instant)`: builds a persisted `JobInfo` for `DutyJobService` with `setMinimumLatency(delay)` and `setOverrideDeadline(delay + 10_000L)`; catches exceptions (the alarm remains as fallback).

**Android OS / Standby Bucket interactions:** `setAlarmClock` survives Doze and is allowed on some versions even when exact alarms are revoked; `setExactAndAllowWhileIdle` is limited to 7 per hour in Doze; `setAndAllowWhileIdle` is inexact; `JobScheduler` jobs are subject to standby bucket quotas. When the bucket is `RESTRICTED`, `DutyEngine` sets `nextWakeAt` to 24 hours out to match the 1 alarm/day allowance.

### AndroidPlatformPorts

- **Package:** `autowakeup.android`
- **File:** `solution/sdk/src/main/kotlin/autowakeup/android/AndroidPlatformPorts.kt`
- **Kind:** `class` implementing `PlatformPorts`
- **Role:** Android implementation of `PlatformPorts`; reads framework state and delegates persistence to `HeartbeatStore`.

**Constructor**

```kotlin
class AndroidPlatformPorts(
    private val context: Context,
    private val store: HeartbeatStore
) : PlatformPorts
```

**Properties**

| Property | Type | Behavior |
| --- | --- | --- |
| `sdkInt` | `Int` | `Build.VERSION.SDK_INT`. |

**Public methods**

| Method | Return type | Behavior |
| --- | --- | --- |
| `now()` | `Instant` | `Instant.now()`. |
| `standbyBucket()` | `StandbyBucket` | Reads `UsageStatsManager.appStandbyBucket`; maps `EXEMPTED` (5) or `>= STANDBY_BUCKET_RESTRICTED` (45) to `RESTRICTED`; `RARE` to `RARE`; `FREQUENT` to `FREQUENT`; `WORKING_SET` to `WORKING_SET`; else `ACTIVE`. Returns `ACTIVE` on exception. |
| `isDoze()` | `Boolean` | `PowerManager.isDeviceIdleMode`. |
| `exactAlarmGranted()` | `Boolean` | `AlarmManager.canScheduleExactAlarms()` (defaults `true` if unavailable). |
| `backgroundRestricted()` | `Boolean` | `ActivityManager.isBackgroundRestricted`. |
| `fingerprint()` | `String` | `Build.FINGERPRINT`. |
| `storedFingerprint()` | `String?` | `store.storedFingerprint()`. |
| `permissions()` | `Map<String, Boolean>` | `POST_NOTIFICATIONS` (checked on API 33+, `true` below) and `SCHEDULE_EXACT_ALARM` (from `exactAlarmGranted()`). |
| `storedPermissions()` | `Map<String, Boolean>` | `store.storedPermissions()`. |
| `lastCheckInAt()` | `Instant?` | `store.lastCheckInAt()`. |
| `nextExpectedAt()` | `Instant?` | `store.nextExpectedAt()`. |
| `wasForceStopped()` | `Boolean?` | Returns `null` on API < 35; otherwise reads `ActivityManager.getHistoricalProcessStartReasons(1)?.firstOrNull()?.wasForceStopped()`; returns `null` on exception. |
| `pendingJobReasonsHistory()` | `List<String>?` | Returns `null` on API < 36; otherwise `JobScheduler.getPendingJobReasonsHistory(JOB_ID)?.map { it.toString() }`; `null` on exception. |
| `pendingJobReasonStats()` | `Map<String, Long>?` | Returns `null` on API < 37; otherwise `JobScheduler.getPendingJobReasonStats(JOB_ID)` mapped to `Map<String, Long>` in milliseconds; `null` on exception. |

**Companion:** `const val JOB_ID = 1001`; `private const val EXEMPTED_BUCKET = 5`.

**Android OS / Standby Bucket interactions:** `EXEMPTED` (5) is treated as `RESTRICTED` because API 37 can report it when the app is restricted; `NEVER` (50) and `RESTRICTED` (45) also map to `RESTRICTED`. Version-gated calls (`wasForceStopped` API 35+, `pendingJobReasonsHistory` API 36+, `pendingJobReasonStats` API 37+) return `null` below their API level.

### HeartbeatStore

- **Package:** `autowakeup.android`
- **File:** `solution/sdk/src/main/kotlin/autowakeup/android/HeartbeatStore.kt`
- **Kind:** `class`
- **Role:** Persists configuration, install ID, heartbeat, status, and post-check-in state in `SharedPreferences("autowakeup")` and `context.filesDir`.

**Constructor**

```kotlin
class HeartbeatStore(private val context: Context)
```

**Public methods**

| Method | Return type | Behavior |
| --- | --- | --- |
| `applyLaunchExtras(installId: String?, intervalSeconds: Int?, toleranceSeconds: Int?, detectionWindowSeconds: Int?, wakeBudget: Int?)` | `Unit` | Writes non-null/non-blank values to prefs (`install_id`, `check_in_interval_seconds`, `tolerance_seconds`, `detection_window_seconds`, `wake_budget_per_day`). |
| `applyConfig(installId: String?, config: DutyConfig)` | `Unit` | Persists `installId` and the `DutyConfig` values through `applyLaunchExtras`. Used by `AutoWakeupManager.initialize`. |
| `installId()` | `String` | Returns stored `install_id`, else reads `filesDir/install_id.txt`, else generates a UUID, writes it to `install_id.txt`, and returns it. |
| `readConfig()` | `DutyConfig` | If `check_in_interval_seconds` is in prefs, builds `DutyConfig` from prefs (defaults 3600/900/10800/240); else reads `filesDir/config.json` if present; else returns `DutyConfig()`. |
| `writeHeartbeat(heartbeat: Heartbeat)` | `Unit` | Writes `heartbeat.toJson()` to `filesDir/heartbeat.json`. |
| `writeStatus(decision: EngineDecision)` | `Unit` | Writes `filesDir/status.json` with `status`, `force_stop_state`, `job_diagnosis`, `detection_alert`, `should_check_in`, and `reasons` (joined by `"; "`). |
| `readStatus()` | `ProtectionStatus` | Reads `filesDir/status.json` and returns its `status` value; returns `ProtectionStatus.UNKNOWN` if the file is missing or invalid. |
| `readHeartbeat()` | `Heartbeat?` | Reads `filesDir/heartbeat.json` and reconstructs `Heartbeat`; returns `null` if the file is missing or invalid. |
| `lastCheckInAt()` | `Instant?` | Reads `last_check_in_at` epoch millis from prefs. |
| `nextExpectedAt()` | `Instant?` | Reads `next_expected_at` epoch millis from prefs. |
| `storedFingerprint()` | `String?` | Reads `stored_fingerprint` from prefs. |
| `storedPermissions()` | `Map<String, Boolean>` | Parses `stored_permissions` JSON from prefs; returns an empty map on missing or invalid data. |
| `saveAfterCheckIn(now: Instant, nextExpected: Instant, fingerprint: String, permissions: Map<String, Boolean>)` | `Unit` | Writes `last_check_in_at`, `next_expected_at`, `stored_fingerprint`, and `stored_permissions` to prefs. |

**Android OS / Standby Bucket interactions:** none directly; stores the state that `AndroidPlatformPorts` exposes to `DutyEngine` and the artifacts (`heartbeat.json`, `status.json`) that `AutoWakeupManager` and outside checkers read.

### CheckInReceiver

- **Package:** `autowakeup.android`
- **File:** `solution/sdk/src/main/kotlin/autowakeup/android/CheckInReceiver.kt`
- **Kind:** `class` extending `android.content.BroadcastReceiver`
- **Role:** Receives alarm broadcasts from `AlarmScheduler` and forwards them to `DutyService`.

**Public methods**

```kotlin
override fun onReceive(context: Context, intent: Intent)
```

Starts `DutyService` with `EXTRA_TRIGGER = WakeTrigger.ALARM.name` through `startForegroundService`; on exception, calls `DutyController(context).run(WakeTrigger.ALARM)` directly.

**Android OS / Standby Bucket interactions:** alarms scheduled with `setAlarmClock`, `setExactAndAllowWhileIdle`, or `setAndAllowWhileIdle` wake this receiver; if the foreground service cannot start (for example, under background restrictions), the direct `DutyController` call still records the check-in.

### BootReceiver

- **Package:** `autowakeup.android`
- **File:** `solution/sdk/src/main/kotlin/autowakeup/android/BootReceiver.kt`
- **Kind:** `class` extending `android.content.BroadcastReceiver`
- **Role:** Reschedules the duty after reboot (`BOOT_COMPLETED`, `LOCKED_BOOT_COMPLETED`).

**Public methods**

```kotlin
override fun onReceive(context: Context, intent: Intent)
```

Calls `DutyController(context).run(WakeTrigger.BOOT)`; then tries to start `DutyService` with `EXTRA_TRIGGER = WakeTrigger.BOOT.name`; catches exceptions because Android 15+ may reject starting a `dataSync` foreground service from boot (the scheduled alarm remains).

**Android OS / Standby Bucket interactions:** boot rescheduling re-arms the alarm chain; on Android 15+, `dataSync` FGS cannot start from boot, so the alarm scheduled by `DutyController` is the durable path.

## Sample module (`autowakeup.sample`)

### MainActivity

- **Package:** `autowakeup.sample`
- **File:** `sample/src/main/kotlin/autowakeup/sample/MainActivity.kt`
- **Kind:** `class` extending `android.app.Activity`
- **Role:** Minimal sample host activity. Demonstrates `AutoWakeupManager.initialize`, `checkIn`, `status`, and `lastHeartbeat`. The SDK library itself has zero UI activities.

**Public methods**

```kotlin
override fun onCreate(savedInstanceState: Bundle?)
```

Initializes `AutoWakeupManager` with a sample install ID and `DutyConfig`, runs `manager.checkIn(WakeTrigger.USER)`, and displays the returned status, next wake, and heartbeat in a `TextView`.

**Android OS / Standby Bucket interactions:** the sample activity is the launcher entry point; `AutoWakeupManager.initialize` starts the library's `DutyService` foreground service and schedules the next wake.

## Manifest and permissions

- **Library manifest (`solution/sdk/src/main/AndroidManifest.xml`):**
  - Permissions: `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `INTERNET`, `ACCESS_NETWORK_STATE`.
  - Components: `DutyService` (`foregroundServiceType="dataSync"`), `DutyJobService` (`BIND_JOB_SERVICE`), `BootReceiver` (`BOOT_COMPLETED`, `LOCKED_BOOT_COMPLETED`), `CheckInReceiver`.
  - No `<activity>` and no custom `Application` class.
- **Sample manifest (`sample/src/main/AndroidManifest.xml`):**
  - Declares the launcher `MainActivity` (`android:exported="true"`) and `android:allowBackup="false"`.
  - Inherits the library permissions and components through manifest merging.

## Standby bucket and OS lifecycle interactions

- **`ACTIVE`, `WORKING_SET`, `FREQUENT`, `RARE`:** mapped to `StandbyBucket`; `DutyEngine` reports `DEGRADED` only for `RESTRICTED`.
- **`RESTRICTED` (45), `NEVER` (50), and API 37 `EXEMPTED` (5):** mapped to `StandbyBucket.RESTRICTED`; `DutyEngine` reports `DEGRADED` and stretches `nextWakeAt` to 24 hours (Restricted allows 1 alarm/day).
- **Doze:** `isDoze()` adds a degraded reason; `setAlarmClock` is the primary wake path, with `setExactAndAllowWhileIdle` (7 per hour in Doze) and `setAndAllowWhileIdle` fallbacks.
- **Exact-alarm revocation:** `exactAlarmGranted()` false adds a degraded reason and selects `WakeSource.JOB`; `AlarmScheduler` still arms an alarm and a persisted job.
- **Force stop:** API 35+ `wasForceStopped()` returns `FORCE_STOPPED`; `DutyEngine` returns `shouldCheckIn = false`, `nextWakeAt = null`, and `detectionAlert = true` (recovery is out of scope; detection only).
- **Version gating:** `wasForceStopped()` API 35+, `getPendingJobReasonsHistory()` API 36+, `getPendingJobReasonStats()` API 37+; below those levels the ports return `null` and the engine reports `UNKNOWN`.
- **Android 15+ FGS limits:** `dataSync` FGS has a 6-hour/24-hour limit and cannot start from boot; `BootReceiver` catches the failure and relies on the alarm chain.
