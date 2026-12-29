"""Compare the three local JARs in separate offline JVMs. Requires the Steam game and workshop files."""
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
    jars = {"spire": args.jar.resolve(), "engine": workshop / "3839053516/sts1-engine-solver.jar",
            "v2": workshop / "3850560272/sts1-engine-solver.jar"}
    dest = args.output.resolve()
    dest.mkdir(parents=True, exist_ok=False)
    with tempfile.TemporaryDirectory(dir=dest) as work:
        work = Path(work)
        for name, jar in jars.items():
            shutil.copyfile(jar, work / (name + ".jar"))
            jars[name] = work / (name + ".jar")
        hashes = {name: digest(jar) for name, jar in jars.items()}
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
        names = list(jars)
        for budget in args.budgets:
            for block in range(args.blocks):
                order = names[block:] + names[:block]
                if budget == 5000:
                    order.reverse()
                for name in order:
                    tag = f"{budget}-{block}-{name}"
                    print(tag, flush=True)
                    home = work / tag
                    (home / "temp").mkdir(parents=True)
                    with (dest / (tag + ".log")).open("wb") as log:
                        subprocess.run(["java", "-Xms384m", "-Xmx2048m", "-Dfile.encoding=UTF-8",
                                        "-Djava.awt.headless=true", f"-Duser.home={home}",
                                        f"-Djava.io.tmpdir={home / 'temp'}", f"-Dblock={block}",
                                        f"-Dbudget={budget}", "-cp", classpath(name), "WorkshopBench"],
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


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path, help="New report directory")
    parser.add_argument("--jar", type=Path, default=ROOT / "dist/SpireSolver.jar")
    parser.add_argument("--steam", type=Path, default=Path(r"C:\Program Files (x86)\Steam\steamapps"))
    parser.add_argument("--budgets", type=int, nargs="+", default=[1000, 5000])
    parser.add_argument("--blocks", type=int, choices=range(1, 4), default=3)
    run(parser.parse_args())
