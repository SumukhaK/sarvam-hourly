# Auto-wakeup research

An Android app that keeps an hourly duty alive across Android 14, 15, 16, and 17 (API 34-37) within the platform's rules, and makes sure an outside checker finds out when it cannot.

This repository is a **reference Android application** (`solution/app`) powered by a **pure-Kotlin decision engine** (`solution/core`). It is not a pre-packaged `.aar` SDK: `solution/core` is a plain Kotlin/JVM module with no Android imports, and `solution/app` is the reference Android integration that wires the engine to `AlarmManager`, `JobScheduler`, a foreground service, and the heartbeat store.

This repository is also the working tree for an autoresearch loop: one hypothesis per wave, a fixed benchmark, and a ratchet merge only when the score improves without breaking the hard gates.

## Benchmark result

**SCORE: 42.50 -> 100.00** (baseline B0 to Wave 4), with **100.00 on all four API levels** (34, 35, 36, 37) and both hard gates passing (Honesty = 1, Cost = 1).

`SCORE` is the minimum of the four per-version scores, so the result holds on every supported Android version, not just the newest.

| Wave | Code commit | SCORE | API 34 | API 35 | API 36 | API 37 | Change |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Baseline B0 | `d66058f` | 42.50 | 42.50 | 50.00 | 50.00 | 50.00 | FGS `START_STICKY` + boot receiver |
| Wave 1 | `237bde7` | 64.17 | 64.17 | 85.83 | 100.00 | 75.83 | Schedule next wake after check-in; `JobScheduler` fallback when exact alarm revoked |
| Wave 2 | `3262065` | 78.33 | 78.33 | 100.00 | 100.00 | 90.00 | P6 inexact alarm fallback + FGS timer; map `NEVER` bucket to `RESTRICTED` |
| Wave 3 | `fcbd028` (merge `5463618`) | 90.00 | 100.00 | 100.00 | 100.00 | 90.00 | `setAlarmClock` primary wake chain with exact/inexact fallbacks |
| Wave 4 | `b807d79` (merge `0e650a8`) | 100.00 | 100.00 | 100.00 | 100.00 | 100.00 | Treat `EXEMPTED` standby bucket (5) as `RESTRICTED` |

Full run history is in [`results.tsv`](results.tsv); the run summary and next steps are in [`HANDOFF.md`](HANDOFF.md).

## What shipped in Waves 1-4

- **Wave 1: alarm chain + job fallback.** `DutyController` schedules the next wake after every check-in. `AlarmScheduler` schedules an alarm and falls back to a persisted `JobScheduler` job (`DutyJobService`) when exact alarms are revoked.
- **Wave 2: P6 fallback + bucket mapping.** When the wake source is `JOB`, `AlarmScheduler` also arms an inexact `setAndAllowWhileIdle` alarm so the job cannot be batched past the tolerance window. `DutyService` keeps an in-process timer as a last resort. `AndroidPlatformPorts` maps `NEVER` and `RESTRICTED` buckets to `RESTRICTED` so the app reports `DEGRADED` instead of a false `PROTECTED`.
- **Wave 3: `setAlarmClock` primary.** `AlarmScheduler` uses `setAlarmClock` as the primary wake path (survives Doze and is allowed on some versions even when exact alarms are revoked), with `setExactAndAllowWhileIdle` and `setAndAllowWhileIdle` fallbacks.
- **Wave 4: `EXEMPTED` bucket.** API 37 can report `STANDBY_BUCKET_EXEMPTED` (5) when the harness restricts the app. `AndroidPlatformPorts` treats it as `RESTRICTED`, removing the P4 false `PROTECTED` claim and taking API 37 from 90 to 100.

## Architecture

- `solution/core/`: pure Kotlin/JVM decision engine (`jvmToolchain(17)`). No Android imports. Contains `DutyEngine`, `DutyConfig`, `EngineDecision`, `Heartbeat`, `PlatformPorts`, and the status, bucket, trigger, and diagnosis enums.
- `solution/app/`: reference Android application (`applicationId = "autowakeup.android"`, `minSdk = 26`, `compileSdk = 37`, `targetSdk = 37`). Contains `AutoWakeupApp`, `MainActivity`, `DutyService` (foreground service), `DutyJobService` (`JobScheduler` fallback), `CheckInReceiver`, `BootReceiver`, `AlarmScheduler`, `AndroidPlatformPorts`, and `HeartbeatStore`.
- `tests/`: 21 immutable JVM acceptance tests covering rule gates, honesty, recovery, version gating, cost, and heartbeat payloads.
- `harness/`: fixed-budget benchmark driver (`bench.py`), emulator and adb control (`emulator.py`), failure profiles (`profiles.py`), scoring (`scorer.py`), and configuration (`config.py`).
- `bench.sh`: TDD gate (`./gradlew :tests:test`) followed by the research gate (`python3 harness/bench.py`).
- **Standalone SDK distribution:** the [`sdk` branch](https://github.com/SumukhaK/sarvam-hourly/tree/sdk) packages the engine and Android integration as a reusable Android library module (`solution/sdk`, `com.android.library`) that builds an `.aar` artifact with zero UI activities, plus a minimal `sample/` host app and a single public façade, `AutoWakeupManager` (`initialize`, `checkIn`, `status`, `lastHeartbeat`). Use that branch when integrating the engine into another Android app.

The app targets API 37 (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 26`) and uses Kotlin 2.4.21 with AGP 9.5.3. See [`API_DOCS.md`](API_DOCS.md) for the complete class-by-class reference.

## Programmatic Entry Point & Integration

This repository is a reference app, not a pre-packaged `.aar` SDK. To reuse the logic, depend on the `:solution:core` module directly (it is a plain Kotlin/JVM module) and follow the `solution/app` wiring for Android.

For a standalone, reusable Android library distribution, see the [`sdk` branch](https://github.com/SumukhaK/sarvam-hourly/tree/sdk): it converts the Android integration into an Android library module (`solution/sdk`) that builds an `.aar` artifact, moves `MainActivity` into a minimal `sample/` app, and exposes `AutoWakeupManager` (`initialize`, `checkIn`, `status`, `lastHeartbeat`) as the single entry point for host apps.

### Primary entry points

- `autowakeup.android.DutyController` (`solution/app/src/main/kotlin/autowakeup/android/DutyController.kt`) is the Android coordinator. `run(trigger)` reads the stored config and install ID, builds `DutyEngine` and `AndroidPlatformPorts`, evaluates the decision, writes `status.json` and (when due) `heartbeat.json`, and schedules the next wake through `AlarmScheduler`.
- `autowakeup.core.DutyEngine` (`solution/core/src/main/kotlin/autowakeup/core/DutyEngine.kt`) is the pure decision engine. `decide(ports, trigger)` takes a `PlatformPorts` implementation and returns an `EngineDecision`. It has no Android imports.
- `autowakeup.core.DutyConfig` (`solution/core/src/main/kotlin/autowakeup/core/DutyConfig.kt`) carries the check-in interval, tolerance, detection window, wake budget, and supported SDK range.

### Initialization

```kotlin
import autowakeup.android.HeartbeatStore
import autowakeup.core.DutyConfig
import autowakeup.core.DutyEngine
import java.time.Duration

// Android: persist launch configuration (MainActivity and DutyService do this from intent extras).
val store = HeartbeatStore(context)
store.applyLaunchExtras(
    installId = "install-123",
    intervalSeconds = 3600,
    toleranceSeconds = 900,
    detectionWindowSeconds = 10800,
    wakeBudget = 240
)

// Pure core: construct the engine directly with a DutyConfig.
val config = DutyConfig(
    checkInInterval = Duration.ofHours(1),
    tolerance = Duration.ofMinutes(15),
    detectionWindow = Duration.ofHours(3),
    wakeBudgetPerDay = 240
)
val engine = DutyEngine(installId = store.installId(), config = config)
```

### Scheduling and check-in

```kotlin
import autowakeup.android.AlarmScheduler
import autowakeup.android.DutyController
import autowakeup.core.WakeSource
import autowakeup.core.WakeTrigger

// Android: run one duty cycle (writes status/heartbeat and schedules the next wake).
val decision = DutyController(context).run(WakeTrigger.CHECK)

// Android: schedule an explicit wake through AlarmScheduler.
decision.nextWakeAt?.let { at ->
    AlarmScheduler.schedule(
        context = context,
        at = at,
        source = decision.nextWakeSource ?: WakeSource.ALARM
    )
}

// Pure core: evaluate a decision with any PlatformPorts implementation.
val coreDecision = engine.decide(ports = myPlatformPorts, trigger = WakeTrigger.CHECK)
```

`DutyService` starts the foreground service and calls `DutyController.run(trigger)`; `CheckInReceiver` and `BootReceiver` forward alarm and boot broadcasts to `DutyService` (falling back to `DutyController` if the service cannot start); `DutyJobService` handles the `JobScheduler` fallback.

### Status and heartbeat inspection

```kotlin
import autowakeup.android.DutyController
import autowakeup.android.HeartbeatStore
import autowakeup.core.WakeTrigger
import java.io.File

// Android: inspect the persisted state.
val store = HeartbeatStore(context)
val lastCheckIn = store.lastCheckInAt()        // Instant?
val nextExpected = store.nextExpectedAt()      // Instant?
val fingerprint = store.storedFingerprint()    // String?
val permissions = store.storedPermissions()    // Map<String, Boolean>

// Android: read the files written by DutyController.
val statusJson = File(context.filesDir, "status.json").readText()
val heartbeatJson = File(context.filesDir, "heartbeat.json").readText()

// Inspect the decision returned by DutyController.run(...).
val decision = DutyController(context).run(WakeTrigger.CHECK)
val status = decision.status                   // ProtectionStatus
val alert = decision.detectionAlert            // true when detection should fire
val heartbeat = decision.heartbeat             // Heartbeat? (present when shouldCheckIn)
val nextWakeAt = decision.nextWakeAt           // Instant?
val reasons = decision.reasons                 // List<String>
```

`Heartbeat.toJson()` emits exactly `install_id`, `last_seen_at`, and `next_expected_at`. See [`API_DOCS.md`](API_DOCS.md) for every class, constructor, method, and enum.

## Scoring

`SCORE = min(score_34, score_35, score_36, score_37)`.

Per version:

`score_v = 30*C_v + 30*D_v + 20*R_v + 10*H_v + 10*K_v`

- `C_v` (Continuity): on-time check-ins within the tolerance window.
- `D_v` (Detection): share of injected stops reported to the outside within the detection window.
- `R_v` (Recovery): check-ins resume within two compressed intervals after a recoverable stop.
- `H_v` (Honesty): hard gate. Zero false alarms and zero false `PROTECTED` claims.
- `K_v` (Cost): hard gate. At most 240 wakes per day.

The full contract is in [`eval.md`](eval.md); frozen design choices are in [`decisions.md`](decisions.md); the problem statement is in [`auto-wakeup-problem-statement.md`](auto-wakeup-problem-statement.md).

## Setup

Prerequisites:

- JDK 17.
- Android SDK with platform `android-37.0`, build-tools, platform-tools, and emulator.
- System images: `android-34`, `android-35`, `android-36` (`google_apis;x86_64`) and `android-37.2` (`aosp_atd;x86_64`).
- AVDs named `autowakeup_api34`, `autowakeup_api35`, `autowakeup_api36`, and `autowakeup_api37_atd`.
- A `local.properties` file pointing `sdk.dir` at the Android SDK (gitignored).

`harness/config.py` contains machine-specific paths for `adb.exe` and `emulator.exe` (WSL driving Windows emulators). Update `ADB`, `EMULATOR`, and `AVD_NAMES` if your SDK or AVD names differ. `bench.sh` defaults `JAVA_HOME` and `GRADLE_USER_HOME` to `/home/sumukha/.sarvam/...`; override them in the environment if needed.

## Usage

```bash
./gradlew :tests:test              # TDD gate only (21 tests)
./bench.sh                         # TDD gate + fast-loop benchmark, logs results.tsv
./bench.sh --no-log                # run without appending to results.tsv
./bench.sh --versions 37 --no-log --skip-build
./bench.sh --versions 35 --profiles P0,P4 --window 180 --no-log
./bench.sh --confirm               # full confirm protocol (P0-P11, 6 min/profile)
./bench.sh --screen                # screen versions 34, 37, and the lowest scorer
```

The final line of `bench.sh` is `METRIC: <SCORE>`.

The fast loop runs profiles P0 (normal), P1 (process killed), P4 (restricted bucket), P6 (exact-alarm revoked), and P9 (force stopped) with a 180 s window per profile. The harness defaults to two emulators in parallel (`MAX_PARALLEL_EMULATORS = 2`). On this host, the final Wave 4 validation was run sequentially (one emulator at a time) because parallel emulators caused boot timeouts and a `START_STICKY` launch race; set `MAX_PARALLEL_EMULATORS = 1` when validating on a constrained machine.

## Repository rules

- Workers may edit only `solution/**`.
- Locked: `eval.md`, `tests/**`, `harness/**`, `bench.sh`, `program.md`, `results.tsv`, and the root Gradle files.
- `results.tsv` is append-only through the harness.
- Keep a change only if `SCORE` improves beyond the noise margin and no version score drops by more than the noise margin.

## Status and next steps

The fast loop reached `TARGET_REACHED` at `SCORE = 100.00` with both hard gates passing on all four APIs. The fast loop produces a candidate, not a claim. Remaining validation, from [`HANDOFF.md`](HANDOFF.md):

1. Run `./bench.sh --confirm` (P0-P11) to cover the full profile set.
2. Validate for 14 days on at least two non-Pixel phones on different Android versions (Samsung One UI, Xiaomi HyperOS/Honor MagicOS).
3. Compare against B2 on hidden profiles on each of Android 14-17 and confirm fewer wakes than B2.
4. Harden the harness launch sequence against the `START_STICKY` race if parallel runs are needed.
5. Verify `EXEMPTED` vs `RESTRICTED` and `NEVER` bucket semantics on physical Android 14-17 devices.

## License

This project is licensed under the [Apache License, Version 2.0](LICENSE).
