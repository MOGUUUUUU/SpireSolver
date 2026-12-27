"""Read a complete -Mode belt run. Optional --prior compares scores only."""
import argparse
from collections import Counter
import json
from pathlib import Path
import re
import sys

if __package__:
    from . import qualification as q, report
else:
    import qualification as q, report


CASES = (
    ("red-bag", 103, "StrengthPotion"), ("red-lagavulin", 114, "BlockPotion"),
    ("green-start", 107, "BlockPotion"), ("green-poison", 108, "StrengthPotion"),
    ("blue-start", 109, "StrengthPotion"), ("blue-powers", 116, "BlockPotion"),
    ("purple-start", 111, "BlockPotion"), ("purple-elite", 112, "StrengthPotion"))
TITLES = {
    "red-bag": "铁甲战士 · 背包", "red-lagavulin": "铁甲战士 · 苏醒的乐加维林",
    "green-start": "静默猎手 · 开局牌组", "green-poison": "静默猎手 · 叠毒",
    "blue-start": "故障机器人 · 开局牌组", "blue-powers": "故障机器人 · 能力牌",
    "purple-start": "观者 · 开局牌组", "purple-elite": "观者 · 地精大块头"}
BOTTLES = {"BlockPotion": "格挡药水", "StrengthPotion": "力量药水"}
ROUTES = {"noLoss": "无伤规划", "withLoss": "带伤规划", "native": "原生搜索"}
BELT = re.compile(r"BELT case=([a-z-]+) rep=(\d+) seed=(\d+) potion=(StrengthPotion|BlockPotion) hp=(\d+)")
ENTRY = re.compile(r"BENCH case=([a-z-]+) rep=(\d+) variant=(base|opt) ")
STAMP = re.compile(r"^\d\d:\d\d:\d\d\.\d{3} INFO ")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def score(row):
    return (row["hp"], -row["potions"], -row["turn"]) if row["win"] else (-1,)


def route(row):
    # The beam can retain counters from a planner probe. Only the returned
    # path tells us which algorithm supplied the answer.
    if row["path"] == "beam":
        return "native"
    require(row["path"] == "tactical" and row.get("tactics") in ("settled", "belt"),
            "药水规划路径或结算标记无效")
    return "noLoss" if row["tactics"] == "settled" else "withLoss"


def group(rows):
    return dict(q.group(rows),
                improved=sum(score(r["opt"]) > score(r["base"]) for r in rows),
                drinks=sum(r["opt"]["potions"] for r in rows),
                **{key: sum(route(r["opt"]) == key for r in rows) for key in ROUTES})


def _budget(run, digest, audit=False, only=""):
    expected = dict(mode="belt", baseline="v030", solverSha256=digest, only=only, groups="",
                    audit=audit, checkResume=False, strict=False, continueNoWin=False,
                    varyDecks=False, rawSpine=False, exactAttrition=False, phaseMs=0,
                    phaseWidth=0, phaseSafety=0)
    if audit:
        require(isinstance(run.get("against"), str) and type(run.get("trace")) is bool and
                type(run.get("requireWin")) is bool and (not only or only in TITLES), "审计条件无效")
    else:
        expected.update(against="", trace=False, requireWin=False)
    for k, value in expected.items():
        require(type(run.get(k)) is type(value) and run[k] == value, f"运行条件不符，{k}")
    budget = {k: run[k] for k in ("sliceMs", "budgetMs", "nodeLimit", "seedOffset", "seedStep", "repeats")}
    require(all(type(v) is int and v >= 0 for v in budget.values()) and
            1 <= run["repeats"] <= 100 and run["sliceMs"] > 0 and run["budgetMs"] >= 300, "预算无效")
    return budget


def _events(lines, count, audit=False):
    events = []
    for line in lines:
        msg = STAMP.sub("", line)
        if msg.startswith(("BELT ", "BENCH case=", "AUDIT case=", "BENCH DONE", "AUDIT DONE",
                           "HARNESS ready", "HARNESS complete")):
            events.append(msg)
    done = "AUDIT" if audit else "BENCH"
    require(len(events) == 3 + (2 if audit else 3)*count and events[0] == "HARNESS ready belt" and
            events[-2] == f"{done} DONE pairs={count} failures=0" and events[-1] == "HARNESS complete" and
            sum(s.startswith("# sts1-solver log ") for s in lines) == 1, "需要一次完整的药水场景运行")
    return events[1:-2]


def _opening(run, info, fixture, rep):
    name, start, bottle = fixture
    seed = start + run["seedOffset"] + rep * run["seedStep"]
    meta = BELT.fullmatch(info)
    require(meta and meta.groups()[:4] == (name, str(rep), str(seed), bottle)
            and int(meta[5]) > 0, "起点或药水次序无效")
    return seed, int(meta[5])


def _result(run, name, seed, hp, variant, r):
    keys = dict(seed=seed, suite="field", baseline="v030", opening="committed", spine="shared",
                budgetMs=run["budgetMs"], sliceMs=run["sliceMs"], nodeLimit=run["nodeLimit"],
                clean=1, verified=1, errors=0)
    require(all(r.get(k) == v for k, v in keys.items()) and
            "lossMode" not in r and "deckKey" not in r and r["us"] > 0 and r["slices"] > 0 and
            re.fullmatch("[a-zA-Z0-9_-]{43}", r["rootKey"]), f"{name} 起点、预算或复核失败")
    q.check_evidence(r)
    require(r["potions"] in (0, 1), f"{name} 使用药水数量不符")
    kind = route(r)
    if kind != "native":
        require(variant == "opt" and r["win"] == 1 and r["paused"] == 0,
                f"{name} 规划路线必须完整获胜")
        require((r["hp"] == hp if kind == "noLoss" else 0 < r["hp"] < hp),
                f"{name} 终局生命与{ROUTES[kind]}标记不符")


def verify(run, text, stored, digest):
    budget = _budget(run, digest)
    lines = text.splitlines()
    result = report.summarize(lines)
    result["solverSha256"] = digest
    require(json.dumps(result, sort_keys=True) == json.dumps(stored, sort_keys=True), "记录与原始日志或 JAR 不一致")
    pairs = result["records"]
    require(len(pairs) == run["repeats"] * len(CASES), "药水场景数量不符")
    events = _events(lines, len(pairs))
    for index, row in enumerate(pairs):
        rep, i = divmod(index, len(CASES))
        name, _, bottle = CASES[i]
        info, left, right = events[index*3:index*3+3]
        seed, hp = _opening(run, info, CASES[i], rep)
        require(row["case"] == name and row["rep"] == rep, "起点或药水次序无效")
        order = ("base", "opt") if (rep + i) % 2 == 0 else ("opt", "base")
        for variant, msg in zip(order, (left, right)):
            header = ENTRY.match(msg)
            require(header and header.groups() == (name, str(rep), variant), "未轮换先后次序")
            _result(run, name, seed, hp, variant, row[variant])
        row.update(openingHp=hp, bottle=bottle)
    groups = {"全部": group(pairs)}
    for kind, title in BOTTLES.items():
        groups[title] = group([row for row in pairs if row["bottle"] == kind])
    for key, title in ROUTES.items():
        groups[title] = group([row for row in pairs if route(row["opt"]) == key])
    cases = {name: group([row for row in pairs if row["case"] == name]) for name, _, _ in CASES}
    return dict(solverSha256=digest, passed=result["passed"], budget=budget, groups=groups, cases=cases, records=pairs)


def read(directory, report_path=None):
    directory = Path(directory)
    def obj(path):
        return json.loads(path.read_text(encoding="utf-8-sig"))
    return verify(obj(directory / "run.json"),
                  (directory / "home" / "sts1-battle-solver" / "solver.log").read_text(encoding="utf-8-sig"),
                  obj(report_path or directory / "report.json"), q.build_digest(directory))


def verify_audit(run, text, rows, digest, reference=None, only=""):
    """Bind single-sided measurements to the log before audit.compare scores them."""
    _budget(run, digest, audit=True, only=only)
    fixtures = [case for case in CASES if not only or case[0] == only]
    require(len(rows) == len(fixtures)*run["repeats"], "药水审计数量不符")
    events = _events(text.splitlines(), len(rows), audit=True)
    require(not run["against"] or reference is not None, "缺少指定的参考报告")
    old = {} if reference is None else {(p["case"], p["rep"]): p for p in reference["records"]}
    for index, row in enumerate(rows):
        rep, i = divmod(index, len(fixtures))
        name = fixtures[i][0]
        info, msg = events[index*2:index*2+2]
        seed, hp = _opening(run, info, fixtures[i], rep)
        require(msg.startswith(f"AUDIT case={name} rep={rep} variant=opt "), "药水审计次序无效")
        raw = msg[len("AUDIT "):]
        fields = report.fields(raw, [])
        # The CSV header is the union of fields across returned paths.
        require({k: v for k, v in row.items() if v != ""} == dict(fields, solverSha256=digest),
                "审计 CSV 与原始日志或 JAR 不一致")
        needed = report.FIELDS + ["seed", "budgetMs", "sliceMs", "nodeLimit", "slices",
                                  "paused", "errors", "terminalLine"]
        if fields.get("path") == "tactical":
            needed += ["attempts", "rejected", "samples", "proposals", "rounds"]
        r = report.fields(raw, needed)
        _result(run, name, seed, hp, "opt", r)
        require(not run["requireWin"] or r["win"], f"{name} 未获胜")
        if r["path"] == "beam":
            require(r["nodes"] > 0, f"{name} 原生搜索未展开节点")
        else:
            require(r["attempts"] == 1 and r["rejected"] == 0 and
                    min(r["samples"], r["proposals"], r["rounds"]) > 0,
                    f"{name} 缺少规划或复核证据")
        if reference is not None:
            previous = old.get((name, rep))
            require(previous and previous.get("openingHp", hp) == hp and
                    previous.get("bottle", fixtures[i][2]) == fixtures[i][2], f"{name} 参考开局不符")
            for variant in ("base", "opt"):
                saved = previous[variant]
                _result(run, name, seed, hp, variant, saved)
                require(saved["rootKey"] == r["rootKey"], f"{name} 参考开局指纹不符")


def check_audit(directory, rows, reference=None, only=""):
    run = json.loads((directory / "run.json").read_text(encoding="utf-8-sig"))
    log = directory / "home" / "sts1-battle-solver" / "solver.log"
    verify_audit(run, log.read_text(encoding="utf-8-sig"), rows, q.build_digest(directory), reference, only)


def compare(current, prior):
    require(current["budget"] == prior["budget"] and len(current["records"]) == len(prior["records"]),
            "两次运行条件不同")
    improved, regressions = 0, []
    by_case = {name: dict(failedPairs=0, improved=0, regressed=0) for name, _, _ in CASES}
    resolved = new_failures = baseline_changes = 0
    for a, b in zip(prior["records"], current["records"]):
        require(q.identity(a) == q.identity(b) and
                all(a[k] == b[k] for k in ("rep", "openingHp", "bottle")), "前后版本的战斗起点不同")
        stats = by_case[a["case"]]
        stats["failedPairs"] += bool(a["issues"])
        resolved += bool(a["issues"]) and not b["issues"]
        new_failures += bool(b["issues"]) and not a["issues"]
        baseline_changes += score(a["base"]) != score(b["base"])
        if score(b["opt"]) > score(a["opt"]):
            improved += 1
            stats["improved"] += 1
        if score(b["opt"]) < score(a["opt"]):
            stats["regressed"] += 1
            regressions.append(dict(case=b["case"], seed=b["opt"]["seed"],
                                    before=score(a["opt"]), after=score(b["opt"])))
    current["prior"] = dict(solverSha256=prior["solverSha256"], improved=improved, regressions=regressions,
                            failedPairs=sum(s["failedPairs"] for s in by_case.values()),
                            issueCounts=dict(Counter(issue for row in prior["records"] for issue in row["issues"])),
                            optWins=sum(a["opt"]["win"] for a in prior["records"]),
                            resolved=resolved, newFailures=new_failures, baselineChanges=baseline_changes,
                            cases=by_case)
    current["passed"] = current["passed"] and not regressions


def markdown(data):
    b = data["budget"]
    all_rows = data["groups"]["全部"]
    prior = data.get("prior")
    text = ["# 允许用药时的进阶 20 单敌测试", "", "构建 SHA-256 " + data["solverSha256"], "",
            f"本次共 {all_rows['pairs']} 组配对，覆盖 {all_rows['distinctStarts']} 个不同起点。"
            f"同批次基线获胜 {all_rows['baseWins']} 场，本版获胜 {all_rows['optWins']} 场。"
            f"未通过配对核验的有 {all_rows['failedPairs']} 组。", "",
            "四名角色各两个原生开局预设。每局在第一个药水槽装入一瓶可选的格挡或力量药水，保留实际开局生命、牌序、遗物及意图。"
            "模拟仅启用 BaseMod 和本模组的列表。每轮交替两种算法的先后顺序，保留未找到胜局及转回原生搜索的场次。", "",
            f"种子偏移 {b['seedOffset']}，步长 {b['seedStep']}，重复 {b['repeats']} 轮。"
            f"每次预算 {b['budgetMs']} 毫秒，分片 {b['sliceMs']} 毫秒，原生节点上限 {b['nodeLimit'] or '不限'}。"
            "计时止于首次返回或暂停，包含出解前的原生复核，另一次独立回放不计时。", "",
            "## 本次运行与 v030 基线", "",
            "箭头左侧为 v030，右侧为本版。配对先比较胜负，双方获胜时依次比较终局生命较高、用药较少、胜利回合较早。"
            "评分提高包含基线未胜而本版获胜的场次。双方均未获胜时只核验合法性。"
            "两种药水和三类返回路径分别覆盖全部场次，不能交叉相加。", "",
            "| 分组 | 次数 | 胜场 | 累计秒 | 整体加速 | 无伤规划 | 带伤规划 | 原生搜索 | 本版喝药 | 评分提高 | 未通过 |",
            "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|"]
    for name, g in data["groups"].items():
        factor = f"{g['speedup']:.2f}×" if g["speedup"] else "—"
        text.append(f"| {name} | {g['pairs']} | {g['baseWins']} → {g['optWins']} | "
                    f"{g['baseUs']/1e6:.3f} → {g['optUs']/1e6:.3f} | {factor} | "
                    f"{g['noLoss']} | {g['withLoss']} | {g['native']} | {g['drinks']} | "
                    f"{g['improved']} | {g['failedPairs']} |")
    text.extend(["", "只将最终经原生回放获胜的规划计入无伤或带伤。无伤要求终局生命等于开局生命，带伤要求终局生命低于开局且仍然存活。"
                 "原生搜索包括直接搜索和规划后回退，也可能无伤获胜。按返回路径分组的速度只适用于对应场次。"])
    if prior:
        reasons = "、".join(f"{issue} {n} 次" for issue, n in prior["issueCounts"].items())
        wins = (f"两版各胜 {prior['optWins']} 场" if prior["optWins"] == all_rows["optWins"]
                else f"胜场从 {prior['optWins']} 变为 {all_rows['optWins']}")
        text.extend(["", "## 与上一构建比较", "", "上版 SHA-256 " + prior["solverSha256"], "",
                     f"分别与同批次 v030 比较，上版未通过 {prior['failedPairs']} 组，本版未通过 {all_rows['failedPairs']} 组。"
                     + (f"上版记录到{reasons}。" if reasons else "") +
                     f"其中 {prior['resolved']} 组由未通过变为通过，{prior['newFailures']} 组新增未通过。"
                     f"两批基线成绩不同的配对有 {prior['baselineChanges']} 组。", "",
                     f"直接比较相同预算、相同起点下两个构建的优化算法，{wins}，"
                     f"评分提高 {prior['improved']} 次，退步 {len(prior['regressions'])} 次。跨构建不比较耗时。"])
    text.extend(["", "## 各角色与场景", "",
                 "| 场景 | 药水 | 次数 | 胜场 v030 → 本版 | 无伤规划 | 带伤规划 | 原生搜索 | 本版未通过 |"
                 + (" 上版未通过 | 较上版提高 | 较上版退步 |" if prior else ""),
                 "|---|---|" + "---:|" * (9 if prior else 6)])
    for name, _, bottle in CASES:
        g = data["cases"][name]
        line = (f"| {TITLES[name]}（`{name}`） | {BOTTLES[bottle]} | {g['pairs']} | "
                f"{g['baseWins']} → {g['optWins']} | {g['noLoss']} | {g['withLoss']} | "
                f"{g['native']} | {g['failedPairs']} |")
        if prior:
            old = prior["cases"][name]
            line += f" {old['failedPairs']} | {old['improved']} | {old['regressed']} |"
        text.append(line)
    if all_rows["failedPairs"]:
        text.extend(["", "## 同批次未通过的配对", ""])
        for row in data["records"]:
            if row["issues"]:
                text.append(f"- `{row['case']}` 第 {row['rep']+1} 轮，种子 {row['opt']['seed']}，"
                            + "、".join(row["issues"]) + "。")
    if prior and prior["regressions"]:
        text.extend(["", "## 相对上版评分退步的配对", ""])
        text.extend(f"- `{row['case']}` 种子 {row['seed']}。" for row in prior["regressions"])
    text.extend(["", "核验" + ("通过。" if data["passed"] else "未通过。"), ""])
    return "\n".join(text)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--report", type=Path, help="配对报告 JSON，默认使用运行目录内的 report.json")
    parser.add_argument("--prior", type=Path, help="同协议、同起点的上一个构建目录")
    args = parser.parse_args(argv)
    try:
        data = read(args.directory, args.report)
        if args.prior:
            compare(data, read(args.prior))
        (args.directory / "belt.md").write_text(markdown(data), encoding="utf-8")
        (args.directory / "belt.json").write_text(json.dumps(data, ensure_ascii=False, indent=2)+"\n", encoding="utf-8")
    except (ValueError, KeyError, TypeError, OSError, IndexError) as e:
        print(f"无法复核两种药水的测试，{e}", file=sys.stderr)
        return 2
    print(markdown(data))
    return 0 if data["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
