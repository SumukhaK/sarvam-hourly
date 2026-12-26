# program.md — Auto-wakeup autonomous loop manual

This is the step-by-step manual for the autonomous autoresearch loop. Read it with `auto-wakeup-problem-statement.md`, `decisions.md`, and `eval.md`.

## 1. Three-document alignment

Every hypothesis must obey:

- `auto-wakeup-problem-statement.md` — the problem, rules, and scoring.
- `decisions.md` — frozen choices (duty, outside checker, weights, emulators).
- `eval.md` — the locked evaluation contract.

Never modify `eval.md`, `tests/**`, `harness/**`, `bench.sh`, `program.md`, root Gradle files, or `results.tsv` (append-only through the harness). Workers may edit only `solution/**`.

## 2. The loop

1. Read the current best `SCORE` and the top of `results.tsv`.
2. Form one falsifiable hypothesis that obeys the three documents.
3. Give each worker one isolated `git worktree` branched from the current best `autoresearch/main` commit.
4. Each worker makes one change in `solution/**`, runs `./bench.sh` in its worktree, and reports `METRIC`.
5. The orchestrator verifies the winner sequentially on `autoresearch/main`, logs `keep`/`discard`/`fail` in `results.tsv`, and rebases active workers onto the new best commit.
6. Repeat until a stop condition.

## 3. Parallel execution via git worktrees

- Spawn up to 4 code workers (Sarvam Code sub-agent runtime and local CPU cores permitting).
- Each worker gets its own worktree: `/tmp/sarvam-wt-1`, `/tmp/sarvam-wt-2`, ...
- Branch each worktree from the current best `autoresearch/main` commit.
- One hypothesis and one change per worker. Do not mix unrelated changes.
- The benchmark is serialized by a lock; at most 2 emulators run concurrently.
- Workers run the TDD gate first (`./gradlew :tests:test`), then `./bench.sh` in their worktree.

## 4. Sequential verification and ratchet merge

- A worker result is eligible only if all 21 TDD tests pass and both hard gates pass (Honesty, Cost).
- Re-run `./bench.sh` sequentially on `autoresearch/main` before keeping a change.
- Keep only if `SCORE_new - SCORE_best > noise` and no version score drops by more than `noise`.
- On keep: cherry-pick/merge the commit onto `autoresearch/main`, log `keep` in `results.tsv`, and rebase active workers onto the new best commit.
- **Backup cadence:** immediately after every `keep` merge on `autoresearch/main` (or every 3 waves, whichever comes first), run `git push -u origin autoresearch/main` to back up code and `results.tsv` to GitHub. Do not wait for the exit protocol.
- On TDD failure: log `fail` and remove the worktree with `git worktree remove --force`.
- On no improvement: log `discard` and remove the worktree with `git worktree remove --force`.
- Tie between equal scores: keep the simpler change (fewer lines, fewer layers).

## 5. Stop conditions

- **Stop Condition A (Work Done):** `SCORE >= 99.0` (or `B2_SCORE + 2 * noise` if measured B2 exceeds 99.0) with both hard gates passing, OR 10 consecutive parallel waves with zero improvement.
- **Stop Condition B (Low Credits / Rate-Limit Safety):** `LOW_CREDITS_SAFE_STOP` when ~15% session credits/context remain, repeated API rate-limit errors occur, or 25 parallel waves complete, whichever comes first. Halt all parallel workers immediately.

## 6. Mandatory exit protocol (both stop conditions)

1. Remove all temporary `/tmp/sarvam-wt-*` git worktrees cleanly.
2. Write or update `HANDOFF.md` in the repository root with:
   - Stop Reason (`TARGET_REACHED`, `PLATEAU`, or `LOW_CREDITS_SAFE_STOP`)
   - Baseline vs. Best Metric and winning commit hash
   - What Worked (winning changes aligned with `decisions.md`)
   - Dead Ends (failed/discarded hypotheses from `results.tsv`)
   - Next-Step Queue (top 3–5 concrete hypotheses)
3. Commit `results.tsv` and `HANDOFF.md` to `autoresearch/main` and run `git push -u origin autoresearch/main`.

## 7. `results.tsv` schema

Tab-separated columns:

`timestamp`, `worker_id`, `commit`, `metric`, `status`, `description`, `hypothesis`, `score_34`, `score_35`, `score_36`, `score_37`

Status values: `baseline`, `keep`, `discard`, `fail`.

## 8. Running the benchmark

```bash
./bench.sh                      # TDD gate + fast-loop benchmark, logs results.tsv
./bench.sh --no-log             # run without logging
./bench.sh --versions 35 --profiles P0,P4 --window 180 --no-log   # quick probe
./bench.sh --confirm            # full confirm protocol (P0-P11, 6 min/profile)
```

The final line of `bench.sh` is `METRIC: <SCORE>`.

## 9. Current state

- Baseline: B0 (foreground service with `START_STICKY` + boot receiver, no alarm chain).
- Baseline metric is recorded in `results.tsv`.
- Next hypotheses to try (one per worker):
  1. Add an exact-alarm chain (`AlarmManager.setExactAndAllowWhileIdle`) with inexact fallback.
  2. Add a 15-minute `WorkManager`/`JobScheduler` check alongside the foreground service.
  3. Add boot-time rescheduling without starting a `dataSync` foreground service (Android 15+ restriction).
  4. Add fingerprint and permission-reset detection on each wake.
  5. Add a heartbeat store that emits `next_expected_at` on every successful check-in.
