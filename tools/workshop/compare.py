"""Compare the local JARs and both modes in separate offline JVMs. Requires the Steam game and workshop files."""
import argparse
import csv
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def run(args):
    workshop = args.steam / "workshop/content/646570"
    libraries = [args.steam / "common/SlayTheSpire/desktop-1.0.jar",
                 workshop / "1605060445/ModTheSpire.jar", workshop / "1605833019/BaseMod.jar"]
    jars = {"spire": args.jar.resolve(), "compat": args.jar.resolve(), "before": args.before.resolve(), "engine": workshop / "3839053516/sts1-engine-solver.jar",
            "v2": workshop / "3850560272/sts1-engine-solver.jar"}
    if args.previous:
        jars["prior"] = args.previous.resolve()
    dest = args.output.resolve()
    dest.mkdir(parents=True, exist_ok=False)
    with tempfile.TemporaryDirectory(dir=dest) as work:
        work = Path(work)
        for name, jar in jars.items():
            if name == "compat":
                jars[name] = jars["spire"]
                continue
            if args.only and name not in args.only and name != "spire":
                continue
            shutil.copyfile(jar, work / (name + ".jar"))
            jars[name] = work / (name + ".jar")
        names = args.only or list(jars)
        hashes = {name: digest(jars[name]) for name in names}
        if "before" in names and hashes["before"] != "47e00e6cdf29f14183c08b816f7cf955199c2401ff3d867a32a07769b153873a":
            raise ValueError("Expected the archived ad105a4 baseline")
        if "prior" in names and hashes["prior"] != "c72a8282f67b8bb20a600734112ee4c6343eb7342d6c2cc3fc8677ebfa239400":
            raise ValueError("Expected the frozen pre-optimization dual-engine build")
        print(hashes, flush=True)
        classes = work / "classes"
        classes.mkdir()

        def classpath(name):
            return os.pathsep.join(map(str, (classes, jars[name], *libraries)))

        # Compile the existing game initializer once. No SpireSolver classes are
        # on another solver's runtime class path.
        subprocess.run(["javac", "-encoding", "UTF-8", "-proc:none", "-source", "8", "-target", "8",
                        "-cp", classpath("spire"), "-d", classes, ROOT / "tools/bench/BenchBoot.java",
                        HERE / "WorkshopBench.java"], check=True)
        results, roots = [], {}
        for budget in args.budgets:
            for block in range(args.blocks):
                offset = block % len(names)
                order = names[offset:] + names[:offset]
                if budget == 5000:
                    order.reverse()
                for name in order:
                    tag = f"{budget}-{block}-{name}"
                    # The previous dual-mode build supports the same AUTO
                    # routing assertions as the current one.
                    mode = "spire" if name == "prior" else name
                    print(tag, flush=True)
                    home = work / tag
                    (home / "temp").mkdir(parents=True)
                    with (dest / (tag + ".log")).open("wb") as log:
                        subprocess.run(["java", "-Xms384m", "-Xmx2048m", "-Dfile.encoding=UTF-8",
                                        "-Djava.awt.headless=true", f"-Duser.home={home}",
                                        f"-Djava.io.tmpdir={home / 'temp'}", f"-Dblock={block}",
                                        f"-Dsolver={mode}", f"-Dbudget={budget}", "-cp", classpath(name), "WorkshopBench"],
                                       cwd=home, stdout=log, stderr=subprocess.STDOUT,
                                       timeout=180, check=True)
                    path = dest / (tag + ".csv")
                    shutil.copyfile(home / "cases.csv", path)
                    with path.open(encoding="utf-8") as f:
                        rows = list(csv.DictReader(f))
                    if len(rows) != 18 or len({r["scenario"] for r in rows[2:]}) != 16:
                        raise ValueError(f"Incomplete block {tag}")
                    for row in rows[2:]:  # discard both warm-ups
                        key = row["scenario"], row["seed"]
                        if roots.setdefault(key, row["root"]) != row["root"]:
                            raise ValueError(f"Different openings at {key}")
                        if int(row["budgetMs"]) != budget or digest(jars[name]) != hashes[name]:
                            raise ValueError(f"Changed budget or JAR {tag}")
                        results.append(dict(solver=name, sha256=hashes[name], **row))
        if len(roots) != 16 * args.blocks:
            raise ValueError("Missing battles")
        with (dest / "results.csv").open("w", encoding="utf-8", newline="") as f:
            writer = csv.DictWriter(f, fieldnames=results[0], lineterminator="\n")
            writer.writeheader()
            writer.writerows(results)


def repeat_numeric(args):
    # Fresh process pairs in both orders. Keep these results out of the five-column comparison.
    dest = args.output.resolve()
    dest.mkdir(parents=True, exist_ok=False)
    rows = []
    base = "prior" if args.previous else "before"
    for index in range(4):
        test = argparse.Namespace(**vars(args))
        test.output = dest / f"pair-{index+1}"
        test.only = [base, "spire"] if index in (0, 3) else ["spire", base]
        test.budgets = [1000]
        test.blocks = 3
        run(test)
        with (test.output / "results.csv").open(encoding="utf-8", newline="") as f:
            rows.extend(dict(repeat=index+1, **r) for r in csv.DictReader(f))
    filename = "numeric-vs-prior.csv" if args.previous else "numeric-repeats.csv"
    with (dest / filename).open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=rows[0], lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path, help="New report directory")
    parser.add_argument("--jar", type=Path, default=ROOT / "dist/SpireSolver.jar")
    parser.add_argument("--before", type=Path, default=ROOT / "build/dual/SpireSolver-ad105a4.jar")
    parser.add_argument("--only", nargs="+", choices=["spire", "before", "compat", "engine", "v2"])
    parser.add_argument("--steam", type=Path, default=Path(r"C:\Program Files (x86)\Steam\steamapps"))
    parser.add_argument("--budgets", type=int, nargs="+", default=[1000, 5000])
    parser.add_argument("--blocks", type=int, choices=range(1, 4), default=3)
    parser.add_argument("--previous", type=Path, help="Pair AUTO with the pre-optimization dual-mode JAR")
    parser.add_argument("--repeat-numeric", action="store_true",
                        help="Four order-balanced AUTO / previous (default 1.0.0) pairs at 1 second, all 48 starts")
    options = parser.parse_args()
    if options.previous and not options.repeat_numeric:
        parser.error("--previous requires --repeat-numeric")
    if options.repeat_numeric:
        if options.only or options.blocks != 3 or options.budgets != [1000, 5000]:
            parser.error("--repeat-numeric sets its own modes, blocks and budget")
        repeat_numeric(options)
    else:
        run(options)
