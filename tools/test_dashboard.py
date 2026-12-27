"""The offline page must only pool checked, comparable paired reports."""
import base64
import hashlib
from html.parser import HTMLParser
import json
import unittest
from unittest.mock import patch

if __package__:
    from . import dashboard, qualification, report
    from .test_report import row
else:
    import dashboard, qualification, report
    from test_report import row


class Scripts(HTMLParser):
    def __init__(self):
        super().__init__()
        self.scripts = []
        self.policy = None
        self.code = None

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag == "script":
            self.code = ""
        if attrs.get("http-equiv") == "Content-Security-Policy":
            self.policy = attrs["content"]
        if any(k in attrs for k in ("src", "href")):
            raise AssertionError("Extra resource in standalone dashboard")

    def handle_endtag(self, tag):
        if tag == "script":
            self.scripts.append(self.code)
            self.code = None

    def handle_data(self, data):
        if self.code is not None:
            self.code += data


DIGEST = "1" * 64


def fake_full():
    """Deliberately make the repeated/timed controls slow to catch pooling mistakes."""
    files, reports = {}, {}
    for name, (suite, count, repeats) in qualification.FULL.items():
        timed = name in ("time", "complex-time")
        lines = []
        for case, rep, seed, opening in qualification.expected_grid(name):
            args = dict(case=case, rep=rep, seed=seed, baseline="v030", suite=suite, opening=opening,
                        errors=0, paused=0, terminalLine=1,
                        rootKey="x"*43, spine="shared", sliceMs=40, budgetMs=1500 if timed else 20000,
                        nodeLimit=0 if timed else 5200, potions=int(case == "forced-fire"))
            if name.endswith("-continue"):
                args["lossMode"] = "continue"
            lines.extend([row("base", **args, us=1000), row("opt", **args,
                          us=10 if name in dashboard.PRIMARY else 900)])
        summary = report.summarize(lines + [f"BENCH DONE pairs={count * repeats} failures=0"])
        summary["solverSha256"] = DIGEST
        files[name+"-040.json"] = json.dumps(summary).encode()
        reports[name] = summary["records"]
    metadata = dict(suite="full", solverSha256=DIGEST, challengeOffset=None, pairs=1186,
                    runs={k: qualification.group(v) for k, v in reports.items()},
                    groups=qualification.rollup(reports, "full"))
    files["qualification-040.json"] = json.dumps(metadata).encode()
    return files


class DashboardTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.files = fake_full()

    def test_primary_reproduces_exact_scope_and_raw_runs(self):
        page = dashboard.render("0.4.0", DIGEST, self.files).decode()
        html = Scripts()
        html.feed(page)
        self.assertEqual(len(html.scripts), 2)
        digest = base64.b64encode(hashlib.sha256(html.scripts[1].encode()).digest()).decode()
        self.assertIn("script-src 'sha256-" + digest + "'", html.policy)
        self.assertIn("default-src 'none'", html.policy)
        self.assertNotIn("innerHTML", html.scripts[1])
        data = json.loads(html.scripts[0])
        self.assertEqual(data["digest"], DIGEST)
        primary = data["groups"][0]["keys"]
        self.assertEqual(primary, ["complex", "complex-independent", "field", "field-extra", "midfight"])
        rows = [r for key in primary for r in data["runs"][key]["rows"]]
        self.assertEqual(len(rows), 692)
        self.assertEqual(sum(r["b"]["us"] for r in rows), 100*sum(r["o"]["us"] for r in rows))
        self.assertEqual(sum(len(run["rows"]) for run in data["runs"].values()), 1186)
        self.assertTrue(data["runs"]["midfight-continue"]["auto"])
        self.assertEqual(data["runs"]["time"]["nodes"], 0)

    def test_trace_commands_reproduce_one_start(self):
        data = dashboard.collect("0.4.0", DIGEST, self.files)
        for run in data["runs"].values():
            for p in run["rows"]:
                args = p["replay"].split()
                self.assertEqual(args[0], r".\bench.ps1")
                self.assertEqual(args[-1], "-Trace")
                def option(name):
                    return args[args.index("-" + name) + 1]
                self.assertEqual(option("Only"), p["case"])
                self.assertEqual(option("Repeats"), "1")
                self.assertEqual(int(option("BudgetMs")), run["budget"])
                self.assertEqual(int(option("Nodes")), run["nodes"])
                self.assertEqual("-ContinueNoWin" in args, run["auto"])
                mode = option("Mode")
                mode = "mixed" if mode == "battle-bench" else mode
                self.assertEqual(qualification.base_seed(mode, p["case"]) + int(option("SeedOffset")), p["seed"])
        raw = dict(suite="midfight", seed=77213985, budgetMs=20000, nodeLimit=5200, deckKey="x"*43)
        self.assertEqual(dashboard.replay_command(dict(case="green-knives", base=raw)),
                         r".\bench.ps1 -Mode midfight -Only green-knives -SeedOffset 77213870 -Repeats 1 "
                         "-BudgetMs 20000 -Nodes 5200 -VaryDecks -Trace")
        with self.assertRaises(ValueError):
            dashboard.replay_command(dict(case="invalid; exit", base=raw))

    def test_other_build_or_tampered_totals_rejected(self):
        for name, field, bad in (("complex", "solverSha256", "2"*64),
                                 ("qualification", "runs", {}), ("complex", "passed", False)):
            with self.subTest(field=field), self.assertRaises(ValueError):
                files = self.files.copy()
                key = name + "-040.json"
                data = json.loads(files[key])
                data[field] = bad
                files[key] = json.dumps(data).encode()
                dashboard.collect("0.4.0", DIGEST, files)

    def test_raw_labels_cannot_escape_script_context(self):
        value = "</script><script>alert('x')</script><img src=x>&"
        with patch.object(dashboard, "collect", return_value={"unsafe": value}):
            html = Scripts()
            html.feed(dashboard.render("0.4.0", DIGEST, {}).decode())
        self.assertEqual(len(html.scripts), 2)
        self.assertEqual(json.loads(html.scripts[0])["unsafe"], value)

    def test_every_case_has_a_chinese_caption(self):
        for scenario in qualification.SCENARIOS.values():
            self.assertFalse(set(scenario.split()) - dashboard.CASES.keys())


if __name__ == "__main__":
    unittest.main()
