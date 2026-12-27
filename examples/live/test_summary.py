"""Checks for the read-only log summary, including incomplete and resumed calls."""
import contextlib
import io
import json
from pathlib import Path
import tempfile
import unittest

import summary

HEADER = "# sts1-solver log v2 utf-8 started=2026-01-01T01:02:03 pid=1 instance=main cap=16MB retention=7d/30files/200MB"
I = "12:34:56.000 INFO "
W = "12:34:56.000 WARN "
START = I + "quick search: started, budget=10000ms narrow=false ascension=20"
RESUME = I + "quick search: RESUMED (m00448) round=1 +10000ms elapsed=556ms"
PAUSE = I + "quick search: PAUSED (m00448), tree kept | round=0 elapsed=545ms best=21 steps"


def answer(reason, ms, win=True):
    body = ("solve: QUICK " + ("win" if win else "no-win") +
            " splits=0 deepest=20 hpLoss=0 potions=0 potionHp=0 saves=0 complete=" +
            str(win).lower() + " turns=1 nodes=128 totalNodes=1270 expansions=62 totalExpansions=566"
            " passes=1 535ms reason=" + reason + " layers=17 maxBranch=4 deferred=115 promoted=24 ascension=20")
    return [I + body, I + "plan : secret", I + "trace: secret", I + f"solve wall clock: {ms}ms (sliced)"]


class TestSummary(unittest.TestCase):
    def test_origins_times_and_pauses(self):
        data = summary.summarize([
            HEADER, START, *answer("tactical", 0), START, PAUSE, *answer("phase", 545, False),
            RESUME, *answer("time", 9644), START, PAUSE, *answer("attrition", 18, False),
            START, *answer("bound", 40), I + "solve: cache hit, steps=20 digest=secret",
            I + "replan search: started, budget=10000ms narrow=false reason=secret",
            *answer("no-live-branches", 42), START, *answer("recovery", 6),
            START, *answer("kernel", 7), START, *answer("unknown_123", 1)])
        self.assertEqual(data["fresh"], dict(answers=8, winPlans=6, medianMs=12.5, p95Ms=545))
        self.assertEqual(data["resumed"]["answers"], 1)
        self.assertEqual(data["plannerResults"], 3)
        self.assertEqual(data["pauses"], 2)
        self.assertEqual(data["cache"], 1)
        self.assertEqual(data["replans"], 1)
        self.assertEqual(data["missing"], 0)
        self.assertFalse(data["harness"])
        self.assertTrue(all(g["answers"] == 1 for g in data["origin"].values()))

    def test_unmatched_and_interrupted(self):
        data = summary.summarize([HEADER, *answer("win", 77), START, *answer("phase", 10)[:-1],
                                  START, I + "solve: QUICK broken", START, I + "solve: DEEP test",
                                  *answer("kernel", 1), START, PAUSE])
        self.assertEqual(data["fresh"]["answers"], 0)
        self.assertEqual(data["invalidSummaries"], 3)
        self.assertEqual(data["missing"], 4)
        self.assertIsNone(data["fresh"]["medianMs"])
        self.assertIsNone(data["fresh"]["p95Ms"])

    def test_malformed_summary_or_missing_wall(self):
        a = answer("tactical", 9)
        data = summary.summarize([HEADER, START, a[0].replace("complete=true", "complete=false"),
                                  a[-1], START, a[0], a[0], a[-1],
                                  START, *a[:-1], I + "solve wall clock: 9ms"])
        self.assertEqual(data["missing"], 3)
        self.assertEqual(data["fresh"]["answers"], 0)

    def test_header_and_isolation(self):
        for lines in ([], ["bad"], [HEADER, HEADER], [HEADER.replace("main", "w1")]):
            with self.assertRaises(ValueError):
                summary.summarize(lines)
        g = summary.summarize([HEADER, I+"HARNESS ready execution-check",
                               W+"Planner unavailable, continuing beam: details",
                               W+"quick search: LIVE STATE CHANGED DURING SEARCH | details",
                               W+"step 1 came out differently than predicted (details)"])
        self.assertTrue(g["harness"])
        for field in ("plannerWarnings", "liveChanges", "driftWarnings"):
            self.assertEqual(g[field], 1)
        self.assertNotIn("details", "\n".join(summary.report(g)))

    def test_planner_decisions_only_for_paired_new_searches(self):
        a, b = answer("tactical", 15), answer("time", 110)
        kept = I + "quick planner: gate=refine path=beam retained=true"
        saved = I + "quick planner: gate=no-loss path=tactical retained=false"
        rejected = I + "quick planner: gate=no-loss path=beam retained=false"
        unsupported = I + "quick planner: gate=cards path=beam retained=false"
        lines = [HEADER, START, a[0], saved, *a[1:], START, a[0], kept, *a[1:],
                 START, b[0], rejected, *b[1:], RESUME, b[0], rejected, *b[1:],
                 START, b[0], unsupported, *b[1:], START, *a,
                 START, a[0].replace("potions=0", "potions=1"), saved, *a[1:],
                 START, a[0], saved, saved, *a[1:], START, a[0], saved]
        data = summary.summarize(lines)
        self.assertEqual(data["checks"], {"no-loss": 3, "refine": 1, "cards": 1})
        self.assertEqual(data["missing"], 1)
        self.assertEqual(data["retained"], 1)
        self.assertEqual(data["saved"], 1)
        self.assertEqual(data["spent"], 1)
        self.assertIn("无伤尝试", "\n".join(summary.report(data)))

    def test_belt_duel_keeps_injured_wins_separate(self):
        a, b = answer("tactical", 17), answer("time", 127)
        drink = a[0].replace("potions=0", "potions=1")
        gate = I + "quick planner: gate=belt-duel path=tactical retained=false"
        data = summary.summarize([HEADER, START, a[0], gate, *a[1:],
                                  START, drink, gate, *a[1:],
                                  START, b[0], gate.replace("tactical", "beam"), *b[1:],
                                  RESUME, drink, gate, *a[1:]])
        self.assertEqual(data["checks"], {"belt-duel": 3})
        self.assertEqual((data["duelSaved"], data["duelSpent"]), (1, 1))
        self.assertEqual((data["saved"], data["spent"]), (0, 0))
        msg = "\n".join(summary.report(data))
        self.assertIn("单瓶药水规划 3 次", msg)
        self.assertNotIn("无伤", msg)

    def test_summary_only(self):
        with tempfile.TemporaryDirectory() as temp:
            file = Path(temp) / "secret.log"
            file.write_text("\n".join([HEADER, START, *answer("secret", 4)]), encoding="utf-8-sig")
            original = file.read_bytes()
            for option in ([], ["--json"]):
                out = io.StringIO()
                with contextlib.redirect_stdout(out):
                    self.assertEqual(summary.main([str(file)] + option), 0)
                self.assertNotIn("secret", out.getvalue())
                if option:
                    self.assertEqual(json.loads(out.getvalue())["origin"]["unknown"]["answers"], 1)
            self.assertEqual(original, file.read_bytes())
            err = io.StringIO()
            with contextlib.redirect_stderr(err):
                self.assertEqual(summary.main([str(file.with_suffix(".missing"))]), 2)
            self.assertNotIn("secret", err.getvalue())


if __name__ == "__main__":
    unittest.main()
