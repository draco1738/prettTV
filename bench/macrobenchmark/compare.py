"""Validate two private AndroidX Macrobenchmark runs. Exit 1 on regression, 2 on invalid data."""
import argparse
import json
import math
from pathlib import Path
from statistics import median
import sys

RUNNER = "dev.zane.pretttv.perf.test"
CLASS = RUNNER + ".HomeBenchmark"
ITERATIONS = 10
# Each budget allows the greater of the relative and absolute increases (milliseconds).
BUDGETS = {
    "return median": (0.15, 20),
    "navigation CPU p95": (0.10, 2),
    "navigation overrun p95": (0.10, 2),
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def number(value, *, signed=False):
    require(type(value) in (int, float) and math.isfinite(value)
            and (signed or value > 0), "invalid measurement")
    return value


def frame_p95(result, name):
    runs = result["sampledMetrics"][name]["runs"]
    require(isinstance(runs, list) and len(runs) == ITERATIONS, f"incomplete {name}")
    values = []
    for run in runs:
        require(isinstance(run, list) and len(run) >= 12, f"too few frames for {name}")
        values.extend(number(x, signed=name == "frameOverrunMs") for x in run)
    values.sort()
    return values[math.ceil(0.95 * len(values)) - 1]


def measure(data):
    entries = data["benchmarks"]
    require(isinstance(entries, list) and len(entries) == 2, "expected exactly two scenarios")
    tests = {item["name"]: item for item in entries}
    require(set(tests) == {"warmReturn", "dpadNavigation"}, "missing or duplicate scenario")
    for item in entries:
        require(item["className"] == CLASS and item["repeatIterations"] == ITERATIONS,
                "wrong benchmark class or iteration count")
        require(item["thermalThrottleSleepSeconds"] == 0, "device reported throttling")
    returns = tests["warmReturn"]["metrics"]["timeToInitialDisplayMs"]["runs"]
    require(isinstance(returns, list) and len(returns) == ITERATIONS, "incomplete returns")
    navigation = tests["dpadNavigation"]
    return {
        "return median": median(number(v) for v in returns),
        "navigation CPU p95": frame_p95(navigation, "frameDurationCpuMs"),
        "navigation overrun p95": frame_p95(navigation, "frameOverrunMs"),
    }


def read_run(folder):
    metadata = json.loads((folder / "run.json").read_text(encoding="utf-8"))
    data = json.loads((folder / "benchmark.json").read_text(encoding="utf-8"))
    fingerprint = data["context"]["build"]["fingerprint"]
    require(isinstance(fingerprint, str) and bool(fingerprint), "missing Android build")
    for key in ("device", "display", "harness", "apk", "run"):
        require(isinstance(metadata[key], str) and bool(metadata[key]), f"missing {key}")
    return metadata, fingerprint, measure(data)


def compare(baseline, candidate):
    before, build, old = read_run(baseline)
    after, new_build, new = read_run(candidate)
    require(before["run"] != after["run"], "cannot compare a run with itself")
    require(build == new_build, "different Android builds")
    for key in ("device", "display", "harness"):
        require(before[key] == after[key], f"different {key}")
    failed = False
    for name, (ratio, delta) in BUDGETS.items():
        limit = old[name] + max(abs(old[name]) * ratio, delta)
        worse = new[name] > limit
        failed |= worse
        print(f"{'FAIL' if worse else 'PASS'}  {name}  {old[name]:.2f} -> "
              f"{new[name]:.2f} ms  (limit {limit:.2f} ms)")
    return 1 if failed else 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path)
    args = parser.parse_args()
    try:
        sys.exit(compare(args.baseline, args.candidate))
    except (OSError, ValueError, KeyError, TypeError, OverflowError) as error:
        print(f"Invalid run — {error}", file=sys.stderr)
        sys.exit(2)
