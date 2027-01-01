"""Build a manual install or private Workshop archive from a verified SpireSolver JAR."""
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

DOCS = ROOT / "docs/workshop"
IMAGES = ROOT / "docs/images"
GALLERY = {
    "battle": "战斗路线与预计剩余生命",
    "modes": "求解模式 · 自动、极速与兼容",
    "potions": "逐瓶设置用药策略和省血门槛",
    "growth": "极速模式 · 调整局外成长预算",
    "execution": "执行本回合或整场战斗",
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


def verified_jar(run):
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
    return jar, mod


def manual_files(jar, version):
    files = {"SpireSolver.jar": jar}
    for name in ("README.md", "docs/guide.md", "docs/guide.zh-CN.md",
                 "docs/images/battle.png", "docs/images/settings.png",
                 "docs/images/potions.png", "docs/images/growth.png"):
        files[name] = (ROOT / name).read_bytes()
    # Developer docs stay online. Pin links to the code this archive ships.
    base = f"https://github.com/MOGUUUUUU/SpireSolver/blob/v{version}/".encode()
    files["README.md"] = re.sub(rb"\]\((CONTRIBUTING[^)]*|docs/infinite-search\.zh-CN\.md)\)",
                                rb"](" + base + rb"\1)", files["README.md"])
    for guide in ("docs/guide.md", "docs/guide.zh-CN.md"):
        files[guide] = re.sub(rb"\]\((infinite-search\.zh-CN\.md|benchmarks/[^)]+)\)",
                              rb"](" + base + rb"docs/\1)", files[guide])
    return files


def workshop_files(jar, mod):
    config = json.loads((DOCS / "steam.json").read_text("utf-8"))
    config["description"] = (DOCS / "steam.zh-CN.txt").read_text("utf-8-sig").strip()
    if (set(config) != {"title", "changeNote", "tags", "visibility", "description"}
            or config["visibility"] != "private" or not config["title"].startswith(mod["name"])
            or not config["tags"] or not config["description"]
            or len(config["title"].encode()) > 128 or len(config["description"].encode()) >= 8000):
        raise ValueError("Expected a new private listing within Steam's UTF-8 limits")
    files = {
        "workspace/content/SpireSolver.jar": jar,
        # Some Windows versions of the uploader use FileReader with the system code page.
        "workspace/config.json": (json.dumps(config, indent=2, ensure_ascii=True) + "\n").encode("ascii"),
        "steam.zh-CN.txt": (config["description"] + "\n").encode(),
        "上架说明.md": (DOCS / "上架说明.md").read_bytes(),
    }
    pictures = []
    # Steam shows the primary thumbnail separately from the screenshot carousel.
    for name, caption in (("cover.jpg", "尖塔求解 · SpireSolver"), ("cover-en.jpg", "SpireSolver")):
        cover = (DOCS / name).read_bytes()
        with Image.open(io.BytesIO(cover)) as picture:
            picture.load()
            if picture.format != "JPEG" or picture.width != picture.height or len(cover) >= 1024**2:
                raise ValueError(f"{name} must be a square JPEG under 1 MiB")
        if name == "cover.jpg":
            files["workspace/image.jpg"] = cover
        path = f"gallery/{len(pictures)+1:02}-{name}"
        files[path] = cover
        pictures.append({"src": path, "name": caption})
    for name, caption in GALLERY.items():
        path = f"gallery/{len(pictures)+1:02}-{name}.png"
        files[path] = (IMAGES / f"{name}.png").read_bytes()
        with Image.open(io.BytesIO(files[path])) as picture:
            picture.verify()
        pictures.append({"src": path, "name": caption})
    listing = {"name": config["title"], "note": config["changeNote"], "tag": ", ".join(config["tags"]),
               "body": description_html(config["description"])}
    page = Path(__file__).with_name("listing.html").read_text("utf-8")
    for key, value in (("listing", listing), ("pictures", pictures)):
        encoded = json.dumps(value, ensure_ascii=False).replace("<", "\\u003c")
        page = page.replace(f"@@{key}@@", encoded)
    files["preview.html"] = page.replace("@@size@@", f"{len(jar)/1024**2:.3f} MiB").encode()
    return files


def assemble(run, manual=False):
    jar, mod = verified_jar(run)
    files = manual_files(jar, mod["version"]) if manual else workshop_files(jar, mod)
    location = "SpireSolver.jar" if manual else "workspace/content/SpireSolver.jar"
    files["SpireSolver.jar.sha256"] = f"{sha(jar)}  {location}\n".encode()
    for name in ("LICENSE", "THIRD-PARTY-NOTICES.md", "THIRD-PARTY-NOTICES.zh-CN.md"):
        files[name] = (ROOT / name).read_bytes()
    files["SHA256SUMS.txt"] = "".join(f"{sha(b)}  {n}\n" for n, b in sorted(files.items())).encode()
    return files


def prepare(run, out, manual=False):
    archive = out.with_name(out.name + ".zip")
    if out.exists() or archive.exists():
        raise FileExistsError("Choose a new draft directory to preserve existing Workshop IDs and files")
    files = assemble(run, manual)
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
    entry = out / ("SpireSolver.jar" if manual else "preview.html")
    print(f"{entry}\n{archive}  {sha(archive.read_bytes())}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("quick", type=Path, help="Completed build/verify run with solver.jar")
    parser.add_argument("output", type=Path, help="New local directory, e.g. dist/SpireSolver-Workshop-draft")
    parser.add_argument("--manual", action="store_true", help="Create a player install archive instead of a Workshop draft")
    args = parser.parse_args()
    prepare(args.quick, args.output, args.manual)
