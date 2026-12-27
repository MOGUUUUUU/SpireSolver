"""Compare frozen native runs. Times are in microseconds, higher speed ratios are better."""
import csv
import hashlib
import json
import math
import sys
from pathlib import Path

BASE = "EC49B07FCDE7CB31447F63B13EB9E83ED5E1259ACB39083ECFB5CC412A389CE0"
KEY = "case rep seed suite rootKey deckKey budgetMs nodeLimit sliceMs opening spine baseline".split()
METRICS = "win hp potions turn path paused nodes resumes firstPauseUs captureUs inspectUs planUs replayUs forkUs applyUs digestUs proposals us".split()


def read(path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def score(r):
    return (1, int(r["hp"]), -int(r["potions"]), -int(r["turn"])) if int(r["win"]) else (0,)


def pair(group, a, b, sha, baseline=BASE):
    for k in KEY:
        if str(a.get(k, "")) != str(b.get(k, "")):
            raise ValueError((group, k, a, b))
    for r, digest in [(a, baseline), (b, sha)]:
        if not (r["solverSha256"] == digest and int(r["verified"]) == int(r["clean"]) == 1
                and int(r["errors"]) == 0 and int(r["us"]) > 0 and r["rootKey"]
                and int(r["nodeLimit"]) == 5200 and int(r["budgetMs"]) == 20000
                and int(r["sliceMs"]) == 40 and int(r.get("extraBudgetMs", 0)) == 20000 * int(r.get("resumes", 0))):
            raise ValueError(r)
    return dict(group=group, **{k: a.get(k, "") for k in KEY},
                **{p + k: r.get(k, "") for p, r in [("old_", a), ("new_", b)] for k in METRICS},
                speed=int(a["us"]) / int(b["us"]), delta=int(b["us"]) - int(a["us"]),
                quality=(score(b) > score(a)) - (score(b) < score(a)))


def summarize(label, rows):
    def total(k):
        return sum(float(r[k] or 0) for r in rows)
    def pct(key):
        x = sorted(float(r[key]) for r in rows)
        return [round(x[math.ceil(len(x)*p/100)-1], 4) for p in (1, 5, 50, 95, 99)]
    def worst(key):
        r = max(rows, key=key)
        return [r[k] for k in ("group", "case", "seed", "old_us", "new_us")]
    print(label, len(rows), "wins", total("old_win"), total("new_win"),
          "better/worse", sum(r["quality"] > 0 for r in rows), sum(r["quality"] < 0 for r in rows),
          "resumes", total("old_resumes"), total("new_resumes"))
    print("us", total("old_us"), total("new_us"), "speed", round(total("old_us")/total("new_us"), 5),
          "faster", sum(r["speed"] > 1 for r in rows), "100x", sum(r["speed"] >= 100 for r in rows))
    print("p1/5/50/95/99 speed, oldUs, newUs", pct("speed"), pct("old_us"), pct("new_us"))
    print("worst ratio", worst(lambda r:-r["speed"]), "worst delta", worst(lambda r:r["delta"]))
    counts = [float(r["new_proposals"] or 0)-float(r["old_proposals"] or 0) for r in rows]
    print("proposals -/=/+", sum(x<0 for x in counts), counts.count(0), sum(x>0 for x in counts))
    print("totals", {k:[total(p+k) for p in ("old_", "new_")] for k in METRICS[6:-1]})


def main(folder, jar, quality=False, holdout=False):
    sha = hashlib.sha256(jar.read_bytes()).hexdigest().upper()
    print("candidate", sha)
    pairs = []
    groups = dict(field=170, midfight=170, catalog=100, complex=50, belt=80)
    if holdout:
        groups = dict(holdout=10)
    for group, count in groups.items():
        if quality:
            if group == "belt":
                continue
            name = ("varied-" if group in ("field","midfight") else "") + group + ".csv"
            a, b = read(Path("build/math14/scope/M") / name), read(folder / "quality" / name)
        else:
            a, b = [read(folder / f"{group}-{v}.csv") for v in ("M","C")]
        if len(a) != count or len(b) != count:
            raise ValueError(group)
        rows = [pair(group, x, y, sha) for x,y in zip(a,b)]
        pairs.extend(rows)
        if not quality:
            summarize(group, rows)
    if len(set(r["rootKey"] for r in pairs)) != len(pairs):
        raise ValueError("Repeated opening")
    with (folder / ("quality.csv" if quality else "pairs.csv")).open("w",encoding="utf-8-sig",newline="") as f:
        writer = csv.DictWriter(f,fieldnames=pairs[0])
        writer.writeheader()
        writer.writerows(pairs)
    if not quality:
        summarize("all", pairs)
        for flag in [False,True]:
            part = [r for r in pairs if bool(int(r["old_resumes"] or 0) or int(r["new_resumes"] or 0)) == flag]
            if part:
                summarize("resumed" if flag else "without resumes",part)
        if (folder/"history.json").exists():
            history = json.loads((folder/"history.json").read_text(encoding="utf-8-sig"))
            if not history["passed"] or history["solverSha256"] != BASE or len(history["records"]) != 34:
                raise ValueError("Invalid history")
            hist = []
            for rec,b in zip(history["records"],read(folder/"field-C.csv")):
                a = dict(rec["base"],case=rec["case"],rep=rec["rep"],solverSha256=BASE)
                hist.append(pair("history",a,b,sha))
            summarize("historical v030",hist)
    else:
        print("quality",len(pairs),"wins",sum(int(r["new_win"]) for r in pairs),
              "improved",sum(r["quality"]>0 for r in pairs))
    bad = [r for r in pairs if r["quality"] < 0]
    if bad:
        raise ValueError(bad[:3])


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]), "--quality" in sys.argv, "--holdout" in sys.argv)

