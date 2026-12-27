import contextlib
from copy import deepcopy
import io
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

if __package__:
    from . import compare_revisions as check, dashboard, qualification as q, report
    from .test_performance import write_csv, write_suite
    from .test_release import fixture
    from .test_report import row, DONE
else:
    import compare_revisions as check, dashboard, qualification as q, report
    from test_performance import write_csv, write_suite
    from test_release import fixture
    from test_report import row, DONE


class RevisionTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.reference = self.root / "dist"
        self.reference.mkdir()
        self.extended = self.root / "extended"
        self.extended.mkdir()
        (self.extended / "solver.jar").write_bytes(b"new build")
        self.sha = q.build_digest(self.extended)

    def save(self, runs):
        totals = {key: sum(r[key] for r in runs.values()) for key in ("pairs", "wins", "improved")}
        data = dict(solverSha256=self.sha, referenceSha256=self.sha, extended=True, passed=True,
                    runs=runs, **totals)
        (self.extended / "coverage.json").write_text(json.dumps(data), encoding="utf-8")

    def run_cli(self):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = check.main([str(self.reference), str(self.extended)])
        return code, out.getvalue(), err.getvalue()

    def test_prior_release_without_the_new_grid(self):
        # Exercise real qualification and published names, without relying on any local build.
        runs = {}
        old_build = fixture()
        for label, offset in (("full", None), ("challenge", 137420159), ("varied", None),
                              ("catalog", None), ("holdout", q.HOLDOUT_OFFSET), ("validation", q.VALIDATION_OFFSET)):
            folder = self.root / label
            write_suite(folder, label, old_build, offset)
            if label in ("challenge", "holdout"):
                meta = (folder / "qualification.json").read_bytes()
                (self.reference / (label + "-qualification-040.json")).write_bytes(meta)
            for name in q.SUITES[label]:
                key = dashboard.stem(label, name)
                if key not in q.COVERAGE + q.EXTENSIONS:
                    continue
                raw = (folder / (name + ".json")).read_bytes()
                if label != "validation":
                    (self.reference / (key + "-040.json")).write_bytes(raw)
                pairs = json.loads(raw)["records"]
                rows = [dict(p["opt"], variant="opt", case=p["case"], rep=p["rep"],
                             solverSha256=self.sha, errors=0) for p in pairs]
                write_csv(self.extended / (key + ".csv"), rows)
                runs[key] = dict(pairs=len(rows), wins=len(rows), improved=0, passed=True, failures=[])
        self.save(runs)
        result = check.compare(self.reference, self.extended)
        self.assertEqual((result["expected"], result["compared"], result["added"]), (2176, 2176, 440))
        self.assertFalse(result["invalid"] or result["regressions"] or result["missing"] or result["improved"])
        self.assertNotEqual(result["new"], result["old"])
        self.assertNotIn("speedup", result)

    def small(self, edits=None, drop=False, duplicate=False, old_loss=False):
        args = dict(case="elite", rep=0, seed=105, rootKey="d"*43, suite="complex", baseline="v030",
                    opening="committed", spine="shared", nodeLimit=5200, budgetMs=20000, sliceMs=40, errors=0)
        if old_loss:
            args.update(win=0, hp=0)
        old = report.summarize([row("base", **args), row("opt", **dict(args, hp=0 if old_loss else 44)), DONE])
        other = deepcopy(old["records"][0])
        other["rep"] = 1
        for side in ("base", "opt"):
            other[side]["seed"] += 1000
        old["records"].append(other)
        old["overall"]["pairs"] = 2
        rows = [dict(p["opt"], variant="opt", solverSha256=self.sha, case=p["case"], rep=p["rep"])
                for p in old["records"]]
        rows[0].update(edits or {})
        if drop:
            rows.pop(0)
        if duplicate:
            rows.append(rows[0])
        write_csv(self.extended / "complex.csv", rows)
        self.save(dict(complex=dict(pairs=len(rows), wins=sum(r["win"] for r in rows),
                                    improved=0, passed=True, failures=[])))
        with patch.object(q, "references", return_value=("A"*64, 137420159, {"complex": old})):
            return self.run_cli()

    def test_loss_of_an_optimized_win_or_quality_is_a_regression(self):
        # A 43 HP result still beats the 40 HP baseline, but regresses from the previous 44 HP.
        for edits in (dict(hp=43), dict(win=0, hp=0), dict(potions=3), dict(turn=4)):
            with self.subTest(edits=edits):
                code, out, err = self.small(edits)
                self.assertEqual(code, 1)
                self.assertIn("回退 1 场", out)
                self.assertIn("seed=105", err)
        code, out, err = self.small(dict(hp=45, potions=3, us=9999999))
        self.assertEqual((code, err), (0, ""))
        self.assertIn("改善 1 场", out)
        self.assertNotIn("倍", out)
        self.assertIn("改善 1 场", self.small(dict(win=1, hp=4), old_loss=True)[1])
        self.assertEqual(self.small(dict(turn=9), old_loss=True)[0], 0)

    def test_missing_and_changed_starts_are_not_counted_as_comparisons(self):
        for options in [dict(drop=True), dict(edits=dict(seed=1)), dict(edits=dict(rootKey="z"*43)),
                        dict(edits=dict(nodeLimit=5201)), dict(edits=dict(budgetMs=1))]:
            with self.subTest(options=options):
                code, out, err = self.small(**options)
                self.assertEqual(code, 2)
                self.assertIn("可比 1 场，未覆盖或不可比 1 场", out)
                self.assertIn("rep=0", err)

    def test_invalid_evidence_is_an_input_error(self):
        for edits in [dict(solverSha256="B"*64), dict(verified=0), dict(clean=0), dict(errors=1)]:
            self.assertEqual(self.small(edits)[0], 2)
        self.assertEqual(self.small(duplicate=True)[0], 2)
        (self.extended / "solver.jar").write_bytes(b"different")
        self.assertEqual(self.small()[0], 2)


if __name__ == "__main__":
    unittest.main()
