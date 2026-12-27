"""Validate the hand-off from the native inventory suite to the paired report."""
from copy import deepcopy
import unittest

if __package__:
    from . import audit, belt, report
    from .test_report import row
else:
    import audit, belt, report
    from test_report import row


class BeltTest(unittest.TestCase):
    def setUp(self):
        self.run = dict(mode="belt", seedStep=9013, seedOffset=9998282, sliceMs=40, budgetMs=20000,
                        nodeLimit=5200, repeats=1, only="", groups="", against="", baseline="v030",
                        audit=False, varyDecks=False, trace=False, checkResume=False, rawSpine=False,
                        strict=False, continueNoWin=False, requireWin=False, exactAttrition=False,
                        phaseMs=0, phaseWidth=0, phaseSafety=0, solverSha256="A"*64)
        self.lines = ["# sts1-solver log v2 utf-8 test", "HARNESS ready belt"]
        for i, (name, seed, potion) in enumerate(belt.CASES):
            seed += self.run["seedOffset"]
            self.lines.append(f"BELT case={name} rep=0 seed={seed} potion={potion} hp=60")
            shared = dict(case=name, seed=seed, suite="field", baseline="v030", sliceMs=40, potions=1,
                          spine="shared", nodeLimit=5200, budgetMs=20000, slices=1, errors=0,
                          rootKey=f"{i:043d}", paused=0, terminalLine=1, opening="committed")
            result = [row("base", **shared), row("opt", **shared)]
            if i == 0:
                result[1] = row("opt", path="tactical", hp=60, nodes=0, attempts=1,
                                samples=1, rejected=0, rounds=1, proposals=2, tactics="settled", **shared)
            self.lines.extend(line.replace("12:00:10 [INFO] ", "12:00:10.000 INFO ")
                              for line in (result[::-1] if i % 2 else result))
        self.lines.extend(["BENCH DONE pairs=8 failures=0", "HARNESS complete"])

    def check(self, raw=None, save=None):
        text = "\n".join(raw or self.lines)
        record = report.summarize(save or raw or self.lines)
        record["solverSha256"] = self.run["solverSha256"]
        return belt.verify(self.run, text, record, self.run["solverSha256"])

    def edit(self, index, **changes):
        lines = self.lines.copy()
        head, fields = lines[index].split("BENCH ")
        values = dict(word.split("=", 1) for word in fields.split())
        values.update(changes)
        lines[index] = head + "BENCH " + " ".join(f"{key}={v}" for key, v in values.items())
        return lines

    def single_side(self, lines=None, only=""):
        run = dict(self.run, audit=True, only=only, trace=True)
        entries, rows = self.lines[:2], []
        for line in lines or self.lines:
            if only and f"case={only} " not in line:
                continue
            if line.startswith("BELT "):
                entries.extend([line, "TRACE debug"])
            if "variant=opt " in line:
                entries.append(line.replace("BENCH ", "AUDIT "))
                fields = report.fields(line.split("BENCH ")[1], [])
                rows.append(dict(fields, solverSha256=run["solverSha256"]))
        entries.extend([f"AUDIT DONE pairs={len(rows)} failures=0", "HARNESS complete"])
        return run, "\n".join(entries), rows, run["solverSha256"]

    def test_only_matches_full_report_and_validates_saved_scores(self):
        ref = report.summarize(self.lines)
        run, text, rows, digest = self.single_side(only="red-bag")
        run["against"] = "reference.json"
        belt.verify_audit(run, text, rows, digest, ref, "red-bag")
        self.assertEqual(audit.compare(ref, rows, only="red-bag")["pairs"], 1)
        for patch in (dict(tactics="belt"), dict(potions=2), dict(rootKey="Y"*43)):
            changed = deepcopy(ref)
            changed["records"][0]["opt"].update(patch)
            with self.subTest(patch=patch), self.assertRaises(ValueError):
                belt.verify_audit(run, text, rows, digest, changed, "red-bag")
        with self.assertRaises(ValueError):
            belt.verify_audit(run, text, rows, digest, ref, "green-start")

    def test_audit_checks_potion_damage_and_native_fallback(self):
        belt.verify_audit(*self.single_side())
        belt.verify_audit(*self.single_side(self.edit(4, tactics="belt", hp=59)))
        belt.verify_audit(*self.single_side(self.edit(6, tactics="miss", win=0, hp=0, paused=1)))
        for i, patch in ((4, dict(tactics="belt")), (4, dict(hp=59)), (4, dict(attempts=2)),
                         (6, dict(nodes=0)), (6, dict(tactics="miss", potions=2)),
                         (6, dict(errors=1)), (6, dict(clean=0)), (6, dict(verified=0))):
            with self.subTest(patch=patch), self.assertRaises(ValueError):
                belt.verify_audit(*self.single_side(self.edit(i, **patch)))

    def test_audit_log_and_csv_must_match(self):
        run, text, rows, digest = self.single_side()
        for old, new in (("StrengthPotion", "BlockPotion"), ("hp=60", "hp=61"), ("BELT case=", ""),
                         ("AUDIT case=", "BENCH case="), ("HARNESS complete", ""), ("failures=0", "failures=1")):
            with self.subTest(old=old), self.assertRaises(ValueError):
                belt.verify_audit(run, text.replace(old, new, 1), rows, digest)
        for patch in (dict(seed="123"), dict(solverSha256="A"*63), dict(hp="61")):
            with self.subTest(patch=patch), self.assertRaises(ValueError):
                belt.verify_audit(run, text, [dict(rows[0], **patch)] + rows[1:], digest)

    def test_complete(self):
        ok = self.check()
        self.assertTrue(ok["passed"])
        self.assertEqual(ok["groups"]["全部"]["noLoss"], 1)
        self.assertIn("原生搜索", belt.markdown(ok))
        belt.compare(ok, self.check())
        self.assertEqual(ok["prior"]["regressions"], [])

    def test_returned_paths_are_disjoint(self):
        self.lines = self.edit(6, path="tactical", hp=51, nodes=0, potions=0, attempts=1,
                               samples=1, rejected=0, rounds=1, proposals=2, tactics="belt")
        # An unsuccessful tactical probe can precede an undamaged beam victory.
        self.lines = self.edit(10, tactics="miss", hp=60, paused=1, attempts=0, samples=2)
        result = self.check()
        self.assertTrue(result["passed"])
        groups = result["groups"]
        self.assertEqual([groups["全部"][k] for k in ("noLoss", "withLoss", "native")], [1, 1, 6])
        self.assertEqual([groups[k]["pairs"] for k in ("无伤规划", "带伤规划", "原生搜索")], [1, 1, 6])
        self.assertEqual(groups["格挡药水"]["withLoss"], 1)
        self.assertEqual(groups["带伤规划"]["drinks"], 0)
        self.assertEqual(result["cases"]["green-start"]["native"], 1)
        md = belt.markdown(result)
        for case, _, _ in belt.CASES:
            self.assertIn(case, md)
        self.assertNotIn("上版未通过", md)
        self.assertTrue(self.check(self.edit(6, potions=1))["passed"])

    def test_invalid_damaged_wins(self):
        self.lines = self.edit(4, tactics="belt", hp=59)
        for changes in (dict(hp=60), dict(hp=61), dict(hp=0), dict(hp=-1), dict(win=0),
                        dict(tactics="settled"), dict(potions=2), dict(verified=0), dict(clean=0),
                        dict(errors=1), dict(paused=1), dict(terminalLine=0), dict(turn=0)):
            with self.subTest(changes=changes), self.assertRaises(ValueError):
                self.check(self.edit(4, **changes))
        for changes in (dict(attempts=2), dict(rejected=1), dict(samples=0)):
            with self.subTest(changes=changes):
                self.assertFalse(self.check(self.edit(4, **changes))["passed"])

    def test_beam_failures_and_both_unwon_are_retained(self):
        self.lines = self.edit(6, win=0, hp=0, paused=1, tactics="miss")
        failed = self.check()
        self.assertFalse(failed["passed"])
        self.assertIn("丢失胜局", belt.markdown(failed))
        self.assertEqual(failed["groups"]["原生搜索"]["failedPairs"], 1)
        both = self.check(self.edit(7, win=0, hp=0, paused=1))
        self.assertTrue(both["passed"])
        self.assertEqual(both["groups"]["原生搜索"]["pairs"], 7)
        self.assertFalse(self.check(self.edit(6, nodes=0))["passed"])
        with self.assertRaises(ValueError):
            self.check(self.edit(6, verified=0))

    def test_failed_prior_is_not_a_new_regression(self):
        old = self.check(self.edit(4, hp=39, tactics="belt"))
        self.assertFalse(old["passed"])
        current = self.check()
        belt.compare(current, old)
        self.assertTrue(current["passed"])
        prior = current["prior"]
        self.assertEqual((prior["failedPairs"], prior["resolved"], prior["newFailures"]), (1, 1, 0))
        self.assertEqual(prior["issueCounts"], {"终局血量下降": 1})
        self.assertEqual(prior["cases"]["red-bag"], dict(failedPairs=1, improved=1, regressed=0))
        self.assertIn("上版未通过 1 组，本版未通过 0 组", belt.markdown(current))
        self.assertIn("评分提高 1 次，退步 0 次", belt.markdown(current))

    def test_regression_despite_passing_v030(self):
        current = self.check(self.edit(4, hp=59, tactics="belt"))
        self.assertTrue(current["passed"])
        belt.compare(current, self.check())
        self.assertFalse(current["passed"])
        self.assertEqual(current["groups"]["全部"]["failedPairs"], 0)
        self.assertEqual(current["prior"]["cases"]["red-bag"]["regressed"], 1)
        self.assertIn("相对上版评分退步", belt.markdown(current))
        self.assertIn("种子 9998385", belt.markdown(current))

    def test_replay_and_order(self):
        for a, b in (("hp=60", "hp=61"), ("StrengthPotion", "BlockPotion"),
                     ("tactics=settled", "tactics=limited"), ("BELT case=", "MISSING case="),
                     ("nodeLimit=5200", "nodeLimit=5000"), ("potions=1", "potions=2"), ("HARNESS complete", "")):
            with self.subTest(a=a), self.assertRaises(ValueError):
                raw = "\n".join(self.lines).replace(a, b, 1).splitlines()
                self.check(raw)
        self.lines[3], self.lines[4] = self.lines[4], self.lines[3]
        with self.assertRaises(ValueError):
            self.check()

    def test_report_and_version_binding(self):
        with self.assertRaises(ValueError):
            self.check(save=[x.replace("us=100", "us=10") for x in self.lines])
        ok = self.check()
        other = deepcopy(ok)
        other["records"][0]["opt"]["hp"] = 63
        belt.compare(ok, other)
        self.assertFalse(ok["passed"])
        self.assertEqual(len(ok["prior"]["regressions"]), 1)
        other["records"][0]["base"]["rootKey"] = "B"*43
        with self.assertRaises(ValueError):
            belt.compare(self.check(), other)


if __name__ == "__main__":
    unittest.main()
