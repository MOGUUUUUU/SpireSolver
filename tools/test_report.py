"""Run with python -B -m unittest tools.test_report or python -B tools/test_report.py."""

import contextlib
import io
import json
from pathlib import Path
import tempfile
import unittest

if __package__:
    from . import report
else:
    import report


def row(variant, **change):
    data = dict(case="战斗A", rep=0, variant=variant, path="beam", us=100,
                nodes=8, win=1, hp=40, potions=2, turn=3, verified=1, clean=1)
    data.update(change)
    return "12:00:10 [INFO] BENCH " + " ".join(f"{k}={v}" for k, v in data.items())


BASE, OPT = row("base"), row("opt")
DONE = "BENCH DONE pairs=1 failures=0"


class BenchmarkReportTest(unittest.TestCase):
    def test_totals_use_paired_time_and_optimized_path(self):
        lines = ["BENCH HEADLESS ready battle-bench", row("base", us=90), "ordinary message",
                 row("opt", path="bound", potions=0, us=1), row("opt", rep=1, path="bound", potions=0, us=9),
                 row("base", rep=1, us=10), row("base", case="B", us=50),
                 row("opt", case="B", path="kernel", potions=0, us=20), row("base", case="C", us=50),
                 row("opt", case="C", us=10), "BENCH DONE pairs=4 failures=0", "BENCH HEADLESS complete"]
        result = report.summarize(lines)
        self.assertTrue(result["passed"])
        self.assertEqual(result["overall"]["speedup"], 5)
        self.assertEqual(result["cases"]["战斗A"]["speedup"], 10)
        self.assertEqual(result["paths"]["bound"]["pairs"], 2)
        self.assertEqual(result["paths"]["kernel"]["speedup"], 2.5)
        self.assertEqual(result["overall"]["baseNodes"], 32)
        self.assertEqual(result["overall"]["optWins"], 4)
        self.assertIn("5.000×", report.markdown(result))

    def test_quality_priority_and_validity(self):
        for override, passed in [
            ({"win": 0, "hp": 80}, False),
            ({"hp": 41, "potions": 3, "turn": 10}, True),
            ({"hp": 39, "potions": 0}, False),
            ({"potions": 1, "turn": 10}, True),
            ({"potions": 3, "turn": 1}, False),
            ({"turn": 4}, False),
            ({"turn": 2}, True),
            ({"clean": 0}, False),
            ({"verified": 0}, False),
            ({"errors": 1}, False),
            ({"nodes": 0}, False),
            ({"path": "kernel", "nodes": 0, "potions": 0}, True),
            ({"path": "kernel", "nodes": 0, "potions": 1}, False),
        ]:
            with self.subTest(override=override):
                result = report.summarize([BASE, row("opt", **override), DONE])
                self.assertEqual(result["passed"], passed)
        lost = row("base", win=0, hp=0)
        self.assertTrue(report.summarize([lost, row("opt", win=0, hp=-1), DONE])["passed"])
        self.assertTrue(report.summarize([lost, OPT, DONE])["passed"])
        self.assertFalse(report.summarize([row("base", win=0, clean=0), OPT, DONE])["passed"])
        self.assertFalse(report.summarize([row("base", verified=0), OPT, DONE])["passed"])
        self.assertFalse(report.summarize([BASE, OPT, DONE[:-1] + "1"])["passed"])
        self.assertIsNone(report.summarize([BASE, row("opt", us=0), DONE])["overall"]["speedup"])

    def test_deck_variants_must_match_both_sides(self):
        opts = dict(suite="field", deckKey="a"*43)
        start = [row("base", **opts), row("opt", **opts)]
        self.assertIn("变体测试覆盖 1 套", report.markdown(report.summarize(start + [DONE])))
        for change in (dict(deckKey="b"*43), dict(deckKey="b"), dict(suite="complex")):
            with self.assertRaises(ValueError):
                report.summarize([start[0], row("opt", **{**opts, **change}), DONE])
        with self.assertRaises(ValueError):
            report.summarize(start + [row("base", rep=1, suite="field"), row("opt", rep=1, suite="field"),
                                      "BENCH DONE pairs=2 failures=0"])

    def test_complex_counters_and_baseline(self):
        base = row("base", suite="complex", forkUs=1234)
        opt = row("opt", suite="complex", forkUs=500, transfers=2)
        result = report.summarize([base, opt, DONE])
        rendered = report.markdown(result)
        self.assertIn("1.234", rendered)
        self.assertIn("复用父状态", rendered)
        with self.assertRaises(ValueError):
            report.summarize([base, row("opt", suite="guards"), DONE])
        with self.assertRaises(ValueError):
            report.summarize([base, row("opt", suite="complex", cut=-1), DONE])

    def test_verified_planner_outcomes(self):
        valid = dict(path="tactical", nodes=0, terminalLine=1, paused=0, rejected=0, attempts=1,
                     proposals=400, rounds=21, samples=4, tactics="settled")
        for change in ({}, {"tactics": "limited"}, {"path": "phase", "tactics": "phase"}):
            with self.subTest(change=change):
                self.assertTrue(report.summarize([BASE, row("opt", **{**valid, **change}), DONE])["passed"])
        for change in ({"attempts": 0}, {"terminalLine": 0}, {"rejected": 1}, {"paused": 1},
                       {"tactics": "defeat"}, {"hp": 0}, {"win": 0}, {"samples": 0}, {"turn": -1}):
            with self.subTest(change=change):
                self.assertFalse(report.summarize([BASE, row("opt", **{**valid, **change}), DONE])["passed"])
        base = dict(valid, suite="field", win=1, hp=12, turn=5, potions=0, verified=1, clean=1)
        belt = dict(base, tactics="belt", potions=1, hp=13, turn=7)
        self.assertEqual(list(report.problems(dict(case="a", base=base, opt=belt))), [])
        for change in ({"suite": "guards"}, {"potions": 2}):
            with self.subTest(change=change):
                self.assertTrue(list(report.problems(dict(case="a", base=base, opt={**belt, **change}))))
        lost = row("base", win=0)
        defeat = {**valid, "path": "phase", "win": 0, "paused": 1, "hp": 0, "tactics": "defeat"}
        result = report.summarize([lost, row("opt", **defeat), DONE])
        self.assertTrue(result["passed"])
        self.assertEqual(result["overall"]["pausedDefeats"], 1)
        self.assertIsNone(result["bothWon"]["speedup"])
        self.assertFalse(report.summarize([BASE, row("opt", **defeat), DONE])["passed"])
        for change in ({"hp": 1}, {"paused": 0}, {"terminalLine": 0}, {"tactics": "phase"}):
            self.assertFalse(report.summarize([lost, row("opt", **{**defeat, **change}), DONE])["passed"])
        survival = {**defeat, "path": "attrition", "potions": 0, "tactics": "survival"}
        self.assertTrue(report.summarize([lost, row("opt", **survival), DONE])["passed"])
        for change in ({"win": 1}, {"hp": 1}, {"potions": 1}, {"paused": 0}, {"tactics": "miss"}):
            self.assertFalse(report.summarize([lost, row("opt", **{**survival, **change}), DONE])["passed"])
        forced = row("base", win=0, lossMode="continue")
        self.assertFalse(report.summarize([forced, row("opt", lossMode="continue", **survival), DONE])["passed"])
        with self.assertRaises(ValueError):
            report.summarize([forced, row("opt", **survival), DONE])
        fire = row("base", case="forced-fire")
        self.assertFalse(report.summarize([fire, row("opt", case="forced-fire", potions=0, **valid), DONE])["passed"])
        self.assertTrue(report.summarize([fire, row("opt", case="forced-fire", potions=1, **valid), DONE])["passed"])

    def test_protocol_consistency(self):
        config = dict(baseline="v030", suite="complex", opening="committed", spine="shared", sliceMs=40)
        base = row("base", **config)
        opt = row("opt", **config)
        for patch in ({"baseline": "v020"}, {"spine": "raw"}, {"sliceMs": 1}, {"opening": "debug"}):
            with self.assertRaises(ValueError):
                report.summarize([base, row("opt", **{**config, **patch}), DONE])
        for patch in ({"tactics": "skip"}, {"path": "tactical"}, {"path": "phase"}, {"path": "recovery"}):
            with self.assertRaises(ValueError):
                report.summarize([row("base", **config, **patch), opt, DONE])
        raw = {**config, "spine": "raw", "rep": 1}
        with self.assertRaises(ValueError):
            report.summarize([base, opt, row("base", **raw), row("opt", **raw), "BENCH DONE pairs=2 failures=0"])

    def test_second_turn_and_recovery_require_complete_evidence(self):
        config = dict(baseline="v030", suite="midfight", opening="turn2", spine="shared", sliceMs=40)
        good = dict(**config, path="recovery", potions=0, turn=2, hp=60, terminalLine=1, nodes=0)
        base = row("base", **config)
        result = report.summarize([base, row("opt", **good), DONE])
        self.assertTrue(result["passed"])
        self.assertIn("第二回合", report.markdown(result))
        for patch in ({"terminalLine": 0}, {"hp": 0}, {"potions": 1}, {"win": 0}):
            self.assertFalse(report.summarize([base, row("opt", **{**good, **patch}), DONE])["passed"])
        for patch in ({"suite": "field"}, {"opening": "committed"}):
            bad = {**config, **patch}
            with self.assertRaises(ValueError):
                report.summarize([row("base", **bad), row("opt", **bad), DONE])

    def test_shared_wins_are_separate_from_paused_or_added_wins(self):
        result = report.summarize([BASE, row("opt", us=10), row("base", rep=1, us=20, win=0),
                                   row("opt", rep=1, us=10), row("base", rep=2, us=500, win=0),
                                   row("opt", rep=2, us=4, win=0), "BENCH DONE pairs=3 failures=0"])
        self.assertEqual(result["bothWon"]["speedup"], 10)
        self.assertEqual(result["optWon"]["speedup"], 6)
        self.assertEqual(result["initial"]["pairs"], 1)
        self.assertEqual(result["later"]["pairs"], 2)
        self.assertEqual(result["overall"]["baseP95Us"], 500)
        self.assertEqual(result["overall"]["baseMedianUs"], 100)
        self.assertIn("双方获胜", report.markdown(result))

    def test_budget_matching(self):
        for field in ("budgetMs", "seed", "nodeLimit"):
            for invalid in ("", f" {field}=112", f" {field}=-1"):
                with self.subTest(field=field, invalid=invalid), self.assertRaises(ValueError):
                    report.summarize([BASE + f" {field}=111", OPT + invalid, DONE])

    def test_reject_incomplete_or_malformed_logs(self):
        for lines in [
            [], [DONE], ["BENCH DONE pairs=0 failures=0"], [BASE, OPT], [BASE, DONE], [BASE, BASE, DONE],
            [BASE, row("opt", case="other"), DONE], [row("base", rep=1), row("opt", rep=1), DONE],
            [BASE, OPT, BASE, OPT, "BENCH DONE pairs=2 failures=0"], [BASE, OPT, DONE, OPT],
            [BASE, OPT, DONE, DONE], [BASE, OPT, DONE.replace("pairs=1", "pairs=2")],
            [BASE, OPT.replace("verified=1", ""), DONE], [BASE, OPT + " hp=50", DONE],
            [BASE, row("opt", clean=2), DONE], [BASE, row("opt", us=-5), DONE],
            [BASE, row("opt", path="n/a"), DONE], [BASE, row("unknown"), DONE],
            [row("base", path="bound"), OPT, DONE],
            [BASE, OPT, DONE, "BENCH HEADLESS failed"],
        ]:
            with self.subTest(lines=lines), self.assertRaises(ValueError):
                report.summarize(lines)

    def test_cli_status_markdown_and_json(self):
        with tempfile.TemporaryDirectory() as folder, contextlib.redirect_stdout(io.StringIO()), \
                contextlib.redirect_stderr(io.StringIO()):
            source = Path(folder) / "solver.log"
            out = Path(folder) / "build" / "bench.md"
            args = [str(source), "--out", str(out)]
            source.write_text(BASE, encoding="utf-8")
            self.assertEqual(report.main(args), 2)
            self.assertFalse(out.exists())
            for loss, status in [(True, 1), (False, 0)]:
                source.write_text("\n".join([BASE, row("opt", win=int(not loss)), DONE]), encoding="utf-8-sig")
                self.assertEqual(report.main(args), status)
                summary = json.loads(out.with_suffix(".json").read_text(encoding="utf-8"))
                self.assertEqual(summary["passed"], not loss)
                markdown = out.read_text(encoding="utf-8")
                self.assertIn("战斗A", markdown)
                self.assertEqual("丢失胜局" in markdown, loss)
            self.assertEqual(report.main(args + ["--repeats", "2"]), 2)
            self.assertEqual(report.main(args + ["--scenarios", "16"]), 2)


if __name__ == "__main__":
    unittest.main()
