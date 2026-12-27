"""The default-budget control keeps incompatible budgets in distinct processes."""
import json
from pathlib import Path
import tempfile
import unittest

if __package__:
    from . import default_budget, qualification as q, report
    from .test_report import row
else:
    import default_budget, qualification as q, report
    from test_report import row


class DefaultBudgetTest(unittest.TestCase):
    def setUp(self):
        d = tempfile.TemporaryDirectory()
        self.addCleanup(d.cleanup)
        self.root = Path(d.name)
        (self.root / "solver.jar").write_bytes(b"solver")
        self.digest = q.build_digest(self.root)
        self.anchor = self.root / "complex-040.json"
        self.write("all")
        for name in default_budget.NAMES:
            self.write(name)

    def write(self, name, lost=False, **overrides):
        lines = []
        for case, rep, seed, opening in q.expected_grid("complex"):
            if name not in (case, "all"):
                continue
            args = dict(case=case, rep=rep, opening=opening, seed=seed, spine="shared", errors=0,
                        terminalLine=1, paused=0, baseline="v030", suite="complex", rootKey="A"*43,
                        sliceMs=40, nodeLimit=5200 if name == "all" else 0,
                        budgetMs=20000 if name in ("all", "boss") else 10000)
            args.update(overrides)
            lines.extend([row("base", us=5000, **args),
                          row("opt", us=50, hp=38 if lost and rep==0 else 40, **args)])
        raw = report.summarize(lines + [f"BENCH DONE pairs={len(lines)//2} failures=0"])
        raw["solverSha256"] = self.digest
        path = self.anchor if name == "all" else self.root / (name+".json")
        path.write_text(json.dumps(raw), encoding="utf-8")

    def test_rebuild_and_match_starts(self):
        data = default_budget.compare(self.root, self.anchor)
        self.assertTrue(data["passed"])
        self.assertEqual([g["pairs"] for g in data["groups"].values()], [50, 45, 5])
        self.assertIn("100.00", default_budget.markdown(data))
        self.write("silent", rootKey="B"*43)
        with self.assertRaisesRegex(ValueError, "指纹"):
            default_budget.compare(self.root, self.anchor)

    def test_reject_zero_measurement(self):
        source = self.root / "elite.json"
        bad = json.loads(source.read_text(encoding="utf-8"))
        bad["records"][2]["opt"]["us"] = 0
        source.write_text(json.dumps(bad), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "计时"):
            default_budget.compare(self.root, self.anchor)

    def test_wrong_time_or_nodes(self):
        for name, change in [("boss", dict(budgetMs=10000)), ("elite", dict(budgetMs=20000)),
                             ("potion", dict(nodeLimit=5200))]:
            with self.subTest(name=name):
                self.write(name, **change)
                with self.assertRaisesRegex(ValueError, "默认时限"):
                    default_budget.compare(self.root, self.anchor)
                self.write(name)

    def test_quality_change_remains_visible(self):
        self.write("sentries", lost=True)
        result = default_budget.compare(self.root, self.anchor)
        self.assertFalse(result["passed"])
        self.assertEqual(len(result["issues"]), 1)
        source = self.root / "sentries.json"
        bad = json.loads(source.read_text(encoding="utf-8"))
        bad["passed"] = True
        source.write_text(json.dumps(bad), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "摘要"):
            default_budget.compare(self.root, self.anchor)


if __name__ == "__main__":
    unittest.main()
