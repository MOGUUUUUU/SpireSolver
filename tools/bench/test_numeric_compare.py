"""Run with python -B -m unittest tools.bench.test_numeric_compare."""
import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path

from tools.deep_compare import check_numeric, numeric_pair, read, run, write, merge
from tools.bench.numeric_report import validate, metrics


class NumericComparisonTest(unittest.TestCase):
    def setUp(self):
        self.sha = {"A":"A"*64,"B":"B"*64}
        self.a = dict(case="starter", rep="0", variant="opt", suite="complex", seed="21",
                      startHp="75", hp="65", win="1", potions="1", turn="3", path="beam",
                      clean="1", errors="0", verified="1", terminalLine="1", status="mixed",
                      nodeLimit="5200", budgetMs="20000", sliceMs="40", captureUs="4", us="300",
                      slices="1", resumes="0", extraBudgetMs="0", rootKey="Z"*43, paused="0",
                      planSteps="10", nodes="186", workNodes="186", solverSha256=self.sha["A"])
        self.b = dict(self.a, status="verified", path="tactical", nodes="0", numericAI="true",
                      attempts="1", rejected="0", proposals="50", rounds="10", kernelSteps="85",
                      samples="1", inspectUs="4", planUs="32", replayUs="12", workNodes="50",
                      solverSha256=self.sha["B"], us="65")
        self.miss = dict(self.b, status="incomplete", path="numeric", verified="0", attempts="0",
                         replayUs="0", planSteps="0", terminalLine="0", win="0", hp="-1", turn="0")

    def pair(self,b):
        return numeric_pair("complex",self.a,b,self.sha)

    def test_reject_native_work_and_bad_evidence(self):
        for key,value in dict(path="beam", nodes="1", numericAI="false", rejected="1", attempts="2",
                              transfers="1", applyUs="1", forkUs="1", samples="2", nativeSamples="1",
                              verified="0", terminalLine="0", planSteps="0", clean="0", errors="1",
                              workNodes="0", kernelSteps="-2", rootKey="other", startHp="80",
                              extraBudgetMs="20000", solverSha256=self.sha["A"]).items():
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.pair(dict(self.b,**{key:value}))

    def test_miss_cannot_replay(self):
        check_numeric(self.miss)
        check_numeric(dict(self.miss, status="provenLoss", path="proved"))
        for key,value in dict(verified="1", planSteps="1", attempts="1", terminalLine="1",
                              replayUs="4", path="tactical").items():
            with self.subTest(key=key), self.assertRaises(ValueError):
                check_numeric(dict(self.miss, **{key:value}))

    def test_regressions_gate_each_start(self):
        for candidate in [self.miss,dict(self.b,hp="64",potions="0"),dict(self.b,potions="2"),
                          dict(self.b,turn="4")]:
            row = self.pair(candidate)
            self.assertEqual(row["quality"],-1)
            self.assertTrue(row["issue"])
            self.assertEqual(row["speed"],"")
        self.a.update(win="0",hp="0")
        self.assertFalse(self.pair(self.miss)["issue"])
        for kind in ("unsupported","mismatch"):
            row = self.pair(dict(self.miss, path=kind, status=kind))
            self.assertEqual(row["issue"],kind)
            self.assertEqual(row["speed"],"")

    def test_timings_with_turn_variation_keep_actual_runs(self):
        original = dict(protocol="standard", round="0", startHp=75, **self.pair(self.b))
        for p, data in (("new_",self.b), ("old_",self.a)):
            for key in ("rounds", "attempts", "rejected"):
                original[p+key] = data.get(key,"")
        later = dict(original, round="1", old_turn="4", quality="1", new_us="70")
        with self.assertRaisesRegex(ValueError, "Inconsistent route result"):
            merge([original, later])
        changes = validate([original, later], self.sha, 2)
        self.assertEqual(len(changes), 1)
        self.assertEqual((changes[0]["side"],changes[0]["firstTurn"],changes[0]["laterTurn"]), ("A",3,4))
        summary = metrics([original, later], 2)
        self.assertEqual(summary["new"]["meanTotals"]["us"], 67.5)
        self.assertIsNone(summary["old"]["meanTotals"]["kernelSteps"])
        for change in [dict(new_win="0"), dict(new_hp="64"), dict(new_potions="2"),
                       dict(new_attempts="2"), dict(quality="-1"), dict(old_hp="64"),
                       dict(new_nodes="1"), dict(rootKey="wrong"), dict(round="0")]:
            with self.assertRaises(ValueError, msg=str(change)):
                validate([original, dict(later, **change)], self.sha, 2)

    def test_keep_raw_counters_and_failures(self):
        protocol = dict(protocol="smoke", groups=[dict(size=1, repeats=1, suite="complex")],
                        sha=self.sha, jars={}, startHp=True, rounds=2, numeric=True)
        with tempfile.TemporaryDirectory() as work, contextlib.redirect_stdout(io.StringIO()):
            root=Path(work)
            (root/"protocol.json").write_text(json.dumps(protocol), encoding="utf-8")
            for i in (0,1):
                write(root/f"{i}-complex-A.csv",[self.a])
                write(root/f"{i}-complex-B.csv",[dict(self.b,us=str(65+10*i))])
            run(root)
            result,=read(root/"pairs.csv")
            self.assertEqual(result["new_us"],"70")
            self.assertEqual(result["old_kernelSteps"],"")
            self.assertEqual(result["new_kernelSteps"],"85")
            self.assertEqual(result["old_loss"],"10")
            summary = json.loads((root/"numeric-summary.json").read_text(encoding="utf-8"))
            self.assertIsNone(summary["totals"]["old_"]["kernelSteps"]["sum"])
            self.assertEqual(summary["totals"]["new_"]["kernelSteps"]["sum"],170)
            write(root/"1-complex-B.csv",[self.miss])
            with self.assertRaisesRegex(ValueError,"Numeric quality"):
                run(root)
            self.assertEqual(len(read(root/"measurements.csv")),2)
            rejected,=read(root/"regressions.csv")
            self.assertEqual((rejected["round"],rejected["issue"]),("1","lostWin"))
