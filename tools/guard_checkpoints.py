"""Content-addressed checkpoints for completed, isolated guard batches."""
import hashlib
import json
import os
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import tempfile

if __package__:
    from . import guard_baselines as guards
else:
    import guard_baselines as guards


def fingerprint(work, settings):
    root = Path(__file__).resolve().parents[1]
    h = hashlib.sha256()
    args = [s.replace(str(work), "<work>") for s in settings["args"]]
    h.update(json.dumps([settings["java"], args, settings.get("fixedWork")]).encode())
    cp = settings["args"][settings["args"].index("-cp") + 1].split(os.pathsep)
    if Path(cp[0]) != work or Path(cp[1]) != work / "solver.jar":
        raise ValueError("Unexpected guard classpath")
    files = [Path(settings["java"]), *map(Path, cp[1:]), work / "encounter-guards.tsv",
             root / "bench.ps1", root / "verify.ps1", guards.BASELINES, guards.ENCOUNTERS,
             root / "tests/guard-work.tsv", root / "tests/guard-stability.tsv",
             *sorted((root / "tools").glob("*.py")), *sorted(work.rglob("*.class"))]
    for path in files:
        h.update(path.as_posix().replace(work.as_posix(), "<work>").encode())
        with path.open("rb") as f:
            d = hashlib.sha256()
            for block in iter(lambda: f.read(1048576), b""):
                d.update(block)
            h.update(d.digest())
    return h.hexdigest()


def checkpoint(folder, group, cases, solve):
    # Keep the first completed outcome, even if it regressed. The normal
    # full-group checks must still fail on that outcome after a restart.
    key = hashlib.sha256(json.dumps([folder.name, group, cases]).encode()).hexdigest()
    path = folder / (key + ".json")
    reused = path.exists()
    if not reused:
        rows = solve()
        if [r["case"] for r in rows] != cases or any(r["verified"] != "1" for r in rows):
            raise ValueError("Incomplete guard checkpoint")
        raw = json.dumps(rows, ensure_ascii=False).encode()
        with tempfile.NamedTemporaryFile(dir=folder, delete=False) as f:
            tmp = Path(f.name)
            f.write(hashlib.sha256(key.encode() + raw).hexdigest().encode() + b"\n" + raw)
        try:
            if os.name == "nt":
                os.rename(tmp, path)  # Atomic, refuses an existing target on Windows.
            else:
                os.link(tmp, path)
        except FileExistsError:
            raise RuntimeError("Concurrent checkpoint writer")
        finally:
            tmp.unlink(missing_ok=True)
    else:
        print("Resuming", group, *cases, flush=True)
    digest, raw = path.read_bytes().split(b"\n", 1)
    if digest.decode() != hashlib.sha256(key.encode() + raw).hexdigest():
        raise ValueError("Corrupt guard checkpoint")
    rows = json.loads(raw)
    if [r["case"] for r in rows] != cases:
        raise ValueError("Wrong checkpoint cases")
    return [dict(row, checkpoint="reused" if reused else "fresh") for row in rows]


def resume(work, settings, shared, quiet, worker, merge, write):
    stamp = fingerprint(work, settings)
    folder = work.parent / "guard-cache" / stamp
    folder.mkdir(parents=True, exist_ok=True)
    local = [name for group, name in guards.load(guards.BASELINES) if group == "local-guards"]
    rest = [name for name in local if name != "slavers-regen"]
    jobs = [("local-guards", ["slavers-regen"])]
    for group, names in [("local-guards", rest), ("encounter-guards", shared)]:
        jobs.extend((group, names[i:i+6]) for i in range(0, len(names), 6))
    costs = guards.work_limits()
    jobs.sort(key=lambda job: sum(costs[n] for n in job[1]), reverse=True)

    def run(job):
        group, batch = job

        def solve():
            if group == "local-guards":
                rows = worker("local-" + batch[0], group, (), ["-Dsts1bench.batch=" + ",".join(batch)])
                # The original Java fixture order differs from the baseline CSV.
                return sorted(rows, key=lambda row: batch.index(row["case"]))
            label = ("isolated-" if batch[0] in quiet else "batch-") + batch[0]
            return worker(label, group, batch)

        return checkpoint(folder, group, batch, solve)

    with ThreadPoolExecutor(max_workers=settings["workers"]) as pool:
        results = list(pool.map(run, jobs))
    local_rows = [rows for (group, _), rows in zip(jobs, results) if group == "local-guards"]
    batches = [rows for (group, _), rows in zip(jobs, results) if group == "encounter-guards"]
    batches.extend(run(("encounter-guards", [n])) for n in quiet)
    if fingerprint(work, settings) != stamp:
        raise ValueError("Guard inputs changed during run")
    write(work / "local-guards.csv", merge(local, local_rows))
    return batches
