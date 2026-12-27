"""Tests for the fast cross-process quality gate."""

from copy import deepcopy
import unittest

if __package__:
    from . import audit, report
    from .test_report import row, DONE
else:
    import audit, report
    from test_report import row, DONE


class SavedReferenceTest(unittest.TestCase):
    def setUp(self):
        args = dict(budgetMs=20000, nodeLimit=5200, seed=4215, suite="complex",
                    opening="committed", baseline="v030", spine="shared", rootKey="X" * 43)
        self.saved = report.summarize([row("base", **args), row("opt", **args, hp=42), DONE])
        self.measurement = {"case": "战斗A", "rep": "0", "variant": "opt",
                            **{k: str(v) for k, v in self.saved["records"][0]["opt"].items()}}

    def test_saved_result_is_a_quality_floor(self):
        result = audit.compare(self.saved, [dict(self.measurement, us=9999999)])
        self.assertTrue(result["passed"])
        self.assertNotIn("speedup", result)
        self.assertEqual(result["wins"], 1)
        for patch in [dict(hp=41), dict(clean=0), dict(errors=1), dict(verified=0), dict(win=0)]:
            with self.subTest(patch=patch):
                result = audit.compare(self.saved, [{**self.measurement, **patch}])
                self.assertFalse(result["passed"])
        result = audit.compare(self.saved, [dict(self.measurement, hp=43)])
        self.assertTrue(result["passed"])
        self.assertEqual(result["improved"], 1)

    def test_requires_matching_identity_and_budget(self):
        for patch in [dict(rootKey="Y" * 43), dict(rootKey=""), dict(rootKey="!"),
                      dict(nodeLimit=0), dict(seed=1), dict(spine="raw"), dict(case="另一场"),
                      dict(rep="1"), dict(variant="base")]:
            with self.subTest(patch=patch), self.assertRaises(ValueError):
                audit.compare(self.saved, [{**self.measurement, **patch}])
        for rows in [[], [self.measurement] * 2, [self.measurement, dict(self.measurement, rep="1")]]:
            with self.assertRaises(ValueError):
                audit.compare(self.saved, rows)

    def test_invalid_legacy_or_unverified_data_is_rejected(self):
        with self.assertRaises(ValueError):
            audit.compare(dict(self.saved, passed=False), [self.measurement])
        for v in ("base", "opt"):
            self.saved["records"][0][v]["nodeLimit"] = 0
        with self.assertRaises(ValueError):
            audit.compare(self.saved, [self.measurement])
        self.saved["records"][0]["base"].pop("rootKey")
        with self.assertRaises(ValueError):
            audit.compare(self.saved, [self.measurement])

    def test_saved_optimized_protocol_is_checked_before_comparison(self):
        for patch in (dict(seed=4216), dict(nodeLimit=5000), dict(budgetMs=10000),
                      dict(sliceMs=21), dict(spine="raw"), dict(rootKey="Q"*43)):
            changed = deepcopy(self.saved)
            changed["records"][0]["opt"].update(patch)
            with self.subTest(patch=patch), self.assertRaises(ValueError):
                audit.compare(changed, [self.measurement])
        with self.assertRaises(ValueError):
            audit.compare(dict(self.saved, runnerFailures=1), [self.measurement])

    def test_only_is_explicit_and_keeps_all_rounds(self):
        pair = self.saved["records"][0]
        saved = dict(self.saved, overall={"pairs": 3},
                     records=[pair, dict(pair, case="B"), dict(pair, case="B", rep=1)])
        b = [dict(self.measurement, case="B", rep=str(rep)) for rep in range(2)]
        self.assertEqual(audit.compare(saved, b, only="B")["pairs"], 2)
        for only, rows in (("", b), ("B", b[:1]), ("C", b), ("B", b + [self.measurement])):
            with self.subTest(only=only, count=len(rows)), self.assertRaises(ValueError):
                audit.compare(saved, rows, only=only)
        saved = deepcopy(saved)
        saved["records"][0]["opt"] = dict(pair["opt"], seed=0)
        with self.assertRaises(ValueError):
            audit.compare(saved, b, only="B")
