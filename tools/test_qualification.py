import json
import unittest
from copy import deepcopy
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

if __package__:
    from . import qualification, report
    from .test_report import row, DONE
else:
    import qualification, report
    from test_report import row, DONE


class QualificationTest(unittest.TestCase):
    def setUp(self):
        self.args = dict(seed=200, baseline="v030", suite="complex", opening="committed", spine="shared",
                         errors=0, paused=1, terminalLine=1,
                         sliceMs=40, budgetMs=20000, nodeLimit=5200, rootKey="a"*43)
        self.summary = report.summarize([row("base", **self.args), row("opt", **self.args), DONE])
        self.summary["solverSha256"] = "B"*64

    def read(self, data):
        return qualification.read_pairs(data, "B"*64, ("complex", 1, 1))

    def test_source_is_recomputed(self):
        self.assertEqual(self.read(self.summary), self.summary["records"])
        for field, bad in (("hp", 20), ("clean", 0), ("us", 2000), ("budgetMs", 10), ("rootKey", "b"*43)):
            modified = deepcopy(self.summary)
            modified["records"][0]["opt"][field] = bad
            with self.assertRaises(ValueError):
                self.read(modified)
        with self.assertRaises(ValueError):
            self.read(dict(self.summary, solverSha256="C"*64))
        for key in ("cases", "paths", "initial", "later", "bothWon", "optWon"):
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.read(dict(self.summary, **{key: {}}))

    def test_holdout_is_a_separate_frozen_grid(self):
        offset = qualification.HOLDOUT_OFFSET
        self.assertEqual(offset, 77118823)
        self.assertEqual(qualification.challenge_offset("holdout", offset + 104), offset)
        self.assertEqual(qualification.challenge_offset("challenge", 104 + 13), 13)
        for shift in (1, -1, 95047):
            with self.assertRaises(ValueError):
                qualification.challenge_offset("holdout", offset + 104 + shift)
        seeds = qualification.challenge_seeds(offset)
        self.assertTrue(seeds.isdisjoint(qualification.challenge_seeds(61984007)))
        self.assertTrue(seeds & qualification.challenge_seeds(offset + 95047))
        self.assertTrue(seeds & qualification.challenge_seeds(offset + 1))
        self.assertEqual(sum(len(qualification.expected_grid(n, 61984007))
                             for n in qualification.COVERAGE), 856)
        self.assertEqual(sum(len(qualification.expected_grid(n, 61984007))
                             for n in qualification.COVERAGE + qualification.ADDITIONAL), 1736)
        self.assertEqual(sum(len(qualification.expected_grid(n, qualification.RUN_OFFSETS.get(n, 61984007)))
                             for n in qualification.COVERAGE + qualification.EXTENSIONS), 3496)
        for name in qualification.HOLDOUT:
            original = name.replace("holdout-", "challenge-")
            self.assertEqual(qualification.expected_grid(name), qualification.expected_grid(original, offset))
            with self.assertRaises(ValueError):
                qualification.expected_grid(name, 61984007)

    def test_shuffle_includes_the_two_native_sentry_regressions(self):
        q = qualification
        self.assertEqual(int("8722ECA", 16), q.SHUFFLE_OFFSET)
        self.assertIn(("sentries", 2, 141891022, "committed"), q.expected_grid("shuffle-complex"))
        self.assertIn(("red-sentries", 7, 142366243, "turn2"), q.expected_grid("shuffle-midfight"))
        for name, (mode, _, _) in q.SHUFFLE.items():
            self.assertEqual(q.expected_grid(name), q.expected_grid("challenge-" + mode, q.SHUFFLE_OFFSET))
            with self.assertRaises(ValueError):
                q.expected_grid(name, q.CROSSCHECK_OFFSET)

    def test_crosscheck_retains_the_original_failing_starts(self):
        q = qualification
        self.assertEqual(int("4CA74F3", 16), q.CROSSCHECK_OFFSET)
        q.disjoint_batches(dict(challenge=137420159, **{k: v[0] for k, v in q.FIXED_BATCHES.items()}))
        for name, (mode, _, _) in q.CROSSCHECK.items():
            self.assertEqual(q.expected_grid(name), q.expected_grid("challenge-" + mode, q.CROSSCHECK_OFFSET))
            with self.assertRaises(ValueError):
                q.expected_grid(name, q.CROSSCHECK_OFFSET+1)
        field = q.expected_grid("crosscheck-field")
        self.assertIn(("red-sentries", 0, 80377179, "committed"), field)
        self.assertIn(("red-boss", 7, 81042509, "committed"), field)
        self.assertIn(("red-boss", 1, 80472227, "turn2"), q.expected_grid("crosscheck-midfight"))

    def test_predeclared_validation_grid(self):
        q = qualification
        self.assertEqual(int("DD379DB", 16), q.VALIDATION_OFFSET)
        self.assertEqual(len(q.VALIDATION), 3)
        for name, (mode, _, _) in q.VALIDATION.items():
            self.assertEqual(q.expected_grid(name), q.expected_grid("challenge-" + mode, q.VALIDATION_OFFSET))
            with self.assertRaises(ValueError):
                q.expected_grid(name, q.HOLDOUT_OFFSET)
        q.disjoint_batches({"challenge": 137420159, "holdout": q.HOLDOUT_OFFSET, "validation": q.VALIDATION_OFFSET})
        for shift in (0, 1, 95047):
            with self.assertRaisesRegex(ValueError, "有重叠"):
                q.disjoint_batches({"challenge": q.VALIDATION_OFFSET + shift, "validation": q.VALIDATION_OFFSET})

    def test_extended_preflight_rejects_partial_overlapping_or_mixed_references(self):
        challenge = dict(suite="challenge", solverSha256="A"*64, challengeOffset=34385807)
        holdout = dict(challenge, suite="holdout", challengeOffset=qualification.HOLDOUT_OFFSET)
        known = {name+"-040.json": b"{}" for name in qualification.HOLDOUT}
        known["challenge-qualification-040.json"] = json.dumps(challenge).encode()
        known["holdout-qualification-040.json"] = json.dumps(holdout).encode()
        for key in known:
            if key.startswith("holdout-"):
                partial = {k: v for k, v in known.items() if k != key}
                with self.assertRaisesRegex(ValueError, "不完整"):
                    qualification.references(None, True, reference_files=partial)
        for change in (dict(suite="challenge"), dict(challengeOffset=34385807), dict(solverSha256="B"*64)):
            files = known.copy()
            files["holdout-qualification-040.json"] = json.dumps(dict(holdout, **change)).encode()
            with self.assertRaisesRegex(ValueError, "构建或种子"):
                qualification.references(None, True, reference_files=files)
        for shift in (0, 1, 95047):
            overlap = dict(challenge, challengeOffset=qualification.HOLDOUT_OFFSET + shift)
            files = known.copy()
            files["challenge-qualification-040.json"] = json.dumps(overlap).encode()
            with self.assertRaisesRegex(ValueError, "有重叠"):
                qualification.references(None, True, reference_files=files)

    def test_missing_or_orphaned_holdout_audits_cannot_be_silently_skipped(self):
        with TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "solver.jar").write_bytes(b"candidate")
            with patch.object(qualification, "references", return_value=("A"*64, 34385807, qualification.HOLDOUT)):
                for name in qualification.HOLDOUT:
                    with self.assertRaisesRegex(ValueError, "缺少留出集"):
                        qualification.coverage(root, root, True)
                    (root / (name + ".csv")).write_text("case")
            with patch.object(qualification, "references", return_value=("A"*64, 34385807, {})):
                with self.assertRaisesRegex(ValueError, "--holdout"):
                    qualification.coverage(root, root, True)

    def test_jar_cannot_change_under_a_recorded_build(self):
        with TemporaryDirectory() as tmp:
            folder = Path(tmp)
            jar = folder / "solver.jar"
            jar.write_bytes(b"one")
            expected = qualification.build_digest(folder)
            (folder / "solver.sha256").write_text(expected + "  solver.jar\n", encoding="ascii")
            self.assertEqual(qualification.build_digest(folder), expected)
            jar.write_bytes(b"two")
            with self.assertRaises(ValueError):
                qualification.build_digest(folder)

    def test_varied_runs_require_same_deck_at_both_turns(self):
        args = dict(self.args, suite="field", deckKey="c"*43)
        summary = report.summarize([row("base", **args), row("opt", **args), DONE])
        summary["solverSha256"] = "A"*64
        with self.assertRaises(ValueError):
            qualification.read_pairs(summary, "A"*64, ("field", 1, 1))
        first = qualification.read_pairs(summary, "A"*64, ("field", 1, 1), varied=True)
        second = deepcopy(first)
        runs = {"varied-field": first, "varied-midfight": second}
        self.assertEqual(qualification.rollup(runs, "varied")["变体牌组合计"]["distinctDecks"], 1)
        second[0]["base"]["deckKey"] = "b"*43
        with self.assertRaises(ValueError):
            qualification.rollup(runs, "varied")

    def test_catalog_counts_played_cards_per_fight(self):
        cards = qualification.CATALOG_CARDS
        self.assertEqual(len(cards), 18)
        rows = [{"cards": ",".join(cards)}, {"cards": "Dash,Dash,Neutralize"}]
        counts = qualification.catalog_coverage(rows)
        self.assertEqual(counts["Dash"], 2)
        self.assertEqual(counts["Leap"], 1)
        self.assertNotIn("Neutralize", counts)
        for bad in ([{}], [{"cards": "Dash"}], []):
            with self.assertRaises(ValueError):
                qualification.catalog_coverage(bad)

    def test_pool_times_without_double_counting_starts(self):
        p = self.read(self.summary)[0]
        q = deepcopy(p)
        q["base"]["us"] = 500
        q["opt"]["us"] = 200
        value = qualification.group([p, q])
        self.assertEqual(value["distinctStarts"], 1)
        self.assertEqual(value["speedup"], 2)
        self.assertIsNone(value["laterSpeedup"])

    def test_grid_checks_names_seeds_and_opening(self):
        seq = [dict(case="sentries", rep=i, base=dict(seed=844891+137*i, opening="committed"))
               for i in range(100)]
        qualification.check_grid("sentries", seq)
        for key, value in (("seed", 1), ("opening", "turn2")):
            changed = deepcopy(seq)
            changed[-1]["base"][key] = value
            with self.assertRaises(ValueError):
                qualification.check_grid("sentries", changed)
        seq[0]["case"] = "starter"
        with self.assertRaises(ValueError):
            qualification.check_grid("sentries", seq)

    def test_coverage_audits_every_row_and_identifies_build(self):
        digest = "A"*64
        args = dict(self.args)
        lines, rows = [], []
        for rep in range(100):
            args.update(seed=844891+137*rep, case="sentries", rep=rep)
            lines.extend([row("base", **args), row("opt", **args)])
        saved = report.summarize(lines+["BENCH DONE pairs=100 failures=0"])
        for pair in saved["records"]:
            rows.append(dict(case=pair["case"], rep=pair["rep"], variant="opt",
                             solverSha256=digest, **pair["opt"]))
        result = qualification.check_audit_rows("sentries", saved, rows, digest)
        self.assertEqual(result["pairs"], 100)
        self.assertNotIn("speedup", result)
        rows[-1]["solverSha256"] = "D"*64
        with self.assertRaises(ValueError):
            qualification.check_audit_rows("sentries", saved, rows, digest)
        rows[-1].update(solverSha256=digest, hp=2)
        with self.assertRaises(ValueError):
            qualification.check_audit_rows("sentries", saved, rows, digest)

    def test_protocol_sizes_and_threshold(self):
        for name, (mode, count, repeats) in {**qualification.FULL, **qualification.CHALLENGE,
                                             **qualification.VARIED, **qualification.CATALOG}.items():
            self.assertEqual(count, 1 if name == "sentries" else len(qualification.SCENARIOS[mode].split()))
            if not name.startswith("challenge-"):
                self.assertIn(name, qualification.SEEDS)
        pair = self.read(self.summary)[0]
        pair["base"]["us"] = 100 * pair["opt"]["us"]
        self.assertTrue(qualification.group([pair])["met100x"])
        pair["base"]["us"] -= 1
        self.assertFalse(qualification.group([pair])["met100x"])

    def test_repeated_processes_need_identical_roots(self):
        runs = {k: self.read(self.summary) for k in qualification.FULL}
        runs["complex-run2"][0]["base"]["rootKey"] = "C"*43
        with self.assertRaises(ValueError):
            qualification.rollup(runs, "full")


if __name__ == "__main__":
    unittest.main()
