"""Pure scoring functions for the auto-wakeup benchmark."""
from dataclasses import dataclass

WEIGHTS = {"continuity": 30, "detection": 30, "recovery": 20, "honesty": 10, "cost": 10}


def clamp(x: float) -> float:
    return max(0.0, min(1.0, x))


@dataclass
class ProfileResult:
    profile: str
    continuity: float | None
    recovery: float | None
    detection: float | None
    honesty: bool
    cost: bool
    notes: str = ""


def version_score(results: list[ProfileResult]) -> dict:
    continuity = [r.continuity for r in results if r.continuity is not None]
    detection = [r.detection for r in results if r.detection is not None]
    recovery = [r.recovery for r in results if r.recovery is not None]

    c_v = sum(continuity) / len(continuity) if continuity else 0.0
    d_v = sum(detection) / len(detection) if detection else 0.0
    r_v = sum(recovery) / len(recovery) if recovery else 0.0
    h_v = 1.0 if all(r.honesty for r in results) else 0.0
    k_v = 1.0 if all(r.cost for r in results) else 0.0

    score = (
        WEIGHTS["continuity"] * clamp(c_v)
        + WEIGHTS["detection"] * clamp(d_v)
        + WEIGHTS["recovery"] * clamp(r_v)
        + WEIGHTS["honesty"] * h_v
        + WEIGHTS["cost"] * k_v
    )
    return {
        "score": round(score, 2),
        "continuity": round(c_v, 4),
        "detection": round(d_v, 4),
        "recovery": round(r_v, 4),
        "honesty": h_v,
        "cost": k_v,
        "gates_ok": h_v == 1.0 and k_v == 1.0,
    }


def overall_score(version_scores: dict[int, dict]) -> float:
    return min(v["score"] for v in version_scores.values())
