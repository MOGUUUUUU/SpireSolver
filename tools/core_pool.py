"""Pool exactly two opposite-order measurements of the same verified starts."""
from core_compare import read, summarize, Path, csv, json, sys
from collections import Counter


def combine(first, second, *extra):
    left, right = (read(p/"pairs.csv") for p in (first, second))
    if len(left) != 570 or len(right) != len(left):
        raise ValueError("Expected 570 paired starts in both rounds")
    if extra:
        if len(extra)!=2:
            raise ValueError("Expected two additional holdout batches")
        for batch, path in zip((left,right),extra):
            more = read(path/"pairs.csv")
            if len(more)!=10 or any(r["group"]!="holdout" for r in more):
                raise ValueError(path)
            batch.extend(more)
    pooled = []
    for a, b in zip(left, right):
        r = dict(a)
        for key in a:
            if key.endswith("us") or key.endswith("Us"):
                r[key] = (int(a[key] or 0) + int(b[key] or 0)) / 2 if a[key] or b[key] else ""
            elif key not in ("speed","delta") and a[key] != b[key]:
                raise ValueError((key, a[key], b[key],a["case"],a["seed"]))
        r["speed"] = r["old_us"] / r["new_us"]
        r["delta"] = r["new_us"] - r["old_us"]
        r["quality"] = int(r["quality"])
        r["bothFaster"] = int(float(a["speed"]) > 1 and float(b["speed"]) > 1)
        r["bothSlower"] = int(float(a["speed"]) < 1 and float(b["speed"]) < 1)
        pooled.append(r)
    with (first/("combined.csv" if extra else "pooled.csv")).open("w", encoding="utf-8-sig", newline="") as f:
        w=csv.DictWriter(f, fieldnames=pooled[0])
        w.writeheader()
        w.writerows(pooled)
    for g in ("field","midfight","catalog","complex","belt","holdout","all","fast","resumed"):
        part = [r for r in pooled if r["group"]==g or g=="all" or
                g=="fast" and not int(r["old_resumes"] or 0) or g=="resumed" and int(r["old_resumes"] or 0)]
        if not part: continue
        summarize(g,part)
        print("both faster/slower",sum(r["bothFaster"] for r in part),sum(r["bothSlower"] for r in part))
    print("increases",Counter(r["case"] for r in pooled if int(r["new_proposals"] or 0) > int(r["old_proposals"] or 0)))
    if (first/"history.json").exists():
        h=json.loads((first/"history.json").read_text(encoding="utf-8-sig"))
        print("v030 subset",h["overall"]["baseUs"],sum(r["old_us"] for r in pooled[:34]),sum(r["new_us"] for r in pooled[:34]))


if __name__=="__main__":
    combine(*map(Path, sys.argv[1:]))



