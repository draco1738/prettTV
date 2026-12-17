"""Synthetic AndroidX result data only. No Gradle, Android device or network required."""
import contextlib
import io
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from compare import CLASS, ITERATIONS, compare, measure
from run import idle


def report(ms=100, cpu=12, overrun=-8):
    common = dict(className=CLASS, repeatIterations=ITERATIONS, thermalThrottleSleepSeconds=0)
    return {"context": {"build": {"fingerprint": "lab-build"}}, "benchmarks": [
        dict(common, name="warmReturn", metrics={
            "timeToInitialDisplayMs": {"runs": [ms] * ITERATIONS}
        }),
        dict(common, name="dpadNavigation", sampledMetrics={
            "frameDurationCpuMs": {"runs": [[cpu] * 20 for _ in range(ITERATIONS)]},
            "frameOverrunMs": {"runs": [[overrun] * 20 for _ in range(ITERATIONS)]},
        }),
    ]}


class RegressionTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory(dir=Path(__file__).resolve().parent)
        self.addCleanup(temp.cleanup)
        self.base, self.new = Path(temp.name) / "base", Path(temp.name) / "new"
        self.write(self.base, report())

    def write(self, folder, data, **changes):
        meta = dict(device="tv", display="panel", harness="v1", apk="test", run=folder.name)
        meta.update(changes)
        folder.mkdir(exist_ok=True)
        (folder / "run.json").write_text(json.dumps(meta), encoding="utf-8")
        (folder / "benchmark.json").write_text(json.dumps(data), encoding="utf-8")

    def gate(self):
        with contextlib.redirect_stdout(io.StringIO()):
            return compare(self.base, self.new)

    def test_tolerance_boundary_and_negative_overrun(self):
        self.write(self.new, report(ms=120, cpu=14, overrun=-6), apk="new-build")
        self.assertEqual(0, self.gate())

    def test_each_regression_is_a_failure(self):
        for change in (dict(ms=121), dict(cpu=14.1), dict(overrun=-5.9)):
            with self.subTest(change=change):
                self.write(self.new, report(**change))
                self.assertEqual(1, self.gate())

    def test_relative_tolerance_for_larger_magnitudes(self):
        self.write(self.base, report(ms=400, cpu=40, overrun=-30))
        self.write(self.new, report(ms=459, cpu=43.9, overrun=-27.1))
        self.assertEqual(0, self.gate())

    def test_real_samples_drive_nearest_rank_tail(self):
        data = report()
        samples = data["benchmarks"][1]["sampledMetrics"]["frameDurationCpuMs"]["runs"]
        samples[0][:10] = [30] * 10
        self.assertEqual(12, measure(data)["navigation CPU p95"])
        samples[1][0] = 30
        self.assertEqual(30, measure(data)["navigation CPU p95"])

    def test_missing_short_duplicate_and_throttled_runs_fail(self):
        for mutate in (
            lambda rows: rows.pop(),
            lambda rows: rows[1].update(name="warmReturn"),
            lambda rows: rows[1].update(className="different"),
            lambda rows: rows[1].update(thermalThrottleSleepSeconds=4),
            lambda rows: rows[0]["metrics"]["timeToInitialDisplayMs"]["runs"].pop(),
            lambda rows: rows[1]["sampledMetrics"]["frameOverrunMs"]["runs"].pop(),
            lambda rows: rows[1]["sampledMetrics"]["frameOverrunMs"]["runs"][0].clear(),
        ):
            data = report()
            mutate(data["benchmarks"])
            with self.assertRaises(ValueError):
                measure(data)

    def test_invalid_samples_fail(self):
        for data in (report(ms=float("nan")), report(cpu=float("inf")), report(cpu=-2),
                     report(overrun=False), report(ms="100")):
            with self.assertRaises(ValueError):
                measure(data)

    def test_mixed_runs_and_replayed_baseline_fail(self):
        for key in ("device", "display", "harness", "run"):
            with self.subTest(key=key):
                self.write(self.new, report(), **{key: "base"})
                with self.assertRaises(ValueError):
                    self.gate()
        data = report()
        data["context"]["build"]["fingerprint"] = "another"
        self.write(self.new, data)
        with self.assertRaises(ValueError):
            self.gate()

    def test_preflight_rejects_playback_sleep_or_missing_evidence(self):
        def check(power, media):
            idle(lambda _, service: power if service == "power" else media)

        check("mWakefulness=Awake", "MediaSession state=2")
        for media in ("MediaSession state=3", "MediaSession state=PLAYING",
                      "MediaSession state=6", "", "Permission Denial: media_session"):
            with self.assertRaises(ValueError):
                check("mWakefulness=Awake", media)
        with self.assertRaises(ValueError):
            check("mWakefulness=Asleep", "MediaSession state=2")


if __name__ == "__main__":
    unittest.main()
