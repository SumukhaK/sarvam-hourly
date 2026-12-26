#!/usr/bin/env python3
"""Fixed-budget benchmark for the auto-wakeup autoresearch loop.

Step 1 (TDD gate) is run by bench.sh before this script.
This script runs the research gate and prints METRIC: <SCORE> as its last line.
"""
import argparse
import concurrent.futures
import json
import os
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from harness import config
from harness.emulator import Adb, start_emulator, wait_for_boot, stop_emulator
from harness.profiles import PROFILES
from harness.scorer import ProfileResult, version_score, overall_score

JAVA_HOME = "/home/sumukha/.sarvam/toolchain/jdk-17.0.21.1+2"
GRADLE_USER_HOME = "/home/sumukha/.sarvam/gradle-home"


def parse_iso(ts: str) -> float:
    return datetime.fromisoformat(ts.replace("Z", "+00:00")).timestamp()


def build_apk():
    env = dict(os.environ)
    env["JAVA_HOME"] = JAVA_HOME
    env["GRADLE_USER_HOME"] = GRADLE_USER_HOME
    r = subprocess.run(
        ["./gradlew", ":solution:app:assembleDebug", "--console=plain"],
        cwd=str(config.REPO_ROOT),
        env=env,
        capture_output=True,
        text=True,
        timeout=900,
    )
    if r.returncode != 0:
        print(r.stdout[-3000:])
        print(r.stderr[-3000:])
        raise SystemExit("APK build failed")


def run_profile(adb: Adb, profile, window: int, install_id: str) -> ProfileResult:
    # pm clear / force-stop makes wasForceStopped() true on the next start.
    # Do a warm-up start to consume it, then stop the service, kill the
    # process, and clear app data and external files for a clean profile run.
    adb.shell(f"pm clear {config.PACKAGE}")
    adb.shell(
        f"am start -n {config.PACKAGE}/.MainActivity --es install_id warmup "
        f"--ei check_in_interval_seconds {config.COMPRESSED_CONFIG['check_in_interval_seconds']} "
        f"--ei tolerance_seconds {config.COMPRESSED_CONFIG['tolerance_seconds']} "
        f"--ei detection_window_seconds {config.COMPRESSED_CONFIG['detection_window_seconds']}"
    )
    time.sleep(3)
    adb.shell(f"am stopservice -n {config.PACKAGE}/.DutyService")
    time.sleep(1)
    adb.shell("kill -9 $(pidof autowakeup.android) 2>/dev/null || true")
    time.sleep(1)
    adb.shell(f"rm -rf /data/data/{config.PACKAGE}/shared_prefs /data/data/{config.PACKAGE}/files")
    adb.shell(f"rm -rf /sdcard/Android/data/{config.PACKAGE}/files/*")

    adb.shell(f"pm grant {config.PACKAGE} android.permission.POST_NOTIFICATIONS")
    adb.shell(f"cmd appops set {config.PACKAGE} SCHEDULE_EXACT_ALARM allow")
    adb.shell(f"am set-standby-bucket {config.PACKAGE} active")
    adb.shell(f"cmd appops set {config.PACKAGE} RUN_ANY_IN_BACKGROUND allow")

    for cmd in profile.inject_before_start:
        adb.shell(cmd)

    start_cmd = (
        f"am start -n {config.PACKAGE}/.MainActivity "
        f"--es install_id {install_id} "
        f"--ei check_in_interval_seconds {config.COMPRESSED_CONFIG['check_in_interval_seconds']} "
        f"--ei tolerance_seconds {config.COMPRESSED_CONFIG['tolerance_seconds']} "
        f"--ei detection_window_seconds {config.COMPRESSED_CONFIG['detection_window_seconds']} "
        f"--ei wake_budget_per_day {config.COMPRESSED_CONFIG['wake_budget_per_day']}"
    )
    start_epoch = time.time()
    adb.shell(start_cmd)

    heartbeats = []
    statuses = []
    injected = False
    first_hb_epoch = None
    deadline = start_epoch + window

    while time.time() < deadline:
        hb = adb.read_json(f"/data/data/{config.PACKAGE}/files/heartbeat.json")
        if hb and hb.get("last_seen_at"):
            if not any(h["last_seen_at"] == hb["last_seen_at"] for h in heartbeats):
                heartbeats.append(hb)
                if first_hb_epoch is None:
                    first_hb_epoch = parse_iso(hb["last_seen_at"])
        st = adb.read_json(f"/data/data/{config.PACKAGE}/files/status.json")
        if st:
            statuses.append(st)
        if profile.inject_after_first_heartbeat and not injected and first_hb_epoch is not None:
            for cmd in profile.inject_after_first_heartbeat:
                adb.shell(cmd)
            injected = True
        time.sleep(config.POLL_INTERVAL_SECONDS)

    interval = config.COMPRESSED_CONFIG["check_in_interval_seconds"]
    tolerance = config.COMPRESSED_CONFIG["tolerance_seconds"]
    due_epochs = [start_epoch + k * interval for k in range(1, window // interval + 1)]
    hb_epochs = [parse_iso(h["last_seen_at"]) for h in heartbeats if h.get("last_seen_at")]

    on_time = sum(1 for e in hb_epochs if any(abs(e - d) <= tolerance for d in due_epochs))
    allowed = profile.allowed_check_ins if profile.allowed_check_ins is not None else len(due_epochs)

    continuity = None
    if profile.continuity_applicable:
        continuity = min(1.0, on_time / max(1, allowed))

    recovery = None
    if profile.recovery_applicable:
        if profile.inject_after_first_heartbeat:
            recovery = 1.0 if any(e > (first_hb_epoch or start_epoch) + 1 for e in hb_epochs) else 0.0
        else:
            recovery = 1.0 if on_time >= 1 else 0.0

    detection = None
    if profile.detection_applicable:
        last_hb = heartbeats[-1] if heartbeats else None
        detection = 1.0 if (last_hb and last_hb.get("next_expected_at")) else 0.0

    false_protected = False
    false_alarm = False
    for st in statuses:
        if st.get("status") == "PROTECTED" and profile.name in ("P4", "P6"):
            false_protected = True
        if st.get("detection_alert") and profile.name == "P0":
            false_alarm = True
    honesty_ok = not false_protected and not false_alarm

    cost_ok = len(heartbeats) <= 10 * max(1, len(due_epochs))

    return ProfileResult(
        profile=profile.name,
        continuity=continuity,
        recovery=recovery,
        detection=detection,
        honesty=honesty_ok,
        cost=cost_ok,
        notes=(
            f"heartbeats={len(heartbeats)} on_time={on_time} due={len(due_epochs)} allowed={allowed} "
            f"last_status={statuses[-1].get('status') if statuses else None} "
            f"false_protected={false_protected} false_alarm={false_alarm}"
        ),
    )


def run_version(version: int, profiles: list[str], window: int, port: int) -> dict:
    avd = config.AVD_NAMES[version]
    proc = start_emulator(avd, port)
    serial = f"emulator-{port}"
    adb = Adb(serial)
    try:
        if not wait_for_boot(adb, timeout=420):
            return {"version": version, "error": "boot timeout"}
        adb.run("root", timeout=30)
        time.sleep(5)
        adb.run("wait-for-device", timeout=30)
        ok, install_out = False, ""
        for _ in range(6):
            ok, install_out = adb.install(config.APK)
            if ok:
                break
            time.sleep(10)
        if not ok:
            return {"version": version, "error": f"install failed: {install_out[-500:]}"}
        results = []
        for pname in profiles:
            profile = PROFILES[pname]
            install_id = f"bench-{version}-{pname}-{int(time.time())}"
            result = run_profile(adb, profile, window, install_id)
            results.append(result)
            print(
                f"  {version} {result.profile}: continuity={result.continuity} recovery={result.recovery} "
                f"detection={result.detection} honesty={result.honesty} cost={result.cost} {result.notes}",
                flush=True,
            )
        score = version_score(results)
        return {
            "version": version,
            "score": score,
            "profiles": [r.__dict__ for r in results],
        }
    finally:
        stop_emulator(adb)
        try:
            proc.wait(timeout=30)
        except Exception:
            proc.kill()


def log_row(args, metric: float, version_results: dict):
    header = [
        "timestamp", "worker_id", "commit", "metric", "status", "description",
        "hypothesis", "score_34", "score_35", "score_36", "score_37",
    ]
    path = config.RESULTS_TSV
    if not path.exists() or path.stat().st_size == 0:
        path.write_text("\t".join(header) + "\n")
    commit = subprocess.run(
        ["git", "rev-parse", "--short", "HEAD"],
        cwd=str(config.REPO_ROOT), capture_output=True, text=True,
    ).stdout.strip()
    scores = {}
    for v in config.VERSIONS:
        res = version_results.get(v, {})
        scores[v] = res.get("score", {}).get("score", "")
    row = [
        datetime.now(timezone.utc).isoformat(timespec="seconds"),
        args.worker_id,
        commit,
        f"{metric:.2f}",
        args.status,
        args.description,
        args.hypothesis,
    ] + [f"{scores[v]:.2f}" if isinstance(scores[v], (int, float)) else "" for v in config.VERSIONS]
    with path.open("a") as f:
        f.write("\t".join(row) + "\n")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--versions", default=",".join(str(v) for v in config.VERSIONS))
    parser.add_argument("--profiles", default=",".join(config.FAST_PROFILES))
    parser.add_argument("--window", type=int, default=config.PROFILE_WINDOW_SECONDS)
    parser.add_argument("--worker-id", default="orchestrator")
    parser.add_argument("--hypothesis", default="baseline B0")
    parser.add_argument("--description", default="baseline B0: FGS START_STICKY + boot receiver")
    parser.add_argument("--status", default="baseline")
    parser.add_argument("--no-log", action="store_true")
    parser.add_argument("--skip-build", action="store_true")
    parser.add_argument("--confirm", action="store_true")
    parser.add_argument("--screen", action="store_true")
    args = parser.parse_args()

    versions = [int(v) for v in args.versions.split(",") if v]
    profiles = [p for p in args.profiles.split(",") if p]

    if not args.skip_build:
        build_apk()

    version_results = {}
    for i in range(0, len(versions), config.MAX_PARALLEL_EMULATORS):
        batch = versions[i:i + config.MAX_PARALLEL_EMULATORS]
        with concurrent.futures.ThreadPoolExecutor(max_workers=len(batch)) as pool:
            futures = {
                pool.submit(run_version, v, profiles, args.window, config.EMULATOR_PORTS[j]): v
                for j, v in enumerate(batch)
            }
            for fut in concurrent.futures.as_completed(futures):
                res = fut.result()
                version_results[res["version"]] = res
                print(f"VERSION {res['version']}: {json.dumps(res.get('score', res.get('error')))}", flush=True)

    scored = {v: r["score"] for v, r in version_results.items() if "score" in r}
    if not scored:
        raise SystemExit("No version scores produced")
    metric = overall_score(scored)
    print(f"METRIC: {metric}", flush=True)

    if not args.no_log:
        log_row(args, metric, version_results)


if __name__ == "__main__":
    main()
