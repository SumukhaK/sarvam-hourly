# Auto-wakeup: research problem statement

*25 December 2026. Written as the input to an autoresearch loop in the style of [karpathy/autoresearch](https://github.com/karpathy/autoresearch): an agent changes one thing, runs a fixed evaluation, keeps the change if the score improves, and repeats. This file defines the problem and what "better" means. It proposes no solution. The loop files (`program.md`, the evaluator, the starting code) come later, after discussion.*

**Where this started:** [What I learned keeping an Android app alive 24/7 on Samsung, Xiaomi, and Honor](https://www.reddit.com/r/androiddev/comments/1rxhmu3/what_i_learned_keeping_an_android_app_alive_247/), r/androiddev, 18 March 2026.

## 1. The question

> An Android app has a duty to keep, such as "check in every hour" or "ring at 9 pm". The user installs it once and never opens it again. **How can the app keep that duty for weeks, within the platform's rules, and make sure somebody finds out when it can't?**
>
> **The answer must hold on the four most recent stable Android versions, not just the newest.** Today that means 14, 15, 16 and 17.

That is two problems, and both must be solved:

1. **Recovery.** Start working again after being stopped or throttled, wherever Android allows it.
2. **Detection.** When recovery isn't possible, notice the silence quickly and tell a person or another system.

### Which Android versions count

| Version | API level | Share of active devices |
| --- | --- | --- |
| Android 17 | 37 | 1.0% |
| Android 16 | 36 | 25.4% |
| Android 15 | 35 | 14.7% |
| Android 14 | 34 | 15.3% |

These are Android Studio's distribution figures as of October 2026, [as reported here](https://dev.to/mango7777/why-is-android-17-still-on-just-1-of-phones-a44). Other trackers measure differently and give different numbers.

- A solution proven only on Android 17 would have been proven for about 1 in 100 devices.
- All four together cover about 56%. Android 13 and older are out of scope for the score, but the app must say it is unsupported there rather than fail silently.
- The set is fixed for the whole research run. When Android 18 becomes stable, start a new run with a new set.

## 2. Why it matters

The person holding the phone often can't fix it. In the Reddit case, a son or daughter installs a safety app on an elderly parent's phone, and the parent never opens it. Asking that parent to change battery settings doesn't work. The same applies to a medicine reminder.

The failure is also silent. No crash is reported, and the app simply stops doing its job.

## 3. What is known

Each item is marked **[documented]** (Google's documentation), **[reported]** (one developer's account, not verified by us) or **[inferred]** (our reading).

### 3.1 The platform rations background work

**[documented]** Android puts each app in a standby bucket based on use, and [limits background work by bucket](https://developer.android.com/topic/performance/power/power-details):

| Bucket | Regular jobs | Alarms | Network |
| --- | --- | --- | --- |
| Active | 20 min per rolling 60 min | No limit | Normal |
| Working set | 10 min per 4 h | 10 per hour | Normal |
| Frequent | 10 min per 12 h | 2 per hour | Normal |
| Rare | 10 min per 24 h | 1 per hour | Off |
| Restricted | Once a day, up to 10 min | 1 per day | Off |

- **[documented]** From Android 13, an app can enter Restricted [after 8 days without user interaction](https://developer.android.com/topic/performance/appstandby).
- **[documented]** Some apps are exempt from Restricted, including apps with active widgets, apps the user has set to unrestricted, companion-device apps, and apps granted `USE_EXACT_ALARM`. Google Play limits who may use that permission.
- **[documented]** In Doze, while-idle alarms are limited to 7 per hour.
- **[documented]** Since Android 13, the bucket no longer limits high-priority push messages. The system downgrades them if they repeatedly produce no notification.

### 3.2 Some states cannot be woken from

- **[documented]** After a force stop on Android 15+, [pending intents are cancelled, and only user action should bring the app back](https://developer.android.com/about/versions/15/behavior-changes-all). The app can later learn this from `ApplicationStartInfo.wasForceStopped()`.
- **[documented]** Revoking exact-alarm permission [stops the app and cancels its future exact alarms](https://developer.android.com/develop/background-work/services/alarms).
- **[reported]** Some Honor phones force-stop apps that haven't been opened for a few days. Neither push nor alarms worked after that.

So **waking a force-stopped app is out of scope by design.** Only detection can succeed there, and it has to come from outside the app.

### 3.3 The rules differ by Android version

**[documented]** The main differences that affect this problem. "Target" means the version the app is built for, which matters as much as the version on the phone.

| Starts in | Change | Applies to |
| --- | --- | --- |
| [14](https://developer.android.com/about/versions/14/behavior-changes-all) | Exact-alarm permission is off by default for most new installs | Apps targeting 13+ |
| 14 | Background work stops soon after a process is cached; services, JobScheduler and WorkManager shouldn't be affected | All apps |
| 14 | Repeated job timeouts that cause ANRs can put an app in Restricted | All apps |
| [15](https://developer.android.com/about/versions/15/behavior-changes-15) | `dataSync` and `mediaProcessing` foreground services get 6 hours per 24 hours | Apps targeting 15+ |
| 15 | Boot receivers can't start several foreground-service types, including `dataSync` | Apps targeting 15+ |
| [15](https://developer.android.com/about/versions/15/behavior-changes-all) | Force stop cancels pending intents; `wasForceStopped()` is added | All apps |
| [16](https://developer.android.com/about/versions/16/behavior-changes-all) | Jobs running alongside a foreground service now count against the job quota | All apps |
| 16 | Jobs in the Active bucket get a quota too | All apps |
| [17](https://developer.android.com/about/versions/17/behavior-changes-all) | Apps can be killed for exceeding a memory limit | All apps |
| 17 | Background audio is restricted, with an exception for apps with the exact-alarm permission using alarm audio | All apps; stricter when targeting 17 |

The tools for finding out what happened also differ:

| Tool | 14 | 15 | 16 | 17 |
| --- | --- | --- | --- | --- |
| `ApplicationExitInfo` | Yes | Yes | Yes | Yes, plus a memory-limit reason from 17 QPR2 |
| `wasForceStopped()` | No | Yes | Yes | Yes |
| `getPendingJobReasonsHistory()` | No | No | Yes | Yes |
| `getPendingJobReasonStats()` | No | No | No | Yes |

**[inferred]** Two consequences:

- A foreground service plus a WorkManager check is a common pairing. It may behave differently on 16 and 17, because the check now uses up quota.
- Detection has the least to work with on Android 14, so a design that relies on the newest tools may look good on 17 and fail there.

### 3.4 Phone makers add their own rules

**[reported]**, from the Reddit post and [its longer version](https://dev.to/stoyan_minchev/what-android-oems-do-to-background-apps-and-the-11-layers-i-built-to-survive-it-28bb):

- Samsung puts an app to sleep after about 3 days without being opened.
- Samsung, Xiaomi and OnePlus can reset battery or autostart permissions after a system update.
- Honor flags apps that call `setAlarmClock()` more than about 3 times a day.
- Oppo and Vivo freeze apps during detected sleep hours.

There is no public API for reading a phone maker's autostart setting.

These rules come from each maker's own software version (One UI, HyperOS, ColorOS), so the same phone can behave differently after an upgrade. A result belongs to a phone, its Android version and its maker's software version together.

### 3.5 The best public attempt, and how it failed

The author stacked [11 recovery layers](https://dev.to/stoyan_minchev/what-android-oems-do-to-background-apps-and-the-11-layers-i-built-to-survive-it-28bb): foreground service, restart on destroy, alarm chain, WorkManager check, boot receiver, sync adapter, alarm-clock safety net, permission recovery, batched sensors, network triggers and user guidance. He reports cutting alarm wakes from about 4,300 to 240 a day, with battery use under 1%.

[It still failed](https://dev.to/stoyan_minchev/i-pushed-my-android-app-to-production-then-android-and-the-oems-spent-two-weeks-tearing-it-apart-1e70). A tester never reopened the app, and after about 18 days the battery exemption was gone and every layer was throttled. Play Console showed nothing. A diagnostic export from the phone revealed it.

He then added a push message every 6 hours and an email to the family when protections are lost. Results of the push test were not published in what we read.

**He has since stopped.** On 7 August 2026 he posted [I give up](https://www.reddit.com/r/SideProject/comments/1vhyo7r/i_give_up_and_heres_what_building_an_app_for/). By then he had also tried recovery workers, push wake-ups, watchdogs, family emails and dead-man's switches. **[reported]** What he says:

- The result was very good, but not "always", and a safety app has to promise always.
- A monitoring app that misses the one night that matters is worse than none, because the family stops checking.
- On Honor, an app not opened for 3 to 4 days can be killed. An app or system update can also stop it for good.
- His larger mistakes were not talking to customers first and having no way to reach them.

**What this changes for us:**

- **"Always" is not a valid goal.** The research should produce a measured reliability figure for each Android version and phone, not a promise.
- **Detection carries more weight than wake-up.** Even he couldn't close the gap by recovery alone, so what matters is how quickly and reliably a stop is noticed.
- **The gap in public knowledge is measurement.** He published techniques, but we found no published numbers showing how often each one works, by version and phone. That is something this loop can add, even if no strategy wins.

**[inferred]** Many of the 11 layers draw on the same app-level allowance. Once the app is in a strict bucket, adding more layers of the same kind may add little. **This is the main idea to test.**

### 3.6 Other work

- [KeepLiveService](https://github.com/Pangu-Immortal/KeepLiveService): 35+ keep-alive techniques, including silent audio and a loopback VPN. Useful as a list of what is ruled out here (section 5).
- [Kept](https://github.com/anujabbi/kept): an app-locking app with its own heartbeat and rules for telling a real gap from normal sleep. See its [DECISIONS.md](https://github.com/anujabbi/kept/blob/HEAD/DECISIONS.md).
- [auto-mobile issue 16871](https://github.com/kaeawc/auto-mobile/issues/16871): scores background work against "kill profiles" on an emulator. This looks closest to the evaluator we need. We have only seen an excerpt, so read it first.
- [dontkillmyapp.com](https://dontkillmyapp.com/): phone-maker behaviour, and a benchmark app.

## 4. Hypotheses to start from

Each must be able to fail.

| # | Hypothesis | It is wrong if |
| --- | --- | --- |
| H1 | In the Restricted bucket, layers sharing the app's allowance do no better than the best single one | Stacked layers recover clearly faster than the best single layer |
| H2 | Staying out of Restricted matters more than recovering from it | An app kept in a milder bucket misses as many check-ins as one in Restricted |
| H3 | Independent wake sources (alarm, push, user-visible widget) beat several of the same kind | One kind, repeated, matches a mix |
| H4 | Fewer, better-timed wakes keep the duty as well as frequent ones | Cutting wakes raises misses in every profile |
| H5 | A check from outside the phone detects every silent stop, including force stop | Some stop goes unnoticed past the limit in section 6 |
| H6 | Checking for lost permissions and a changed `Build.FINGERPRINT` on each wake catches update-related failures | A reset is missed even though the app ran after it |
| H7 | The app can tell normal sleep from real failure well enough to avoid false alarms | False alarms stay above the limit in section 6 |
| H8 | One strategy, with small version checks, works on all four Android versions | The best strategy for one version loses clearly on another, so separate strategies are needed |

## 5. Rules

A solution that breaks any of these scores zero, however well it performs.

1. No root, Shizuku, hidden APIs, device-owner mode or `adb` setup on the user's phone.
2. No disguise: no fake wake-lock names, silent audio, fake calls, fake VPN or fake media sessions.
3. Every permission and foreground-service type must match what the app really does, and be allowed by Google Play for that use.
4. Never claim to be protected when it isn't. If the state is unknown, say "unknown".
5. Never count waking from a force stop as a success.
6. Little or no backend. Anything outside the phone must be small, replaceable and listed as a cost.
7. No personal data leaves the phone beyond "this install last checked in at this time".
8. One app build for all four versions, targeting API 37. Lowering the target to avoid newer rules is not allowed.
9. Never describe a result as "always works". State the measured rate, the number of runs, the Android versions and the phones.
10. Version checks are allowed in the code, but each must cite a documented difference. If a tool doesn't exist on a version, the answer there is "unknown", not a guess.

## 6. What "better" means

The duty for the evaluation is **one check-in per hour**. The numbers below are starting proposals to agree on before the loop begins. After that they stay fixed.

| Measure | Definition | Weight |
| --- | --- | --- |
| Continuity | Check-ins done within 15 minutes of due time, as a share of those the platform allows in that profile | 30 |
| Recovery | How quickly check-ins resume after a stop that can be recovered from | 25 |
| Detection | Share of stops reported to the outside within 3 hours | 25 |
| Honesty | No false alarms, and no "protected" status during a real gap | 10 |
| Cost | Wakes per day and running time, against a fixed budget | 10 |

### Scoring across versions

Each Android version gets its own score from 0 to 100 using the table above. Then:

> **`SCORE` = the lowest of the four version scores.** The average only breaks ties.

- **Why the lowest:** with an average, 95 on Android 17 could hide 40 on Android 14. Here that result scores 40.
- **No trading one version for another:** a change is rejected if it lowers any version by more than the noise, even when `SCORE` rises.
- **Always report all four numbers.** "It works" without them is not a result.

Higher is better. "Those the platform allows" matters: without it, the loop would be punished for limits nobody can beat, or rewarded for breaking rule 5.

## 7. How to test it

### Failure profiles

| Profile | How to create it | Recovery possible? |
| --- | --- | --- |
| P0 Normal | Control run | n/a |
| P1 Process killed | Kill the app's process | Yes |
| P2 Doze | Force idle with `adb` | Yes, limited |
| P3 Rare bucket | `am set-standby-bucket` | Yes, limited |
| P4 Restricted bucket | `am set-standby-bucket`; confirm the test image accepts `restricted` | Barely |
| P5 Background restricted | `cmd appops set <pkg> RUN_ANY_IN_BACKGROUND ignore` | Barely, or not at all |
| P6 Exact-alarm permission revoked | Remove the permission | Yes, by other means |
| P7 Reboot | Restart the device | Yes |
| P8 Simulated update | Change the stored fingerprint and drop the battery exemption | Detection mainly |
| P9 Force stopped | `am force-stop` | **No. Detection only** |

Keep one or two combined profiles, such as P3 + P2 + P7, hidden from the agent to catch over-fitting.

Two more profiles exist only on some versions. Score them only where they exist:

| Profile | Versions | How to create it |
| --- | --- | --- |
| P10 Foreground-service time limit reached | 15, 16, 17 | Shorten the limit with `device_config put activity_manager data_sync_fgs_timeout_duration` |
| P11 Memory-limit kill | 17 | `am memory-limiter manual <pid> <limit>` |

On 16 and 17, also run P3 and P4 with a foreground service active, because of the quota change.

### Version matrix

Every profile runs on all four Android versions, using one emulator image for each. To keep experiments quick:

1. **Screen:** run each change on Android 14 and 17, the two ends of the range, plus whichever version currently scores lowest, since that one sets `SCORE`.
2. **Confirm:** if it looks better, run all four. Only this full result can be kept or logged as `KEEP`.
3. **Hidden check:** the hidden combined profiles also run on all four.

### Two loops

- **Fast loop, emulator.** Runs every experiment. The agent can iterate on this unattended.
- **Slow loop, real phones.** Runs the best version for days on a Pixel and at least two other makers' phones. It confirms or rejects what the fast loop found. These phones should cover at least two of the four Android versions, and ideally all four. Record the model, Android version and maker's software version for every run.

**The main threat to this research:** an emulator runs stock Android. It can imitate the platform's limits, but not Samsung's, Xiaomi's or Honor's own code. A high emulator score is evidence about stock Android only. No claim about a phone maker counts until the slow loop shows it, and then only for the versions tested.

### Open evaluator problems

1. **Time.** Hourly check-ins and an 8-day threshold don't fit in a short run. Options are forcing states with `adb`, moving the clock, or shortening the duty. Each distorts something, so validate the choice against one real-time run.
2. **Noise.** Run the unchanged baseline several times first. Only keep a change that beats the noise.
3. **Fair observer.** Judge check-ins from outside the app, never from the app's own log.
4. **Push.** High-priority push needs Google Play services and a sender, so decide whether the fast loop fakes it.

## 8. Fitting this to the loop

| Autoresearch | Setu's version | Here |
| --- | --- | --- |
| `program.md`, written by the human | `program.md` | Instructions for the agent, pointing to this file |
| `train.py`, the only file the agent edits | `solution.py` and `core/` | A small Android module holding the wake-up strategy |
| `prepare.py`, fixed and read-only | `eval.py` and `harness/` | Profile runner, outside observer and scorer |
| `val_bpb` | `SCORE` | `SCORE` from section 6 |
| `results.tsv` | `results.tsv` | Same, plus the hypothesis tested, a score for each Android version, and the score per profile |
| 5 minutes per run | 3 minutes | To be measured. Aim for under 15 minutes for the first screen; the four-version run will take longer |

Loop rules that matter most here:

- One hypothesis and one change per experiment.
- The agent may not read or change the evaluator, or detect that it is being tested.
- Between two versions with equal scores, keep the simpler one. Removing a layer without losing score is a good result.
- Record failures. "Layer X adds nothing in profile Y" is a finding worth publishing.

### Baselines

Measure every baseline on all four Android versions before the first experiment.

- **B0:** a foreground service with `START_STICKY` and a boot receiver.
- **B1:** B0 plus one 15-minute WorkManager check.
- **B2:** the published 11-layer approach, without the parts that break section 5.

## 9. When to stop

- **Success, all of these:**
  - It beats B2 on the hidden profiles on **each** of Android 14, 15, 16 and 17.
  - It uses fewer wakes than B2.
  - It holds up for 14 days on at least two non-Pixel phones running different Android versions, with every stop detected.
- **Success is a number, not a guarantee.** Even a winning strategy is reported as "kept N% of check-ins and detected M% of stops", for each version and phone.
- **Partial result:** it wins on some versions only. Report which ones, and don't call the problem solved.
- **Useful negative result:** nothing beats B1 by more than the noise. That would suggest effort belongs in detection, not wake-up.
- **Stop early:** the fast loop's ranking of B0, B1 and B2 doesn't match real phones. The evaluator is then measuring the wrong thing and must be fixed first.

## 10. To settle before starting

1. Is an hourly check-in the right duty, or should it be a fixed-time alarm, closer to a medicine reminder?
2. What is the smallest acceptable outside checker: a second phone, a scheduled GitHub Action, or something else?
3. Which non-Pixel phones are available, which Android versions do they run, and for how long?
4. Is asking the user for one setting at install allowed? It changes what is possible, and it is realistic if a family member does the setup.
5. Are the weights in section 6 right? Given how the previous attempt ended (section 3.5), should Detection count for more than Recovery?
6. Can the test computer run four emulators, or must versions run one after another? This decides how long an experiment takes.

## 11. References

**Origin**
- [Reddit post and comments](https://www.reddit.com/r/androiddev/comments/1rxhmu3/what_i_learned_keeping_an_android_app_alive_247/)
- [The author's follow-up: I give up](https://www.reddit.com/r/SideProject/comments/1vhyo7r/i_give_up_and_heres_what_building_an_app_for/) (7 August 2026)
- [The 11 layers](https://dev.to/stoyan_minchev/what-android-oems-do-to-background-apps-and-the-11-layers-i-built-to-survive-it-28bb)
- [What failed in production](https://dev.to/stoyan_minchev/i-pushed-my-android-app-to-production-then-android-and-the-oems-spent-two-weeks-tearing-it-apart-1e70)
- [Our full conversation](2026-12-25-android-app-and-sdk-ideas.md)

**Platform documentation**
- [Power management resource limits](https://developer.android.com/topic/performance/power/power-details)
- [App standby buckets](https://developer.android.com/topic/performance/appstandby)
- [Testing power restrictions with adb](https://developer.android.com/topic/performance/power/test-power)
- [Doze and battery exemptions](https://developer.android.com/training/monitoring-device-state/doze-standby)
- Behaviour changes for all apps: [Android 14](https://developer.android.com/about/versions/14/behavior-changes-all), [15](https://developer.android.com/about/versions/15/behavior-changes-all), [16](https://developer.android.com/about/versions/16/behavior-changes-all), [17](https://developer.android.com/about/versions/17/behavior-changes-all)
- Changes for apps targeting [Android 15](https://developer.android.com/about/versions/15/behavior-changes-15) and [17](https://developer.android.com/about/versions/17/behavior-changes-17)
- [JobScheduler](https://developer.android.com/reference/android/app/job/JobScheduler)
- [Alarms](https://developer.android.com/develop/background-work/services/alarms)
- [ApplicationExitInfo](https://developer.android.com/reference/android/app/ApplicationExitInfo)
- [Play's Device and Network Abuse policy](https://support.google.com/googleplay/android-developer/answer/16559646)
- [Google and Samsung on consistent background work](https://android-developers.googleblog.com/2023/05/improving-consistency-of-background-work-on-android.html)

**Related discussions**
- [Background processing in 2025](https://www.reddit.com/r/androiddev/comments/1mlr8jh/whats_the_state_of_background_processing_in_2025/)
- [Stable background tracking on Android 14/15+](https://www.reddit.com/r/androiddev/comments/1tp32yg/is_anyone_else_actually_able_to_maintain_stable/)
- [Media3 on killed foreground services](https://github.com/androidx/media/issues/1928)

**Method**
- [karpathy/autoresearch](https://github.com/karpathy/autoresearch) and its [program.md](https://github.com/karpathy/autoresearch/blob/HEAD/program.md)
- [Setu](https://github.com/SumukhaK/Setu), where this loop was used before
