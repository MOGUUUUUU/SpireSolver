import os
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase
from unittest.mock import patch

if __package__:
    from . import guard_baselines as guards, guard_checkpoints as cache, encounter_workers as workers
else:
    import guard_baselines as guards, guard_checkpoints as cache, encounter_workers as workers


class CheckpointTests(TestCase):
    def test_first_complete_result_and_corruption(self):
        with TemporaryDirectory() as tmp:
            args = Path(tmp), "local-guards", ["a"]
            with self.assertRaises(ValueError):
                cache.checkpoint(*args, lambda: [])
            row = dict(case="a", hp="1", verified="1")
            self.assertEqual(cache.checkpoint(*args, lambda: [row])[0]["checkpoint"], "fresh")
            stored = cache.checkpoint(*args, lambda: self.fail("retried completed case"))
            self.assertEqual(stored, [dict(row, checkpoint="reused")])
            file = next(Path(tmp).glob("*.json"))
            file.write_bytes(file.read_bytes() + b" ")
            with self.assertRaises(ValueError):
                cache.checkpoint(*args, lambda: [])

    def test_content_identity(self):
        with TemporaryDirectory() as tmp:
            base = Path(tmp)
            java = base / "java"
            java.write_bytes(b"runtime")

            def signature(name, fixed=False, jar=b"jar", harness=b"test"):
                work = base / name
                work.mkdir()
                (work / "solver.jar").write_bytes(jar)
                (work / "Boot.class").write_bytes(harness)
                (work / "encounter-guards.tsv").write_bytes(b"cases")
                cp = os.pathsep.join([str(work), str(work / "solver.jar")])
                return cache.fingerprint(work, dict(java=str(java), args=["-cp", cp], fixedWork=fixed))

            first = signature("one")
            self.assertEqual(first, signature("two"))
            self.assertNotEqual(first, signature("three", fixed=True))
            self.assertNotEqual(first, signature("four", jar=b"other"))
            self.assertNotEqual(first, signature("five", harness=b"other"))

    def test_resume_all_cases_and_keep_order(self):
        with TemporaryDirectory() as tmp:
            work = Path(tmp) / "run"
            work.mkdir()
            quiet = list(guards.stability_cases())
            shared = [n for n in guards.encounters() if n not in quiet]
            calls = []

            def worker(label, group, cases, options=()):
                names = cases or options[0].split("=")[1].split(",")
                calls.extend(names)
                return [dict(case=n, verified="1") for n in names]

            with patch.object(cache, "fingerprint", return_value="frozen"):
                for _ in range(2):
                    batches = cache.resume(work, dict(workers=2), shared, quiet, worker, workers.merge, workers.write)
                    self.assertEqual(len(workers.merge(shared + quiet, batches)), 150)
                    self.assertEqual(len(guards.read_rows(work / "local-guards.csv")), 33)
            self.assertCountEqual(calls, list(guards.work_limits()))

    def test_fixed_work_never_passes_timed_audit(self):
        baseline = guards.load(guards.BASELINES)
        group, name = "local-guards", "sentries"
        limits = guards.work_limits()
        row = dict(baseline[group, name], solverSha256="A", verified="1", passive=0, potions=1,
                   budgetMs="0", sliceMs="0", workNodes=limits[name], candidateLimit=limits[name],
                   searchDone="false")
        guards.compare(baseline, group, [row], name, "A", limits)
        with self.assertRaises(ValueError):
            guards.compare(baseline, group, [row], name, "A")
        for invalid in (dict(workNodes=1), dict(candidateLimit=1), dict(workNodes=limits[name]+1)):
            with self.assertRaises(ValueError):
                guards.compare(baseline, group, [dict(row, **invalid)], name, "A", limits)
