"""Compare paired STS1 BENCH runs. Exit 0 on success, 1 on regression, 2 on invalid input."""

import argparse
from collections import defaultdict
import json
import math
from statistics import median
from pathlib import Path
import re
import sys


FIELDS = "case rep variant path us nodes win hp potions turn verified clean".split()
FLAGS = ("win", "verified", "clean")
COUNTERS = ("forkUs", "applyUs", "digestUs", "transfers", "cut", "parkedCut",
            "certificates", "rebuilds", "fallbacks")
PLANNER_COUNTERS = ("proposals", "rounds", "samples", "attempts",
            "rejected", "inspectUs", "planUs", "replayUs")


def fields(text, required):
    values = {}
    for word in text.split():
        key, sep, value = word.partition("=")
        if not sep or not key or not value or key in values:
            raise ValueError(f"无效或重复字段 {word!r}")
        values[key] = value
    for key in required:
        if key not in values:
            raise ValueError(f"缺少字段 {key}")
        value = values[key]
        if key in ("case", "variant", "path"):
            continue
        if key in FLAGS and value not in ("0", "1"):
            raise ValueError(f"{key} 必须为 0 或 1")
        if not re.fullmatch(r"-?[0-9]+", value):
            raise ValueError(f"{key} 必须是整数")
        values[key] = int(value)
        if values[key] < 0 and key not in ("hp", "turn"):
            raise ValueError(f"{key} 不能为负")
    return values


def parse(lines):
    """Non-BENCH diagnostics may intervene. Paired variants may be AB or BA."""
    pairs, pending, done = [], None, None
    expected = defaultdict(int)
    for number, line in enumerate(lines, 1):
        match = re.search(r"BENCH\s+(.+)", line)
        if not match:
            continue
        text = match[1].strip()
        tag = text.split(maxsplit=1)[0] if text else ""
        if tag == "HEADLESS" and "failed" in text:
            raise ValueError(f"第 {number} 行，基准运行器异常退出")
        if tag != "DONE" and not tag.startswith("case="):
            continue  # e.g. BENCH HEADLESS ready/complete and setup diagnostics
        try:
            if done is not None:
                raise ValueError("DONE 后出现额外记录，请使用单次运行日志")
            if tag == "DONE":
                done = fields(text[4:], ("pairs", "failures"))
                if pending or not pairs or done["pairs"] != len(pairs):
                    raise ValueError(f"配对不完整，实有 {len(pairs)} 组，声明 {done['pairs']} 组")
                continue
            data = fields(text, FIELDS)
            for optional in ("errors", "paused", "terminalLine"):
                if optional in data:
                    if data[optional] not in ("0", "1"):
                        raise ValueError(f"{optional} 必须为 0 或 1")
                    data[optional] = int(data[optional])
            for field in ("seed", "nodeLimit", "budgetMs", "rolls", "slices", "sliceMs", "maxSliceUs", "inertPermutations") + COUNTERS + PLANNER_COUNTERS:
                if field in data:
                    if not re.fullmatch(r"[0-9]+", data[field]):
                        raise ValueError(f"{field} 必须为非负整数")
                    data[field] = int(data[field])
            case, rep, key = data.pop("case"), data.pop("rep"), data.pop("variant")
            if key not in ("base", "opt") or data["path"] not in ("beam", "kernel", "bound", "recovery", "tactical", "phase", "attrition"):
                raise ValueError("未知 variant 或 path")
            if data.get("baseline") not in (None, "v020", "v030") or data.get("opening") not in (None, "committed", "turn2"):
                raise ValueError("未知基线或开局状态")
            if (data.get("opening") == "turn2") != (data.get("suite") == "midfight"):
                raise ValueError("第二回合开局与场景不匹配")
            if "rootKey" in data and not re.fullmatch(r"[A-Za-z0-9_-]{43}", data["rootKey"]):
                raise ValueError("开局指纹格式不正确")
            if "deckKey" in data and (data.get("suite") not in ("field", "midfight") or
                                      not re.fullmatch(r"[A-Za-z0-9_-]{43}", data["deckKey"])):
                raise ValueError("牌组指纹或测试场景无效")
            if data.get("spine") not in (None, "raw", "shared"):
                raise ValueError("未知动画缓存模式")
            if data.get("lossMode") not in (None, "continue"):
                raise ValueError("未知的未获胜处理方式")
            if key == "base" and (data["path"] in ("phase", "tactical", "recovery", "attrition") or "tactics" in data):
                raise ValueError("基线不允许使用新增的多回合规划或回复路线")
            if rep != expected[case]:
                raise ValueError(f"{case} 的 rep 应为 {expected[case]}，实际为 {rep}")
            if pending is None:
                pending = {"case": case, "rep": rep, key: data}
            elif (case, rep) != (pending["case"], pending["rep"]) or key in pending:
                raise ValueError(f"{pending['case']} rep={pending['rep']} 缺少配对或记录乱序")
            else:
                pending[key] = data
                for field in ("seed", "nodeLimit", "budgetMs", "suite", "baseline", "opening", "spine", "sliceMs", "rootKey", "deckKey", "lossMode"):
                    if pending["base"].get(field) != pending["opt"].get(field):
                        raise ValueError(f"{case} rep={rep} 配对条件 {field} 不一致")
                if (pending["base"]["path"] != "beam" and data.get("suite") != "complex"
                        and data.get("baseline") != "v030"):
                    raise ValueError("基线必须运行束搜索")
                if pairs:
                    if ("deckKey" in pending["base"]) != ("deckKey" in pairs[0]["base"]):
                        raise ValueError("固定牌组和变体牌组不能混合计时")
                    for field in ("nodeLimit", "budgetMs", "suite", "baseline", "opening", "spine", "sliceMs", "lossMode"):
                        if pending["base"].get(field) != pairs[0]["base"].get(field):
                            raise ValueError(f"同一报告包含不同的 {field}，请拆开比较")
                pairs.append(pending)
                expected[case] += 1
                pending = None
        except ValueError as exc:
            raise ValueError(f"第 {number} 行，{exc}") from exc
    if done is None:
        raise ValueError("缺少 BENCH DONE，日志可能已截断")
    return pairs, done["failures"]


def problems(pair):
    for variant in ("base", "opt"):
        if pair[variant].get("errors", 0):
            yield f"{variant} 存在未处理的分支异常"
        if pair[variant]["path"] == "beam" and pair[variant]["nodes"] == 0:
            yield f"{variant} 束搜索未展开节点"
        r = pair[variant]
        if r["path"] in ("tactical", "phase", "attrition"):
            if r.get("terminalLine") != 1 or r.get("rejected") != 0 or r.get("attempts") != 1:
                yield f"{variant} 未完成整场原生复核"
            if not all(r.get(k, 0) > 0 for k in ("samples", "proposals", "rounds")):
                yield f"{variant} 缺少规划或探测记录"
            if r["win"] and (r["hp"] <= 0 or r["turn"] <= 0 or r.get("paused") != 0):
                yield f"{variant} 获胜结果不完整"
            if not r["win"] and r.get("lossMode") == "continue":
                yield f"{variant} 未按要求继续原生搜索"
        if r["path"] == "attrition" and (r["win"] or r["hp"] != 0 or r.get("paused") != 1
                                        or r.get("tactics") != "survival" or r["potions"]):
            yield f"{variant} 持久战样例未按要求完成回放并暂停"
        if r["path"] == "phase":
            if r["win"] and r.get("tactics") != "phase":
                yield f"{variant} 分裂胜局缺少成功标记"
            if not r["win"] and (r["hp"] != 0 or r.get("paused") != 1 or r.get("tactics") != "defeat"):
                yield f"{variant} 未获胜的分裂路线必须已走到战斗结束且可继续搜索"
        if r["path"] == "tactical":
            belt = r.get("tactics") == "belt" and r.get("suite") == "field" and r["potions"] in (0, 1)
            if not r["win"] or not belt and r.get("tactics") not in ("settled", "limited"):
                yield f"{variant} 规划路线未能获胜"
        if pair[variant]["path"] in ("kernel", "bound", "recovery") and (not pair[variant]["win"] or pair[variant]["potions"]):
            yield f"{variant} 提前返回的路线未做到零药获胜"
        if r["path"] == "recovery" and (r.get("terminalLine") != 1 or r["hp"] <= 0):
            yield f"{variant} 回复路线未完成终局回放"
        if pair["case"] == "forced-fire" and not r["potions"]:
            yield f"{variant} 未使用强制药水"
        if pair["case"] == "disabled-fire" and r["potions"]:
            yield f"{variant} 使用了禁用药水"
        for flag in ("verified", "clean"):
            if not pair[variant][flag]:
                yield f"{variant} {flag}=0"
    base, opt = pair["base"], pair["opt"]
    if base["win"]:
        for name, label, sign in (("win", "丢失胜局", 1), ("hp", "终局血量下降", 1),
                                  ("potions", "用药增加", -1), ("turn", "胜利回合推迟", -1)):
            if opt[name] != base[name]:
                if sign * (opt[name] - base[name]) < 0:
                    yield label
                break


def totals(group):
    stats = {"pairs": len(group), "failedPairs": sum(bool(p["issues"]) for p in group)}
    for v in ("base", "opt"):
        for name, metric in (("Us", "us"), ("Nodes", "nodes"), ("Wins", "win")):
            stats[v + name] = sum(p[v][metric] for p in group)
    stats["speedup"] = stats["baseUs"] / stats["optUs"] if stats["optUs"] else None
    shared = [p for p in group if p["base"]["win"] and p["opt"]["win"]]
    stats["bothWins"] = len(shared)
    stats["pausedDefeats"] = sum(p["opt"]["path"] in ("phase", "attrition") and not p["opt"]["win"] for p in group)
    for v in ("base", "opt"):
        stats[v + "InertSteps"] = sum(p[v].get("inertPermutations", 0) for p in group)
        times = sorted(p[v]["us"] for p in group)
        stats[v + "MedianUs"] = median(times) if times else None
        stats[v + "P95Us"] = times[math.ceil(len(times) * 0.95) - 1] if times else None
    for name in ("hp", "potions", "turn"):
        stats[name + "Delta"] = sum(p["opt"][name] - p["base"][name] for p in shared)
    return stats


def summarize(lines):
    pairs, failures = parse(lines)
    cases, paths = defaultdict(list), defaultdict(list)
    for pair in pairs:
        pair["issues"] = list(problems(pair))
        cases[pair["case"]].append(pair)
        paths[pair["opt"]["path"]].append(pair)
    overall = totals(pairs)
    return {
        "passed": failures == 0 and overall["failedPairs"] == 0,
        "runnerFailures": failures,
        "overall": overall,
        "bothWon": totals([p for p in pairs if p["base"]["win"] and p["opt"]["win"]]),
        "optWon": totals([p for p in pairs if p["opt"]["win"]]),
        "initial": totals([p for p in pairs if p["rep"] == 0]),
        "later": totals([p for p in pairs if p["rep"] != 0]),
        "cases": {name: totals(group) for name, group in cases.items()},
        "paths": {name: totals(group) for name, group in paths.items()},
        "records": pairs,
    }


def speed(stats):
    value = stats["speedup"]
    if value is None:
        return "计时精度不足"
    for limit in (100, 1000):
        if value < limit and round(value, 3) == limit:
            return f"＜{limit:.3f}×"
    return f"{value:.3f}×"


def escape(text):
    return text.replace("|", "\\|")


def table(groups):
    yield "| 分组 | 对数 | 基线 ms | 优化 ms | 加速比 | 基线 / 优化节点 | 基线 / 优化胜场 | 血量差 | 用药差 | 回合差 | 未通过 |"
    yield "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|"
    for name, s in groups.items():
        delta = [f"{s[k+'Delta']:+d}" if s["bothWins"] else "—" for k in ("hp", "potions", "turn")]
        yield (f"| {escape(name)} | {s['pairs']} | {s['baseUs']/1000:.3f} | {s['optUs']/1000:.3f} "
               f"| {speed(s)} | {s['baseNodes']} / {s['optNodes']} | {s['baseWins']} / {s['optWins']} "
               f"| {' | '.join(delta)} | {s['failedPairs']} |")


def markdown(summary):
    total = summary["overall"]
    verdict = "通过" if summary["passed"] else "未通过"
    lines = [
        "# STS1 单场战斗配对基准", "",
        f"**质量检查{verdict}**。共 {len(summary['cases'])} 个场景、{total['pairs']} 组配对。"
        f"运行器报告 {summary['runnerFailures']} 次失败，逐组检查有 {total['failedPairs']} 组未通过。", "",
        f"**总体加速比 {speed(total)}**，取基线总耗时除以优化总耗时。"
        "路径按优化版实际使用的算法分组，单条路径的加速比仅适用于该组。", "",
        "每组两版均须通过回放校验、保持根状态不变，且无上报的分支异常。基线获胜时，优化版必须获胜，"
        "并按终局血量较高、用药较少、胜利回合较早的顺序逐项比较，前项相等才比较下一项。", "",
        "耗时、节点和胜场为累计值。差值仅统计双方均获胜的配对，按优化版减基线版求和。"
        "节点数仅计原生束搜索展开。tactical 表示多回合规划后逐步通过原生回放，phase 表示分裂战斗分阶段搜索，attrition 表示已复验的单敌人战败路线。两者未找到胜局时保留原生搜索入口。kernel 表示直接候选通过原版回放，recovery 要求本回合达到生命上界并通过原生回放，bound 表示束搜索找到达到边界的候选后提前结束，beam 表示保留原搜索。", "",
        "## 总体与路径", "", *table({"全部": total, **summary["paths"]}), "",
        "## 各场景", "", *table(summary["cases"]), "",
    ]
    first = summary["records"][0]["base"]
    if "budgetMs" in first and "nodeLimit" in first:
        limit = first["nodeLimit"] or "不限"
        lines[2:2] = [f"每次搜索时限 {first['budgetMs']} ms，原生束搜索节点预算 {limit}。同一场景的两版使用同一种子。", ""]
    if first.get("suite") in ("complex", "field", "midfight", "catalog"):
        lines[0] = "# STS1 进阶 20 扩展基准" if first["suite"] == "field" else "# STS1 复杂战斗配对基准"
        if first["suite"] == "catalog":
            lines[0] = "# STS1 扩展卡牌和多目标配对基准"
        if first["suite"] == "midfight":
            lines[0] = "# STS1 进阶 20 第二回合配对基准"
        baseline = ("基线启用 0.3.0 的搜索和状态复制优化。两版均启用快速收尾和强制药水修复。"
                    if first.get("baseline") == "v030" else
                    "两版均启用 0.2.0 的短战斗优化与强制药水修复。基线使用旧搜索和旧状态复制器。")
        lines[2:2] = [baseline +
                      "两版都在计时结束后用旧复制器重新捕获战斗并回放。", ""]
        records = summary["records"]
        unique = len({(p["case"], p["base"].get("seed")) for p in records})
        wins = [p for p in records if p["base"]["win"] and p["opt"]["win"]]
        improved = sum((p["opt"]["hp"], -p["opt"]["potions"], -p["opt"]["turn"]) >
                       (p["base"]["hp"], -p["base"]["potions"], -p["base"]["turn"]) for p in wins)
        achieved = total["optUs"] > 0 and total["baseUs"] >= total["optUs"] * 100
        verdict = "达到" if achieved else "未达到"
        lines[4:4] = [f"覆盖 {unique} 个不同的场景与种子组合。双方均获胜的 {len(wins)} 组中，"
                      f"优化版有 {improved} 组成绩更优。两版均未获胜时只验证路线合法性，不比较失败路线的分数。", "",
                      f"**{verdict}整体 100× 耗时目标**。该目标要求优化后总耗时不超过 "
                      f"{total['baseUs']/100000:.3f} ms，本次实测 {total['optUs']/1000:.3f} ms。"
                      "质量与耗时分别判断。", ""]
    if "opening" in first:
        mode = {"shared": "两版共享各自的只读动画数据，和模组的缓存补丁一致。", "raw": "两版均禁用动画数据缓存。"}.get(first.get("spine"), "")
        opening = ("开局已失去 7 点生命并带额外遗物，由游戏结算首回合后从第二回合求解。"
                   if first["opening"] == "turn2" else "开局已提交怪物意图。")
        lines[2:2] = [f"{opening}{mode}计时从捕获战斗开始，包含规划和出解前的原生复核。"
                      "额外的独立回放在计时后执行。", ""]
    if "deckKey" in first:
        decks = len({p["base"]["deckKey"] for p in summary["records"]})
        lines[2:2] = [f"变体测试覆盖 {decks} 套不同的牌组与升级组合。牌组指纹忽略初始牌序。", ""]
    if first.get("lossMode") == "continue":
        lines[2:2] = ["此次未找到胜局时强制继续原生搜索，计入完整回退耗时。", ""]
    lines.extend(["## 可比胜局与各轮耗时", "",
                  f"新版未找到胜解、保留继续搜索入口的战斗共 {total['pausedDefeats']} 场。"
                  "其中 phase 代表分裂战，attrition 代表已复验的单敌人战败路线。这类结果只表示回放中玩家战败。"
                  "下面两个胜局分组均排除它们。"
                  "首轮指每个场景第一次计时，包括首次加载成本。后续轮次仍按各自种子计时。", ""])
    selection = {"双方获胜": summary["bothWon"], "新版获胜": summary["optWon"],
                 "首轮": summary["initial"], "后续轮次": summary["later"]}
    lines.extend([*table({k: v for k, v in selection.items() if v["pairs"]}), "",
                  "每次求解的耗时分布，单位为毫秒。P95 取排序后第 95 百分位向上取整的位置。", "",
                  "| 版本 | 中位数 | P95 |", "|---|---:|---:|"])
    for v, label in (("base", "基线"), ("opt", "新版")):
        lines.append(f"| {label} | {total[v+'MedianUs']/1000:.3f} | {total[v+'P95Us']/1000:.3f} |")
    lines.append("")
    if "inertPermutations" in first:
        lines.extend(["## 消耗堆检查", "",
                      "原生游戏随机排列回合末触发顺序。只在确认没有回收消耗牌等交互的原版哨卫战中，"
                      "允许消耗堆里唯一的进阶之灾与晕眩交换顺序。牌的种类、数量、其余牌堆的顺序、"
                      "随机数状态和其他战斗字段仍须相同。此例外不用于搜索去重或起点检查。", "",
                      f"独立回放中出现此类顺序差异的步数为基线 {total['baseInertSteps']}，新版 {total['optInertSteps']}。", ""])
    if "forkUs" in first:
        lines.extend(["## 搜索内部计数", "",
                      "前三列是普通分支内的累计分项耗时，各项不覆盖完整搜索。回放、选牌和调度等费用仍计入总体耗时。"
                      "分支剪枝包括整条分支和无需结算的结束回合。", "",
                      "| 版本 | 复制 ms | 动作 ms | 摘要 ms | 复用父状态 | 分支剪枝 | 暂存剪枝 | 胜局复核 | 单次复制恢复 | 回退 |",
                      "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|"])
        for variant, label in (("base", "基线"), ("opt", "优化")):
            counts = [sum(pair[variant].get(k, 0) for pair in summary["records"]) for k in COUNTERS]
            cells = [f"{n/1000:.3f}" if i < 3 else str(n) for i, n in enumerate(counts)]
            lines.append("| " + label + " | " + " | ".join(cells) + " |")
        lines.append("")
    if any("proposals" in p["opt"] for p in summary["records"]):
        lines.extend(["## 多回合规划", "",
                      "数值候选和回合起点单列统计，不与原生束搜索节点混算。探测与复核均在原生引擎中完成。"
                      "复核不通过时丢弃整条建议并回退，复核耗时仍计入总耗时。", "",
                      "| 场景 | 数值候选 | 展开起点 | 探测回合 | 复核 | 拒绝 | 探测 ms | 规划 ms | 复核 ms |",
                      "|---|---:|---:|---:|---:|---:|---:|---:|---:|"])
        for name in summary["cases"]:
            group = [p["opt"] for p in summary["records"] if p["case"] == name]
            counts = [sum(r.get(k, 0) for r in group) for k in PLANNER_COUNTERS]
            cells = [f"{n/1000:.3f}" if i >= 5 else str(n) for i, n in enumerate(counts)]
            lines.append("| " + escape(name) + " | " + " | ".join(cells) + " |")
        lines.append("")
    if total["failedPairs"]:
        lines.extend(["## 未通过的配对", ""])
        for p in summary["records"]:
            if p["issues"]:
                lines.append(f"- {escape(p['case'])} 第 {p['rep'] + 1} 次，{'，'.join(p['issues'])}。")
    return "\n".join(lines) + "\n"


def main(argv=None):
    parser = argparse.ArgumentParser(description="生成单场战斗 BENCH 配对报告和同名 JSON 摘要")
    parser.add_argument("log", type=Path)
    parser.add_argument("--out", type=Path, default=Path("build/report.md"))
    parser.add_argument("--repeats", type=int)
    parser.add_argument("--scenarios", type=int)
    parser.add_argument("--solver-sha256")
    args = parser.parse_args(argv)
    output = args.out.with_suffix(".json")
    try:
        if len({path.resolve() for path in (args.log, args.out, output)}) != 3:
            raise ValueError("输入日志、Markdown 与 JSON 路径必须互不相同")
        with args.log.open(encoding="utf-8-sig") as stream:
            summary = summarize(stream)
        if args.solver_sha256 is not None:
            if not re.fullmatch("[0-9a-fA-F]{64}", args.solver_sha256):
                raise ValueError("无效的 JAR 指纹")
            summary["solverSha256"] = args.solver_sha256.upper()
        if args.scenarios is not None and len(summary["cases"]) != args.scenarios:
            raise ValueError("场景数量不完整")
        if args.repeats is not None and any(s["pairs"] != args.repeats for s in summary["cases"].values()):
            raise ValueError("有场景未完成预定的重复次数")
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(markdown(summary), encoding="utf-8")
        output.write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    except (ValueError, OSError) as error:
        print(f"无法生成配对报告，{error}", file=sys.stderr)
        return 2
    print(f"{args.out} | {output} | {summary['overall']['pairs']} pairs | {speed(summary['overall'])}")
    return 0 if summary["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
