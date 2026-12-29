"""Compile stand-alone content JARs and exercise the production session in separate game JVMs."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]


def run(args):
    output = args.output.resolve()
    output.mkdir(exist_ok=True, parents=True)
    jar = args.jar.resolve()
    binary = hashlib.sha256(jar.read_bytes()).hexdigest()
    libs = [args.game / "desktop-1.0.jar", args.workshop / "1605060445/ModTheSpire.jar",
            args.workshop / "1605833019/BaseMod.jar"]
    with tempfile.TemporaryDirectory(dir=output) as tmp:
        work = Path(tmp)
        classes = work / "classes"
        classes.mkdir()
        compile_cmd = ["javac", "-encoding", "UTF-8", "-proc:none", "-source", "8", "-target", "8"]
        content = work / "testcontent"
        subprocess.run([*compile_cmd, "-cp", os.pathsep.join(map(str, libs)), "-d", work,
                        HERE / "Nova.java", HERE / "Pack.java", HERE / "Unsafe.java"], check=True)
        jars = {}
        for name in ("content", "unsafe"):
            jars[name] = work / (name + ".jar")
            with zipfile.ZipFile(jars[name], "w") as z:
                z.writestr("ModTheSpire.json",
                           '{"modid":"TestContent","name":"Hybrid test","version":"1.0.0","dependencies":["basemod"]}')
                for f in content.glob("*.class"):
                    if name == "unsafe" or f.stem in ("Nova", "Pack"):
                        z.write(f, f.relative_to(work))

        def cp(name):
            return os.pathsep.join(map(str, (classes, jars.get(name, jars["content"]), jar, *libs)))

        subprocess.run([*compile_cmd, "-cp", cp("content"), "-d", classes, HERE.parent / "BenchBoot.java",
                        ROOT / "tools/workshop/WorkshopBench.java", HERE / "HybridCheck.java"], check=True)
        for name, flag in (("content", "true"), ("content", "false"), ("unsafe", "true"), ("vanilla", "false")):
            tag = f"{name}-{flag}"
            home = work / tag
            home.mkdir()
            log = output / (tag + ".log")
            with log.open("wb") as out:
                result = subprocess.run(["java", "-Xmx1536m", "-Dfile.encoding=UTF-8", "-Djava.awt.headless=true",
                                         f"-DsharedBox={flag}", f"-Duser.home={home}", f"-Djava.io.tmpdir={home}",
                                         "-cp", cp(name), "HybridCheck", name], cwd=home, stdout=out,
                                        stderr=subprocess.STDOUT, timeout=90)
            marker = f"HYBRID PASS {name} sharedBox={flag}"
            if result.returncode or marker not in log.read_text(encoding="utf-8", errors="replace"):
                raise RuntimeError(f"Hybrid check failed, see {log}")
            if hashlib.sha256(jar.read_bytes()).hexdigest() != binary:
                raise RuntimeError("Solver binary changed")
            print(marker, binary, flush=True)


if __name__ == "__main__":
    steam = Path(r"C:\Program Files (x86)\Steam\steamapps")
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path)
    parser.add_argument("--jar", type=Path, default=ROOT / "dist/SpireSolver.jar")
    parser.add_argument("--game", type=Path, default=steam / "common/SlayTheSpire")
    parser.add_argument("--workshop", type=Path, default=steam / "workshop/content/646570")
    run(parser.parse_args())
