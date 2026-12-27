"""Negative controls for the paired native benchmark."""
import unittest
if __package__:
    from .core_compare import BASE, pair, score
else:
    from core_compare import BASE, pair, score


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


if __name__ == "__main__":
    unittest.main()
