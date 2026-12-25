# Auto-wakeup: decisions

Here are my picks, with what I found on the machine folded in.

## 1. Duty: hourly check-in vs fixed-time alarm

**Pick: keep one check-in per hour as the fixed fast-loop duty.**

- It gives 24 samples a day, so a 15-minute tolerance and a 3-hour detection window are measurable in a short run. A fixed-time alarm gives one sample a day and is confounded by time of day (Doze maintenance windows, OEM night freezes).
- It exercises every bucket and Doze regime continuously, which is the actual research question.
- It does not test sub-minute exactness, so if the product is a medicine reminder, add a fixed-time alarm as a secondary slow-loop profile (e.g. 9 pm, tight tolerance). Do not mix duties in one run; comparability dies.

## 2. Smallest acceptable outside checker

**Pick: a tiny scheduled checker plus a single-row heartbeat store, with the harness as the fast-loop observer.**

- Slow loop: a cron (GitHub Action or Cloudflare Worker) reads `{install_id, last_seen_at, next_expected_at}` from one row (Gist/KV/table) and alerts when `now > next_expected_at + 3h`. It carries only install ID and timestamps, costs about zero, and is replaceable by swapping the endpoint.
- Fast loop: the harness process on the host is the outside observer (reads emulator state via adb, no network), so push and network flakiness do not contaminate the metric.
- A second phone is the alert recipient, not the checker. It cannot observe the first phone's silence without a shared store anyway.
- A fixed-period dead-man's-switch (healthchecks.io) only works if the app sends a dynamic expected interval, because Restricted allows 1/day while Active allows hourly. That is a design requirement on the solution: send `next_expected_at` when it can, so the checker can tell expected silence from a silent stop.

## 3. Non-Pixel phones

**Pick: this is inventory, not a design choice. Minimum and target below.**

- Minimum to satisfy section 9: 2 non-Pixel phones on different Android versions for 14 days, every stop detected, plus a Pixel reference.
- Target: 4 phones covering 14/15/16/17, at least one Samsung (One UI) and one Xiaomi (HyperOS) or Honor (MagicOS), since those are the documented worst offenders.
- No physical devices are connected via adb right now, so I cannot pick from evidence. I need your inventory: models, Android versions, OEM software versions, and how long each can be dedicated.
- If only 2 are available, pick Samsung plus Xiaomi/Honor and report the uncovered versions as not validated on real hardware.

## 4. One setting at install

**Pick: yes, allow exactly one optional guided setting at install, done by the setup helper, recorded as a separate variant.**

- Realistic: a family member does setup, the elderly user never reopens the app. One setting (battery unrestricted or exact alarm) is the highest-leverage intervention.
- Conditions: optional and skippable; never nag later; must match real use and be Play-allowed; record which setting was applied.
- Measure both arms (P0 without assist, P0+assist). The success criterion must be met without the setting; the with-setting number is reported as an additional result. Otherwise the loop overfits to a step many users will skip.
- One setting, not a checklist of five OEM screens.

## 5. Weights

**Pick: Continuity 30, Detection 30, Recovery 20, Honesty 10, Cost 10. Make Honesty and Cost hard gates.**

- The problem statement's own conclusion is that detection carries more weight than wake-up. Moving 5 points from Recovery to Detection encodes that.
- Detection is hardest on Android 14 (no `wasForceStopped()`, no `getPendingJobReasonsHistory()`), and `SCORE = min of four` means raising Detection weight forces the loop to solve 14 instead of hiding behind 17's tools.
- Honesty and Cost are anti-gaming measures. A false "protected" claim already breaks rule 4 and scores zero; false alarms above the agreed limit and blowing the wake budget should invalidate the run, not cost 10 points.
- Freeze these before the first experiment.

## 6. Emulators

**Pick: sequential by default; parallel only as an optional mode, max 2 on this machine, and only after a baseline noise check.**

- Grounded facts: Windows host has 16 GB RAM and 16 logical CPUs with WHPX usable; WSL is capped at 3.8 GiB. Four x86_64 emulators at 2-4 GB each would eat most of 16 GB and create CPU contention, which distorts alarm delivery, Doze transitions, and the 3-minute budget.
- Sequential math: first screen is 14 + 17 + lowest scorer = 3 versions. At about 3 minutes per run, that is 9-12 minutes, under the 15-minute target. Full four-version confirm is about 12-16 minutes.
- Only `android-35;google_apis;x86_64` is installed. Need to install `android-34`, `android-36`, and `android-37.0` (Android 17 images are named `android-37.0`, not `android-37`). All are available in sdkmanager.
- Emulators run on Windows via WHPX, not inside WSL, so the harness must either run on Windows or drive `adb.exe` across the boundary.

## What this implies for setup

- Install the three missing system images and create one AVD per version (Pixel 6 Pro profile for consistency).
- Decide the harness host side (Windows vs WSL driving `adb.exe`) before writing `eval.py`.
- Freeze the duty, weights, and gates before the first baseline.

Your turn. I am most curious about Q3, since that is the one I cannot derive from the repo or the machine.
