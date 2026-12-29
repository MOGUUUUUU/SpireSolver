"""Assemble a local, private Slay the Spire Workshop draft from a frozen quick run."""
import argparse
import hashlib
import html
import io
import json
from pathlib import Path
import re
import sys
from zipfile import ZipFile, ZIP_DEFLATED, ZipInfo

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))
from tools import guard_baselines
from tools.workshop import report

DOCS = report.DIR
GALLERY = {
    "modes": "战斗面板 · 自动、极速与兼容",
    "potions": "逐瓶设置用药策略和省血门槛",
    "growth": "极速模式 · 调整局外成长预算",
    "choices": "原版战例 · 留药、保血与额外金币",
    "workshop": "同起点横评 · 48 场原版战斗",
}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def description_html(description):
    # Only the small BBCode subset used by this listing.
    parts = []
    for line in description.splitlines():
        text = html.escape(line)
        if line in ("[list]", "[/list]", "[quote]", "[/quote]", "[hr][/hr]"):
            parts.append({"[list]": "<ul>", "[/list]": "</ul>",
                          "[quote]": "<blockquote>", "[/quote]": "</blockquote>",
                          "[hr][/hr]": "<hr>"}[line])
            continue
        if not line:
            continue
        tag = "p"
        if line.startswith("[*]"):
            tag, text = "li", text[3:]
        elif line.startswith("[h1]") and line.endswith("[/h1]"):
            tag, text = "h1", text[4:-5]
        elif line.startswith("[h2]") and line.endswith("[/h2]"):
            tag, text = "h2", text[4:-5]
        text = re.sub(r"\[b\](.*?)\[/b\]", r"<strong>\1</strong>", text)
        text = re.sub(r"\[i\](.*?)\[/i\]", r"<em>\1</em>", text)
        text = re.sub(r'\[url=(https://[^\]\s]+)\](.*?)\[/url\]', r'<a href="\1">\2</a>', text)
        if "[" in text or "]" in text:
            raise ValueError("Unrecognized Workshop markup: " + line)
        parts.append(f"<{tag}>{text}</{tag}>")
    return "\n".join(parts)


def assemble(run):
    digest, _ = guard_baselines.audit(run, guard_baselines.load(guard_baselines.BASELINES))
    jar = (run / "solver.jar").read_bytes()
    if sha(jar) != digest.lower():
        raise ValueError("Quick JAR changed during preparation")
    with ZipFile(io.BytesIO(jar)) as archive:
        mod = json.loads(archive.read("ModTheSpire.json"))
        required = {"LICENSE", "THIRD-PARTY-NOTICES.md", "sts1solver/search/EngineBeam.class",
                    "sts1solver/search/QuickSession.class", "sts1solver/modsupport/ContentJar.class"}
        if (archive.testzip() or required.difference(archive.namelist())
                or mod != json.loads((ROOT / "resources/ModTheSpire.json").read_text("utf-8"))
                or mod["dependencies"] != ["basemod"]):
            raise ValueError("Check binary, dependency, credits and engine classes")
    checks = (run / "hybrid.txt").read_text("utf-8-sig").splitlines()
    expected = {"content sharedBox=true", "content sharedBox=false", "unsafe sharedBox=true",
                "vanilla sharedBox=false"}
    if not all(f"HYBRID PASS {case} {sha(jar)}" in checks for case in expected):
        raise ValueError("Missing dual-engine verification for this JAR")
    data = report.load()
    if data["compat", 1000][0]["sha256"] != sha(jar):
        raise ValueError("Workshop measurements belong to a different JAR")
    report.prior_compat(data)

    config = json.loads((DOCS / "steam.json").read_text("utf-8"))
    config["description"] = (DOCS / "steam.zh-CN.txt").read_text("utf-8-sig").strip()
    if (set(config) != {"title", "changeNote", "tags", "visibility", "description"}
            or config["visibility"] != "private" or not config["title"].startswith(mod["name"])
            or not config["tags"] or not config["description"]
            or len(config["title"].encode()) > 128 or len(config["description"].encode()) >= 8000):
        raise ValueError("Expected a new private listing within Steam's UTF-8 limits")
    cover = (DOCS / "cover.jpg").read_bytes()
    with Image.open(io.BytesIO(cover)) as picture:
        picture.load()
        if picture.format != "JPEG" or picture.width != picture.height or len(cover) >= 1024**2:
            raise ValueError("Use a square JPEG under 1 MiB")

    files = {
        "workspace/content/SpireSolver.jar": jar,
        "workspace/image.jpg": cover,
        # Some Windows versions of the uploader use FileReader with the system code page.
        "workspace/config.json": (json.dumps(config, indent=2, ensure_ascii=True) + "\n").encode("ascii"),
        "steam.zh-CN.txt": (config["description"] + "\n").encode(),
        "上架说明.md": (DOCS / "上架说明.md").read_bytes(),
        "SpireSolver.jar.sha256": f"{digest}  workspace/content/SpireSolver.jar\n".encode(),
    }
    thumbs = []
    for i, (name, caption) in enumerate(GALLERY.items(), 1):
        path = f"gallery/{i:02}-{name}.png"
        files[path] = (DOCS / f"{name}.png").read_bytes()
        with Image.open(io.BytesIO(files[path])) as picture:
            picture.verify()
        thumbs.append(f'<button><img src="{path}" alt="{html.escape(caption)}"></button>')
    page = Path(__file__).with_name("listing.html").read_text("utf-8")
    for key, value in {"TITLE": html.escape(config["title"]), "NOTE": html.escape(config["changeNote"]),
                       "VERSION": mod["version"], "SIZE": f"{len(jar)/1024**2:.2f}",
                       "GALLERY": "".join(thumbs), "BODY": description_html(config["description"])}.items():
        page = page.replace(f"__{key}__", value)
    files["preview.html"] = page.encode()
    for name in ("workshop.html", "results.csv", "compat-before.csv", "numeric-repeats.csv",
                 "numeric-vs-prior.csv", "examples.csv", "workshop.png", "choices.png"):
        files["report/" + name] = (DOCS / name).read_bytes()
    comparison = (DOCS / "comparison.zh-CN.md").read_text("utf-8")
    base = "https://github.com/MOGUUUUUU/SpireSolver/blob/main/"
    comparison = comparison.replace("](../../", "](" + base).replace("](../", "](" + base + "docs/")
    files["report/comparison.zh-CN.md"] = comparison.encode()
    for name in ("LICENSE", "THIRD-PARTY-NOTICES.md", "THIRD-PARTY-NOTICES.zh-CN.md"):
        files[name] = (ROOT / name).read_bytes()
    files["SHA256SUMS.txt"] = "".join(f"{sha(b)}  {n}\n" for n, b in sorted(files.items())).encode()
    return files


def prepare(run, out):
    archive = out.with_name(out.name + ".zip")
    if out.exists() or archive.exists():
        raise FileExistsError("Choose a new draft directory to preserve existing Workshop IDs and files")
    files = assemble(run)
    out.mkdir(parents=True)
    with ZipFile(archive, "x") as z:
        for name, data in sorted(files.items()):
            target = out / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
            z.writestr(ZipInfo(out.name + "/" + name), data, compress_type=ZIP_DEFLATED)
    with ZipFile(archive) as z:
        if z.testzip() or any(z.read(out.name + "/" + n) != (out / n).read_bytes() for n in files):
            raise ValueError("Archive verification failed")
    print(f"{out / 'preview.html'}\n{archive}  {sha(archive.read_bytes())}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("quick", type=Path, help="Completed build/verify run with solver.jar")
    parser.add_argument("output", type=Path, help="New local directory, e.g. dist/SpireSolver-Workshop-draft")
    args = parser.parse_args()
    prepare(args.quick, args.output)
