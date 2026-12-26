"""Fixed configuration for the auto-wakeup benchmark harness."""
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
PACKAGE = "autowakeup.android"
APK = REPO_ROOT / "solution/app/build/outputs/apk/debug/app-debug.apk"
RESULTS_TSV = REPO_ROOT / "results.tsv"

ADB = "/mnt/c/Users/sumuk/AppData/Local/Android/Sdk/platform-tools/adb.exe"
EMULATOR = "/mnt/c/Users/sumuk/AppData/Local/Android/Sdk/emulator/emulator.exe"

AVD_NAMES = {
    34: "autowakeup_api34",
    35: "autowakeup_api35",
    36: "autowakeup_api36",
    37: "autowakeup_api37_atd",
}

VERSIONS = [34, 35, 36, 37]

COMPRESSED_CONFIG = {
    "check_in_interval_seconds": 120,
    "tolerance_seconds": 30,
    "detection_window_seconds": 360,
    "wake_budget_per_day": 240,
}

FAST_PROFILES = ["P0", "P1", "P4", "P6", "P9"]
FULL_PROFILES = ["P0", "P1", "P2", "P3", "P4", "P5", "P6", "P7", "P8", "P9", "P10", "P11"]

PROFILE_WINDOW_SECONDS = 180
POLL_INTERVAL_SECONDS = 5
MAX_PARALLEL_EMULATORS = 2
EMULATOR_PORTS = [5554, 5556]
