"""A complete deterministic fixture, independent of game files and the local dist directory."""
import contextlib
import csv
import io
import json
from pathlib import Path
import re
from tempfile import TemporaryDirectory
import unittest

if __package__:
    from . import dashboard, performance as perf, qualification as q, release, report
    from .test_release import fixture
    from .test_report import row
else:
    import dashboard, performance as perf, qualification as q, release, report
    from test_release import fixture
    from test_report import row


def write_csv(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def write_suite(folder, label, jar, offset=None):
    folder.mkdir()
    (folder / "solver.jar").write_bytes(jar)
    digest = release.verify_jar(jar)
    starts = {
        "resume": q.expected_grid("complex")[:20], "boss-win": [("boss", 0, 59111, "committed")],
        "attrition": [x for x in q.expected_grid("midfight") if x[0] == "red-lagavulin"],
    }
    for name, cases in starts.items():
        rows = []
        for case, rep, seed, opening in cases:
            rows.append(dict(case=case, rep=rep, seed=seed, opening=opening, solverSha256=digest,
                             variant="opt", verified=1, clean=1, errors=0, terminalLine=1, baseline="v030",
                             spine="shared", budgetMs=20000, nodeLimit=5200, slices=2, hp=40, turn=3, win=1,
                             potions=int(case == "forced-fire"),
                             path="phase" if case == "boss" else "tactical", attempts=1, rejected=0, paused=0,
                             tactics="phase" if case == "boss" else "settled", rootKey=opening[0]*43,
                             suite="midfight" if name == "attrition" else "complex",
                             sliceMs=40 if name == "boss-win" else 1))
        write_csv(folder / (name + ".csv"), rows)
    reports = {}
    for name, (suite, count, repeats) in q.SUITES[label].items():
        timed = name in ("time", "complex-time")
        lines = []
        for case, rep, seed, opening in q.expected_grid(name, offset):
            args = dict(case=case, rep=rep, seed=seed, opening=opening, suite=suite, rootKey=opening[0]*43,
                        errors=0, paused=0, terminalLine=1,
                        baseline="v030", spine="shared", sliceMs=40, budgetMs=1500 if timed else 20000,
                        nodeLimit=0 if timed else 5200, potions=int(case == "forced-fire"))
            if name.endswith("-continue"):
                args["lossMode"] = "continue"
            if name.startswith("varied-"):
                args["deckKey"] = "d"*43
            if name == "catalog":
                args["cards"] = ",".join(sorted(q.CATALOG_CARDS))
            # The 692 starts are below target. The other controls must not affect that verdict.
            lines.extend([row("base", us=10000, **args), row("opt", us=200 if name in dashboard.PRIMARY else 1,
                                                          **args)])
        source = report.summarize(lines + [f"BENCH DONE pairs={count*repeats} failures=0"])
        source["solverSha256"] = digest
        (folder / (name + ".json")).write_text(json.dumps(source), encoding="utf-8")
        reports[name] = source["records"]
    meta = dict(suite=label, solverSha256=digest, challengeOffset=offset,
                pairs=sum(map(len, reports.values())), groups=q.rollup(reports, label),
                runs={name: q.group(pairs) for name, pairs in reports.items()})
    (folder / "qualification.json").write_text(json.dumps(meta), encoding="utf-8")


class PerformanceTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = TemporaryDirectory()
        cls.addClassCleanup(cls.tmp.cleanup)
        cls.root = Path(cls.tmp.name)
        cls.jar = fixture()
        cls.full = cls.root / "full"
        write_suite(cls.full, "full", cls.jar)

    def test_end_to_end_all_batches_and_extended_replay(self):
        options = []
        folders = {"full": self.full}
        for label, offset in (("challenge", 34385807), ("varied", None), ("catalog", None),
                              ("holdout", q.HOLDOUT_OFFSET), ("validation", q.VALIDATION_OFFSET),
                              ("crosscheck", q.CROSSCHECK_OFFSET), ("shuffle", q.SHUFFLE_OFFSET)):
            folders[label] = self.root / label
            write_suite(folders[label], label, self.jar, offset)
            options.extend(["--" + label, str(folders[label])])
        checks = self.root / "extended"
        checks.mkdir()
        reference = self.root / "reference"
        reference.mkdir()
        for label in ("challenge", *q.FIXED_BATCHES):
            meta = (folders[label] / "qualification.json").read_bytes()
            (reference / (label + "-qualification-040.json")).write_bytes(meta)
        (checks / "solver.jar").write_bytes(self.jar)
        digest = release.verify_jar(self.jar)
        details = {}
        for name in q.COVERAGE + q.EXTENSIONS:
            if name in q.RUN_OFFSETS:
                label, mode = name.split("-")
                home, source = folders[label], "challenge-" + mode
            else:
                home, source = next(f for k, f in folders.items() if name in q.SUITES[k]), name
            raw = (home / (source + ".json")).read_bytes()
            (reference / (name + "-040.json")).write_bytes(raw)
            pairs = json.loads(raw)["records"]
            write_csv(checks / (name + ".csv"), [
                dict(case=p["case"], rep=p["rep"], variant="opt", solverSha256=digest, **p["opt"]) for p in pairs])
            details[name] = dict(passed=True, pairs=len(pairs), wins=len(pairs), improved=0, failures=[])
        for expected, offset in ((3496, q.HOLDOUT_OFFSET), (3056, q.HOLDOUT_OFFSET), (2616, q.HOLDOUT_OFFSET), (2176, q.HOLDOUT_OFFSET), (1736, None)):
            with contextlib.redirect_stdout(io.StringIO()) as stdout:
                self.assertEqual(q.main([str(reference), "--suite", "extended", "--plan"]), 0)
            plan = dict(solverSha256=digest, challengeOffset=34385807, holdoutOffset=offset, pairs=expected)
            if expected >= 2616:
                plan["validationOffset"] = q.VALIDATION_OFFSET
            if expected >= 3056:
                plan["crosscheckOffset"] = q.CROSSCHECK_OFFSET
            if expected >= 3496:
                plan["shuffleOffset"] = q.SHUFFLE_OFFSET
            self.assertEqual(json.loads(stdout.getvalue()), plan)
            if expected == 3496:
                for name in ("shuffle-qualification", *q.SHUFFLE):
                    (reference / (name + "-040.json")).unlink()
            elif expected == 3056:
                for name in ("crosscheck-qualification", *q.CROSSCHECK):
                    (reference / (name + "-040.json")).unlink()
            elif expected == 2616:
                for name in ("validation-qualification", *q.VALIDATION):
                    (reference / (name + "-040.json")).unlink()
            elif offset:
                for name in ("holdout-qualification", *q.HOLDOUT):
                    (reference / (name + "-040.json")).unlink()
        self.assertFalse((reference / "coverage.json").exists())
        summary = dict(solverSha256=digest, referenceSha256=digest, runs=details, extended=True,
                       passed=True, pairs=3496, wins=3496, improved=0)
        (checks / "coverage.json").write_text(json.dumps(summary), encoding="utf-8")
        output = self.root / "preview" / "PERFORMANCE.md"
        with contextlib.redirect_stdout(io.StringIO()):
            result = perf.main([str(self.full), *options, "--coverage", str(checks), "--out", str(output)])
        self.assertEqual(result, 0)
        text = output.read_text(encoding="utf-8")
        for part in (digest, "692 个不同起点，整体加速 50.00×，未达到", "首轮（rep = 0） | 71",
                     "热启动（rep > 0） | 621", "双方均获胜 | 692", "相同起点 · 自动继续 | 152",
                     "完整测试 · 全部 1186", "挑战集 | 440", "变体牌组 | 340", "扩展卡牌 | 100",
                     "含所有重复测量 | 3676", "不同起点各一次 | 3462",
                     "独立留出集 | 440", "77118823", "34385807", "核对 3496 场", "其中 440 场来自独立留出集",
                     "额外验证集 | 440", "231963099", "主测试和外部批次 | 3332", "其中 440 场来自额外验证集", "dist/validation-field-040.json",
                     "合并后回归集 | 440", "其中 440 场来自合并后回归集", "dist/crosscheck-field-040.json",
                     "洗牌回归集 | 440", "其中 440 场来自洗牌回归集", "dist/shuffle-midfight-040.json",
                     "--holdout $holdout --validation $validation --crosscheck $crosscheck --shuffle $shuffle --coverage $coverage",
                     "dist/holdout-field-040.json", "dist/challenge-field-040.json",
                     "dist/catalog-guards-040.json", "dist/benchmark-040.html"):
            self.assertIn(part, text)
        self.assertEqual(text.count("个预设</summary>"), 3)
        self.assertFalse(release.portable.LOCAL_PATH.search(text))
        for target in re.findall(r"\]\(([^)]+)\)", text):
            self.assertRegex(target, r"^dist/[A-Za-z0-9-]+-040\.(md|json|csv|html|sha256)$")

    def test_stale_metadata_and_wrong_csv_cannot_overwrite_last_report(self):
        out = self.root / "previous.md"
        out.write_text("previous")
        for name, replacement in (("qualification.json", b"{}"), ("resume.csv", b"broken")):
            target = self.full / name
            original = target.read_bytes()
            try:
                target.write_bytes(replacement)
                with contextlib.redirect_stderr(io.StringIO()):
                    self.assertEqual(perf.main([str(self.full), "--out", str(out)]), 2)
                self.assertEqual(out.read_text(), "previous")
            finally:
                target.write_bytes(original)

    def test_first_observation_includes_slow_fallback_without_reranking(self):
        first = dict(case="starter", base=dict(seed=7, rootKey="a"), opt=dict(us=9999))
        fast = dict(first, opt=dict(us=1))
        guard = dict(first, case="unknown-potion", opt=dict(path="beam", us=9000))
        full = {key: [] for key in q.FULL}
        full.update({"complex": [first], "complex-run2": [fast], "mixed": [fast],
                     "guards": [guard], "time": [fast], "complex-continue": [fast]})
        distinct, pooled = perf.fixed_scope({"full": full})
        self.assertEqual(distinct, [first, guard])
        self.assertEqual(pooled, [first, fast, fast, guard])

    def test_frame_cost_is_per_fight_and_threshold_is_strict(self):
        rows = [dict(base={"maxSliceUs": 40000}, opt={"maxSliceUs": i*1000}) for i in range(1,21)]
        rows[-1]["opt"]["maxSliceUs"] = 41000
        summary = "\n".join(perf.slice_notes(rows))
        self.assertIn("| 基线 | 40.000 ms | 40.000 ms | 0 / 20 |", summary)
        self.assertIn("| 新版 | 19.000 ms | 41.000 ms | 1 / 20 |", summary)
        del rows[0]["opt"]["maxSliceUs"]
        self.assertEqual(list(perf.slice_notes(rows)), [])

    def test_paths_partition_each_batch_without_pooling_controls(self):
        def pair(path):
            return {"opt": {"path": path}}
        main = [pair("tactical"), pair("phase"), pair("tactical")]
        control = pair("beam")
        runs = {"guards": [control], "mixed": [pair("beam")], "seed1000": [pair("beam")]}
        groups = list(perf.path_groups(runs, main, [main[1], control]))
        self.assertEqual([len(rows) for label, rows in groups], [2, 1, 1, 1, 2, 1])
        self.assertEqual([label.split(" · ")[0] for label, rows in groups],
                         ["主测试", "主测试", "自动继续", "自动继续", "混合", "保护条件"])
        self.assertEqual(groups[0][1], [main[0], main[2]])
        self.assertIn("`beam`", groups[-1][0])

    def test_native_execution_report_from_bdc8e3aa(self):
        # Keep an actual bench.ps1 output independent of the release validator's case list.
        path = Path(__file__).resolve().parents[1] / "docs" / "benchmarks" / "execution.json"
        digest = "BDC8E3AA6CAC8B5B257B867488B1016203B4072D02373A84F24BB77813381311"
        data = json.loads(release.checked_execution(path, digest))
        self.assertIn("world-fingerprint", data["cases"])
        data["cases"].remove("world-fingerprint")
        missing = self.root / "missing-fingerprint.json"
        missing.write_bytes(release.as_json(data))
        with self.assertRaises(ValueError):
            release.checked_execution(missing, digest)

    def test_execution_checks_are_bound_to_the_measured_build(self):
        path = self.root / "execution.json"
        digest = release.verify_jar(self.jar)
        exact = [dict(case=name, nodes=22, wins=7, losses=4, depth=6, hp=1, potions=0, turn=2,
                      path="tactical") for name in release.NATIVE_OPTIMA]
        exact[-1].update(wins=1, path="beam")
        data = dict(solverSha256=digest, passed=True, cases=list(release.EXECUTION_CASES),
                    optima=exact, forecastStarts=150, forecastFrames=2100)
        path.write_bytes(release.as_json(data))
        self.assertEqual(json.loads(release.checked_execution(path, digest)), data)
        for changes in (dict(passed=1), dict(passed=False), dict(solverSha256="B"*64),
                        dict(cases=data["cases"][:-1]), dict(cases=[data["cases"][0]]*len(data["cases"])),
                        dict(forecastFrames=2099), dict(forecastStarts=149), dict(optima=exact[:-1]),
                        dict(optima=exact[::-1]), dict(optima=[dict(exact[0], wins=False)] + exact[1:]),
                        dict(optima=exact[:-1] + [dict(exact[-1], hp=2)]),
                        dict(optima=exact[:-1] + [dict(exact[-1], wins=2)]),
                        dict(optima=exact[:-1] + [dict(exact[-1], path="tactical")]),
                        dict(optima=[dict(exact[0], nodes=10)] + exact[1:])):
            path.write_bytes(release.as_json(dict(data, **changes)))
            with self.assertRaisesRegex(ValueError, "原生执行"):
                release.checked_execution(path, digest)

    def test_other_build_never_enters_summary(self):
        folder = self.root / "foreign"
        write_suite(folder, "catalog", self.jar + b"other")
        with self.assertRaisesRegex(ValueError, "JAR"):
            perf.read_verified(self.full, catalog=folder)

    def test_holdout_accepts_legacy_caption_but_not_stale_results(self):
        folder = self.root / "legacy"
        folder.mkdir()
        old = dict(suite="challenge", challengeOffset=q.HOLDOUT_OFFSET, groups={"新种子合计": {"pairs": 440}})
        (folder / "qualification.json").write_text(json.dumps(old), encoding="utf-8")
        expected = dict(suite="holdout", challengeOffset=q.HOLDOUT_OFFSET, groups={"独立留出集合计": {"pairs": 440}})
        perf.verify_metadata(folder, "qualification", expected)
        for change in (dict(challengeOffset=q.HOLDOUT_OFFSET + 1), dict(groups={"独立留出集合计": {"pairs": 441}})):
            with self.assertRaises(ValueError):
                perf.verify_metadata(folder, "qualification", dict(expected, **change))

    def test_quality_excludes_failures_but_timing_keeps_them(self):
        pairs = []
        for i in range(20):
            win = i != 19
            args = dict(win=int(win), hp=40 if win else 0, seed=i, rootKey="a"*43)
            opt = dict(args, us=1000 if win else 81000)
            if i == 0:
                opt.update(hp=42, potions=3, turn=4)
            if not win:
                opt.update(path="phase", paused=1, terminalLine=1, tactics="defeat", attempts=1,
                           rejected=0, samples=1, proposals=1, rounds=1, potions=0, turn=9)
            value = report.summarize([row("base", us=10000, **args), row("opt", **opt),
                                      "BENCH DONE pairs=1 failures=0"])
            self.assertTrue(value["passed"])
            pairs.extend(value["records"])
        groups = [("test", pairs)]
        self.assertIn("0.200 → 0.100 | 2.00× | 10.000 → 1.000 | 10.000 → 1.000", list(perf.times(groups))[-1])
        self.assertIn("| 0 | 1 | 1 | 19 | 1 / 18 | +2 | +1 | +1 |", list(perf.quality(groups))[-1])
        self.assertIn("1 场用了更多药水，1 场用了更多回合", perf.breakdown(pairs))
        pairs[-1].update(case="boss")
        pairs[-1]["base"].update(opening="committed")
        self.assertIn("`boss` 开局，种子为 19", "\n".join(perf.unresolved(groups)))
        self.assertIn("—", list(perf.times([("none", [])]))[-1])
        self.assertEqual(perf.speed(99.99999), "＜100.00×")
        self.assertEqual(perf.speed(100), "100.00×")
        budget = "\n".join(perf.target_budget(pairs))
        self.assertIn("| 100× | 0.0020 秒 | 0.1000 秒 | -0.0980 秒 | 0 / 20 |", budget)
        self.assertIn("| 1,000× | 0.0002 秒 | 0.1000 秒 | -0.0998 秒 | 0 / 20 |", budget)


if __name__ == "__main__":
    unittest.main()
