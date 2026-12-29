"""Tamper one otherwise valid 0.4 reference, CSV or ZIP input at a time."""
import csv
import io
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

if __package__:
    from . import performance, qualification as q, release, report
    from .test_performance import write_csv, write_suite
    from .test_release import fixture
else:
    import performance, qualification as q, release, report
    from test_performance import write_csv, write_suite
    from test_release import fixture


class EvidenceTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        tmp = TemporaryDirectory()
        cls.addClassCleanup(tmp.cleanup)
        cls.root = Path(tmp.name)
        jar = fixture()
        cls.digest = release.verify_jar(jar)
        cls.files = {}
        for label in q.SUITES:
            directory = cls.root / label
            offset = 137420159 if label == "challenge" else q.FIXED_BATCHES.get(label, (None,))[0]
            write_suite(directory, label, jar, offset)
            release.add_reports(directory, label, cls.digest, cls.files)

    def test_reference_evidence_is_rechecked(self):
        for name, edits in [
            ("challenge-qualification", dict(pairs=0, groups={}, runs={})),
            ("crosscheck-guards", dict(solverSha256="A"*64)),
            ("shuffle-guards", dict(solverSha256="A"*64)),
            ("varied-qualification", dict(solverSha256="A"*64)),
            ("varied-midfight", dict(deckKey="x"*43)),
            ("catalog", dict(cards="Leap")),
        ]:
            key = name + "-040.json"
            data = json.loads(self.files[key])
            if name in ("varied-midfight", "catalog"):
                for pair in data["records"]:
                    for variant in ("base", "opt"):
                        pair[variant].update(edits)
            else:
                data.update(edits)
            with self.subTest(name=name), self.assertRaises(ValueError):
                q.references(None, True, reference_files={**self.files, key: release.as_json(data)})

    def test_no_missing_evidence_on_winning_beam(self):
        data = json.loads(self.files["crosscheck-field-040.json"])
        rows = [dict(p["opt"], variant="opt", case=p["case"], rep=p["rep"], solverSha256=self.digest)
                for p in data["records"]]
        rows[0]["paused"] = 1  # A valid win can still be refined.
        self.assertEqual(q.check_audit_rows("crosscheck-field", data, rows, self.digest)["pairs"], 170)
        for edits in (dict(errors=""), dict(terminalLine=0), dict(turn=-1, hp=100), dict(paused="")):
            with self.subTest(edits=edits), self.assertRaises(ValueError):
                q.check_audit_rows("crosscheck-field", data, [dict(rows[0], **edits), *rows[1:]], self.digest)

    def test_raw_csv_gate_precedes_publication(self):
        rows = list(csv.DictReader(io.StringIO(self.files["resume-040.csv"].decode("utf-8-sig"))))
        for edits in (dict(potions="0"), dict(slices="=1+1"), dict(potions="")):
            changed = [dict(r, **edits) if r["case"] == "forced-fire" else r for r in rows]
            write_csv(self.root / "resume.csv", changed)
            with self.subTest(edits=edits), self.assertRaises(ValueError):
                next(release.read_audits(self.root, self.digest))

    def test_archive_rejects_stale_timing_with_the_same_jar(self):
        archive = self.root / "snapshot.zip"
        dist = self.root / "dist"
        dist.mkdir()
        for doc in release.portable.DOCUMENTS:
            (self.root / doc).write_text("0.4.0")
        for image in release.portable.PREVIEWS:
            (dist / image).write_bytes(b"\x89PNG\r\n\x1a\n")
        folders = {label: self.root / label for label in q.SUITES}
        text = performance.markdown(*performance.read_verified(**folders))
        (self.root / "PERFORMANCE.md").write_text(text, encoding="utf-8")
        jar = (self.root / "full" / "solver.jar").read_bytes()
        files = dict(self.files)
        files["benchmark-040.html"] = b"verified"
        files["SpireSolver-040.sha256"] = f"{self.digest}  SpireSolver.jar\n".encode()
        with patch("builtins.print"):
            release.portable.package(archive, self.root, dist, "0.4.0", jar, files)
        saved = archive.read_bytes()
        files["crosscheck-field-040.json"] += b" "
        with self.assertRaisesRegex(ValueError, "测量文件"):
            release.portable.package(archive, self.root, dist, "0.4.0", jar, files)
        self.assertEqual(archive.read_bytes(), saved)

    def test_rounding_does_not_claim_a_threshold(self):
        for limit in (100, 1000):
            self.assertEqual(report.speed(dict(speedup=limit-0.00001)), f"＜{limit:.3f}×")
            self.assertEqual(report.speed(dict(speedup=limit)), f"{limit:.3f}×")


if __name__ == "__main__":
    unittest.main()
