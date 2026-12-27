"""Stage versioned reports and the exact locally verified mod, without invoking Steam."""
import argparse
import csv
import hashlib
import io
import json
from pathlib import Path
import re
import sys
from zipfile import BadZipFile, ZipFile

if __package__:
    from . import dashboard, portable, qualification, report
else:
    import dashboard, portable, qualification, report

ROOT = Path(__file__).resolve().parents[1]
DIST = ROOT / "dist"
VERSION = "0.4.0"
LABEL = VERSION.replace(".", "")
AUDITS = {"resume": 20, "boss-win": 1, "attrition": 6}
JAR_RESOURCES = {"META-INF/MANIFEST.MF", "LICENSE", "THIRD-PARTY-NOTICES.md",
                 "ModTheSpire.json", "static-mutable.txt", "sts1-engine-solver.version"}
JAR_ENTRYPOINTS = {"sts1solver/SolverMod.class", "sts1solver/fast/TurnPlanner.class",
                   "sts1solver/fast/TurnCatalog.class", "sts1solver/search/NativeTactics.class"}


def verify_jar(data):
    with ZipFile(io.BytesIO(data)) as jar:
        names = jar.namelist()
        if len(set(names)) != len(names) or not JAR_ENTRYPOINTS.issubset(names):
            raise ValueError("JAR 缺少必要类或含有重名文件")
        for name in names:
            if name in JAR_RESOURCES or name == "META-INF/":
                continue
            if not re.fullmatch(r"(?:sts1solver|demoMod)/(?:[\w$]+/)*(?:[\w$]+\.class)?", name):
                raise ValueError(f"发布包中包含意外文件 {name}")
            if name.endswith(".class"):
                header = jar.read(name)[:8]
                if header[:4] != b"\xca\xfe\xba\xbe" or int.from_bytes(header[6:8], "big") != 52:
                    raise ValueError(f"不兼容 Java 8 的类 {name}")
        if jar.testzip() is not None:
            raise ValueError("压缩包损坏")
        meta = json.loads(jar.read("ModTheSpire.json").decode("utf-8-sig"))
        if (meta["modid"] != "sts1-battle-solver" or meta["version"] != VERSION
                or jar.read("sts1-engine-solver.version").decode().strip() != VERSION):
            raise ValueError("模组名称或版本错误")
    return hashlib.sha256(data).hexdigest().upper()


def read_audits(directory, digest, roots=None):
    # These CSVs go into the archive verbatim. Keep them to the native log schema.
    columns = set(report.FIELDS + list(report.COUNTERS + report.PLANNER_COUNTERS))
    columns.update("terminalLine paused errors budgetMs nodeLimit inertPermutations opening baseline rootKey "
                   "spine sliceMs slices maxSliceUs seed suite tactics rolls solverSha256 deckKey lossMode".split())
    grids = {
        "resume": qualification.expected_grid("complex")[:20],
        "boss-win": [("boss", 0, 59111, "committed")],
        "attrition": [entry for entry in qualification.expected_grid("midfight") if entry[0] == "red-lagavulin"]
    }
    for name, count in AUDITS.items():
        path = directory / (name + ".csv")
        raw = path.read_bytes()
        reader = csv.DictReader(io.StringIO(raw.decode("utf-8-sig"), newline=""), strict=True)
        rows = list(reader)
        if (len(rows) != count or len(set(reader.fieldnames)) != len(reader.fieldnames)
                or not set(reader.fieldnames) <= columns):
            raise ValueError(f"{name} 复核不完整")
        expected = dict(solverSha256=digest, variant="opt", verified="1", clean="1", errors="0",
                        terminalLine="1", baseline="v030", spine="shared", budgetMs="20000",
                        nodeLimit="5200", suite="midfight" if name == "attrition" else "complex",
                        sliceMs="40" if name == "boss-win" else "1")
        for row, (case, rep, seed, opening) in zip(rows, grids[name]):
            expected.update(case=case, rep=str(rep), seed=str(seed), opening=opening)
            if (None in row or None in row.values() or any(row.get(k) != v for k, v in expected.items())
                    or any(v and not re.fullmatch("[A-Za-z0-9][A-Za-z0-9_-]*", v)
                           for k, v in row.items() if k != "rootKey")
                    or row.get("lossMode") or row.get("deckKey")
                    or not re.fullmatch("[A-Za-z0-9_-]{43}", row["rootKey"]) or int(row["slices"]) < 1):
                raise ValueError(f"{name} 第 {rep} 轮 {case} 的构建、场景或预算不一致")
            if roots is not None:
                key = name, case, seed
                if roots.setdefault(key, row["rootKey"]) != row["rootKey"]:
                    raise ValueError(f"{name} 第 {rep} 轮 {case} 的开局指纹不一致")
            win = row["win"] == "1"
            if (row["win"] not in ("0", "1") or win != (int(row["hp"]) > 0)
                    or not re.fullmatch("[0-9]+", row.get("potions", ""))
                    or (case == "forced-fire" and not int(row["potions"]))
                    or (row["path"] == "attrition" and int(row["potions"]))
                    or row.get("paused") not in ("0", "1")
                    or int(row["turn"]) < 1 or int(row["hp"]) < 0):
                raise ValueError(f"{name} 第 {rep} 轮 {case} 终局记录不完整")
            if name == "attrition" and row["path"] == "beam" and win and int(row["nodes"]) > 0:
                continue
            if case == "boss":
                route, status = "phase", {"phase"} if win else {"defeat"}
            elif win:
                route, status = "tactical", {"settled", "limited"}
            else:
                route, status = "attrition", {"survival"}
            if (row["attempts"] != "1" or row["rejected"] != "0" or row["path"] != route
                    or row["paused"] != ("0" if win else "1") or row["tactics"] not in status
                    or (name == "resume" and case != "boss" and not win)):
                raise ValueError(f"{name} 第 {rep} 轮 {case} 未通过规划复验")
        if name == "boss-win" and rows[0]["win"] != "1":
            raise ValueError("首领胜局缺失")
        if name == "attrition":
            for row, minimum in zip(rows, (0, 3, 0, 6, 8, 4)):
                if int(row["hp"]) < minimum or (row["win"] == "0" and row["path"] != "attrition"):
                    raise ValueError("持久战回归")
        yield name, raw


EXECUTION_CASES = ("discard-auto", "discard-stop-queued", "discard-stop-open", "guarded-discard",
                   "potion-replaced", "potion-disabled", "potion-duplicate", "guarded-battle",
                   "world-partial-install", "world-interrupted-uninstall", "shared-budget", "phase-retry",
                   "passive-draw", "native-optima", "passive-inventory", "discard-order", "native-regressions",
                   "live-profile", "optional-belt", "world-fingerprint")


NATIVE_OPTIMA = ("order", "vulnerable", "duplicate", "guard", "conserve", "spend", "damage",
                 "focus", "split", "draw", "poison", "double", "stance", "evoke", "slot")


def checked_execution(path, digest):
    data = json.loads(path.read_text(encoding="utf-8-sig"))
    fields = {"solverSha256", "passed", "cases", "optima", "forecastStarts", "forecastFrames"}
    if (not isinstance(data, dict) or set(data) != fields or data["passed"] is not True
            or data["solverSha256"] != digest or data["cases"] != list(EXECUTION_CASES)):
        raise ValueError("原生执行测试的构建或通过项目不完整")
    starts, frames, rows = data["forecastStarts"], data["forecastFrames"], data["optima"]
    # Release verification always runs three complete rounds.
    if type(starts) is not int or type(frames) is not int or starts != 150 or frames != 14 * starts:
        raise ValueError("原生执行测试的敌人预测数量不符")
    if not isinstance(rows, list) or len(rows) != len(NATIVE_OPTIMA):
        raise ValueError("原生执行测试的穷举样本不完整")
    values = {"nodes", "wins", "losses", "depth", "hp", "potions", "turn"}
    for name, row in zip(NATIVE_OPTIMA, rows):
        if (not isinstance(row, dict) or set(row) != values | {"case", "path"} or row["case"] != name
                or row["path"] not in ("tactical", "bound", "kernel", "beam")
                or any(type(row[k]) is not int or row[k] < (0 if k == "potions" else 1) for k in values)
                or not row["wins"] + row["losses"] < row["nodes"] < 10000
                or not row["turn"] <= row["depth"] < 20 or row["potions"] > 1):
            raise ValueError(f"原生执行测试的穷举记录无效，{name}")
        if name == "slot" and (row["wins"], row["hp"], row["potions"], row["turn"], row["path"]) != (1, 1, 0, 2, "beam"):
            raise ValueError("原生执行测试没有保留间隔同名手牌的唯一胜局")
    return as_json(data)


def add_reports(directory, label, digest, files, roots=None):
    reports = {}
    data = qualification.qualify(directory, label, verified=reports)
    if data["solverSha256"] != digest:
        raise ValueError("各组使用的 JAR 不同")
    prefix = "" if label == "full" else label + "-"
    for name, summary in reports.items():
        stem = dashboard.stem(label, name)
        # Always render from the data we checked. Avoid copying stale text
        # from a previous build or reading changed data after verification.
        files[f"{stem}-{LABEL}.md"] = report.markdown(summary).encode("utf-8")
        files[f"{stem}-{LABEL}.json"] = as_json(summary)
    if roots is not None:
        for group, key in (("complex", "resume"), ("midfight", "attrition"), ("guards", "guards")):
            if group not in reports:
                continue
            for pair in reports[group]["records"]:
                marker = key, pair["case"], pair["base"]["seed"]
                if roots.setdefault(marker, pair["base"]["rootKey"]) != pair["base"]["rootKey"]:
                    raise ValueError(f"{label} 中 {group} 开局与其他组不同")
    for key, data_bytes in read_audits(directory, digest, roots):
        files[f"{prefix}{key}-{LABEL}.csv"] = data_bytes
    if label == "full" and (directory / "execution.json").is_file():
        files[f"execution-{LABEL}.json"] = checked_execution(directory / "execution.json", digest)
    files[f"{prefix}qualification-{LABEL}.md"] = qualification.render(data).encode("utf-8")
    files[f"{prefix}qualification-{LABEL}.json"] = as_json(data)
    return data


def as_json(data):
    return (json.dumps(data, indent=2, ensure_ascii=False) + "\n").encode("utf-8")


def checked_coverage(directory, digest, files):
    """Recompute against the staged references, including every supplied holdout."""
    stamp = directory / "coverage.json"
    saved = json.loads(stamp.read_text(encoding="utf-8-sig")) if stamp.is_file() else None
    if stamp.is_file() and not isinstance(saved, dict):
        raise ValueError("回归汇总格式错误")
    extended = any((directory / (name + ".csv")).is_file() for name in qualification.EXTENSIONS)
    if saved is not None and saved.get("extended"):
        extended = True
    if extended and any(f"{name}-qualification-{LABEL}.json" not in files
                        for name in ("challenge", "varied", "catalog")):
        raise ValueError("发布扩展回归报告需同时提供 --challenge、--varied 和 --catalog")
    summary = qualification.coverage(directory, None, extended, reference_files=files)
    if summary["solverSha256"] != digest or summary["referenceSha256"] != digest:
        raise ValueError("回归测试使用的 JAR 不同")
    if saved is not None and saved != summary:
        raise ValueError("回归汇总与本次发布的配对报告及 CSV 复核结果不一致")
    return summary


def stage(full, challenge=None, coverage=None, varied=None, catalog=None, holdout=None,
          archive=None, validation=None, references=None, crosscheck=None, shuffle=None):
    if references and (archive or coverage):
        raise ValueError("生成回归参考时不能同时指定 --zip 或 --coverage")
    jar = full / "solver.jar"
    data = jar.read_bytes()
    digest = verify_jar(data)
    if (DIST / "STS1-Solver.jar").read_bytes() != data:
        raise ValueError("dist 中当前的 JAR 与指定报告不匹配")
    files = {f"STS1-Solver-{LABEL}.sha256": f"{digest}  STS1-Solver.jar\n".encode("ascii")}
    roots = {}
    add_reports(full, "full", digest, files, roots)
    suites = {}
    for label, directory in (("challenge", challenge), ("varied", varied),
                             ("catalog", catalog), ("holdout", holdout), ("validation", validation),
                             ("crosscheck", crosscheck), ("shuffle", shuffle)):
        if directory:
            suites[label] = add_reports(directory, label, digest, files, roots)
    qualification.disjoint_batches({k: v["challengeOffset"] for k, v in suites.items()
                                    if k == "challenge" or k in qualification.FIXED_BATCHES})
    if references:
        # Never mix this run with an older dist directory. The regression
        # consumes the checked JSON from this exact JAR, before packaging.
        qualification.references(None, True, reference_files=files)
        references.mkdir(parents=True, exist_ok=False)
        for name, payload in files.items():
            if name.endswith(".json"):
                (references / name).write_bytes(payload)
        print(f"Verified references | {digest} | {references}")
        return
    if coverage:
        summary = checked_coverage(coverage, digest, files)
        files[f"coverage-{LABEL}.md"] = qualification.render_coverage(summary).encode("utf-8")
        files[f"coverage-{LABEL}.json"] = as_json(summary)
    files[f"benchmark-{LABEL}.html"] = dashboard.render(VERSION, digest, files)
    if archive:
        portable.package(archive, ROOT, DIST, VERSION, data, files)
    for name, payload in files.items():
        (DIST / name).write_bytes(payload)
    print(f"{VERSION} | {digest} | {len(files)} report files")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("full", type=Path)
    parser.add_argument("--challenge", type=Path)
    parser.add_argument("--varied", type=Path)
    parser.add_argument("--catalog", type=Path)
    parser.add_argument("--holdout", type=Path, help="Separate challenge run with seed offset 77118823")
    parser.add_argument("--validation", type=Path, help="Separate validation grid with seed offset 231963099")
    parser.add_argument("--crosscheck", type=Path, help="Regression grid with seed offset 80377075")
    parser.add_argument("--shuffle", type=Path, help="Regression grid with seed offset 141700810")
    parser.add_argument("--coverage", type=Path, help="Coverage or extended audit directory")
    parser.add_argument("--references", type=Path, help="Write regression inputs to a new private directory only")
    parser.add_argument("--zip", nargs="?", type=Path, const=DIST / f"STS1-Solver-{VERSION}.zip",
                        help="Also write a reproducible portable ZIP. Supply an optional output path.")
    args = parser.parse_args()
    try:
        stage(args.full, args.challenge, args.coverage, args.varied, args.catalog, args.holdout,
              archive=args.zip, validation=args.validation, references=args.references, crosscheck=args.crosscheck,
              shuffle=args.shuffle)
    except (OSError, KeyError, ValueError, BadZipFile, TypeError, csv.Error) as exc:
        print(f"Cannot stage release: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
