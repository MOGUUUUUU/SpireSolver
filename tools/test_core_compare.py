"""Negative controls for the paired native benchmark."""
import json
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

if __package__:
    from .core_compare import BASE, pair, score
    from .deep_compare import breakdown, export, inputs, merge, metrics, read, write
else:
    from core_compare import BASE, pair, score
    from deep_compare import breakdown, export, inputs, merge, metrics, read, write


class CoreComparisonTest(unittest.TestCase):
    def setUp(self):
        self.r = dict(solverSha256=BASE, verified="1", clean="1", errors="0",
                      us="200", rootKey="opening", nodeLimit="5200", budgetMs="20000",
                      sliceMs="40", win="1", hp="60", potions="1", turn="3",
                      seed="111", deckKey="deck", resumes="1", extraBudgetMs="20000")

    def test_pairs(self):
        for k, v in dict(rootKey="another", deckKey="changed", seed="112", verified="0",
                         clean="0", errors="1", sliceMs="1", nodeLimit="5199",
                         solverSha256="different", extraBudgetMs="0").items():
            with self.subTest(key=k), self.assertRaises(ValueError):
                pair("test", self.r, dict(self.r, **{k:v}), BASE)
        self.assertEqual(pair("test",self.r,dict(self.r,us="100"),BASE)["speed"],2)

    def test_objective(self):
        for k,v in dict(win="0",hp="59",potions="2",turn="4").items():
            self.assertEqual(pair("test", self.r, dict(self.r, **{k:v}), BASE)["quality"],-1)
        self.assertLess(score(self.r),score(dict(self.r,hp="61",potions="2",turn="8")))
        self.assertLess(score(self.r),score(dict(self.r,potions="0",turn="8")))
        self.assertEqual(score(dict(self.r,win="0")),score(dict(self.r,win="0",hp="1",turn="9")))

    def test_native_audit(self):
        protocol = dict(protocol="kernel", groups=[dict(size=1, repeats=1, suite="kernel")],
                        sha={"A": BASE, "B": BASE}, startHp=True)
        row = dict(self.r, startHp="70", captureUs="15", variant="opt", rep="0",
                   terminalLine="1", numericAI="true")
        with TemporaryDirectory() as directory:
            root = Path(directory)
            write(root / "0-kernel-A.csv", [row])
            for hp in ("0", "71"):
                write(root / "0-kernel-B.csv", [dict(row, startHp=hp)])
                with self.assertRaises(ValueError):
                    inputs(root, protocol, 0)
            write(root / "0-kernel-B.csv", [dict(row, us="50")])
            first = inputs(root, protocol, 0)[0]
            second = dict(first, old_us="400", new_us="100")
            self.assertEqual(merge([first, second])["speed"], 4.0)
            for key, value in dict(startHp=71, numericAI="false", new_turn=2).items():
                with self.subTest(key=key), self.assertRaises(ValueError):
                    merge([first, dict(second, **{key: value})])

    def test_two_round_export(self):
        protocol = dict(protocol="kernel", groups=[dict(size=1, repeats=1, suite="kernel")],
                        sha={"A": BASE, "B": BASE}, jars={}, startHp=True, rounds=2)
        row = dict(self.r, startHp="70", captureUs="15", variant="opt", rep="0",
                   terminalLine="1", numericAI="true", path="tactical", cards="Strike_G,Flying_Knee")
        with TemporaryDirectory() as directory:
            root = Path(directory)
            output = root / "table.csv"
            (root / "protocol.json").write_text(json.dumps(protocol), encoding="utf-8")
            for i in range(2):
                write(root / f"{i}-kernel-A.csv", [row])
                write(root / f"{i}-kernel-B.csv", [dict(row, us=str(100+200*i))])
            export(output, [root])
            record, = read(output)
            self.assertEqual(record["new_cards"], row["cards"])
            self.assertEqual((record["new_us0"], record["new_us1"]), ("100", "300"))
            gain = dict(record, rootKey="now-winnable", quality=1, old_win=0, old_hp=0,
                        old_us0=400, old_us1=800, new_us0=90, new_us1=110)
            stats = metrics([record, gain])
            self.assertEqual((stats["numericWins"], stats["newlyWon"]), (2, 1))
            self.assertEqual((stats["fasterBoth"], stats["slowerBoth"]), (1, 0))
            self.assertEqual(stats["roundUs"], [[600, 190], [1000, 410]])
            self.assertEqual(stats["wins"], [1, 2])
            self.assertEqual((stats["shared"], stats["loss"], stats["potions"]), (1, [10, 10], [1, 1]))
            self.assertEqual(stats["totalUs"], [800, 300])
            self.assertEqual(stats["p50Us"], [200, 100])
            self.assertEqual(stats["p95Us"], [600, 200])
            self.assertEqual((stats["speed"], stats["faster"]), (2.66667, 1))
            grouped = breakdown([dict(record, protocol="standard"),
                                 dict(gain, protocol="fresh", old_path="beam"),
                                 dict(record, rootKey="lower loss", quality=1, new_hp=64, new_turn=5),
                                 dict(record, rootKey="saved potion", quality=1, new_potions=0),
                                 dict(record, rootKey="earlier win", quality=1, new_turn=2)])
            self.assertEqual(grouped["standardAndFresh"], stats)
            self.assertEqual(grouped["overall"]["improved"], dict(win=1, hp=1, potions=1, turn=1))
            self.assertEqual(grouped["byPath"]["beam -> tactical"]["newlyWon"], 1)
            self.assertEqual(grouped["byPath"]["tactical -> tactical"]["loss"], [40, 36])
            for bad in (record, dict(gain, quality=0), dict(gain, old_us1=0), dict(gain, new_hp=0)):
                with self.assertRaises(ValueError):
                    metrics([record, bad])
            with self.assertRaises(ValueError):
                export(output, [root, root])
            write(root / "1-kernel-B.csv", [dict(row, cards="Strike_G")])
            with self.assertRaises(ValueError):
                export(output, [root])
            for i in range(2):
                write(root / f"{i}-kernel-B.csv", [dict(row, hp="59")])
            with self.assertRaises(ValueError):
                export(output, [root])


if __name__ == "__main__":
    unittest.main()
