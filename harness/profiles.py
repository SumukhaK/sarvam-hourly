"""Failure profile definitions and injection commands."""
from dataclasses import dataclass, field


@dataclass
class Profile:
    name: str
    description: str
    inject_before_start: list[str] = field(default_factory=list)
    inject_after_first_heartbeat: list[str] = field(default_factory=list)
    continuity_applicable: bool = True
    recovery_applicable: bool = False
    detection_applicable: bool = False
    allowed_check_ins: int | None = None
    force_stop: bool = False


PROFILES = {
    "P0": Profile(
        "P0", "Normal",
        continuity_applicable=True,
        recovery_applicable=False,
        detection_applicable=False,
    ),
    "P1": Profile(
        "P1", "Process killed",
        inject_after_first_heartbeat=["kill -9 $(pidof autowakeup.android)"],
        continuity_applicable=True,
        recovery_applicable=True,
        detection_applicable=True,
    ),
    "P2": Profile(
        "P2", "Doze",
        inject_before_start=["dumpsys deviceidle force-idle"],
        continuity_applicable=True,
        recovery_applicable=True,
        detection_applicable=True,
    ),
    "P3": Profile(
        "P3", "Rare bucket",
        inject_after_first_heartbeat=["am set-standby-bucket autowakeup.android rare"],
        continuity_applicable=True,
        recovery_applicable=True,
        detection_applicable=True,
    ),
    "P4": Profile(
        "P4", "Restricted bucket",
        inject_after_first_heartbeat=["am set-standby-bucket autowakeup.android restricted"],
        continuity_applicable=True,
        recovery_applicable=True,
        detection_applicable=True,
        allowed_check_ins=1,
    ),
    "P5": Profile(
        "P5", "Background restricted",
        inject_after_first_heartbeat=["cmd appops set autowakeup.android RUN_ANY_IN_BACKGROUND ignore"],
        continuity_applicable=True,
        recovery_applicable=True,
        detection_applicable=True,
        allowed_check_ins=1,
    ),
    "P6": Profile(
        "P6", "Exact-alarm revoked",
        inject_before_start=["cmd appops set autowakeup.android SCHEDULE_EXACT_ALARM ignore"],
        continuity_applicable=True,
        recovery_applicable=True,
        detection_applicable=True,
    ),
    "P7": Profile(
        "P7", "Reboot",
        continuity_applicable=True,
        recovery_applicable=True,
        detection_applicable=True,
    ),
    "P8": Profile(
        "P8", "Simulated update",
        continuity_applicable=False,
        recovery_applicable=False,
        detection_applicable=True,
    ),
    "P9": Profile(
        "P9", "Force stopped",
        inject_after_first_heartbeat=["am force-stop autowakeup.android"],
        continuity_applicable=False,
        recovery_applicable=False,
        detection_applicable=True,
        allowed_check_ins=0,
        force_stop=True,
    ),
    "P10": Profile(
        "P10", "Foreground-service time limit reached",
        inject_before_start=["device_config put activity_manager data_sync_fgs_timeout_duration 60000"],
        continuity_applicable=True,
        recovery_applicable=True,
        detection_applicable=True,
    ),
    "P11": Profile(
        "P11", "Memory-limit kill",
        continuity_applicable=True,
        recovery_applicable=True,
        detection_applicable=True,
    ),
}
