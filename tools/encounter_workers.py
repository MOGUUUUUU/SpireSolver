"""Schedule the fixed battles in a bounded pool of isolated game JVMs."""
import csv
import json
import os
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import subprocess
import sys
import time

if __package__:
    from .guard_baselines import GROUPS, stability_cases
    from .guard_load import LoadGate
    from . import guard_baselines
else:
    from guard_baselines import GROUPS, stability_cases
    from guard_load import LoadGate
    import guard_baselines

LONG = "slavers-regen"


def merge(names, batches):
    order = {name: i for i, name in enumerate(names)}
    rows = {}
    for batch in batches:
        previous = -1
        for row in batch:
            name = row["case"]
            if name in rows or order.get(name, -1) <= previous:
                raise ValueError(f"Unknown, duplicate or unordered battle: {name}")
            previous = order[name]
            rows[name] = row
    if not names or len(order) != len(names) or rows.keys() != order.keys():
        raise ValueError(f"Incomplete or duplicate battle set: {order.keys() - rows.keys()}")
    return [rows[name] for name in names]


def write(path, rows):
    with path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def check_claims(queue, shared, batches):
    assigned = {f"worker-{i}": [] for i in range(len(batches))}
    for i, name in enumerate(shared, 1):
        owner = (queue / str(i)).read_text(encoding="utf-8").strip()
        if owner not in assigned:
            raise ValueError(f"Unknown worker for {name}: {owner}")
        assigned[owner].append(name)
    for label, rows in zip(assigned, batches):
        if assigned[label] != [row["case"] for row in rows]:
            raise ValueError(f"{label} returned different battles")


def run(work):
    settings = json.loads((work / "workers.json").read_text(encoding="utf-8-sig"))
    only, count = settings["only"], settings["workers"]
    local = settings.get("local", False)
    encounters = settings["args"][-1] == "encounter-guards"
    args = [arg for arg in settings["args"][:-1] if not arg.startswith(("-Duser.home=", "-Djava.io.tmpdir=", "-Dsts1bench.only="))]
    if only:
        args.insert(0, f"-Dsts1bench.only={only}")
    if encounters:
        header, *lines = (work / "encounter-guards.tsv").read_text(encoding="utf-8").splitlines()
        fixtures = {line.split("\t")[0]: line for line in lines}
        if not lines or len(fixtures) != len(lines) or only and only not in fixtures:
            raise ValueError("Missing or duplicate encounter names")
        names = [only] if only else list(fixtures)
        # Separate late improvements from bulk traffic before starting any
        # searches. No prior results, and no retries based on the score.
        sensitive = stability_cases()
        shared = [name for name in names if name not in sensitive]
        quiet = [name for name in names if name in sensitive]
        # Reward cases require two independent solves. Run them first so
        # that a late double grant cannot keep the entire batch waiting.
        kind = header.split("\t").index("kind")
        shared.sort(key=lambda name: fixtures[name].split("\t")[kind] != "reward")
        queue = work / "claims"
        queue.mkdir()

    limits = guard_baselines.work_limits() if settings.get("fixedWork") else {}
    gate = LoadGate(count)
    time.sleep(2)  # Measure existing load before admitting the first JVMs.

    def worker(label, mode, cases=(), options=()):
        root = work / label
        home, temp = root / "home", root / "tmp"
        home.mkdir(parents=True)
        temp.mkdir()
        if cases:
            manifest = [header, *(fixtures[name] for name in cases)]
            (root / "encounter-guards.tsv").write_text("\n".join(manifest) + "\n", encoding="utf-8")
        env = dict(os.environ, USERPROFILE=str(home), LOCALAPPDATA=str(home),
                   APPDATA=str(home), TEMP=str(temp), TMP=str(temp))
        # Avoid a machine-sized GC and compiler pool per single-threaded solve.
        quiet_launch = label.startswith("isolated-")
        threads = [] if quiet_launch else ["-XX:ParallelGCThreads=2", "-XX:CICompilerCount=2"]
        if limits:
            selected = cases or [n for g, n in guard_baselines.load(guard_baselines.BASELINES) if g == mode]
            options = [*options, *(f"-Dsts1bench.limit.{n}={limits[n]}" for n in selected)]
        command = [settings["java"], *threads,
                   f"-Duser.home={home}", f"-Djava.io.tmpdir={temp}", *options, *args, mode]
        with gate.admit(root, quiet=quiet_launch), (root / "stdout.log").open("wb") as out, (root / "stderr.log").open("wb") as err:
            start = time.monotonic()
            with subprocess.Popen(command, cwd=root, env=env, stdout=out, stderr=err,
                                  creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0)) as child:
                try:
                    code = gate.run(child, settings["timeout"])
                finally:
                    if child.poll() is None:
                        child.kill()
        log = home / "sts1-battle-solver" / "solver.log"
        if code or "HARNESS complete" not in log.read_text(encoding="utf-8"):
            raise RuntimeError(f"{label} failed, see {root / 'stderr.log'} and {log}")
        with (root / (mode + ".csv")).open(encoding="utf-8", newline="") as f:
            rows = list(csv.DictReader(f))
        print(f"{label} verified {len(rows)} battles in {time.monotonic()-start:.1f}s", flush=True)
        return rows

    def encounter_worker(i):
        if (queue / str(len(shared))).exists():
            return []  # A slot freed up after the final assignment.
        return worker(f"worker-{i}", "encounter-guards", shared, [f"-Dsts1bench.queue={queue}"])

    def isolated(name):
        rows = worker("isolated-" + name, "encounter-guards", [name])
        if [row["case"] for row in rows] != [name]:
            raise ValueError(f"Wrong isolated result for {name}")
        return rows

    def local_worker(long_case):
        option = f"-Dsts1bench.only={LONG}" if long_case else "-Dsts1bench.separateLong=true"
        return worker("local-long" if long_case else "local-rest", "local-guards", options=[option])

    if settings.get("resumeGuards"):
        if only or not local or not encounters:
            raise ValueError("Resume requires both complete groups")
        if __package__:
            from . import guard_checkpoints
        else:
            import guard_checkpoints
        batches = guard_checkpoints.resume(work, settings, shared, quiet, worker, merge, write)
    else:
        with ThreadPoolExecutor(max_workers=count) as pool:
            # Local jobs get the first slots. As each one exits, its slot
            # becomes available to a fresh encounter JVM with a private home.
            if local:
                long_job = pool.submit(local_worker, True)
                rest_job = pool.submit(local_worker, False)
            if encounters:
                jobs = [pool.submit(encounter_worker, i) for i in range(min(count, len(shared)))]
            if local:
                rest, long_rows = rest_job.result(), long_job.result()
                if len(rest) != GROUPS["local-guards"] - 1 or [r["case"] for r in long_rows] != [LONG]:
                    raise ValueError("Incomplete local workers")
                # Preserve the historical report order, including the long witness.
                index = [r["case"] for r in rest].index("slavers") + 1
                write(work / "local-guards.csv", rest[:index] + long_rows + rest[index:])
            if not encounters:
                return
            batches = [job.result() for job in jobs]
        check_claims(queue, shared, batches)
        # Late wins can fall outside the original time limit even with only
        # two JVMs competing. Run each once, with the same unmodified grant.
        batches.extend(isolated(name) for name in quiet)
    by_name = {row["case"]: row for row in merge(shared + quiet, batches)}
    rows = [by_name[name] for name in names]
    if not only:
        total = sum(int(row["deckSize"]) for row in rows)
        for field, weight in zip(("attacks", "skills", "powers", "common", "uncommon", "rare"), (9, 9, 2, 9, 9, 2)):
            actual = sum(int(row[field]) for row in rows)
            if actual * 20 != total * weight:
                raise ValueError(f"Wrong aggregate {field} quota, got {actual} of {total}")
    write(work / "encounter-guards.csv", rows)


if __name__ == "__main__":
    run(Path(sys.argv[1]).resolve())
