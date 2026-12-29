"""Build a portable archive exclusively from the release's verified payload."""
import hashlib
import io
from pathlib import Path
import re
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


DOCUMENTS = ("README.md", "PERFORMANCE.md", "THIRD-PARTY-NOTICES.zh-CN.md",
             "LICENSE", "THIRD-PARTY-NOTICES.md")
PREVIEWS = ("battle.png", "settings.png", "potions.png")
LOCAL_PATH = re.compile(r"(?<![A-Za-z0-9_])[A-Za-z]:[\\/](?!/)|file:/+|/(?:Users|home)/", re.I)


def evidence_digest(reports):
    """Bind the report to this measurement run, even when the JAR hasn't changed."""
    digest = hashlib.sha256()
    for name in sorted(reports):
        if name.endswith((".json", ".csv")):
            digest.update(name.encode("ascii") + b"\0")
            digest.update(hashlib.sha256(reports[name]).digest())
    return digest.hexdigest().upper()


def document(name, data, version, members):
    text = data.decode("utf-8-sig").replace("\r\n", "\n")
    if name in ("README.md", "PERFORMANCE.md") and version not in text:
        raise ValueError(f"{name} 缺少当前版本号 {version}")
    if name not in ("LICENSE", "THIRD-PARTY-NOTICES.md"):
        text = text.replace(r"C:\Program Files (x86)\Steam", r"%ProgramFiles(x86)%\Steam")
        if name == "README.md":
            text = text.replace("## 开发与验证", "## 开发与验证\n\n以下命令需要项目源码。便携包只含模组、说明及测试报告。")

        def local_link(match):
            label, url = match.groups()
            relative = url.split("#", 1)[0]
            if not relative or relative.startswith(("https://", "http://")) or relative in members:
                return match.group()
            if name == "PERFORMANCE.md" and relative.startswith("dist/"):
                # A smaller manual --zip invocation may reuse the very same
                # build. The JAR hash alone cannot prove the measurements cited
                # in this document actually accompany the binary.
                raise ValueError(f"性能报告引用了未打包的文件 {relative}")
            # No source tree, build tools or historical reports in the binary ZIP.
            # Keep references readable offline without leaving broken hyperlinks.
            return label

        text = re.sub(r"!?\[([^\]]+)\]\(([^)\n]+)\)", local_link, text)
    return text.encode("utf-8")


def package(output, root, dist, version, jar, reports):
    """Keep README's relative paths intact. Never enumerate dist or include game files."""
    output = Path(output)
    if output.suffix.lower() != ".zip":
        raise ValueError("便携包输出必须是 .zip 文件")
    label = version.replace(".", "")
    digest = hashlib.sha256(jar).hexdigest().upper()
    stamp = f"SpireSolver-{label}.sha256"
    if reports.get(stamp) != f"{digest}  SpireSolver.jar\n".encode("ascii"):
        raise ValueError("待打包的 JAR 和校验文件不一致")
    entries = {"dist/SpireSolver.jar": jar}
    for name, data in reports.items():
        if name not in (stamp, f"benchmark-{label}.html") and not re.fullmatch(rf"[a-z0-9-]+-{label}\.(?:md|json|csv)", name):
            raise ValueError(f"无效的报告文件名 {name}")
        entries["dist/" + name] = data
    for preview in PREVIEWS:
        image = (dist / preview).read_bytes()
        if not image.startswith(b"\x89PNG\r\n\x1a\n"):
            raise ValueError(f"无效的面板图片 {preview}")
        entries["dist/" + preview] = image
    members = set(entries).union(DOCUMENTS)
    for name in DOCUMENTS:
        entries[name] = document(name, (root / name).read_bytes(), version, members)
        if name == "PERFORMANCE.md":
            recorded = re.findall(rb"JAR SHA-256 `([0-9A-F]{64})`", entries[name])
            if recorded != [digest.encode("ascii")]:
                raise ValueError("PERFORMANCE.md 与归档的 JAR 不匹配，请重新生成性能报告")
            recorded = re.findall(rb"STS1-EVIDENCE ([A-F0-9]{64})", entries[name])
            # Older archives predate the crosscheck grid and have no evidence tag.
            current = any(f"{batch}-qualification-{label}.json" in reports for batch in ("crosscheck", "shuffle"))
            if (recorded or current) and recorded != [evidence_digest(reports).encode("ascii")]:
                raise ValueError("PERFORMANCE.md 与本次测量文件不一致，请重新生成性能报告")
    for name, data in entries.items():
        if not name.endswith((".png", ".jar")) and LOCAL_PATH.search(data.decode("utf-8-sig")):
            raise ValueError(f"{name} 包含本机绝对路径")

    buffer = io.BytesIO()
    with ZipFile(buffer, "w") as archive:
        for name, data in sorted(entries.items()):
            info = ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            archive.writestr(info, data, compress_type=ZIP_DEFLATED, compresslevel=9)
    with ZipFile(buffer) as archive:
        if archive.testzip() or archive.read("dist/SpireSolver.jar") != jar:
            raise ValueError("便携包复核失败")
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(buffer.getvalue())
    print(f"{output} | {len(entries)} files | SHA-256 {hashlib.sha256(buffer.getvalue()).hexdigest().upper()}")
