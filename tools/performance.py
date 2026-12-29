"""Generate the Chinese performance chapter from one verified release, without running Java."""
import argparse
from collections import Counter
import csv
import io
import json
import os
from pathlib import Path
import re
import sys
from zipfile import BadZipFile

if __package__:
    from . import dashboard, qualification as q, release, report
else:
    import dashboard, qualification as q, release, report


MAIN = {
    "复杂战斗": ("complex", "complex-independent"),
    "进阶 20 开局": ("field", "field-extra"),
    "进阶 20 第二回合": ("midfight",),
}
OUTSIDE = ("challenge", "varied", "catalog", *q.FIXED_BATCHES)
AUDITS = {"resume": "暂停与恢复", "boss-win": "首领指定胜局", "attrition": "乐加维林持久战"}


def environment():
    """Record what can be checked on this host. The reports have no machine metadata."""
    cpu = "未读取"
    if os.name == "nt":
        import winreg
        try:
            with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE,
                                r"HARDWARE\DESCRIPTION\System\CentralProcessor\0") as key:
                name = winreg.QueryValueEx(key, "ProcessorNameString")[0].strip()
                if re.fullmatch(r"[A-Za-z0-9 .()@+\-]{1,120}", name):
                    cpu = name
        except OSError:
            pass

    def java(home, *parts):
        if home:
            try:
                text = Path(home, *parts, "release").read_text(encoding="utf-8-sig")
                match = re.search(r'^JAVA_VERSION="([0-9._+\-]+)"$', text, re.M)
                if match:
                    return match[1]
            except OSError:
                pass
        return "未读取"

    jvm = java(os.getenv("ProgramFiles(x86)"), "Steam", "steamapps", "common", "SlayTheSpire", "jre")
    return f"CPU {cpu}，Steam 游戏 JVM {jvm}，编译 JDK {java(os.getenv('JAVA_HOME'))}"


def verify_metadata(directory, name, expected):
    saved = json.loads((directory / (name + ".json")).read_text(encoding="utf-8-sig"))
    # A holdout can also be produced by the older -Suite challenge -ChallengeSeed 77118823.
    # The fixed offset and exact grid have already been validated as a holdout by add_reports.
    if (expected.get("suite") == "holdout" and isinstance(saved, dict)
            and saved.get("suite") == "challenge" and saved.get("challengeOffset") == q.HOLDOUT_OFFSET
            and list(saved["groups"]) == ["新种子合计"]):
        saved.update(suite="holdout", groups={"独立留出集合计": saved["groups"]["新种子合计"]})
    if saved != expected:
        raise ValueError(f"{directory} 的 {name}.json 与复核结果不一致")


def read_verified(full, *, challenge=None, varied=None, catalog=None, holdout=None, validation=None, coverage=None, crosscheck=None, shuffle=None):
    """Use the release gate, including its cross-suite root and separate CSV audit checks."""
    digest = release.verify_jar((full / "solver.jar").read_bytes())
    files, roots, suites, runs, audits = {}, {}, {}, {}, {}
    for label, folder in (("full", full), ("challenge", challenge), ("varied", varied),
                          ("catalog", catalog), ("holdout", holdout), ("validation", validation),
                          ("crosscheck", crosscheck), ("shuffle", shuffle)):
        if folder is None:
            continue
        try:
            meta = release.add_reports(folder, label, digest, files, roots)
            verify_metadata(folder, "qualification", meta)
        except (ValueError, KeyError) as exc:
            raise ValueError(f"{label} 未通过复核，{exc}") from exc
        suites[label] = meta
        # Read only the checked, in-memory copies, never unrelated files from dist.
        runs[label] = {}
        for name in q.SUITES[label]:
            stem = dashboard.stem(label, name)
            rows = json.loads(files[f"{stem}-{release.LABEL}.json"])["records"]
            if any(p[v]["us"] <= 0 for p in rows for v in ("base", "opt")):
                raise ValueError(f"{stem} 存在无效计时")
            runs[label][name] = rows
        primary = selected(label, runs[label])
        if len({q.identity(p) for p in primary}) != len(primary) or label == "full" and len(primary) != 692:
            raise ValueError(f"{label} 出现重复起点或主样本不完整")
        prefix = "" if label == "full" else label + "-"
        for name in AUDITS:
            key = f"{prefix}{name}"
            raw = files[f"{key}-{release.LABEL}.csv"].decode("utf-8-sig")
            audits[key] = list(csv.DictReader(io.StringIO(raw, newline="")))
    q.disjoint_batches({k: v["challengeOffset"] for k, v in suites.items()
                        if k == "challenge" or k in q.FIXED_BATCHES})
    execution_name = f"execution-{release.LABEL}.json"
    if execution_name in files:
        audits["execution"] = json.loads(files[execution_name])
    checks = None
    if coverage:
        checks = release.checked_coverage(coverage, digest, files)
        verify_metadata(coverage, "coverage", checks)
        files[f"coverage-{release.LABEL}.json"] = release.as_json(checks)
    audits["evidence"] = release.portable.evidence_digest(files)
    return suites, runs, audits, checks


def selected(label, runs):
    keys = dashboard.PRIMARY if label == "full" else (k for k in runs if k != "guards")
    return q.joined(runs, keys)


def fixed_scope(runs):
    """Keep repeated controls visible alongside one observation per opening."""
    # Select by protocol before looking at scores or timings. Prefer the main
    # complex run over its duplicates in the mixed or repeated controls.
    ordered = []
    for label in ("full", *OUTSIDE):
        if label not in runs:
            continue
        for key in q.SUITES[label]:
            if key in ("complex-time", "time") or key.endswith("-continue"):
                continue
            ordered.extend(runs[label][key])
    by_start = {}
    for pair in ordered:
        by_start.setdefault(q.identity(pair), pair)
    return list(by_start.values()), ordered


def fixed_notes(runs):
    distinct, all_rows = fixed_scope(runs)
    groups = [("不同起点各一次", distinct), ("含所有重复测量", all_rows)]
    yield "## 加入混合战斗、三哨卫压力测试和保护条件"
    yield ""
    yield ("汇总所有 5,200 节点、20 秒、首次返回或暂停的配对。包含短局、未胜局和回退到原生搜索的场景。"
           "1.5 秒限时组和未胜后自动继续组另列。")
    yield ""
    yield from times(groups)
    yield ""
    slower = sum(p["opt"]["us"] > p["base"]["us"] for p in distinct)
    gained = sum(p["opt"]["win"] and (not p["base"]["win"] or
                 any(p["opt"][k] != p["base"][k] for k in ("hp", "potions", "turn"))) for p in distinct)
    fallback = sum(p["opt"]["path"] == "beam" for p in distinct)
    yield (f"第一行按场景、种子和开局指纹去重。{gained} 场成绩提升，{slower} 场新版更慢，"
           f"{fallback} 场使用原生束搜索。重复起点先取完整测试，再取外部批次。同一批次按预设顺序取第一次，"
           "不按耗时或成绩选取。")
    yield ""
    yield (f"第二行额外计入 {len(all_rows)-len(distinct)} 次重复测量，包括重复的复杂战斗、"
           "混合场景和每批运行的保护条件。这会增加少数原生搜索场景的权重。两行都只代表给定样本。")
    yield ""


def link(title, stem, suffix="md"):
    return f"[{title}](dist/{stem}-{release.LABEL}.{suffix})"


# Rounding must not turn near misses into claims that a threshold was met.
speed = q.speed


def differences(stats):
    return [f"{stats[k+'Delta']:+,}" if stats["bothWins"] else "—" for k in ("hp", "potions", "turn")]


def times(groups, *, split=False, changes=False):
    """All timing groups are slices of matched pairs. Never divide unrelated process times."""
    head = "| 分组 | 配对 | 胜场 | 累计秒 | 整体加速 | 单场中位数 ms | 单场 P95 ms |"
    if split:
        head += " 首轮 | 后续 | 共同胜局 |"
    if changes:
        head += " 生命 / 用药 / 回合差 |"
    yield head
    yield "|---|" + "---:|" * (head.count("|") - 2)
    for name, pairs in groups:
        g = q.group(pairs) if split else report.totals(pairs)

        def metric(key, scale):
            if not pairs:
                return "—"
            values = (g[v + key] for v in ("base", "opt"))
            return " → ".join(f"{n/scale:.4f}" if n % 1 else f"{n/scale:.3f}" for n in values)

        row = (f"| {name} | {len(pairs)} | {g['baseWins']} → {g['optWins']} | {metric('Us', 1e6)} "
               f"| {speed(g['speedup'])} | {metric('MedianUs', 1000)} | {metric('P95Us', 1000)} |")
        if split:
            row += f" {speed(g['firstSpeedup'])} | {speed(g['laterSpeedup'])} | {speed(g['bothWonSpeedup'])} |"
        if changes:
            row += " " + " / ".join(differences(g)) + " |"
        yield row


def quality(groups):
    yield "| 分组 | 新增胜局 | 新版未胜 | 其中规划后暂停 | 共同胜局 | 改善 / 持平 | 生命差 | 用药差 | 回合差 |"
    yield "|---|" + "---:|" * 8
    for name, pairs in groups:
        g = report.totals(pairs)
        both = g["bothWins"]
        # qualification has already rejected lost wins and lower lexicographic scores.
        changed = sum(p["base"]["win"] and p["opt"]["win"] and
                      any(p["base"][k] != p["opt"][k] for k in ("hp", "potions", "turn")) for p in pairs)
        delta = " | ".join(differences(g))
        yield (f"| {name} | {g['optWins'] - both} | {len(pairs)-g['optWins']} | {g['pausedDefeats']} "
               f"| {both} | {changed} / {both-changed} | {delta} |")


def breakdown(pairs):
    """Include tradeoffs that a net HP/potion/turn delta could mask."""
    wins = [(p["base"], p["opt"]) for p in pairs if p["base"]["win"] and p["opt"]["win"]]
    hp = sum(b["hp"] > a["hp"] for a, b in wins)
    saved = sum(b["hp"] == a["hp"] and b["potions"] < a["potions"] for a, b in wins)
    early = sum(b["hp"] == a["hp"] and b["potions"] == a["potions"] and b["turn"] < a["turn"]
                for a, b in wins)
    extra = sum(b["potions"] > a["potions"] for a, b in wins)
    longer = sum(b["turn"] > a["turn"] for a, b in wins)
    return (f"主测试的 {len(wins)} 场共同胜局中，{hp} 场剩余生命更高，{saved} 场同血量少用药，"
            f"{early} 场同血量同用药且更早获胜，{len(wins)-hp-saved-early} 场持平。"
            f"按单项看，{extra} 场用了更多药水，{longer} 场用了更多回合，两项可能重叠。")


def presets(groups):
    for name, pairs in groups:
        by_case = {}
        for p in pairs:
            by_case.setdefault(p["case"], []).append(p)
        yield f"<details><summary>{name} · {len(by_case)} 个预设</summary>"
        yield ""
        yield from times([(f"{dashboard.CASES[case]}（`{case}`）", rows) for case, rows in by_case.items()],
                         changes=True)
        yield ""
        yield "</details>"
        yield ""


def unresolved(groups):
    seeds = []
    for name, pairs in groups:
        losses = Counter(p["case"] for p in pairs if not p["opt"]["win"])
        if losses:
            counts = "、".join(f"{dashboard.CASES[case]} {count} 场" for case, count in losses.items())
            yield f"- {name}未获胜的场景为{counts}。"
            by_opening = {}
            for pair in pairs:
                if not pair["opt"]["win"]:
                    by_opening.setdefault((pair["case"], pair["base"]["opening"]), []).append(pair["base"]["seed"])
            for (case, opening), values in by_opening.items():
                turn = "" if name in MAIN else ("第二回合" if opening == "turn2" else "开局")
                turn = " " + turn if turn else ""
                seeds.append(f"- {name}，`{case}`{turn}，种子为 " + "、".join(map(str, values)) + "。")
    if seeds:
        yield ""
        yield "<details><summary>查看主测试与外部批次全部未胜起点</summary>"
        yield ""
        yield from seeds
        yield ""
        yield "</details>"


def external_notes(suites):
    for key in OUTSIDE:
        if key not in suites:
            continue
        data = suites[key]
        g, = data["groups"].values()
        if key == "catalog":
            detail = (f"进阶 20 的多目标与扩展卡牌场景。复核路线实际打出 {len(g['testedCards'])} 种新增卡牌，"
                      "包含蓝奴隶贩子和三邪教徒战斗。")
        elif key == "varied":
            detail = (f"按卡牌及升级状态去重共 {g['distinctDecks']} 种牌组。"
                      "相同配置分别从开局和第二回合求解，变体只在支持范围内选取。")
        else:
            detail = f"沿用主测试的预设，种子偏移 {data['challengeOffset']}，每轮增加 95047。"
        if key == "challenge" and data["challengeOffset"] == 137420159:
            detail += "开发时已用这批起点排查沉睡乐加维林和史莱姆首领的回退，现按固定种子复测。"
        if key == "validation":
            detail += ("偏移取自主测试首次超过目标后保留的一次构建指纹前七位 `DD379DB` 的十进制值。"
                       "这批种子在额外验证前已固定，与挑战集、独立留出集均无重叠。")
        if key == "shuffle":
            detail += ("偏移取自构建指纹前七位 `8722ECA`。首次检查发现两条三哨卫路线，"
                       "一条少留 1 点生命，另一条多打 1 回合。修复后保留全批回归。")
        if key == "crosscheck":
            detail += ("偏移取自早期构建指纹的前七位 `4CA74F3`。首次对照中发现三哨卫少留生命、"
                       "史莱姆首领少留生命或推迟获胜，此后保留整批回归。这批结果已用于调试。")
        if key == "holdout":
            detail += ("开发中已据此排查三哨卫、史莱姆首领和猎人飞刀的回退。"
                       "这批数据与挑战集没有重叠，现用于回归检查，不能当作首次盲测。")
        yield f"- {link(dashboard.GROUPS[key][0], key+'-qualification')}使用 {g['pairs']} 个起点。{detail}"
    missing = [dashboard.GROUPS[k][0] for k in OUTSIDE if k not in suites]
    if missing:
        yield "- 本次未提供" + "、".join(missing) + "，没有计入相关结果。"


def target_budget(pairs):
    g = report.totals(pairs)
    base, opt = g["baseUs"], g["optUs"]
    yield "## 总耗时与提速目标"
    yield ""
    yield "下表使用同一批主测试的基线总耗时。时间余量为达标所允许的总耗时减去实际耗时，负值表示仍需缩短。"
    yield ""
    yield "| 整体目标 | 新版时间上限 | 实际总耗时 | 时间余量 | 达到该倍数的单场数 |"
    yield "|---|---:|---:|---:|---:|"
    for factor in (100, 1000):
        budget = base / factor
        count = sum(p["base"]["us"] >= factor*p["opt"]["us"] for p in pairs)
        yield (f"| {factor:,}× | {budget/1e6:.4f} 秒 | {opt/1e6:.4f} 秒 | {(budget-opt)/1e6:+.4f} 秒 |"
               f" {count} / {len(pairs)} |")
    yield ""
    outside = opt - sum(p["opt"].get("planUs", 0) for p in pairs)
    if outside > base/1000:
        yield (f"扣除记录到的数值规划用时，现场复制、原生探测、回放与其他步骤合计仍约 {outside/1e6:.3f} 秒。"
               "若这些步骤耗时不变，仅优化数值规划不足以达到整体 1,000 倍。"
               "未做跨语言对照，不能从这里推断采用其他语言的具体收益。")
        yield ""


def slice_notes(pairs):
    """Compare each solve's slowest advance, not the distribution of all frames."""
    if not pairs or any(p[v].get("maxSliceUs", 0) <= 0 for p in pairs for v in ("base", "opt")):
        return
    yield "## 单次计算对操作响应的影响"
    yield ""
    yield ("每场只取最慢一次搜索调用。P95 的样本是各场的最大值。"
           "一次原生结算或回放可能跨过 40 毫秒目标。这里未运行图形界面，不能直接换算游戏帧率。")
    yield ""
    yield "| 版本 | 最慢调用 P95 | 全组最长调用 | 出现超过 40 ms 调用的场数 |"
    yield "|---|---:|---:|---:|"
    for variant, label in (("base", "基线"), ("opt", "新版")):
        times = sorted(p[variant]["maxSliceUs"] for p in pairs)
        p95 = times[(95*len(times) - 1)//100]
        yield (f"| {label} | {p95/1000:.3f} ms | {times[-1]/1000:.3f} ms | "
               f"{sum(t > 40000 for t in times)} / {len(times)} |")
    yield ""


def path_groups(all_runs, main, continued):
    """Same pair weights as the named tables. Never age a control into the primary set."""
    names = {"tactical": "多回合规划", "phase": "分裂阶段规划", "attrition": "持久战未胜",
             "beam": "原生束搜索", "bound": "提前收束", "kernel": "短局",
             "recovery": "当回合回复"}
    for title, batch in (("主测试", main), ("自动继续", continued),
                         ("混合", q.joined(all_runs, ("mixed", "seed1000"))),
                         ("保护条件", all_runs["guards"])):
        by_path = {}
        for pair in batch:
            by_path.setdefault(pair["opt"]["path"], []).append(pair)
        for path, pairs in sorted(by_path.items(), key=lambda item: (-len(item[1]), item[0])):
            yield (f"{title} · {names.get(path, '其他')} `{path}`", pairs)


def measurement_notes(pairs):
    g = report.totals(pairs)
    paths = Counter(p["opt"]["path"] for p in pairs)
    path_counts = "、".join(f"`{k}` {n} 场" for k, n in paths.most_common())
    status = Counter(p["opt"].get("tactics") for p in pairs if p["opt"]["win"])

    def total(k):
        return sum(p["opt"].get(k, 0) for p in pairs)

    yield (f"主测试的新版返回路径包括 {path_counts}。原生束搜索实际展开节点数为基线 {g['baseNodes']:,}、"
           f"新版 {g['optNodes']:,}。新版另记录 {total('proposals'):,} 个数值候选、{total('samples'):,} 个探测回合，"
           f"尝试 {total('attempts'):,} 次原生复核，拒绝 {total('rejected'):,} 次。"
           "候选与束搜索节点单位不同，不能直接相加。")
    yield ""
    yield (f"新版胜局中，{status['settled']} 场在支持的数值模型内完成了搜索，"
           f"{status['limited']} 场受到候选数、搜索深度、束宽或时间的限制，"
           f"{status['phase']} 场通过分裂阶段规划获胜。"
           "搜索完成的标记仅适用于该模型的假设，未穷举原生游戏的全部合法路线。")
    yield ""
    yield (f"新版在原生探测、数值规划和路线复核中分别累计用时 {total('inspectUs')/1e6:.3f} 秒、"
           f"{total('planUs')/1e6:.3f} 秒、{total('replayUs')/1e6:.3f} 秒。"
           "分项只覆盖规划器记录的工作。规划器生成动作建议，由游戏引擎逐步结算。"
           "不支持的机制或未通过复核的候选可转入原生束搜索。")
    yield ""
    yield ("计时后用旧复制器从现场重新捕获起点，再次回放两版路线。逐步比较生命、格挡、能量、回合、敌方生命、"
           "胜负、随机状态及战斗摘要，再检查现场指纹。特定三哨卫场景在满足白名单限制时允许消耗堆内"
           "进阶之灾与晕眩的排列差异。主测试基线与新版分别有 "
           f"{g['baseInertSteps']}、{g['optInertSteps']} 步使用了此规则。")


def reproduction(suites, coverage):
    command = "python -B tools/performance.py $full"
    jobs = ["`full`"]
    for name in OUTSIDE:
        if name in suites:
            arg = f" -ChallengeSeed {suites[name]['challengeOffset']}" if name == "challenge" else ""
            jobs.append(f"`{name}{arg}`")
            command += f" --{name} ${name}"
    if coverage:
        command += " --coverage $coverage"
    yield "## 复现"
    yield ""
    if coverage and coverage["extended"] and all(k in suites for k in OUTSIDE):
        seed = suites["challenge"]["challengeOffset"]
        yield ("完整复测可直接在源码目录运行以下命令。它只构建一次，使用同一份 JAR 检查所有批次和原生执行，"
               "再用这次配对数据复查新版。通过后会更新本地性能报告和压缩包。")
        yield ""
        yield "```powershell"
        yield f".\\verify.ps1 -Suite release -ChallengeSeed {seed}"
        yield "```"
        yield ""
    yield ("若需单独复测各批，在源码目录运行 `.\\verify.ps1 -Suite`，本次使用的参数为" + "、".join(jobs) +
           "。保留每次生成的独立目录，并把路径赋给下方同名变量。")
    if coverage:
        suite = "extended" if coverage["extended"] else "coverage"
        yield f"另用同构建发布的配对报告作为参考，执行 `-Suite {suite}`，将回归目录赋给 `$coverage`。"
    yield "报告生成器复核各目录中的 JAR、原始配对、单版 CSV 及汇总，构建不一致时拒绝生成。"
    yield ""
    yield "```powershell"
    yield command + " --out build/PERFORMANCE.md"
    yield "```"
    yield ""


def markdown(suites, runs, audits, coverage):
    all_runs = runs["full"]
    main = selected("full", all_runs)
    sections = [(label, q.joined(all_runs, keys)) for label, keys in MAIN.items()]
    if main != [p for _, pairs in sections for p in pairs]:
        raise ValueError("主测试口径与离线查看页不一致")
    g = q.group(main)
    verdict = "达到" if g["met100x"] else "未达到"
    slower = sum(p["base"]["us"] < p["opt"]["us"] for p in main)
    fast = sum(p["base"]["us"] >= 100*p["opt"]["us"] for p in main)
    shared = [p for p in main if p["base"]["win"] and p["opt"]["win"]]
    summary = [("主测试合计", main), *sections]
    rounds = [("首轮（rep = 0）", [p for p in main if p["rep"] == 0]),
              ("热启动（rep > 0）", [p for p in main if p["rep"] > 0])]
    external = [(dashboard.GROUPS[k][0], selected(k, runs[k])) for k in OUTSIDE if k in runs]
    combined = main + [p for _, pairs in external for p in pairs]
    if len({q.identity(p) for p in combined}) != len(combined):
        raise ValueError("主测试与外部批次出现重复起点")
    combined_group = [("主测试和外部批次", combined)] if external else []
    controls = [("固定复杂战斗 · 三次合计", q.joined(all_runs, q.TRIALS)),
                ("混合战斗 · 固定节点", q.joined(all_runs, ("mixed", "seed1000")))]
    for name in ("sentries", "guards", "complex-time", "time"):
        controls.append((dashboard.RUN_NAMES[name], all_runs[name]))
    ordinary = q.joined(all_runs, ("complex", "midfight"))
    continued = q.joined(all_runs, ("complex-continue", "midfight-continue"))
    continuation = [("相同起点 · 默认", ordinary), ("相同起点 · 自动继续", continued),
                    ("其中固定复杂战斗", all_runs["complex-continue"]),
                    ("其中第二回合", all_runs["midfight-continue"])]
    found = sum(not a["opt"]["win"] and b["opt"]["win"] for a, b in zip(ordinary, continued))
    lost = sum(a["opt"]["win"] and not b["opt"]["win"] for a, b in zip(ordinary, continued))
    lines = [
        f"# {release.VERSION} · 单场战斗的求解速度与质量", "",
        f"**主测试 {len(main)} 个不同起点，整体加速 {speed(g['speedup'])}，{verdict} 100 倍目标。** "
        f"基线共用 {g['baseUs']/1e6:.3f} 秒，新版共用 {g['optUs']/1e6:.3f} 秒，"
        f"胜场分别为 {g['baseWins']} 场和 {g['optWins']} 场。所有未胜局均计入耗时。", "",
        f"逐场看，{fast} 场达到 100 倍，{slower} 场新版更慢。"
        f"新版有 {len(main)-g['optWins']} 场未找到胜局，其中 {g['pausedDefeats']} 场在复验战败路线后暂停。"
        "主测试衡量首次返回结果的时间，继续搜索的成本单列。**这批结果不能证明全局最优，也不能保证每场都提速。**", "",
        " · ".join((link("离线查看逐场结果", "benchmark", "html"), link("完整分组", "qualification"),
                    link("汇总 JSON", "qualification", "json"), link("构建校验值", "SpireSolver", "sha256"))), "",
        "## 计时与分组", "",
        "表中箭头按基线 → 新版排列。整体加速等于基线总耗时除以新版总耗时。"
        "中位数和 P95 按各版的单场耗时分别计算，P95 取从小到大第 ⌈0.95 × 场次⌉ 项。", "",
        *times(summary + rounds + [("双方均获胜", shared), ("新版未胜", [p for p in main if not p["opt"]["win"]])]), "",
        "主测试的复杂战斗取首批 50 场和另 200 场，进阶 20 开局取两批各 170 场，"
        "第二回合取 102 场。以场景、种子和开局指纹区分起点。后四行是子集，不能重复相加。", "",
        "每个计时进程先给两版各运行一次基础战斗热身。首轮是该进程各预设的第一次正式测量，"
        "仍可能包含即时编译开销。热启动指同一进程的后续轮次，种子可能改变。两者均不包含 JVM 冷启动或游戏加载。", "",
        *target_budget(main), *slice_notes(main), "## 胜负与路线质量", "",
        "质量门槛按胜负、终局生命较高、主动用药较少、获胜回合较早的顺序比较，前项相同才看下一项。"
        "基线胜局全部保留。差值为共同胜局中新版减基线的累计值。双方都未胜时只校验路线合法性，不比较优劣。", "",
        *quality(summary + external + combined_group), "", breakdown(main), "", *unresolved(sections + external), "",
        "## 暂停后继续原生搜索", "",
        "分裂首领和持久战规划可能先给出一条已完整回放的战败路线。默认暂停时可以继续搜索，"
        "未找到胜局并不证明必败。以下自动继续组对同一起点直接接着运行原生束搜索，仍受预算约束。", "",
        *times(continuation), "",
        f"按起点核对两种模式的新版结果，自动继续后有 {found} 场从未胜变为获胜，{lost} 场从获胜变为未胜。"
        "每行加速比仅比较该行进程内的两版耗时，未测量全部 692 场自动继续的成本。", "",
        "## 不同搜索路径的表现", "",
        "按新版最后返回结果的路径拆分，每行仍用同一起点的基线时间作比较。自动继续复用了主测试中的起点。"
        "混合场景和保护条件单列，不计入主测试。各组的路径比例由测试配置决定，不能直接推算玩家的实战平均速度。", "",
        *times(path_groups(all_runs, main, continued)), "",
        "在离线查看页切换到相应分组，搜索路径名即可检查对应记录。"
        "例如 `beam` 表示原生束搜索，可用来检查部分未被数值规划覆盖的局面。", "",
        "## 重复测试、小预算与保护条件", "",
        *times(controls, split=True), "",
        "三次固定复杂战斗在独立进程复用相同的 50 个起点，主测试只取第一次。混合战斗含人为设置的短局。"
        "限时组使用 1.5 秒预算，不设节点上限，复杂组 10 个起点各测 2 轮，混合组 16 个起点各测 3 轮。"
        "后三列是首轮、后续和共同胜局各自的累计加速比。破折号表示没有样本。", "",
        "<details><summary>查看首轮、后续、自动继续与各对照组的路线质量</summary>", "",
        *quality(rounds + continuation + controls), "", "</details>", "",
        "## 外部批次", "",
    ]
    if external:
        lines.extend(["下列批次单独汇总，排除随每批重复执行的保护条件和单版复核，不加入主测试。", "",
                      *times(external + combined_group, split=True), "",
                      "合计行将上面的外部批次和 692 个主测试起点合在一起，按相同的固定节点预算计算。"
                      "这行可用于观察扩大样本后的表现，不参与主测试的达标判定。", ""])
    lines.extend([*external_notes(suites), "", *fixed_notes(runs), "## 各预设与原始记录", "", *presets(sections)])
    for label, batch in runs.items():
        title = "完整测试" if label == "full" else dashboard.GROUPS[label][0]
        rows = []
        for name, pairs in batch.items():
            stem = dashboard.stem(label, name)
            rows.append((link(stem, stem, "json"), pairs))
        lines.extend([f"<details><summary>{title} · 全部 {suites[label]['pairs']} 组配对，按进程查看</summary>",
                      "", *times(rows, split=True), "", "</details>", ""])
    lines.extend(["## 单版复核", "",
                  "每批另做以下复核，CSV 只包含新版，不计算加速比。跨批重复起点不作新增样本。", ""])
    for label in suites:
        title = "完整测试" if label == "full" else dashboard.GROUPS[label][0]
        pieces = []
        for name, caption in AUDITS.items():
            stem = name if label == "full" else label + "-" + name
            rows = audits[stem]
            pieces.append(f"{link(caption, stem, 'csv')} {sum(int(r['win']) for r in rows)}/{len(rows)}")
        lines.append(f"- {title}胜场为" + "、".join(pieces) + "。")
    if "execution" in audits:
        proof = audits["execution"]
        exact = proof["optima"]
        lines.extend(["", f"{link('原生执行测试', 'execution', 'json')}通过 {len(proof['cases'])} 项。"
                      "覆盖自动弃牌、弹窗前后停止、玩家接手、同名强制用药、换药和禁用药水。"
                      "同一开局下分别加入 31 种战斗外遗物和 17 种已禁用的药水，核对出牌和成绩。"
                      "四种能量遗物另测装备、准备和充能后得到的四能量开局。还检查瓶中精灵、药水槽变化和混合药水策略。固定的 9 场回归战另核对开局指纹、已有成绩及旧复制器回放。"
                      "执行测试从实际搜索开始，检查执行直到人工接手或遇到不一致时停止。另有一场同名手牌分隔的战斗，逐步检查所选牌位、面板提示、复制路线和洗牌结果。"
                      "另有两项主动触发模拟副本安装和卸载异常，核对玩家、行动队列、随机流和存档目标能否还原。"
                      "预算测试同时检查普通和首领搜索在超时后续算、转入原生搜索及不限时设置下的剩余时间。"
                      "故意改错首领战的候选检查点和三哨卫路线的末步，分别核对首选成功、备选接替及全部拒绝后的原生回退。"
                      f"敌人预测在 {proof['forecastStarts']} 场共 {proof['forecastFrames']:,} 个回合状态下，"
                      "逐轮比对省略发牌和正常抽弃牌的游戏副本。测试运行在无头游戏环境，未模拟鼠标点击。", "",
                      "### 小型战斗的原生穷举", "",
                      f"四名角色共 {len(exact)} 个小型战斗，原生引擎遍历 {sum(r['nodes'] for r in exact):,} 个节点。"
                      "逐一尝试牌位、所有合法目标、可选药水及结束回合，到达终局才停止分支。"
                      "每一场都核对了最佳成绩和实际路线回放。这些结果只证明对应小局面，不外推到主测试。", "",
                      "| 场景 | 节点 | 胜 / 负分支 | 最深步数 | 最优生命 / 用药 / 回合 | 求解路径 |",
                      "|---|---:|---:|---:|---:|---|"])
        for row in exact:
            lines.append(f"| {row['case']} | {row['nodes']} | {row['wins']} / {row['losses']} | {row['depth']} "
                         f"| {row['hp']} / {row['potions']} / {row['turn']} | {row['path']} |")
    if coverage:
        notes = []
        for key, batch in q.FIXED_RUNS.items():
            amount = sum(coverage["runs"][name]["pairs"] for name in batch if name in coverage["runs"])
            if amount:
                notes.append(f"其中 {amount} 场来自{q.FIXED_BATCHES[key][1]}。")
        note = "".join(notes) if notes else "此组未包含独立留出集。"
        lines.extend(["", f"{link('固定局面回归', 'coverage')}核对 {coverage['pairs']} 场，胜利 {coverage['wins']} 场，"
                      f"其中 {coverage['improved']} 场相对已保存的新版改善，未发现质量回退。"
                      f"回归复用已测起点。{note}"])
    lines.extend(["", "## 计时范围与限制", "",
                  "同一 JAR 内的 v030 基线保留 0.3.0 搜索和状态复制优化。两版使用相同的原生战斗引擎、"
                  "快速收尾、药水策略与动画缓存配置。同一对起点、牌序、随机状态一致，按场景和轮次交替先后，"
                  "不使用整局路线缓存。历史 0.3.0 报告未记录开局指纹，早期无头测试也未补齐界面通常会提交的首次意图。"
                  "这里的比较对象是使用同一开局重新运行的 v030 搜索。", "",
                  "固定预算给原生束搜索 5,200 节点、20 秒保护时限，以 40 ms 为目标切片。"
                  "节点数与时间均为名义预算，收敛、暂停、药水分档和单次动作结算会使实际值不同。"
                  "计时从捕获现场开始，到结束或暂停为止，包括内置回放。搭建场景与额外独立回放不计时。", "",
                  *measurement_notes(main), "",
                  f"生成报告时读取的本机环境为 {environment()}。原始配对文件未记录硬件和 Java 版本，"
                  "在其他机器汇总时应另行确认测试环境。基准使用无头游戏环境，替换图形、音效与平台服务，"
                  "无法代表完整 Steam 流程、其他模组或实际帧率。固定预设的分布与真实玩家牌组不同，"
                  "原生回放也无法排除引擎共享的偏差。", "",
                  f"JAR SHA-256 `{suites['full']['solverSha256']}`。", "", *reproduction(suites, coverage)])
    lines.extend(["", f"<!-- STS1-EVIDENCE {audits['evidence']} -->", ""])
    return "\n".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("full", type=Path)
    for key in (*OUTSIDE, "coverage"):
        parser.add_argument("--" + key, type=Path)
    parser.add_argument("--out", type=Path, help="Output Markdown, defaults to FULL/PERFORMANCE.md")
    args = vars(parser.parse_args(argv))
    output = args.pop("out") or args["full"] / "PERFORMANCE.md"
    try:
        if output.suffix.lower() != ".md":
            raise ValueError("--out 必须为 Markdown 文件")
        text = markdown(*read_verified(**args))
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_bytes(text.encode("utf-8"))
        print(f"Verified performance report | {output}")
        return 0
    except (OSError, ValueError, KeyError, TypeError, IndexError, BadZipFile, csv.Error) as exc:
        print(f"Cannot generate performance report: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
