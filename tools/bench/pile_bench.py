"""Compare two solver JARs without launching the game. Requires a HotSpot JDK.

    python -B tools/bench/pile_bench.py old.jar dist/SpireSolver.jar

Compile the same harness once. Alternate the order of fresh JVMs on each pair.
For each operation report the median JVM result on each side and the median
of the paired time ratios. A JVM reports the medians of nine timed samples
after five warmups. These are pile operations, not complete combat times.
"""

import argparse
import hashlib
import os
from pathlib import Path
import re
from statistics import median
import subprocess
import tempfile


def sample(classes, jar):
    cp = os.pathsep.join([classes, str(jar)])
    output = subprocess.check_output(
        ["java", "-Xms384m", "-Xmx384m", "-cp", cp, "sts1solver.fast.PileBench"],
        text=True,
    )
    results = {}
    for line in output.splitlines():
        match = re.fullmatch(r"(.+?)\s+([\d.]+) ns/op\s+([\d.]+) B/op\s+([0-9a-f]{16})", line)
        if not match or match[1] in results:
            raise ValueError("Unexpected benchmark output: " + line)
        results[match[1]] = (float(match[2]), float(match[3]), match[4])
    if not results:
        raise ValueError("No benchmark results")
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--pairs", type=int, default=6)
    args = parser.parse_args()
    if args.pairs < 1:
        parser.error("--pairs must be positive")
    runs = [[], []]
    with tempfile.TemporaryDirectory() as classes:
        # Freeze the two inputs so another build cannot alter a comparison.
        jars = []
        for name, source in [("old", args.baseline), ("new", args.candidate)]:
            jar = Path(classes) / (name + ".jar")
            data = source.read_bytes()
            print(f"{name} SHA-256 {hashlib.sha256(data).hexdigest()}", flush=True)
            jar.write_bytes(data)
            jars.append(jar)
        subprocess.run(["javac", "-encoding", "UTF-8", "-proc:none", "-cp", str(jars[0]),
                        "-d", classes, str(Path(__file__).with_name("PileBench.java"))], check=True)
        for pair in range(args.pairs):
            for side in (0, 1) if pair % 2 == 0 else (1, 0):
                result = sample(classes, jars[side])
                if runs[0]:
                    first = runs[0][0]
                    if first.keys() != result.keys():
                        raise ValueError("Different operations reported")
                    for operation in first:
                        if first[operation][2] != result[operation][2]:
                            raise ValueError(f"Different result for {operation} in pair {pair + 1}")
                runs[side].append(result)
            print(f"Pair {pair + 1}/{args.pairs} matched", flush=True)
    print(f"{'Operation':24} {'old ns':>9} {'new ns':>9} {'old/new':>8} {'old B/op':>10} {'new B/op':>10}")
    for operation in runs[0][0]:
        old, new = [[run[operation] for run in side] for side in runs]
        ratio = median(x[0] / y[0] for x, y in zip(old, new))
        print(f"{operation:24} {median(x[0] for x in old):9.2f} {median(x[0] for x in new):9.2f} "
              f"{ratio:8.2f} {median(x[1] for x in old):10.0f} {median(x[1] for x in new):10.0f}")


if __name__ == "__main__":
    main()
