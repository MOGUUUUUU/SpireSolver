"""Verify every native measurement before averaging opposite-order JVM runs."""
import csv
import hashlib
import json
import statistics
import sys
from pathlib import Path
if __package__:
    from .core_compare import KEY, METRICS, pair, read, summarize
else:
    from core_compare import KEY, METRICS, pair, read, summarize

EXTRA = "transfers cut parkedCut certificates rebuilds fallbacks rounds samples attempts rejected maxSliceUs slices extraBudgetMs".split()
QUALITY = "win hp potions turn paused".split()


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
            row = pair(name,a,b,protocol["sha"]["B"],protocol["sha"]["A"])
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
        for k in ["group"]+KEY:
            if first[k] != r[k]:
                raise ValueError(("Opening changed across rounds", k,first[k],r[k]))
    row = dict(first)
    for tag in ("old_", "new_"):
        for k in METRICS+EXTRA:
            key=tag+k
            values=[r[key] for r in copies]
            if k in QUALITY or k=="path":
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


def run(root):
    protocol=json.loads((root/"protocol.json").read_text(encoding="utf-8-sig"))
    for side,jar in protocol["jars"].items():
        if Path(jar).exists() and hashlib.sha256(Path(jar).read_bytes()).hexdigest().upper()!=protocol["sha"][side]:
            raise ValueError("JAR mismatch: "+side)
    print("A",protocol["sha"]["A"],"B",protocol["sha"]["B"])
    rounds=[]
    regressions=[]
    for rnd in range(protocol["rounds"]):
        data=inputs(root,protocol,rnd)
        write(root/f"{rnd}-pairs.csv",data)
        rounds.append(data)
        regressions.extend(r for r in data if r["quality"]<0)
        print("round",rnd,sum(int(r["old_us"]) for r in data),sum(int(r["new_us"]) for r in data))
    if regressions:
        write(root/"regressions.csv",regressions)
        raise ValueError(("Quality regression",len(regressions),regressions[0]))
    rows = [merge(list(series)) for series in zip(*rounds)]
    write(root/"pairs.csv",rows)
    summarize("overall",rows)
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
    run(Path(sys.argv[1]))
