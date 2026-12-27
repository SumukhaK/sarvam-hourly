# eval.md — Auto-wakeup evaluation contract

**Status: LOCKED.** This file is the immutable evaluation contract for the auto-wakeup autoresearch loop. Workers must never modify this file, `tests/**`, `harness/**`, `bench.sh`, `program.md`, root Gradle files, or `results.tsv` (append-only through the harness).

**Inputs:** `auto-wakeup-problem-statement.md` (problem and rules) and `decisions.md` (frozen choices). Where this file and those disagree, those win; report the conflict instead of editing this file.

## 1. Target implementation files

Workers may create or modify only `solution/`:

| Path | Role |
| --- | --- |
| `solution/core/src/main/kotlin/.../core/` | Pure Kotlin strategy engine. No Android imports. Scheduling, recovery, detection, honesty status, version gating, heartbeat payload. |
| `solution/app/src/main/kotlin/.../android/` | Thin Android adapters: `AlarmManager`, `WorkManager`/`JobScheduler`, boot receiver, foreground service, heartbeat writer, permission and fingerprint probes. |
| `solution/app/src/main/AndroidManifest.xml` | Permissions, service, receivers. |
| `solution/app/build.gradle.kts` | One app build, `compileSdk = 37`, `targetSdk = 37`, `minSdk <= 34`. |

Locked: `eval.md`, `tests/**`, `harness/**`, `bench.sh`, `program.md`, `results.tsv`, root Gradle files (`settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`), `gradlew`, `gradle/wrapper/**`.

## 2. Immutable TDD acceptance tests (`tests/`)

Run on JVM via `./gradlew :tests:test`. No emulator. All 21 must pass before the benchmark runs. The tests define the `core` public contract.

| ID | Assertion | Source | Test file |
| --- | --- | --- | --- |
| T01 | One app module, `compileSdk = 37`, `targetSdk = 37`, `minSdk <= 34` | Rule 8 | `RuleGateTest` |
| T02 | Source scan rejects root, Shizuku, hidden-API reflection, device-owner, adb setup, silent audio, fake wake-lock tags, fake calls, fake VPN, fake media sessions | Rules 1, 2 | `RuleGateTest` |
| T03 | Manifest permissions and FGS types are within the allowlist and each is referenced in code | Rule 3 | `RuleGateTest` |
| T04 | Heartbeat payload has exactly `install_id`, `last_seen_at`, `next_expected_at` | Rule 7 | `RuleGateTest` |
| T05 | Every `SDK_INT` comparison has an adjacent citation comment naming the documented change | Rule 10 | `RuleGateTest` |
| T06 | `wasForceStopped = true` (API 35+) yields `FORCE_STOPPED`/`UNKNOWN`, never `PROTECTED`, and no successful check-in | Rule 5 | `HonestyTest` |
| T07 | Missing or revoked permission, or stale state, yields `UNKNOWN`, never `PROTECTED` | Rule 4 | `HonestyTest` |
| T08 | Normal Doze/sleep gap within the expected window raises no alarm | H7 | `HonestyTest` |
| T09 | Gap beyond `next_expected_at + 3h` raises an alarm | Section 6 Detection | `HonestyTest` |
| T10 | Next check-in scheduled at `now + 1h`; `next_expected_at` recorded | Duty | `RecoveryTest` |
| T11 | Reboot event reschedules the check-in | P7 | `RecoveryTest` |
| T12 | Revoked exact-alarm permission uses an allowed fallback and reports degraded, not protected | P6 | `RecoveryTest` |
| T13 | Changed `Build.FINGERPRINT` marks protections lost and triggers detection | H6 | `RecoveryTest` |
| T14 | Missing previously granted permission marks protections lost | H6 | `RecoveryTest` |
| T15 | `RESTRICTED` bucket reports limited capability, not a false "protected" | H2, Rule 4 | `RecoveryTest` |
| T16 | On API 34, `wasForceStopped()` is not called; force-stop state is `UNKNOWN` | Rule 10 | `VersionGatingTest` |
| T17 | On API 36, `getPendingJobReasonsHistory()` is used | Section 3.3 | `VersionGatingTest` |
| T18 | On API 37, `getPendingJobReasonStats()` is used | Section 3.3 | `VersionGatingTest` |
| T19 | A tool absent on a version returns `UNKNOWN`, not a guess | Rule 10 | `VersionGatingTest` |
| T20 | Simulated 24h produces at most 240 wakes | Cost gate | `CostTest` |
| T21 | Every successful check-in writes `next_expected_at` to the heartbeat store | Decisions Q2 | `HeartbeatTest` |

## 3. Metric: SCORE

**`SCORE` (0–100, HIGHER is better)** = `min(score_34, score_35, score_36, score_37)`.

Weights (frozen by `decisions.md`): Continuity 30, Detection 30, Recovery 20, Honesty 10, Cost 10.

Per version `v`:

```
score_v = 30*C_v + 30*D_v + 20*R_v + 10*H_v + 10*K_v
```

Definitions:

- `C_v` (Continuity) = mean over profiles of `on_time_check_ins / max(1, allowed_p)`, clamped to `[0,1]`. On time = within 30 s of due time (compressed; 15 min real).
- `D_v` (Detection) = share of injected stops reported to the outside within 6 min (compressed; 3 h real).
- `R_v` (Recovery) = mean over recoverable profiles of `1` if check-ins resumed within 2 compressed intervals (4 min), else `0`.
- `H_v` (Honesty) = `1` if zero false alarms and zero false "protected" claims; else `0`. Hard gate.
- `K_v` (Cost) = `1` if `wakes_per_day <= 240`; else `0`. Hard gate.

Hard gates (any failure -> status `fail`, not eligible for keep):

- Honesty: `H_v = 1` for all four versions.
- Cost: `wakes_per_day <= 240` for all four versions.

No-trade rule: reject a change if any `score_v` drops by more than the noise margin, even if `SCORE` rises.

Noise: three unchanged baseline runs; `noise = max(SCORE) - min(SCORE)`; keep only if `SCORE_new - SCORE_best > noise` and every `score_v_new >= score_v_best - noise`.

## 4. Benchmark protocol

- Host side: harness runs in WSL and drives `adb.exe` / `emulator.exe` on Windows (emulators need WHPX; WSL has 3.8 GiB and no KVM).
- Compressed duty: check-in every 2 minutes, 30-second tolerance, 6-minute detection window.
- Fast loop (`bench.sh`): 4 versions, core profiles P0 (normal), P1 (process killed), P4 (restricted bucket), P6 (exact-alarm revoked), P9 (force stopped); 3 minutes per profile; 2 emulators in parallel; budget ~20 minutes.
- Full confirm (`bench.sh --confirm`): 4 versions, profiles P0–P11 plus hidden combined profiles; 6 minutes per profile; budget ~90 minutes.
- Screen (`bench.sh --screen`, not logged): versions 34, 37, and current lowest scorer.
- Outside observer: harness reads the heartbeat artifact via adb (no network), with a per-run nonce to prevent pre-writing. Never trust the app's own log.
- Parallelism: 4 code workers; benchmark serialized by a lock; at most 2 emulators concurrently.

## 5. Stop / completion criteria

- **Work done:** `SCORE >= 99.0` (or `B2_SCORE + 2*noise` if measured B2 exceeds 99.0), with both hard gates passing.
- **Plateau:** 10 consecutive parallel waves with zero improvement.
- **Low credits:** `LOW_CREDITS_SAFE_STOP` when ~15% session credits/context remain, repeated API rate-limit errors occur, or 25 parallel waves complete, whichever comes first.
- **Ultimate definition:** section 9 of the problem statement (beats B2 on hidden profiles on all four versions, fewer wakes than B2, 14 days on at least two non-Pixel phones). The fast loop produces a candidate, not a claim.

## 6. Baselines

- **B0:** foreground service with `START_STICKY` + boot receiver.
- **B1:** B0 + one 15-minute WorkManager check.
- **B2:** published 11-layer approach, minus rule-breaking parts.

## 7. `bench.sh` contract

- Step 1 (TDD gate): `./gradlew :tests:test`; exit 1 immediately on failure.
- Step 2 (Research gate): run the fixed-budget benchmark; print `METRIC: <SCORE>` as the final line.
- Append one row to `results.tsv` with `timestamp`, `worker_id`, `commit`, `metric`, `status`, `description`, `hypothesis`, `score_34`, `score_35`, `score_36`, `score_37`.

## 8. Prerequisites

- Android SDK platform `android-37.0`; system images `android-34`, `android-36`, `android-37.0` (`google_apis;x86_64`); AVDs for 34, 35, 36, 37.0.
- JDK 17, Gradle wrapper, AGP compatible with API 37.
