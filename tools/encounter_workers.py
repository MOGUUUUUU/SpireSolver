"""Run fixed battles concurrently in independent headless game JVMs."""
import csv
import json
import os
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import subprocess
import sys


def run(work):
    settings = json.loads((work / "workers.json").read_text(encoding="utf-8-sig"))
    header, *lines = (work / "encounter-guards.tsv").read_text(encoding="utf-8").splitlines()
    only = settings["only"]
    if only:
        lines = [line for line in lines if line.split("\t")[0] == only]
    names = [line.split("\t")[0] for line in lines]
    if not names or len(names) != len(set(names)):
        raise ValueError("Missing or duplicate encounter names")
    count = min(settings["workers"], len(lines))

    def worker(i):
        root = work / f"worker-{i}"
        home, temp = root / "home", root / "tmp"
        home.mkdir(parents=True)
        temp.mkdir()
        subset = lines[i::count]
        (root / "encounter-guards.tsv").write_text("\n".join([header, *subset]) + "\n", encoding="utf-8")
        env = dict(os.environ, USERPROFILE=str(home), LOCALAPPDATA=str(home),
                   APPDATA=str(home), TEMP=str(temp), TMP=str(temp))
        args = [arg for arg in settings["args"] if not arg.startswith(("-Duser.home=", "-Djava.io.tmpdir="))]
        with (root / "stdout.log").open("wb") as out, (root / "stderr.log").open("wb") as err:
            result = subprocess.run([settings["java"], f"-Duser.home={home}", f"-Djava.io.tmpdir={temp}", *args],
                                    cwd=root, env=env, stdout=out, stderr=err, timeout=settings["timeout"],
                                    creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        log = home / "sts1-battle-solver" / "solver.log"
        if result.returncode or "HARNESS complete" not in log.read_text(encoding="utf-8"):
            raise RuntimeError(f"Encounter worker failed, see {root / 'stderr.log'} and {log}")
        with (root / "encounter-guards.csv").open(encoding="utf-8", newline="") as f:
            rows = list(csv.DictReader(f))
        if [row["case"] for row in rows] != names[i::count]:
            raise ValueError(f"Worker {i} returned different battles")
        print(f"Worker {i} verified {len(rows)} battles", flush=True)
        return rows

    with ThreadPoolExecutor(max_workers=count) as pool:
        results = {r["case"]: r for batch in pool.map(worker, range(count)) for r in batch}
    if not only:
        total = sum(int(row["deckSize"]) for row in results.values())
        for field, weight in zip(("attacks", "skills", "powers", "common", "uncommon", "rare"), (9, 9, 2, 9, 9, 2)):
            actual = sum(int(row[field]) for row in results.values())
            if actual * 20 != total * weight:
                raise ValueError(f"Wrong aggregate {field} quota, got {actual} of {total}")
    with (work / "encounter-guards.csv").open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, list(results[names[0]]))
        writer.writeheader()
        writer.writerows(results[name] for name in names)


if __name__ == "__main__":
    run(Path(sys.argv[1]).resolve())
