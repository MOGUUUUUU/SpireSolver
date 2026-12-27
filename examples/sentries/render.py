"""Render an offline inspection page from a paired Sentry trace. Requires Python 3.8+."""
import argparse
from base64 import b64encode
from hashlib import sha256
import json
from pathlib import Path
import re
import sys


HERE = Path(__file__).resolve().parent
CARDS = {"Strike_R", "Defend_R", "Anger", "Bash", "Cleave", "Iron Wave", "Shrug It Off", "Dazed"}


def render(data):
    if (not re.fullmatch("[0-9A-F]{64}", data["sha"]) or data["seed"] != 3118
            or data["root"] != "wzyyZJZM5VrevKTeQxHo84j4kSMQYvs8GTu3wr3XvAA"):
        raise ValueError("起点或构建校验值不符")
    if data["base"][0] != data["opt"][0]:
        raise ValueError("两条路线的战斗状态不同")
    for key in ("base", "opt"):
        frames = data[key]
        if not frames or frames[0]["card"] != "ROOT" or frames[0]["hp"] != 80:
            raise ValueError("缺少实际起点")
        for j, frame in enumerate(frames):
            for pile in ("hand", "draw", "discard", "exhaust"):
                if set(frame[pile]) - CARDS:
                    raise ValueError("出现此复盘不支持的卡牌")
            if j and frame["card"] not in (CARDS - {"Dazed"}) | {"END"}:
                raise ValueError("出现无法显示的动作")
            if len(frame["enemies"]) != 3 or frame["hp"] <= 0 or frame["target"] not in (-1, 0, 1, 2):
                raise ValueError("战斗记录有误")
            if j and frame["turn"] != frames[j-1]["turn"] + int(frame["card"] == "END"):
                raise ValueError("回合数不连续")
        if any(e["hp"] for e in frames[-1]["enemies"]):
            raise ValueError("路线未结束")
    # Build a fully self-contained document without external scripts, images
    # or runtime requests. Hash exactly the UTF-8 characters between the tags.
    template = (HERE / "route.html").read_text(encoding="utf-8-sig")
    script = (HERE / "route.js").read_text(encoding="utf-8-sig")
    if any(template.count(token) != 1 for token in ("@@DATA@@", "@@SCRIPT@@", "@@HASH@@")):
        raise ValueError("页面模板不完整")
    dumped = json.dumps(data, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
    payload = dumped.replace("&", r"\u0026").replace("<", r"\u003c").replace(">", r"\u003e")
    return (template.replace("@@HASH@@", b64encode(sha256(script.encode()).digest()).decode("ascii"))
            .replace("@@SCRIPT@@", script).replace("@@DATA@@", payload)).encode("utf-8")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="bench.ps1 输出的单场跟踪目录")
    parser.add_argument("--out", type=Path, help="生成的单文件 HTML，默认在跟踪目录内")
    parser.add_argument("--expected-sha", help="可选的目标 JAR SHA-256")
    args = parser.parse_args(argv)
    from route_reader import read_trace
    try:
        data = read_trace(args.directory)
        if args.expected_sha and data["sha"] != args.expected_sha.upper():
            raise ValueError("跟踪文件与目标构建不符")
        page = render(data)
        target = args.out or args.directory / "sentries.html"
        if target.suffix.lower() != ".html" or target.resolve() == (HERE / "route.html").resolve():
            raise ValueError("请选择独立的 .html 输出文件")
        target.write_bytes(page)
    except (KeyError, TypeError, ValueError, OSError, IndexError) as exc:
        print(f"无法核验并生成复盘，{exc}", file=sys.stderr)
        return 2
    print(f"{target} | {len(data['base'])-1} / {len(data['opt'])-1} steps | {data['sha']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
