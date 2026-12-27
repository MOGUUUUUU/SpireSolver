"""Summarize the origin of routes returned by Gameplay.finishQuick, offline."""
import argparse
from collections import Counter
import json
from pathlib import Path
import re
from statistics import median
import sys


# This is the reason on the *returned plan*. A refinement can retain the
# previous plan. Never infer attempted algorithms or verification from it.
TYPES = {
    "tactical": "多回合规划", "phase": "分裂规划", "attrition": "持久战未胜",
    "kernel": "短局", "recovery": "当回合回复", "bound": "原生搜索提前收束",
    "beam": "原生束搜索", "unknown": "其他或未知",
}
PLANNERS = ("tactical", "phase", "attrition")
BEAM = {"win", "no-live-branches", "layers", "time", "nodes", "stopped"}
GATES = {
    "accepted": "已进入普通规划", "no-loss": "可选药水无伤搜索", "belt-duel": "单瓶药水规划", "mods": "模组组合",
    "rules": "游戏模式或结算状态", "player": "角色或牌堆大小", "powers": "能力、姿态、能量或充能球",
    "relics": "遗物", "belt": "药水组合或策略", "enemies": "敌人或意图", "cards": "牌面或牌堆",
    "refine": "继续优化", "disabled": "关闭规划", "not-tried": "未尝试或已提前收束",
}
DECISION = re.compile(r"quick planner: gate=([a-z-]+) path=([a-z-]+) retained=(true|false)")
HEADER = re.compile(r"# sts1-solver log v2 utf-8 .* instance=main .+")
LOG = re.compile(r"\d\d:\d\d:\d\d\.\d{3} (INFO|WARN|ERROR) (.*)")
OPEN = re.compile(r"(quick|replan) search: started, budget=\d+ms narrow=(?:false|true) .+")
ANSWER = re.compile(
    r"solve: QUICK (win|escape|no-win) splits=-?\d+ deepest=-?\d+ hpLoss=-?\d+"
    r" potions=(\d+) potionHp=-?\d+ saves=\d+ complete=(true|false) turns=-?\d+"
    r" nodes=\d+ totalNodes=\d+ expansions=\d+ totalExpansions=\d+"
    r" passes=\d+ \d+ms reason=([-\w]+) layers=\d+ maxBranch=\d+"
    r" deferred=\d+ promoted=\d+ ascension=\d+")
WALL = re.compile(r"solve wall clock: (\d+)ms \(sliced\)")


def group(rows):
    times = sorted(ms for _, _, ms in rows)
    return dict(answers=len(rows), winPlans=sum(w for _, w, _ in rows),
                medianMs=median(times) if times else None,
                p95Ms=times[(95 * len(times) - 1) // 100] if times else None)


def summarize(lines):
    fresh, resumed = [], []
    counts, gates = Counter(), Counter()
    active = pending = decision = None
    header = harness = False
    for raw in lines:
        line = raw.rstrip("\r\n")
        if line.startswith("# sts1-solver log "):
            if header or not HEADER.fullmatch(line):
                raise ValueError("需要单进程的 v2 主日志，不能拼接多个文件")
            header = True
            continue
        if not header:
            if line.strip():
                raise ValueError("未找到 v2 主日志头")
            continue
        m = LOG.fullmatch(line)
        if not m:
            continue
        level, body = m.groups()
        if level == "WARN":
            if re.match(r"step \d+ came out differently than predicted ", body):
                counts["driftWarnings"] += 1
            elif body.startswith("quick search: LIVE STATE CHANGED"):
                counts["liveChanges"] += 1
            elif body.startswith(("Planner unavailable,", "Fast route unavailable")):
                counts["plannerWarnings"] += 1
            continue
        if level != "INFO":
            continue
        if body.startswith(("HARNESS ready ", "BENCH case=", "AUDIT case=")):
            harness = True
        if body.startswith("solve: cache hit,"):
            counts["cache"] += 1
        if body.startswith("quick search: PAUSED "):
            counts["pauses"] += 1
        opened = OPEN.fullmatch(body)
        if opened or body.startswith("quick search: RESUMED "):
            counts["starts"] += 1
            active = opened[1] if opened else "resume"
            pending = None
            continue
        if body.startswith("solve: "):
            if not body.startswith("solve: QUICK "):
                active = pending = None
                continue
            found = ANSWER.fullmatch(body)
            if not active or pending or not found:
                counts["invalidSummaries"] += 1
                active = pending = None
                continue
            status, potions, complete, reason = found.groups()
            if (status == "win") != (complete == "true"):
                counts["invalidSummaries"] += 1
                active = pending = None
                continue
            path = "beam" if reason in BEAM else reason if reason in TYPES else "unknown"
            pending = (path, status == "win")
            decision = None
        elif pending and body.startswith("quick planner:"):
            check = DECISION.fullmatch(body)
            # Route origin and the search used on this invocation can differ.
            # Do not expose arbitrary strings from an untrusted input file.
            if check and check[1] in GATES and check[2] in TYPES and decision is None:
                decision = (check[1], check[2], check[3] == "true")
            else:
                decision = ()
        elif body.startswith("solve wall clock:"):
            stamp = WALL.fullmatch(body)
            if stamp and active and pending:
                (resumed if active == "resume" else fresh).append((*pending, int(stamp[1])))
                counts["replans"] += active == "replan"
                if active != "resume" and decision:
                    gate, via, retained = decision
                    gates[gate] += 1
                    counts["retained"] += retained
                    if gate == "no-loss" and via == "tactical" and pending == ("tactical", True):
                        counts["saved" if potions == "0" else "spent"] += 1
                    if gate == "belt-duel" and via == "tactical" and pending == ("tactical", True):
                        counts["duelSaved" if potions == "0" else "duelSpent"] += 1
            active = pending = None
    if not header:
        raise ValueError("未找到 v2 主日志头")
    return dict(
        harness=harness, fresh=group(fresh), resumed=group(resumed),
        checks=dict(gates), retained=counts["retained"], saved=counts["saved"], spent=counts["spent"],
        duelSaved=counts["duelSaved"], duelSpent=counts["duelSpent"],
        origin={k: group([r for r in fresh if r[0] == k]) for k in TYPES},
        plannerResults=sum(path in PLANNERS for path, _, _ in fresh),
        missing=counts["starts"] - len(fresh) - len(resumed),
        **{k: counts[k] for k in ("starts", "cache", "pauses", "replans", "driftWarnings",
                                  "liveChanges", "plannerWarnings", "invalidSummaries")})


def report(info):
    if info["harness"]:
        yield "检测到测试引擎标记。以下是测试记录，不能用来描述玩家实战。"
    a = info["fresh"]["answers"]
    p = info["plannerResults"]
    yield f"新搜索返回 {a} 次（含自动重算 {info['replans']} 次），其中 {p} 次返回多回合、分裂或持久战规划结果。"
    if a:
        yield "返回路线来源 | 次数 | 胜局建议 | 中位耗时 ms | P95 ms"
        for path, g in info["origin"].items():
            if g["answers"]:
                yield (f"{TYPES[path]} | {g['answers']} | {g['winPlans']} | "
                       f"{g['medianMs']} | {g['p95Ms']}")
    gates = info["checks"]
    if gates:
        yield f"新搜索中有 {sum(gates.values())} 条规划检查记录，按首次受限项或检查结果统计。"
        yield "、".join(f"{name} {gates[key]}" for key, name in GATES.items() if key in gates)
        if "no-loss" in gates:
            yield (f"允许用药的 {gates['no-loss']} 次无伤尝试中，"
                   f"{info['saved']} 次保留药水，{info['spent']} 次用药后无伤获胜，其余转入原生搜索或暂停。")
        if "belt-duel" in gates:
            yield (f"单瓶药水规划 {gates['belt-duel']} 次，其中 {info['duelSaved']} 次保留药水获胜，"
                   f"{info['duelSpent']} 次用药后获胜，其余转入原生搜索或暂停。")
        if info["retained"]:
            yield f"继续优化保留了 {info['retained']} 次原路线。"
    yield (f"续算返回 {info['resumed']['answers']} 次，缓存命中 {info['cache']} 次，暂停 {info['pauses']} 次，"
           f"未配齐结果的启动 {info['missing']} 次，无法归入统计的结果行 {info['invalidSummaries']} 条。")
    yield (f"日志提醒记录了 {info['plannerWarnings']} 条规划异常、{info['liveChanges']} 条搜索中局面变化、"
           f"{info['driftWarnings']} 条执行偏离。")
    yield ("同一场可多次搜索。胜局建议不代表实际取胜。来源按返回的路线统计，继续优化可能保留原路线。"
           "计时含画面调度，不含最初捕获现场。单份日志不能计算相对提速。")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("file", type=Path, help="一份原始 solver.log 文件")
    parser.add_argument("--json", action="store_true", help="仅输出汇总 JSON")
    args = parser.parse_args(argv)
    try:
        with args.file.open(encoding="utf-8-sig") as stream:
            data = summarize(stream)
    except (OSError, ValueError):
        print("无法读取一份完整的 v2 主日志。请检查文件、UTF-8 编码和日志头。", file=sys.stderr)
        return 2
    print(json.dumps(data, ensure_ascii=False, indent=2) if args.json else "\n".join(report(data)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
