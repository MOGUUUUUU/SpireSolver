"""In-memory trace fixtures. No local game, JAR, run directory or network required."""

import hashlib
import json
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch

if __package__:
    from . import route_reader as reader
else:
    import route_reader as reader


# One recorded route in compact form. Columns are action and one-based target,
# turn, HP, block, energy, four piles, then enemy HP (minus means no Artifact).
ROUTE = """\
O- 1 80 0 3 SBSDA DCIRDCS - - 41 42 41
A1 1 80 0 3 SBSD DCIRDCS AA - 35 42 41
S1 1 80 0 2 BSD DCIRDCS AAS - 29 42 41
S1 1 80 0 1 BD DCIRDCS AASS - 23 42 41
D- 1 80 5 0 B DCIRDCS AASSD - 23 42 41
E- 2 76 0 3 SCDRI DC AASSDBXXXX - 23 42 41
D- 2 76 5 2 SCRI DC AASSDBXXXXD - 23 42 41
I1 2 76 10 1 SCR DC AASSDBXXXXDI - 18 42 41
R- 2 76 18 0 SCC D AASSDBXXXXDIR - 18 42 41
E- 3 76 0 3 DSCSX XRXXXDACBAISXD - - 18 42 41
C- 3 76 0 2 DSSX XRXXXDACBAISXD C - 10 34 33
S1 3 76 0 1 DSX XRXXXDACBAISXD CS - 4 34 33
D- 3 76 5 0 SX XRXXXDACBAISXD CSD - 4 34 33
E- 4 72 0 3 DXSIA XRXXXDACB CSDSXXXX X 4 34 33
A2 4 72 0 3 DXSI XRXXXDACB CSDSXXXXAA X 4 28 33
S2 4 72 0 2 DXI XRXXXDACB CSDSXXXXAAS X 4 22 33
I1 4 72 5 1 DX XRXXXDACB CSDSXXXXAASI X 0 22 33
D- 4 72 10 0 X XRXXXDACB CSDSXXXXAASID X 0 22 33
E- 5 72 0 3 BCADX XRXX CSDSXXXXAASIDXX XX 0 22 33
C- 5 72 0 2 BADX XRXX CSDSXXXXAASIDXXC XX 0 14 25
B2 5 72 0 0 ADX XRXX CSDSXXXXAASIDXXCB XX 0 -6 25
A2 5 72 0 0 DX XRXX CSDSXXXXAASIDXXCBAA XX 0 0 25
E- 6 72 0 3 XXRXI ASXXAAXXSSXDCXDCXBXAD - XXX 0 0 25
I3 6 72 5 2 XXRX ASXXAAXXSSXDCXDCXBXAD I XXX 0 0 20
R- 6 72 13 1 XXXD ASXXAAXXSSXDCXDCXBXA IR XXX 0 0 20
E- 7 72 0 3 AXBXC ASXXAAXXSSXDCXD IRD XXXXXX 0 0 20
C- 7 72 0 2 AXBX ASXXAAXXSSXDCXD IRDC XXXXXX 0 0 12
B3 7 72 0 0 AXX ASXXAAXXSSXDCXD IRDCB XXXXXX 0 0 -4
A3 7 72 0 0 XX ASXXAAXXSSXDCXD IRDCBA XXXXXX 0 0 0"""
CARDS = dict(S="Strike_R", D="Defend_R", B="Bash", C="Cleave", I="Iron Wave",
             R="Shrug It Off", A="Anger", X="Dazed")
LABELS = dict(CARDS, O="root", E="结束回合", S="Strike", D="Defend")


def body(row):
    action, t, hp, block, energy, hand, draw, discard, exhaust, *enemies = row.split()
    label = LABELS[action[0]]
    if action[1] != "-":
        label += f" → Sentry（左起{action[1]}）"
    data = (f"{label} t={t} ph=WAITING_ON_USER q=0/0/0 use=0 end=0 | "
            f"P hp={hp}/80 b={block} e={energy} st=null pw=- rl=- or=-")
    for key, pile in zip("HDXE", [hand, draw, discard, exhaust]):
        data += f" {key}=" + ",".join(CARDS[c] for c in pile if c != "-")
    for i, health in enumerate(map(int, enemies)):
        attack = int(t) % 2 == i % 2 or not health
        data += (f" | M{i}=Sentry:{abs(health)}/{(41, 42, 41)[i]} b=0 "
                 f"in={'ATTACK' if attack else 'DEBUFF'} mv=1 dm={9 if attack or t != '1' else -1} "
                 f"pw={'Artifact1' if health > 0 else '-'} d={'00' if health else '11'}")
    return data + (" c=0,s=1,a=3,m=0,h=3" if action == "O-" else "")


def trace(variant, rep):
    return "\n".join(f"03:20:20.360 INFO TRACE sentries {variant} {rep} {body(r)}"
                     for r in ROUTE.splitlines())


class FramesTest(unittest.TestCase):
    def test_select_rep_preserve_order_and_target(self):
        text = trace("opt", 1) + "\n" + trace("opt", 3)
        frames = reader.parse_frames(text, "opt", 3)
        self.assertEqual(len(frames), 29)
        self.assertEqual(frames[0]["hand"], ["Strike_R", "Bash", "Strike_R", "Defend_R", "Anger"])
        self.assertEqual(frames[0]["draw"][-3:], ["Defend_R", "Cleave", "Strike_R"])
        self.assertEqual(frames[1]["discard"], ["Anger", "Anger"])
        self.assertEqual(frames[5]["card"], "END")
        self.assertEqual(frames[5]["target"], -1)
        self.assertEqual([e["attack"] for e in frames[5]["enemies"]], [9, 0, 9])
        self.assertEqual(frames[20]["enemies"][1], dict(hp=6, max=42, attack=9, artifact=0))
        self.assertEqual(frames[-1]["exhaust"], ["Dazed"] * 6)
        self.assertEqual(frames[-1]["discard"][-2:], ["Bash", "Anger"])
        self.assertEqual([e["attack"] for e in frames[-1]["enemies"]], [-1, -1, -1])
        self.assertEqual((frames[-1]["card"], frames[-1]["target"]), ("Anger", 2))
        self.assertEqual((frames[-1]["turn"], frames[-1]["hp"]), (7, 72))

    def test_missing_duplicate_mislabeled_or_inconsistent(self):
        text = trace("base", 0)
        lines = text.splitlines()
        for bad in (lines[1:], lines[:-1], lines[:3] + lines[4:], lines[:3] + lines[2:]):
            with self.assertRaises(ValueError):
                reader.parse_frames("\n".join(bad), "base")
        for old, new in (("c=0,s=1", "c=0,s=2"), ("左起1", "左起2"), ("左起1", "左起4"),
                         ("X=Anger,Anger", "X=Anger"), ("X=Anger,Anger", "X=<script>"),
                         ("Cleave,Bash,Anger E=", "Cleave,Bash,Anger,Anger E="),
                         ("Sentry:35/", "Sentry:34/"), ("q=0/0/0", "q=1/0/0")):
            self.assertIn(old, text)
            with self.subTest(old=old, new=new), self.assertRaises(ValueError):
                reader.parse_frames(text.replace(old, new, 1), "base")

    def test_shrug_shuffles_before_own_discard_with_other_cards_held(self):
        before = reader._frame(body("E- 3 76 0 3 SRX - DC - 18 42 41"))
        after = reader._frame(body("R- 3 76 8 2 SXD C R - 18 42 41"))
        reader._transition(before, after)
        after["draw"] = ["Defend_R"]
        with self.assertRaises(ValueError):
            reader._transition(before, after)


class DirectoryTest(unittest.TestCase):
    def setUp(self):
        # Two identical test routes ensure the synthetic pair has no quality regression.
        self.jar = b"test-artifact"
        self.sha = hashlib.sha256(self.jar).hexdigest().upper()
        self.run = dict(reader._RUN, solverSha256=self.sha)
        log = ["# sts1-solver log v2 utf-8", "HARNESS ready complex"]
        for variant, details in (("opt", "path=tactical nodes=0 tactics=limited samples=1 proposals=2 "
                                        "rounds=2 attempts=1 rejected=0"), ("base", "path=beam nodes=1")):
            log += [trace(variant, 0),
                    f"BENCH case=sentries rep=0 variant={variant} {details} us=100 win=1 hp=72 "
                    "potions=0 turn=7 verified=1 clean=1 terminalLine=1 paused=0 errors=0 "
                    f"budgetMs=10000 nodeLimit=0 opening=committed baseline=v030 rootKey={reader.ROOT_KEY} "
                    "spine=shared sliceMs=40 slices=1 seed=3118 suite=complex"]
        self.log = "\n".join(log + ["BENCH DONE pairs=1 failures=0", "HARNESS complete"])
        tool = Path(__file__).resolve().parents[2] / "tools" / "report.py"
        self.summarize = runpy.run_path(str(tool))["summarize"]

    def read(self, log=None, jar=None, run=None, report=None):
        source = log or self.log
        if report is None:
            report = dict(self.summarize(source.splitlines()), solverSha256=self.sha)
        files = {Path("run.json"): json.dumps(run or self.run), Path("report.json"): json.dumps(report),
                 Path("home/sts1-battle-solver/solver.log"): source}
        with patch.object(Path, "read_text", lambda p, **kw: files[p]), \
                patch.object(Path, "read_bytes", lambda p: {Path("solver.jar"): jar or self.jar}[p]):
            return reader.read_trace(Path("."))

    def test_complete_pair(self):
        data = self.read()
        self.assertEqual((data["seed"], data["root"], data["sha"]), (3118, reader.ROOT_KEY, self.sha))
        self.assertEqual(len(data["opt"]), len(data["base"]))
        self.assertEqual(data["base"][-1]["hp"], 72)

    def test_reject_wrong_build_protocol_report_or_raw_result(self):
        for key, value in (("trace", 1), ("repeats", 2), ("seedOffset", 0), ("nodeLimit", 5200)):
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.read(run=dict(self.run, **{key: value}))
        with self.assertRaises(ValueError):
            self.read(jar=b"another-jar")
        with self.assertRaises(ValueError):
            self.read(report={"passed": True, "solverSha256": self.sha})
        for old, new in ((reader.ROOT_KEY, "A" * 43), ("seed=3118", "seed=3119"),
                         ("hp=72 potions", "hp=71 potions"), ("turn=7 verified", "turn=8 verified"),
                         ("verified=1", "verified=0"), ("clean=1", "clean=0"), ("errors=0", "errors=1"),
                         ("HARNESS complete", ""), ("HARNESS ready complex", "HARNESS ready complex\nAUDIT DONE"),
                         ("TRACE sentries opt 0", "TRACE sentries opt 3")):
            self.assertIn(old, self.log)
            with self.subTest(old=old), self.assertRaises(ValueError):
                self.read(log=self.log.replace(old, new))


if __name__ == "__main__":
    unittest.main()
