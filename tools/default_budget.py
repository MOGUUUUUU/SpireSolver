"""Recheck the original 50 starts at the installed mod's initial time limits."""
import argparse
import json
from pathlib import Path
import sys

if __package__:
    from . import qualification as q, report
else:
    import qualification as q, report

NAMES = q.SCENARIOS["complex"].split()


def inspect(data, digest, name):
    budget = 20000 if name == "boss" else 10000
    if data.get("solverSha256") != digest or data.get("runnerFailures") != 0:
        raise ValueError(f"{name} 的构建不一致或引擎未正常退出")
    if len(data["records"]) != 5:
        raise ValueError(f"{name} 必须有五组配对")
    lines = []
    for index, pair in enumerate(data["records"]):
        if pair["case"] != name or pair["rep"] != index:
            raise ValueError(f"{name} 的场景或轮次不符")
        for variant in ("base", "opt"):
            row = pair[variant]
            q.check_evidence(row)
            if type(row["us"]) is not int or row["us"] <= 0:
                raise ValueError(f"{name} 缺少有效计时")
            if (row["budgetMs"] != budget or row["nodeLimit"] != 0 or row["sliceMs"] != 40
                    or row["suite"] != "complex" or row["baseline"] != "v030"
                    or row["spine"] != "shared" or row["opening"] != "committed"
                    or "deckKey" in row or "lossMode" in row or not row.get("rootKey")):
                raise ValueError(f"{name} 不符合默认时限配对条件")
            payload = " ".join(f"{k}={v}" for k, v in row.items())
            lines.append(f"BENCH case={name} rep={index} variant={variant} {payload}")
    # Keep and surface real quality regressions, but never let a stale summary
    # or incorrect claim of success hide the problem.
    rebuilt = report.summarize(lines + ["BENCH DONE pairs=5 failures=0"])
    if {k: v for k, v in data.items() if k != "solverSha256"} != rebuilt:
        raise ValueError(f"{name} 的原始记录与摘要不一致")
    return rebuilt["records"]


def compare(directory, reference):
    digest = q.build_digest(directory)
    previous = json.loads(reference.read_text(encoding="utf-8-sig"))
    anchors = q.read_pairs(previous, previous["solverSha256"], q.FULL["complex"])
    q.check_grid("complex", anchors)
    batches = {}
    for name in NAMES:
        raw = (directory / (name + ".json")).read_text(encoding="utf-8-sig")
        batches[name] = inspect(json.loads(raw), digest, name)
    records = [batches[name][i] for i in range(5) for name in NAMES]
    q.check_grid("complex", records)
    if list(map(q.identity, records)) != list(map(q.identity, anchors)):
        raise ValueError("默认时限和固定节点测试的起点指纹不一致")
    issues = [{"case": p["case"], "seed": p["opt"]["seed"], "issues": p["issues"]}
              for p in records if p["issues"]]
    groups = {"全部": q.group(records),
              "普通时限 10 秒": q.group([p for p in records if p["case"] != "boss"]),
              "首领时限 20 秒": q.group(batches["boss"])}
    return dict(solverSha256=digest, passed=not issues, groups=groups, issues=issues,
                byCase={name: q.group(rows) for name, rows in batches.items()}, records=records)


def markdown(data):
    g = data["groups"]["全部"]
    lines = ["# 复杂战斗的默认时限对照", "",
             f"原有 50 个固定起点，胜场从 {g['baseWins']} 到 {g['optWins']}，"
             f"用时从 {g['baseUs']/1e6:.3f} 秒到 {g['optUs']/1e6:.3f} 秒，"
             f"整体加速 {report.speed(g)}。未通过的配对有 {len(data['issues'])} 组。", "",
             f"双方都获胜的 {g['bothWins']} 组，按这部分的累计用时计算为 "
             + (report.speed({'speedup': g['bothWonSpeedup']}) if g["bothWins"] else "无可比胜局") + "。"
             f"新版有 {g['pausedDefeats']} 组在复核战败路线后暂停，可继续搜索。", "",
             "按新安装时的默认时限，普通战 10 秒，首领战 20 秒，没有原生束搜索节点上限。"
             "每个场景独立启动一个无头游戏进程，内部按轮次交替两版的先后顺序。"
             "在同一场战斗起点捕获现场，首次结束或暂停时停止计时，包含内置回放。"
             "求解器允许提前停止。计时不含界面调度、另行回放和手动继续。"
             "其中 5 场 forced-fire 要求使用火焰药水。默认只指时限。"
             "此处不把这 50 个起点重复计入固定节点测试。", "",
             *report.table(data["groups"]), "", *report.table(data["byCase"]), "",
             "优先比较获胜、终局生命、主动用药和胜利回合。双方均未胜时只复核合法性。"
             "节点只计原生束搜索，数值规划的候选记录在 JSON 的 proposals 字段中。"
             "默认时限下的结果会受机器负载和即时编译影响。这里只检查这 50 个起点。", "",
             "## 未通过的配对", ""]
    for item in data["issues"]:
        lines.append(f"- {item['case']}，种子 {item['seed']}，{'、'.join(item['issues'])}")
    if not data["issues"]:
        lines.append("全部通过。")
    lines.extend(["", "使用源码目录的 powershell -NoProfile -ExecutionPolicy Bypass -File "
                  r".\verify.ps1 -Suite defaults 可复测。", "", "JAR SHA-256 " + data["solverSha256"], ""])
    return "\n".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("reference", type=Path)
    args = parser.parse_args(argv)
    try:
        data = compare(args.run, args.reference)
        output = args.run / "defaults.md"
        output.write_text(markdown(data), encoding="utf-8")
        output.with_suffix(".json").write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n",
                                                encoding="utf-8")
    except (KeyError, OSError, TypeError, ValueError) as exc:
        print(f"无法复核默认时限对照，{exc}", file=sys.stderr)
        return 2
    print(f"{output} | 50 pairs | failed={len(data['issues'])}")
    return 0 if data["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
