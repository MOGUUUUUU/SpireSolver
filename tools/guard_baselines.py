"""Compare replayed fixed battles and retain strictly better release scores."""
import argparse
import csv
import hashlib
import json
import os
from pathlib import Path
import tempfile
from zipfile import ZipFile


BASELINES = Path(__file__).resolve().parents[1] / "tests" / "guard-baselines.csv"
ENCOUNTERS = BASELINES.with_name("encounter-guards.tsv")
GROUPS = {"guards": 9, "native": 9, "local-guards": 38, "encounter-guards": 150}
BENEFIT_GROUPS = {"local-guards", "encounter-guards"}
GROWTH = ("maxHpGain", "upgrades", "dagger", "genetic", "bottleDelta")
FIELDS = ("hp", "postHeal", "resources", "gold", *GROWTH, "turn", "resourceHp", "growthHp")


def read_rows(path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def encounters():
    with ENCOUNTERS.open(encoding="utf-8", newline="") as f:
        rows = list(csv.DictReader(f, delimiter="\t"))
    fixtures = {r["case"]: r for r in rows}
    if len(rows) != len(fixtures) or len(rows) != GROUPS["encounter-guards"]:
        raise ValueError("Incomplete or duplicate encounter fixtures")
    return fixtures


def stability_cases():
    with BASELINES.with_name("guard-stability.tsv").open(encoding="utf-8", newline="") as f:
        rows = list(csv.DictReader(f, delimiter="\t"))
    limits = {r["case"]: int(r["candidates"]) for r in rows}
    if (not limits or len(limits) != len(rows) or min(limits.values()) <= 0
            or not limits.keys() <= encounters().keys()):
        raise ValueError("Invalid stability fixtures")
    return limits


def check_stability(rows, baselines, digest):
    limits = stability_cases()
    if [row["case"] for row in rows] != list(limits):
        raise ValueError("Incomplete or duplicate stability results")
    for row in rows:
        name = row["case"]
        work = int(row["workNodes"])
        if (row["solverSha256"].upper() != digest or row["rootKey"] != baselines["encounter-guards", name]["rootKey"]
                or row["discovery"] != "raw" or row["status"] != "verified" or int(row["repeats"]) < 2
                or int(row["limit"]) != limits[name] or not 0 < work <= limits[name]
                or work < limits[name] and row["done"] != "true"):
            raise ValueError(f"Invalid fixed-work result for {name}")


def write_rows(path, rows):
    with path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def load(path):
    rows = read_rows(path)
    indexed = {(r["group"], r["case"]): r for r in rows}
    counts = {group: sum(g == group for g, _ in indexed) for group in GROUPS}
    if counts != GROUPS or len(rows) != sum(GROUPS.values()):
        raise ValueError("Incomplete or duplicate guard baselines")
    cases = {name: row["rootKey"] for (group, name), row in indexed.items() if group == "encounter-guards"}
    if cases.keys() != encounters().keys() or len(set(cases.values())) != len(cases):
        raise ValueError("Encounter baselines must have one distinct opening per fixture")
    return indexed


def victory_hp(row):
    return int(row["hp"]) + int(row["postHeal"])


def score(row):
    values = {k: int(row[k]) for k in FIELDS}
    if (values["hp"] <= 0 or values["turn"] <= 0 or values["postHeal"] < 0
            or values["resources"] < 0 or values["resourceHp"] < 0):
        raise ValueError(f"Invalid win for {row['case']}")
    net = victory_hp(row) + values["growthHp"] - values["resourceHp"]
    return (net, -values["resources"], -values["resourceHp"], values["gold"],
            *(values[k] for k in GROWTH))


def compare(baselines, group, rows, only=None, digest=None, limits=None):
    fixtures = encounters() if group == "encounter-guards" else {}
    expected = {case for g, case in baselines if g == group}
    if group == "guards":
        expected.add("missing-mod-list")
    if only:
        expected &= {only}
    if not expected or len(rows) != len(expected) or {r["case"] for r in rows} != expected:
        raise ValueError(f"Missing, extra or duplicate cases in {group}")
    better = {}
    for row in rows:
        name = row["case"]
        if digest:
            if row["solverSha256"].upper() != digest:
                raise ValueError(f"Wrong solver binary for {name}")
            budget = {("local-guards", "slavers-regen"): "600000",
                      ("local-guards", "repto-thorns"): "120000"}.get((group, name), "30000")
            if group in BENEFIT_GROUPS and limits is not None:
                limit = limits[name]
                work = int(row["workNodes"])
                if ((row["budgetMs"], row["sliceMs"]) != ("0", "0") or int(row["candidateLimit"]) != limit
                        or not 0 <= work <= limit or row["searchDone"] not in ("true", "false")
                        or work < limit and row["searchDone"] != "true"):
                    raise ValueError(f"Invalid fixed work for {name}")
            elif group in BENEFIT_GROUPS and ((row["budgetMs"], row["sliceMs"]) != (budget, "10")
                                              or int(row.get("candidateLimit", 0)) != 0):
                raise ValueError(f"Unexpected battle budget for {name}")
            if group == "guards" and (row["budgetMs"], row["nodeLimit"], row["rep"]) != ("20000", "5200", "0"):
                raise ValueError(f"Unexpected guard budget for {name}")
        if name == "missing-mod-list":
            if (row["status"], row["verified"], row["win"], row["guardQuality"]) != (
                    "unsupported", "0", "0", "unsupported"):
                raise ValueError("Unsafe missing-mod-list result")
            continue
        old = baselines[group, name]
        if row["rootKey"] != old["rootKey"] or row["verified"] != "1":
            raise ValueError(f"Changed opening or unverified replay for {name}")
        if group == "guards" and (row["status"], row["win"], row["clean"], row["errors"]) != (
                "verified", "1", "1", "0"):
            raise ValueError(f"Invalid guard victory for {name}")
        passive = int(row["passive"]) if group in BENEFIT_GROUPS else 0
        drinks = int(row["potions"])
        if min(passive, drinks) < 0:
            raise ValueError(f"Negative resource count for {name}")
        row["resources"] = drinks + passive
        # The two older grids have no permanent deck or inventory rewards.
        if group not in BENEFIT_GROUPS:
            for field in GROWTH:
                row[field] = 0
            if drinks:
                raise ValueError(f"Missing default resource valuation for {name}")
            row["resourceHp"] = row["growthHp"] = 0
        elif any(row.get(field) in (None, "") for field in ("resourceHp", "growthHp")):
            raise ValueError(f"Missing default valuation for {name}")
        new_score, old_score = score(row), score(old)
        if fixtures:
            fixture = fixtures[name]
            start = int(fixture["startHp"])
            if int(row["startHp"]) != start:
                raise ValueError(f"Changed starting HP for {name}")
            if "Potion Belt" in fixture["relics"].split(",") and (
                    drinks != 3 or passive or int(row["bottleDelta"]) != -3 or int(row["beltProofNodes"]) <= 0):
                raise ValueError(f"Missing three-potion proof for {name}")
            row["hpLoss"] = start - victory_hp(row)
            row["highLoss"] = int(row["hpLoss"] >= 10 and 2 * row["hpLoss"] >= start)
        if new_score < old_score:
            work = f" after {row['workNodes']} candidates in {row['measuredMs']} ms" if "measuredMs" in row else ""
            raise ValueError(f"Guard regression {name}: {new_score} below {old_score}{work}")
        if new_score > old_score:
            better[group, name] = {key: row[key] for key in FIELDS}
        row["netHp"] = new_score[0]
        row["baselineNetHp"] = old_score[0]
        row["victoryHp"] = victory_hp(row)
        row["baselineVictoryHp"] = victory_hp(old)
        for field in FIELDS:
            row["baseline" + field[0].upper() + field[1:]] = old[field]
        row["guardQuality"] = "improved" if new_score > old_score else "tied"
    return better


def work_limits():
    with BASELINES.with_name("guard-work.tsv").open(encoding="utf8") as f:
        rows = list(csv.DictReader(f, delimiter="\t"))
    limits = {r["case"]: int(r["candidates"]) for r in rows}
    expected = [name for group, name in load(BASELINES) if group in BENEFIT_GROUPS]
    if sorted(limits) != sorted(expected) or len(rows) != len(limits) or not all(
            0 < n <= 2147483647 for n in limits.values()):
        raise ValueError("Invalid fixed work manifest")
    return limits


def audit(run, baselines, fixed_work=False):
    """Validate the assembled batch, including grants and binary identity, without writing."""
    jar = run / "solver.jar"
    digest = hashlib.sha256(jar.read_bytes()).hexdigest().upper()
    if (run / "solver.sha256").read_text(encoding="ascii").split()[0].upper() != digest:
        raise ValueError("Frozen solver changed")
    for stage in ("execution-check", "numeric-check"):
        report = json.loads((run / (stage + ".json")).read_text(encoding="utf-8-sig"))
        if report["passed"] is not True or report["solverSha256"].upper() != digest:
            raise ValueError(f"Failed or unrelated {stage}")
    changes = {}
    limits = work_limits() if fixed_work else None
    for group in GROUPS:
        rows = read_rows(run / (group + ".csv"))
        changes.update(compare(baselines, group, rows, digest=digest, limits=limits))
    check_stability(read_rows(run / "stability.csv"), baselines, digest)
    return digest, changes


def promote(run, path=BASELINES):
    with ZipFile(run / "solver.jar") as binary:
        metadata = json.loads(binary.read("ModTheSpire.json"))
    if metadata["modid"] != "sts1-battle-solver" or not metadata["version"]:
        raise ValueError("Expected a versioned solver JAR")
    original = path.read_bytes()
    baselines = load(path)
    digest, changes = audit(run, baselines)
    if changes:
        for key, fields in changes.items():
            baselines[key].update(fields, version=metadata["version"], solverSha256=digest)
        # Replace the complete set once, after validating every report.
        with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as f:
            tmp = Path(f.name)
        try:
            write_rows(tmp, list(baselines.values()))
            if path.read_bytes() != original:
                raise ValueError("Guard baselines changed while preparing the update")
            os.replace(tmp, path)
        finally:
            tmp.unlink(missing_ok=True)
    return [name for _, name in changes]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    check = commands.add_parser("check")
    check.add_argument("group", choices=GROUPS)
    check.add_argument("report", type=Path)
    check.add_argument("--only")
    audit_parser = commands.add_parser("audit")
    audit_parser.add_argument("run", type=Path)
    audit_parser.add_argument("--fixed-work", action="store_true")
    commands.add_parser("promote").add_argument("run", type=Path)
    args = parser.parse_args()
    if args.command == "audit":
        baselines = load(BASELINES)
        _, changes = audit(args.run, baselines, args.fixed_work)
        total = sum(GROUPS.values())
        print(f"Fixed wins={total} tied={total-len(changes)} improved={len(changes)} unsupported=1")
    elif args.command == "promote":
        changed = promote(args.run)
        print(f"Updated {len(changed)} fixed victories", *changed)
    else:
        rows = read_rows(args.report)
        compare(load(BASELINES), args.group, rows, args.only)
        if args.group == "encounter-guards":
            fixtures = encounters()
            rows = [{**fixtures[r["case"]], **r} for r in rows]
            print(f"High loss: {sum(r['highLoss'] for r in rows)}/{len(rows)}; "
                  f"three-potion proofs: {sum(int(r['beltProofNodes']) > 0 for r in rows)}")
        # Unsupported rows have no score fields, even when listed first.
        columns = dict.fromkeys(key for row in rows for key in row)
        write_rows(args.report, [{**columns, **row} for row in rows])


if __name__ == "__main__":
    main()
