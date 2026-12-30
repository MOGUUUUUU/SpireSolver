import hashlib
import json
import re
from statistics import NormalDist, mean, pstdev
from collections import Counter
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

if __package__:
    from . import guard_baselines as guards
else:
    import guard_baselines as guards


class GuardTests(unittest.TestCase):
    def setUp(self):
        self.baselines = guards.load(guards.BASELINES)

    def test_encounter_coverage(self):
        rows = list(guards.encounters().values())
        self.assertEqual(Counter(r["hero"] for r in rows),
                         {"Ironclad": 45, "TheSilent": 45, "Watcher": 45, "Defect": 15})
        self.assertEqual(Counter(r["kind"] for r in rows), {"elite": 65, "boss": 65, "pack": 15, "reward": 5})
        self.assertEqual(len({r["seed"] for r in rows}), len(rows))
        # Ignore order, upgrades and even copy counts when detecting repeated builds.
        self.assertEqual(len({frozenset(c.rstrip("+") for c in r["deck"].split(",")) for r in rows}), len(rows))
        self.assertEqual(len({frozenset(r["relics"].split(",")) for r in rows}), len(rows))
        self.assertGreaterEqual(len({id_ for r in rows for id_ in r["relics"].split(",")}), 75)
        enemies = {
            "elite": ("Gremlin Nob", "Lagavulin", "3 Sentries", "Book of Stabbing", "Gremlin Leader",
                      "Slavers", "Giant Head", "Nemesis", "Reptomancer", "Shield and Spear"),
            "boss": ("The Guardian", "Hexaghost", "Slime Boss", "Champ", "Automaton", "Collector",
                     "Time Eater", "Awakened One", "Donu and Deca", "The Heart"),
        }
        for kind, names in enemies.items():
            self.assertEqual({r["encounter"] for r in rows if r["kind"] == kind}, set(names))
            for name in names:
                for hero in ("Ironclad", "TheSilent", "Watcher"):
                    with self.subTest(encounter=name, hero=hero):
                        builds = {r["archetype"] for r in rows if r["encounter"] == name and r["hero"] == hero}
                        self.assertGreaterEqual(len(builds), 2)

    def test_deck_sizes(self):
        sizes = [len(r["deck"].split(",")) for r in guards.encounters().values()]
        self.assertEqual(set(sizes), set(range(18, 36)))
        self.assertAlmostEqual(mean(sizes), 26.5, delta=0.25)
        self.assertAlmostEqual(pstdev(sizes), 3.3, delta=0.25)
        normal = NormalDist(26.53, 3.3)
        for n in range(18, 35):
            self.assertAlmostEqual(sum(size <= n for size in sizes) / len(sizes), normal.cdf(n + 0.5), delta=0.035)

    def test_initial_high_loss_coverage(self):
        # Future improvements must be allowed to reduce the number of costly wins.
        initial = guards.read_rows(guards.ENCOUNTERS.parents[1] / "docs/benchmarks/encounter-guards.csv")
        fixtures = guards.encounters()
        self.assertCountEqual([r["case"] for r in initial], list(fixtures))
        high = 0
        for row in initial:
            name = row["case"]
            current = self.baselines["encounter-guards", name]
            self.assertEqual(row["rootKey"], current["rootKey"])
            # The original survey contains actual HP, not default prices.
            # High-loss coverage is measured in actual HP only.
            self.assertEqual(guards.victory_hp(row), int(row["victoryHp"]))
            # When neither win used resources or earned permanent benefits,
            # the net comparison still enforces the original HP floor.
            if all(int(r[k]) == 0 for r in (row, current)
                   for k in ("resources", "gold", *guards.GROWTH)) and int(current["growthHp"]) == 0:
                self.assertGreaterEqual(guards.victory_hp(current), guards.victory_hp(row))
            start = int(fixtures[name]["startHp"])
            loss = start - (int(row["hp"]) + int(row["postHeal"]))
            self.assertEqual(int(row["startHp"]), start)
            self.assertEqual(int(row["hpLoss"]), loss)
            self.assertEqual(int(row["highLoss"]), int(loss >= 10 and 2 * loss >= start))
            high += int(row["highLoss"])
        self.assertGreaterEqual(high, 75)

    def test_potion_coverage_and_minimum(self):
        catalog = guards.ENCOUNTERS.parents[1] / "src/main/java/sts1solver/fast/vanilla/ItemIndex.java"
        all_potions = set(re.findall(r'"([^"]+)", -?\d+, Rarity\.', catalog.read_text(encoding="utf-8")))
        self.assertEqual(len(all_potions), 42)
        fixtures = guards.encounters()
        self.assertEqual({p for r in fixtures.values() for p in r["potion"].split(",") if p}, all_potions)
        belts = [r for r in fixtures.values() if "Potion Belt" in r["relics"].split(",")]
        self.assertGreaterEqual(len(belts), 5)
        for r in belts:
            name = r["case"]
            slots = r["potion"].split(",")
            self.assertEqual(sum(bool(p) for p in slots), 3)
            self.assertGreaterEqual(int(r["ascension"]), 11)
            self.assertTrue(any(slots[2:]))
            old = self.baselines["encounter-guards", name]
            self.assertEqual(int(old["resources"]), 3)
            row = dict(old, startHp=r["startHp"], potions=3, passive=0, verified="1", beltProofNodes=1)
            for invalid in (dict(potions=2), dict(passive=1), dict(beltProofNodes=0), dict(bottleDelta=-2)):
                with self.assertRaisesRegex(ValueError, "three-potion proof"):
                    guards.compare(self.baselines, "encounter-guards", [dict(row, **invalid)], only=name)

    def test_encounter_rewards(self):
        fields = {"feed": "maxHpGain", "repair": "postHeal", "gold": "gold",
                  "potion": "bottleDelta", "upgrade": "upgrades"}
        fixtures = guards.encounters()
        self.assertEqual({r["reward"] for r in fixtures.values() if r["kind"] == "reward"}, set(fields))
        for case, fixture in fixtures.items():
            if fixture["kind"] != "reward":
                self.assertEqual(fixture["reward"], "-")
                continue
            field = fields[fixture["reward"]]
            old = self.baselines["encounter-guards", case]
            self.assertGreater(int(old[field]), 0)
            row = dict(old, potions=old["resources"], passive=0, verified="1", startHp=fixture["startHp"])
            row[field] = 0
            with self.assertRaisesRegex(ValueError, "regression"):
                guards.compare(self.baselines, "encounter-guards", [row], only=case)

    def test_effective_hp_and_turn(self):
        row = dict(self.baselines["local-guards", "self-repair"], hp=50, postHeal=7,
                   resources=0, turn=1)
        same = dict(row, hp=57, postHeal=0, turn=20)
        self.assertEqual(guards.score(row), guards.score(same))
        self.assertLess(guards.score(dict(row, resources=1, gold=999)), guards.score(row))
        self.assertLess(guards.score(dict(row, postHeal=6, gold=999)), guards.score(row))

    def test_net_value_and_consumption(self):
        base = dict(hp=73, postHeal=5, resources=2, resourceHp=18, growthHp=0, gold=0,
                    turn=11, maxHpGain=0, upgrades=0, dagger=0, genetic=0, bottleDelta=-2)
        extra = dict(base, postHeal=6, resources=3, resourceHp=27, growthHp=3, maxHpGain=4, bottleDelta=-3)
        self.assertEqual(guards.score(base)[0], 60)
        self.assertEqual(guards.score(extra)[0], 55)
        self.assertLess(guards.score(dict(extra, hp=78)), guards.score(base))
        self.assertGreater(guards.score(dict(extra, hp=79)), guards.score(base))
        self.assertLess(guards.score(dict(base, hp=78, resourceHp=23)), guards.score(base))
        self.assertGreater(guards.score(dict(base, hp=72, growthHp=2)), guards.score(base))

    def test_valuation_is_separate_from_replay_hp_and_search_price(self):
        name = "lagavulin-force"
        old = dict(self.baselines["local-guards", name], hp=49, postHeal=0, resourceHp=14, growthHp=0)
        base = {("local-guards", name): old}
        row = dict(old, verified="1", potions=1, passive=0, price=0)
        self.assertFalse(guards.compare(base, "local-guards", [row], only=name))
        self.assertEqual((row["victoryHp"], row["netHp"]), (49, 35))
        self.assertEqual(row["baselineNetHp"], 35)
        for change in (dict(growthHp=-5), dict(resourceHp=-1), dict(growthHp=""), dict(resourceHp=None)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                guards.compare(base, "local-guards", [dict(row, **change)], only=name)

    def test_permanent_rewards(self):
        for name, field in [("wish", "gold"), ("feed", "maxHpGain"), ("lesson", "upgrades"),
                            ("ritual", "dagger"), ("genetic", "genetic"), ("alchemy", "bottleDelta")]:
            with self.subTest(name=name):
                old = self.baselines["local-guards", name]
                row = dict(old, potions=old["resources"], passive=0, verified="1")
                row[field] = int(old[field]) - 1
                with self.assertRaisesRegex(ValueError, "regression"):
                    guards.compare(self.baselines, "local-guards", [row], only=name)
                row[field] += 2
                self.assertTrue(guards.compare(self.baselines, "local-guards", [row], only=name))

    def test_passive_consumption_counts(self):
        old = self.baselines["local-guards", "heart"]
        row = dict(old, potions=0, passive=int(old["resources"]) + 1, verified="1")
        with self.assertRaisesRegex(ValueError, "regression"):
            guards.compare(self.baselines, "local-guards", [row], only="heart")

    def release(self, run):
        with ZipFile(run / "solver.jar", "w") as jar:
            jar.writestr("ModTheSpire.json", json.dumps({"modid": "sts1-battle-solver", "version": "test"}))
        digest = hashlib.sha256((run / "solver.jar").read_bytes()).hexdigest().upper()
        (run / "solver.sha256").write_text(digest + "  solver.jar")
        for name in ("execution-check", "numeric-check"):
            (run / (name + ".json")).write_text(json.dumps(dict(passed=True, solverSha256=digest)))
        guards.write_rows(run / "stability.csv", [
            dict(case=name, rootKey=self.baselines["encounter-guards", name]["rootKey"], solverSha256=digest,
                 status="verified", discovery="raw", repeats=2, limit=limit, workNodes=limit, done="false")
            for name, limit in guards.stability_cases().items()])
        for group in guards.GROUPS:
            rows = [dict(old, potions=old["resources"], passive=0, verified="1", solverSha256=digest,
                         budgetMs=30000 if group in guards.BENEFIT_GROUPS else 20000, sliceMs=10,
                         nodeLimit=5200, rep=0, status="verified", win=1, clean=1, errors=0, guardQuality="tied")
                    for (g, _), old in self.baselines.items() if g == group]
            if group == "guards":
                rows.append(dict(rows[0], case="missing-mod-list", win=0, verified=0,
                                 status="unsupported", guardQuality="unsupported"))
                rows[0]["hp"] = int(rows[0]["hp"]) + 1
            else:
                rows[0]["turn"] = int(rows[0]["turn"]) + 10
            if group == "local-guards":
                next(row for row in rows if row["case"] == "slavers-regen")["budgetMs"] = 600000
                next(row for row in rows if row["case"] == "repto-thorns")["budgetMs"] = 120000
            if group == "encounter-guards":
                fixtures = guards.encounters()
                for row in rows:
                    fixture = fixtures[row["case"]]
                    row.update(startHp=fixture["startHp"], beltProofNodes=int("Potion Belt" in fixture["relics"]))
            guards.write_rows(run / (group + ".csv"), rows)
        path = run / "scores.csv"
        path.write_bytes(guards.BASELINES.read_bytes())
        return path

    def test_release_updates_only_strict_wins_and_is_idempotent(self):
        with TemporaryDirectory() as directory:
            run = Path(directory)
            path = self.release(run)
            changed = guards.promote(run, path)
            self.assertEqual(len(changed), 1)
            for key, row in guards.load(path).items():
                if key == ("guards", changed[0]):
                    self.assertEqual(row["version"], "test")
                    self.assertEqual(row["solverSha256"], (run / "solver.sha256").read_text().split()[0])
                else:
                    self.assertEqual(row, self.baselines[key])
            before = path.read_bytes()
            self.assertEqual(guards.promote(run, path), [])
            self.assertEqual(path.read_bytes(), before)

    def test_regenerating_slavers_require_full_search_budget(self):
        with TemporaryDirectory() as directory:
            run = Path(directory)
            path = self.release(run)
            report = run / "local-guards.csv"
            rows = guards.read_rows(report)
            next(row for row in rows if row["case"] == "slavers-regen")["budgetMs"] = 30000
            guards.write_rows(report, rows)
            with self.assertRaisesRegex(ValueError, "Unexpected battle budget for slavers-regen"):
                guards.promote(run, path)
            self.assertEqual(path.read_bytes(), guards.BASELINES.read_bytes())

    def test_invalid_last_group_never_promotes_earlier_improvements(self):
        with TemporaryDirectory() as directory:
            run = Path(directory)
            path = self.release(run)
            report = run / "encounter-guards.csv"
            rows = guards.read_rows(report)
            for bad in (rows[:-1], rows[:-1] + rows[:1], *(
                    rows[:-1] + [dict(rows[-1], **change)] for change in (
                        dict(solverSha256="wrong"), dict(verified=0), dict(rootKey="changed"),
                        dict(budgetMs=90000), dict(gold=-1000), dict(turn=0)))):
                guards.write_rows(report, bad)
                with self.assertRaises(ValueError):
                    guards.promote(run, path)
                self.assertEqual(path.read_bytes(), guards.BASELINES.read_bytes())
