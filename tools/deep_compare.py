"""Verify each paired native run, or export several protocols without machine paths."""
import argparse
from collections import Counter
import csv
import hashlib
import json
import math
import statistics
from pathlib import Path
if __package__:
    from .core_compare import KEY, METRICS, pair, read, score, summarize
else:
    from core_compare import KEY, METRICS, pair, read, score, summarize

EXTRA = "transfers cut parkedCut certificates rebuilds fallbacks rounds samples attempts rejected maxSliceUs slices extraBudgetMs".split()
QUALITY = "win hp potions turn paused".split()


# The two engines expose different kinds of misses. A native death can
# have a replayed line. A numeric miss has no executable prefix at all.
NUMERIC_COUNTERS = "workNodes planSteps kernelSteps proofProposals proofExpanded rolls nativeSamples".split()
NUMERIC_FLAGS = "verified clean errors terminalLine status solverSha256".split()
INVALID = {"unsupported", "mismatch"}


def numeric_belt(directory, report_path):
    """Retain the belt's original fixture, log, JAR and policy checks.
    A numeric win has no obligatory legacy beam/tier name. A miss has
    neither a replay nor a consumable route.
    """
    if __package__:
        from . import belt, report
    else:
        import belt, report
    run = json.loads((directory/"run.json").read_text(encoding="utf-8-sig"))
    digest = belt.q.build_digest(directory)
    only = run["only"]
    belt._budget(run, digest, audit=True, only=only)
    if not run["numericPair"] or not run["expectNumeric"] or run["timedResume"] or run["against"]:
        raise ValueError("Expected a separate candidate belt audit")
    rows = read(report_path)
    fixtures = [case for case in belt.CASES if not only or case[0] == only]
    if len(rows) != run["repeats"]*len(fixtures):
        raise ValueError("Incomplete numeric belt audit")
    log = directory/"home"/"sts1-battle-solver"/"solver.log"
    events = belt._events(log.read_text(encoding="utf-8-sig").splitlines(), len(rows), audit=True)
    for index, row in enumerate(rows):
        rep, i = divmod(index, len(fixtures))
        info, message = events[2*index:2*index+2]
        seed, hp = belt._opening(run, info, fixtures[i], rep)
        expected = dict(case=fixtures[i][0], rep=str(rep), seed=str(seed), variant="opt", suite="field",
                        startHp=str(hp), baseline="v030", opening="committed", spine="shared", resumes="0",
                        budgetMs=str(run["budgetMs"]), nodeLimit=str(run["nodeLimit"]), sliceMs=str(run["sliceMs"]))
        if (not message.startswith("AUDIT case=") or any(row[k]!=v for k,v in expected.items())
                or {k:v for k,v in row.items() if v!=""} != dict(report.fields(message[6:], []), solverSha256=digest)
                or row["potions"] not in ("0","1") or row.get("deckKey") or row.get("lossMode")
                or int(row["slices"])<1 or int(row["us"])<1 or len(row["rootKey"])!=43):
            raise ValueError(("Numeric belt mismatch", row))
        check_numeric(row)


def check_numeric(r):
    status = r["status"]
    win = int(r["win"])
    if status not in INVALID|{"verified", "incomplete", "provenLoss"} or win != int(status=="verified"):
        raise ValueError(("Invalid numeric status", r))
    expected_paths = {"verified":{"tactical","phase","numeric","vanilla","recovery","neow"}, "provenLoss":{"proved"},
                      "incomplete":{"numeric","attrition","phase","vanilla"}, "unsupported":{"unsupported"},
                      "mismatch":{"mismatch"}}
    if r["path"] not in expected_paths[status] or int(r["nodes"])!=0:
        raise ValueError(("Native search on numeric side", r))
    for key in ("nativeSamples","forkUs","applyUs","transfers","cut","parkedCut","rebuilds","fallbacks"):
        if int(r.get(key) or 0)!=0:
            raise ValueError(("Native work on numeric side",key,r))
    if (int(r["clean"])!=1 or int(r["errors"])!=0 or int(r["verified"])!=win
            or (int(r["planSteps"])>0)!=bool(win) or int(r["planSteps"])<0
            or int(r["terminalLine"])!=win or r["paused"] not in ("0","1")):
        raise ValueError(("Unverified win or exposed partial plan", r))
    if status in INVALID:
        # Do not accept these rows. Preserve them in the paired regression file.
        return
    # samples includes the initial observation. No subsequent native
    # forecast sample is allowed. The diagnostic probe audits transitions.
    if (r["numericAI"]!="true" or int(r["samples"])>1 or int(r["attempts"])!=win or int(r["rejected"])!=0
            or int(r["workNodes"])!=int(r["proposals"])
            or min(int(r[k]) for k in ("proposals","rounds","samples","planUs","replayUs","inspectUs"))<0
            or not win and int(r["replayUs"])!=0
            or win and (int(r["hp"])<=0 or int(r["potions"])<0 or int(r["turn"])<1)
            or status=="provenLoss" and r["paused"]!="0"):
        raise ValueError(("Invalid numeric planning or replay evidence",r))
    if r.get("kernelSteps") and int(r["kernelSteps"]) < -1:
        raise ValueError(("Invalid kernel step count",r))


def numeric_pair(group,a,b,sha,baseline_numeric=False):
    for key in KEY:
        if a.get(key,"")!=b.get(key,""):
            raise ValueError(("Different opening or budget",group,key,a,b))
    for r,side in ((a,"A"),(b,"B")):
        if (r["solverSha256"]!=sha[side] or not r["rootKey"] or int(r["clean"])!=1
                or int(r["errors"])!=0 or int(r["us"])<=0 or int(r["captureUs"])<0
                or int(r["captureUs"])>int(r["us"]) or int(r["slices"])<1
                or int(r["nodeLimit"])!=5200 or int(r["budgetMs"])!=20000 or int(r["sliceMs"])!=40
                or int(r["resumes"]) not in (0,1) or group=="belt" and int(r["resumes"])
                or int(r["extraBudgetMs"])!=20000*int(r["resumes"])):
            raise ValueError(("Invalid paired measurement",side,r))
    if baseline_numeric:
        check_numeric(a)
        if (a["status"] in INVALID or int(a["startHp"])<=0 or a["startHp"]!=b["startHp"]):
            raise ValueError(("Invalid numeric reference",a))
    elif (a["status"]!="mixed" or a["verified"]!="1" or a["win"] not in ("0","1")
            or int(a["startHp"])<=0 or a["startHp"]!=b["startHp"]
            or int(a["win"]) and (int(a["hp"])<=0 or a["terminalLine"]!="1")
            or int(a["planSteps"])<1 or int(a["nodes"])<0):
        raise ValueError(("Invalid mixed reference",a))
    check_numeric(b)
    delta = (score(b)>score(a))-(score(b)<score(a))
    issue = b["status"] if b["status"] in INVALID else ""
    if int(a["win"]) and not int(b["win"]):
        issue = (issue+"+" if issue else "")+"lostWin"
    elif delta<0:
        issue = "worseRoute"
    row = dict(group=group, **{k:a.get(k,"") for k in KEY}, quality=delta, issue=issue,
               speed="" if issue else int(a["us"])/int(b["us"]), delta=int(b["us"])-int(a["us"]))
    for side,r in (("old_",a),("new_",b)):
        row.update({side+k:r.get(k,"") for k in METRICS+NUMERIC_COUNTERS+NUMERIC_FLAGS})
        if row[side+"kernelSteps"]=="-1":
            row[side+"kernelSteps"]=""
        row[side+"loss"]=int(r["startHp"])-int(r["hp"]) if int(r["win"]) else ""
    return row


def write(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f,fieldnames=rows[0])
        w.writeheader()
        w.writerows(rows)


def inputs(root, protocol, rnd):
    rows = []
    for g in protocol["groups"]:
        name = g["suite"]
        prefix = f"{rnd}-{name}-"
        sides = [read(root / (prefix + v + ".csv")) for v in "AB"]
        if any(len(a) != g["size"] * g["repeats"] for a in sides):
            raise ValueError(f"Incomplete {prefix}")
        if protocol["protocol"] == "trace":
            traces = [(root / (prefix+v+".trace")).read_text(encoding="utf-8-sig").splitlines() for v in "AB"]
            if not traces[0] or traces[0]!=traces[1]:
                raise ValueError(f"Native trace mismatch in {prefix}")
            print(name, len(traces[0]), "equal trace lines")
        for i, (a, b) in enumerate(zip(*sides)):
            row = (numeric_pair(name,a,b,protocol["sha"],protocol.get("numericBaseline",False)) if protocol.get("numeric")
                   else pair(name,a,b,protocol["sha"]["B"],protocol["sha"]["A"]))
            if protocol.get("startHp"):
                if int(a["startHp"]) <= 0 or a["startHp"] != b["startHp"]:
                    raise ValueError(("Different starting HP", a, b))
                row["startHp"] = int(a["startHp"])
                row["numericAI"] = b.get("numericAI", "")
                # Catalog-like fixtures record the unique card IDs actually
                # played in the audited route. The other fixtures leave this blank.
                row["old_cards"] = a.get("cards", "")
                row["new_cards"] = b.get("cards", "")
            if int(a["rep"])!=i//g["size"] or a["variant"]!="opt" or b["variant"]!="opt":
                raise ValueError(("rep or variant",row))
            if name in ("field","midfight") and not a.get("deckKey"):
                raise ValueError(("missing deck",row))
            for tag,x in [("old_",a),("new_",b)]:
                if name!="belt" and ("captureUs" not in x or int(x["resumes"]) not in (0,1)):
                    raise ValueError(("missing timings",row))
                if int(x["win"]) and (int(x["hp"])<=0 or x["terminalLine"]!="1"):
                    raise ValueError(("invalid win",row))
                row.update({tag+k:x.get(k,"") for k in EXTRA})
            rows.append(row)
    if len(set(r["rootKey"] for r in rows)) != len(rows):
        raise ValueError("Duplicate starting state")
    return rows


def merge(copies):
    first = copies[0]
    for r in copies[1:]:
        for k in ["group"] + KEY + [k for k in ("startHp", "numericAI") if k in first]:
            if first[k] != r[k]:
                raise ValueError(("Opening changed across rounds", k,first[k],r[k]))
    row = dict(first)
    for tag in ("old_", "new_"):
        if len({r.get(tag+"cards", "") for r in copies}) > 1:
            raise ValueError(("Played cards changed across rounds", tag, first["rootKey"]))
        for k in METRICS+EXTRA+(NUMERIC_COUNTERS+NUMERIC_FLAGS if "issue" in row else []):
            key=tag+k
            values=[r[key] for r in copies]
            if k in QUALITY or k=="path" or k in NUMERIC_FLAGS:
                if len(set(values))>1:
                    raise ValueError(("Inconsistent route result across runs",key,values,first["rootKey"]))
            elif any(x!="" for x in values):
                if "" in values:
                    raise ValueError(("Timing missing in one round",key,values))
                row[key]=statistics.mean(map(int,values))
    row["speed"]=row["old_us"]/row["new_us"]
    row["delta"]=row["new_us"]-row["old_us"]
    row["fasterEveryRun"]=int(all(x["speed"]>1 for x in copies))
    row["slowerEveryRun"]=int(all(x["speed"]<1 for x in copies))
    return row


def measurements(root):
    protocol=json.loads((root/"protocol.json").read_text(encoding="utf-8-sig"))
    for side,jar in protocol["jars"].items():
        if Path(jar).exists() and hashlib.sha256(Path(jar).read_bytes()).hexdigest().upper()!=protocol["sha"][side]:
            raise ValueError("JAR mismatch: "+side)
    return protocol, [inputs(root,protocol,rnd) for rnd in range(protocol["rounds"])]


def export(output, folders):
    """Validate the source measurements again. Retain both raw timings, even on slowdowns."""
    rows = []
    seen = set()
    hashes = None
    for folder in folders:
        protocol, rounds = measurements(folder)
        if protocol.get("numeric"):
            raise ValueError("Use the numeric protocol's measurements.csv to retain every row and counter")
        if len(rounds) != 2 or not protocol.get("startHp"):
            raise ValueError("Expected two timed rounds with opening HP")
        if hashes is not None and hashes != protocol["sha"]:
            raise ValueError("Different JARs across protocols")
        hashes = protocol["sha"]
        for copies in zip(*rounds):
            row = merge(copies)
            if row["rootKey"] in seen or row["quality"] < 0:
                raise ValueError(("Duplicate opening or regression", row))
            seen.add(row["rootKey"])
            item = {"protocol": protocol["protocol"]}
            for k in "group case seed rootKey startHp".split():
                item[k] = row[k]
            for side in ("old_", "new_"):
                for k in ("win", "hp", "potions", "turn", "path", "paused", "cards"):
                    item[side+k] = row[side+k]
            item.update(numericAI=row["numericAI"], quality=row["quality"])
            for i, sample in enumerate(copies):
                for side in ("old_", "new_"):
                    item[side+"us"+str(i)] = sample[side+"us"]
            rows.append(item)
    write(output, rows)
    print("Exported", len(rows), "distinct starts", hashes)


def metrics(rows):
    """Recompute rates from both measured times. Include every timeout in elapsed time."""
    if not rows or len({r["rootKey"] for r in rows}) != len(rows):
        raise ValueError("Empty or repeated starting state")
    shared = []
    timings = [[], []]
    rounds = [[0, 0], [0, 0]]
    wins = [0, 0]
    better = worse = 0
    faster_both = slower_both = numeric_wins = 0
    improved = dict(win=0, hp=0, potions=0, turn=0)
    for r in rows:
        if not r["rootKey"] or int(r["startHp"]) <= 0:
            raise ValueError("Invalid starting state")
        scores = []
        for i, p in enumerate(("old_", "new_")):
            values = {k: int(r[p+k]) for k in ("win", "hp", "potions", "turn")}
            if values["win"] not in (0, 1) or values["win"] and values["hp"] < 1:
                raise ValueError("Invalid result")
            scores.append(score(values))
            wins[i] += values["win"]
            a, b = int(r[p+"us0"]), int(r[p+"us1"])
            if min(a, b) <= 0:
                raise ValueError("Missing timing")
            timings[i].append((a+b)/2)
            rounds[0][i] += a
            rounds[1][i] += b
        faster_both += all(int(r["new_us"+i]) < int(r["old_us"+i]) for i in "01")
        slower_both += all(int(r["new_us"+i]) > int(r["old_us"+i]) for i in "01")
        numeric_wins += (scores[1][0] == 1 and r.get("numericAI") == "true"
                         and r.get("new_path") in ("tactical", "phase"))
        delta = (scores[1] > scores[0]) - (scores[1] < scores[0])
        if int(r["quality"]) != delta:
            raise ValueError(("Inconsistent score", r["rootKey"]))
        better += delta > 0
        worse += delta < 0
        if delta > 0:
            # Count each improved route once, on the first deciding field.
            for field, a, b in zip(improved, *scores):
                if a != b:
                    improved[field] += 1
                    break
        if scores[0][0] and scores[1][0]:
            shared.append(r)
    total = [sum(t) for t in timings]
    faster = sum(a > b for a, b in zip(*timings))
    for t in timings:
        t.sort()
    def percentile(p):
        return [t[math.ceil(len(t)*p/100)-1] for t in timings]
    return dict(starts=len(rows), wins=wins, better=better, worse=worse, shared=len(shared),
                newlyWon=improved["win"], numericWins=numeric_wins, improved=improved,
                loss=[sum(int(r["startHp"])-int(r[p+"hp"]) for r in shared) for p in ("old_", "new_")],
                potions=[sum(int(r[p+"potions"]) for r in shared) for p in ("old_", "new_")],
                totalUs=total, p50Us=percentile(50), p95Us=percentile(95),
                speed=round(total[0]/total[1], 5), faster=faster, roundUs=rounds,
                fasterBoth=faster_both, slowerBoth=slower_both)


def breakdown(rows):
    report = {key: metrics([r for r in rows if r["protocol"] == key])
              for key in dict.fromkeys(r["protocol"] for r in rows)}
    if "standard" in report and "fresh" in report:
        report["standardAndFresh"] = metrics([r for r in rows if r["protocol"] in ("standard", "fresh")])
    report["overall"] = metrics(rows)
    paths = {}
    for r in rows:
        paths.setdefault(r["old_path"] + " -> " + r["new_path"], []).append(r)
    report["byPath"] = {k: metrics(v) for k, v in paths.items()}
    return report


def numeric_records(root, protocol, rounds):
    """Keep every distinct measurement, including rejected comparisons.
    A budget-based run can change the route on a later repetition. Check
    each run individually before considering any averages or speedups.
    """
    records = []
    for rnd, data in enumerate(rounds):
        for row in data:
            records.append(dict(protocol=protocol["protocol"], round=rnd, **row))
    write(root/"measurements.csv", records)
    for series in zip(*rounds):
        if any(any(row[k] != series[0][k] for k in ["group","startHp"]+KEY) for row in series):
            raise ValueError(("Opening changed across rounds",series[0]["rootKey"]))
    failed = [r for r in records if r["issue"]]
    if failed:
        write(root/"regressions.csv",failed)
    print("Recorded",len(records),"runs per engine;",len(rounds[0]),"distinct starts")
    print("New numeric results",dict(Counter(r["new_status"] for r in records)))
    print("Rejected comparisons",dict(Counter(r["issue"] for r in failed)))
    totals = {}
    for side in ("old_", "new_"):
        common = [r for r in records if int(r["old_win"]) and int(r["new_win"])]
        report = dict(wins=sum(int(r[side+"win"]) for r in records), shared=len(common),
                      loss=sum(r[side+"loss"] for r in common),
                      potions=sum(int(r[side+"potions"]) for r in common))
        for key in ("nodes","proposals","rounds","kernelSteps","inspectUs","planUs","replayUs","captureUs","us"):
            values = [int(r[side+key]) for r in records if r[side+key]!=""]
            # Mixed short finishes did not publish planner timings. Missing
            # measurements are never silently backfilled as zero.
            report[key] = dict(sum=sum(values) if values else None, recorded=len(values))
        totals[side]=report
        print(side,report)
    details = dict(sha=protocol["sha"], starts=len(rounds[0]), rounds=len(rounds),
                   observationsPerEngine=len(records), byStatus=dict(Counter(r["new_status"] for r in records)),
                   failures=dict(Counter(r["issue"] for r in failed)), totals=totals)
    (root/"numeric-summary.json").write_text(json.dumps(details,indent=2)+"\n",encoding="utf-8")
    if failed:
        raise ValueError(("Numeric quality or coverage regression",len(failed),failed[0]))
    return totals


def run(root):
    protocol, rounds = measurements(root)
    print("A",protocol["sha"]["A"],"B",protocol["sha"]["B"])
    regressions=[]
    for rnd, data in enumerate(rounds):
        write(root/f"{rnd}-pairs.csv",data)
        regressions.extend(r for r in data if r["quality"]<0)
        print("round",rnd,sum(int(r["old_us"]) for r in data),sum(int(r["new_us"]) for r in data))
    if protocol.get("numeric"):
        numeric_records(root, protocol, rounds)
    if regressions:
        write(root/"regressions.csv",regressions)
        raise ValueError(("Quality regression",len(regressions),regressions[0]))
    rows = [merge(list(series)) for series in zip(*rounds)]
    write(root/"pairs.csv",rows)
    if protocol.get("numeric"):
        # The legacy summary treats absent telemetry as zero and cannot
        # distinguish incomplete work from a proof. Keep those separate.
        def report(label, part):
            old=sum(r["old_us"] for r in part)
            new=sum(r["new_us"] for r in part)
            print(label,len(part),"starts, mean total us",old,new,"ratio",round(old/new,5),
                  "wins",*(sum(int(r[side+"win"]) for r in part) for side in ("old_","new_")))
        report("overall",rows)
        for g in protocol["groups"]:
            report(g["suite"],[r for r in rows if r["group"]==g["suite"]])
        return
    summarize("overall",rows)
    if protocol.get("startHp"):
        common = [r for r in rows if int(r["old_win"]) and int(r["new_win"])]
        print("shared wins", len(common), "total HP lost",
              *(sum(r["startHp"] - int(r[tag+"hp"]) for r in common) for tag in ("old_", "new_")))
    print("always faster/slower",sum(r["fasterEveryRun"] for r in rows),sum(r["slowerEveryRun"] for r in rows))
    for g in protocol["groups"]:
        summarize(g["suite"],[r for r in rows if r["group"]==g["suite"]])
    for resumed in (False,True):
        part=[r for r in rows if bool(r["old_resumes"] or r["new_resumes"])==resumed]
        if part:
            summarize("resumed" if resumed else "first result",part)
    for path in sorted(set(r["old_path"] for r in rows)):
        summarize("path "+path,[r for r in rows if r["old_path"]==path])


if __name__=="__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folders", nargs="+", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--export", type=Path, help="compact CSV for two-round protocols")
    mode.add_argument("--summary", action="store_true", help="recalculate the metrics from a compact CSV")
    mode.add_argument("--numeric-belt", action="store_true", help="check candidate belt log and CSV")
    args = parser.parse_args()
    if args.numeric_belt:
        if len(args.folders)!=2:
            parser.error("--numeric-belt expects a harness directory and its CSV")
        numeric_belt(*args.folders)
    elif args.export:
        export(args.export, args.folders)
    elif args.summary:
        if len(args.folders) != 1:
            parser.error("--summary expects one exported CSV")
        print(json.dumps(breakdown(read(args.folders[0])), indent=2))
    elif len(args.folders) == 1:
        run(args.folders[0])
    else:
        parser.error("Use --export with multiple inputs")
