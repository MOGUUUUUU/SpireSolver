"""Publish raw numeric A/B measurements and compare individual starts before averaging.

Use the four output directories from tools/deep_bench.ps1 -Numeric. Deliberately
keep old unmeasured kernel step counts empty. Refuse cross-build mixtures and
inconsistent openings, wins, item counts or HP, including individual reruns.
"""
import argparse
import csv
import json
import statistics
from collections import Counter
from pathlib import Path


SIZES = dict(standard=580, fresh=580, kernel=100, boss=100)
COUNTERS = "nodes proposals rounds kernelSteps us captureUs inspectUs planUs replayUs attempts planSteps".split()
OUTCOME = "win hp potions turn".split()
OTHERS = "path status verified clean errors paused resumes extraBudgetMs".split()
KEYS = "protocol round group case rep seed rootKey deckKey startHp budgetMs nodeLimit sliceMs".split()


def read(directory):
    report = json.loads((directory/"numeric-summary.json").read_text(encoding="utf-8-sig"))
    with (directory/"measurements.csv").open(encoding="utf-8-sig", newline="") as f:
        rows = list(csv.DictReader(f))
    protocol = rows[0]["protocol"]
    count = SIZES[protocol]
    if report["failures"] or count!=report["starts"] or len(rows)!=count*report["rounds"]:
        raise ValueError(f"Incomplete or rejected comparisons in {directory}")
    return rows, report


def validate(rows, hashes, rounds):
    openings, outcomes, seen = {}, {}, set()
    turn_variations = []
    for r in rows:
        root = r["rootKey"]
        trial = int(r["round"])
        key = (root, trial)
        if not root or not 0<=trial<rounds or key in seen:
            raise ValueError(("Invalid occurrence", key))
        seen.add(key)
        values = tuple(r[k] for k in KEYS if k!="round")
        if openings.setdefault(root, values)!=values:
            raise ValueError(("Opening changed between rounds", key))
        if r["issue"] or int(r["quality"])<0 or int(r["new_nodes"]) or int(r["new_rejected"]):
            raise ValueError(("Rejected route", key))
        for side, label in (("old_", "A"), ("new_", "B")):
            if r[side+"solverSha256"]!=hashes[label] or r[side+"clean"]!="1" or r[side+"errors"]!="0":
                raise ValueError(("Run integrity", key, label))
            win = int(r[side+"win"])
            if side=="new_" and (win!=int(r["new_attempts"]) or win!=int(r["new_verified"])
                                 or r["new_status"] not in ("verified","provenLoss","incomplete")):
                raise ValueError(("Verification failed", key))
            outcome = tuple(int(r[side+k]) for k in OUTCOME) if win else (0,)
            prior = outcomes.setdefault((root,label),outcome)
            if prior!=outcome:
                if prior[:3]!=outcome[:3]:
                    raise ValueError(("Win, HP or potions changed, inspect raw data", key, label))
                turn_variations.append(dict(protocol=r["protocol"],case=r["case"],seed=r["seed"],
                                            root=root,side=label,trial=trial,
                                            firstTurn=prior[3],laterTurn=outcome[3]))
        if r["old_win"]=="1":
            if r["new_win"]!="1" or int(r["new_hp"])<int(r["old_hp"]):
                raise ValueError(("Lost win or extra damage", key))
            if int(r["new_potions"])>int(r["old_potions"]):
                raise ValueError(("Extra potion, inspect before publishing", key))
    if len(seen)!=len(openings)*rounds:
        raise ValueError("Missing second observation")
    return turn_variations


def metrics(rows, rounds):
    first = [r for r in rows if int(r["round"])==0]
    shared = [r for r in first if r["new_win"]==r["old_win"]=="1"]
    stats = dict(starts=len(first), commonWins=len(shared),
                 status=dict(Counter(r["new_status"] for r in first)),
                 improvedPerRound=[sum(int(r["quality"])>0 for r in rows if int(r["round"])==trial)
                                   for trial in range(rounds)])
    for side in ("old", "new"):
        p = side+"_"
        means = {}
        for k in COUNTERS:
            recorded = [int(r[p+k]) for r in rows if r[p+k]!=""]
            means[k] = sum(recorded)/rounds if len(recorded)==len(rows) else None
        stats[side] = dict(wins=sum(int(r[p+"win"]) for r in first),
                           commonLoss=sum(int(r[p+"loss"]) for r in shared),
                           commonDrinks=sum(int(r[p+"potions"]) for r in shared),
                           meanTotals=means,
                           medianUs=statistics.median(int(r[p+"us"]) for r in rows),
                           roundUs=[sum(int(r[p+"us"]) for r in rows if int(r["round"])==trial)
                                    for trial in range(rounds)])
    stats["speedup"] = stats["old"]["meanTotals"]["us"]/stats["new"]["meanTotals"]["us"]
    return stats


def aggregate(paths):
    reports = [read(path) for path in paths]
    sha = reports[0][1]["sha"]
    rounds = reports[0][1]["rounds"]
    rows = []
    groups = {}
    for batch, meta in reports:
        key = batch[0]["protocol"]
        if key in groups or sha!=meta["sha"] or rounds!=meta["rounds"]:
            raise ValueError("Duplicate protocol, build mismatch or inconsistent repetition count")
        rows.extend(batch)
        groups[key] = metrics(batch, rounds)
    changes = validate(rows, sha, rounds)
    if set(groups)!=set(SIZES):
        raise ValueError("Expected standard, fresh, kernel and boss protocols")
    core = [r for r in rows if r["protocol"] in ("standard", "fresh")]
    groups["regular"] = metrics(core, rounds)
    groups["all"] = metrics(rows, rounds)
    for key in sorted({r["group"] for r in core}):
        groups["regular-"+key] = metrics([r for r in core if r["group"]==key], rounds)
    return rows, dict(sha=sha, rounds=rounds, turnVariations=changes, results=groups)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directories", nargs=4, type=Path)
    parser.add_argument("--output", required=True, type=Path, help="Filename without extension")
    args = parser.parse_args()
    rows, summary = aggregate(args.directories)
    columns = KEYS+["quality"]
    for p in ("old_", "new_"):
        columns.extend(p+k for k in OUTCOME+["loss"]+COUNTERS+OTHERS)
    with args.output.with_suffix(".csv").open("w", encoding="utf-8",newline="") as f:
        writer = csv.DictWriter(f, fieldnames=columns, extrasaction="ignore",lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
    args.output.with_suffix(".json").write_text(json.dumps(summary,indent=2)+"\n",encoding="utf-8")
    for key, group in summary["results"].items():
        print(key,group["starts"],group["old"]["wins"],group["new"]["wins"],round(group["speedup"],3))


if __name__=="__main__":
    main()

