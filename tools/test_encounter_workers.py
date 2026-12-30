import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

if __package__:
    from . import encounter_workers as workers, guard_baselines as guards
    from .guard_load import LoadGate, capacity
else:
    import encounter_workers as workers, guard_baselines as guards
    from guard_load import LoadGate, capacity


class WorkerTests(unittest.TestCase):
    def test_load_control_holds_and_resumes_without_exceeding_slots(self):
        self.assertEqual(capacity(16, 1.0, 6, 6), 4)
        self.assertEqual(capacity(16, .95, 0, 6), 4)
        self.assertEqual(capacity(16, .15, 0, 6), 6)
        self.assertEqual(capacity(16, .70, 5, 6), 5)
        self.assertLess(capacity(16, .9, 5, 6), 5)
        self.assertEqual(capacity(16, .10, 1, 1), 1)

    def test_quiet_worker_waits_before_starting(self):
        from unittest.mock import patch
        with TemporaryDirectory() as directory, patch("time.sleep") as sleep:
            with patch(LoadGate.__module__ + ".sample", return_value=(0, 1, 8 * 1024**3)):
                gate = LoadGate(1)
            loads = iter([None, .99, .40])
            gate.update = lambda: setattr(gate, "load", next(loads))
            with gate.admit(Path(directory), quiet=True):
                self.assertEqual(sleep.call_count, 2)
                self.assertEqual(len(gate.active), 1)
            self.assertFalse(gate.active)

    def test_paused_worker_resumes_when_a_slot_opens(self):
        with TemporaryDirectory() as directory:
            gate = LoadGate.__new__(LoadGate)
            gate.slots = 2
            gate.active = []
            for name in ("worker-1", "local-long", "worker-0"):
                root = Path(directory) / name
                root.mkdir()
                gate.active.append(root / "pause")
            gate.schedule()
            self.assertEqual([p.exists() for p in gate.active], [False, False, True])
            self.assertEqual(gate.active[0].parent.name, "local-long")
            gate.active.pop(0)
            gate.schedule()
            self.assertFalse(any(p.exists() for p in gate.active))

    def test_assignment_and_order(self):
        names = ["one", "two", "three"]
        a, b, c = [{"case": name} for name in names]
        batches = [[b], [a, c], []]
        with TemporaryDirectory() as directory:
            queue = Path(directory)
            for n, owner in enumerate([1, 0, 1], 1):
                (queue / str(n)).write_text(f"worker-{owner}\n")
            workers.check_claims(queue, names, batches)
            self.assertEqual(workers.merge(names, batches), [a, b, c])
            with self.assertRaises(ValueError):
                workers.check_claims(queue, names, [[a], [b, c], []])
            (queue / "1").write_text("worker-99")
            with self.assertRaises(ValueError):
                workers.check_claims(queue, names, batches)

    def test_never_accept_partial_reordered_or_duplicate_batches(self):
        a, b, extra = [{"case": name} for name in ("one", "two", "extra")]
        for bad in ([[a]], [[a], [a, b]], [[b, a]], [[extra], [a, b]], [[a, b], [b]]):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                workers.merge(["one", "two"], bad)

    def test_fixed_work_checks_are_independent_of_timed_scores(self):
        base = guards.load(guards.BASELINES)
        rows = [dict(case=name, limit=n, workNodes=n, repeats=2, status="verified", discovery="raw",
                     solverSha256="ABC", rootKey=base["encounter-guards", name]["rootKey"], done="false")
                for name, n in guards.stability_cases().items()]
        guards.check_stability(rows, base, "ABC")
        for changes in (dict(rootKey="other"), dict(workNodes=10), dict(limit=1), dict(status="mismatch"),
                        dict(solverSha256="other"), dict(discovery="installed"), dict(repeats=1)):
            with self.subTest(changes=changes), self.assertRaises(ValueError):
                guards.check_stability([dict(rows[0], **changes), *rows[1:]], base, "ABC")
        with self.assertRaises(ValueError):
            guards.check_stability(rows[:-1], base, "ABC")
