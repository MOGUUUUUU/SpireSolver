import hashlib
import io
import json
from contextlib import redirect_stdout
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from zipfile import ZipFile, ZipInfo

if __package__:
    from . import release
else:
    import release


def fixture(version="0.4.0", major=52, extra=None):
    contents = io.BytesIO()
    with ZipFile(contents, "w") as jar:
        # A test release must not change SHA-256 when a pair crosses a ZIP
        # timestamp boundary. Construct entries with a fixed timestamp.
        jar.writestr(ZipInfo("ModTheSpire.json"), json.dumps({"modid": "sts1-battle-solver", "version": version}))
        jar.writestr(ZipInfo("sts1-engine-solver.version"), version)
        for name in ("SolverMod", "fast/TurnPlanner", "fast/TurnCatalog", "search/NativeTactics"):
            jar.writestr(ZipInfo(f"sts1solver/{name}.class"), b"\xca\xfe\xba\xbe\x00\x00" + major.to_bytes(2, "big"))
        if extra:
            jar.writestr(ZipInfo(extra), b"unexpected")
    return contents.getvalue()


class ReleaseTest(unittest.TestCase):
    def test_fixture_has_one_digest_across_clock_ticks(self):
        with patch("zipfile.time.time", return_value=1700000000):
            first = fixture()
        with patch("zipfile.time.time", return_value=1700000006):
            self.assertEqual(first, fixture())

    def test_same_bytes_are_inspected_and_hashed(self):
        data = fixture()
        self.assertEqual(release.verify_jar(data), hashlib.sha256(data).hexdigest().upper())

    def test_incompatible_or_bundled_classes_are_rejected(self):
        for invalid in (fixture("0.3.0"), fixture(major=61), fixture(extra="lib/game.jar"),
                        fixture(extra="com/example/Game.class"), fixture(extra="sts1solver/Utils.class"),
                        fixture(extra="sts1solver/../../Game.class"), fixture(extra="steam_api.DLL")):
            with self.assertRaises(ValueError):
                release.verify_jar(invalid)

    def test_unverified_or_overlapping_runs_do_not_publish(self):
        with TemporaryDirectory() as tmp, patch.object(release, "DIST", Path(tmp)):
            folder = Path(tmp)
            jar = fixture()
            (folder / "solver.jar").write_bytes(jar)
            (folder / "SpireSolver.jar").write_bytes(jar)
            with patch.object(release.qualification, "qualify", return_value={"solverSha256": "F"*64}):
                with self.assertRaises(ValueError):
                    release.stage(folder)
            offset = release.qualification.HOLDOUT_OFFSET
            for shift in (0, 1, 95047):
                with patch.object(release, "add_reports", side_effect=[
                        {}, {"challengeOffset": offset + shift}, {"challengeOffset": offset}]):
                    with self.assertRaises(ValueError):
                        release.stage(folder, challenge=folder, holdout=folder)
            self.assertEqual(len(list(folder.iterdir())), 2)

    def test_references_never_overwrite_published_reports(self):
        with TemporaryDirectory() as temp, patch.object(release, "DIST", Path(temp)):
            root = Path(temp)
            jar = fixture()
            (root / "solver.jar").write_bytes(jar)
            (root / "SpireSolver.jar").write_bytes(jar)
            other = root / "reference"
            old = root / "qualification-040.json"
            old.write_bytes(b"old")
            def add(directory, label, digest, files, roots):
                files["qualification-040.json"] = b"checked"
                return {}
            with patch.object(release, "add_reports", add), patch.object(release.qualification, "references") as check:
                with redirect_stdout(io.StringIO()):
                    release.stage(root, references=other)
                check.assert_called_once()
                self.assertEqual(old.read_bytes(), b"old")
                self.assertEqual((other / old.name).read_bytes(), b"checked")
                with self.assertRaises(FileExistsError):
                    release.stage(root, references=other)
                with self.assertRaises(ValueError):
                    release.stage(root, references=other, archive=root / "package.zip")

    def test_challenge_and_holdout_have_distinct_files(self):
        files = {}
        def qualify(directory, label, *, verified):
            verified["challenge-field"] = {"suite": label}
            return {"solverSha256": "A"*64, "suite": label}
        with patch.object(release.qualification, "qualify", qualify), \
                patch.object(release.qualification, "render", return_value="summary"), \
                patch.object(release.report, "markdown", return_value="regenerated"), \
                patch.object(release, "read_audits", return_value=[]):
            for label in ("challenge", "holdout"):
                release.add_reports(None, label, "A"*64, files)
        self.assertEqual(len(files), 8)
        for label in ("challenge", "holdout"):
            self.assertEqual(json.loads(files[f"{label}-field-040.json"])["suite"], label)
            self.assertEqual(files[f"{label}-field-040.md"], b"regenerated")

    def test_coverage_never_downgrades_a_partially_copied_extended_run(self):
        digest = "A"*64
        files = {k+"-qualification-040.json": b"{}" for k in ("challenge", "varied", "catalog")}
        checked = dict(solverSha256=digest, referenceSha256=digest, extended=True, pairs=2176)
        with TemporaryDirectory() as tmp, patch.object(release.qualification, "coverage", return_value=checked) as gate:
            folder = Path(tmp)
            (folder / "holdout-field.csv").write_text("incomplete")
            with self.assertRaisesRegex(ValueError, "--challenge"):
                release.checked_coverage(folder, digest, {})
            self.assertEqual(release.checked_coverage(folder, digest, files), checked)
            gate.assert_called_once_with(folder, None, True, reference_files=files)
            (folder / "coverage.json").write_bytes(release.as_json(dict(checked, pairs=1736)))
            with self.assertRaisesRegex(ValueError, "回归汇总"):
                release.checked_coverage(folder, digest, files)


class PortableTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.dist = self.root / "dist"
        self.dist.mkdir()
        for doc in release.portable.DOCUMENTS:
            (self.root / doc).write_text("0.4.0\n", encoding="utf-8")
        for name in release.portable.PREVIEWS:
            (self.dist / name).write_bytes(b"\x89PNG\r\n\x1a\n")
        (self.root / "README.md").write_text(
            "0.4.0\n[UI](dist/battle.png) [Method](src/Foo.java) "
            + r"C:\Program Files (x86)\Steam\mods", encoding="utf-8")
        self.jar = fixture()
        digest = release.verify_jar(self.jar)
        (self.root / "PERFORMANCE.md").write_text(f"0.4.0\nJAR SHA-256 `{digest}`\n")
        self.reports = {"SpireSolver-040.sha256": f"{digest}  SpireSolver.jar\n".encode("ascii"),
                        "benchmark-040.html": b"<!doctype html><title>verified</title>",
                        "qualification-040.json": release.as_json({"solverSha256": digest})}
        self.output = self.dist / "mod.zip"

    def build(self):
        with redirect_stdout(io.StringIO()):
            release.portable.package(self.output, self.root, self.dist, "0.4.0", self.jar, self.reports)

    def test_archive_is_reproducible_relative_and_allowlisted(self):
        self.build()
        first = self.output.read_bytes()
        for stale in ("desktop-1.0.jar", "BaseMod.jar", "extra-040.md", "time-030.json", "secret.txt"):
            (self.dist / stale).write_text("unrelated")
        self.build()
        self.assertEqual(self.output.read_bytes(), first)
        with ZipFile(self.output) as archive:
            self.assertEqual(archive.read("dist/SpireSolver.jar"), self.jar)
            self.assertEqual(set(archive.namelist()), set(release.portable.DOCUMENTS)
                             | {"dist/SpireSolver.jar"} | {"dist/" + f for f in self.reports}
                             | {"dist/" + f for f in release.portable.PREVIEWS})
            self.assertTrue(all(member.date_time == (1980, 1, 1, 0, 0, 0) for member in archive.infolist()))
            readme = archive.read("README.md").decode("utf-8")
            self.assertNotIn("C:", readme)
            self.assertNotIn("src/Foo.java", readme)
            self.assertIn("(dist/battle.png)", readme)

    def test_same_jar_with_missing_evidence_cannot_overwrite_archive(self):
        self.build()
        original = self.output.read_bytes()
        doc = self.root / "PERFORMANCE.md"
        body = doc.read_text(encoding="utf-8")
        for file in ("execution-040.json", "validation-qualification-040.md", "coverage-040.md"):
            doc.write_text(body + f"[Evidence](dist/{file}#results)", encoding="utf-8")
            with self.subTest(file=file), self.assertRaisesRegex(ValueError, "未打包"):
                self.build()
            self.assertEqual(self.output.read_bytes(), original)
        doc.write_text(body + "[Evidence](dist/qualification-040.json#details)", encoding="utf-8")
        self.build()

    def test_stale_docs_paths_and_mismatched_jar_fail_before_output(self):
        for name in ("../s-040.json", "s-030.json", "fake.jar", "s-040.md",
                     "extra-040.html", "benchmark-030.html"):
            with self.subTest(name=name), self.assertRaises(ValueError):
                self.reports[name] = b"unexpected" if name.endswith(".html") else b"C:\\Users\\hidden"
                self.build()
            del self.reports[name]
        for doc in ("0.3.0", "0.4.0", "0.4.0 JAR SHA-256 `" + "0"*64 + "`",
                    r"0.4.0 C:\Users\private", "0.4.0 /home/private"):
            (self.root / "PERFORMANCE.md").write_text(doc)
            with self.assertRaises(ValueError):
                self.build()
        (self.root / "PERFORMANCE.md").write_text("0.4.0")
        self.jar += b"x"
        with self.assertRaises(ValueError):
            self.build()
        self.assertFalse(self.output.exists())


if __name__ == "__main__":
    unittest.main()
