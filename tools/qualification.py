"""Check a whole run and pool times only from matched pairs on one jar."""
import argparse
import csv
import hashlib
import json
from pathlib import Path
import re
import sys

if __package__:
    from . import audit, report
else:
    import audit, report


TRIALS = ("complex", "complex-run2", "complex-run3")
# Name, suite, expected number of cases, repeats. Only the two explicit
# wall-clock suites use a zero node limit. Keep cold repetitions visible.
FULL = {
    **{key: ("complex", 10, 5) for key in TRIALS},
    "complex-independent": ("complex", 10, 20),
    "field": ("field", 17, 10), "field-extra": ("field", 17, 10),
    "midfight": ("midfight", 17, 6),
    "complex-continue": ("complex", 10, 5),
    "midfight-continue": ("midfight", 17, 6),
    "sentries": ("complex", 1, 100),
    "mixed": ("mixed", 16, 2), "seed1000": ("mixed", 16, 2),
    "complex-time": ("complex", 10, 2), "time": ("mixed", 16, 3),
    "guards": ("guards", 10, 1),
}
CHALLENGE = {"challenge-" + name: (name, count, 10) for name, count in
             (("complex", 10), ("field", 17), ("midfight", 17))}
CHALLENGE["guards"] = FULL["guards"]
HOLDOUT_OFFSET = 77118823
# Paired holdout jobs use challenge-* in their own private run directory.
# Staged reports and combined regression jobs must coexist with the challenge.
# The validation grid was pinned before inspecting any of its outcomes.
# Its offset is the first seven hexadecimal digits of the earlier DD379DBE build.
VALIDATION_OFFSET = 231963099
# A second out-of-sample check exposed lost HP and a slower boss kill.
# Preserve the entire batch, including the previously failing seeds.
CROSSCHECK_OFFSET = 80377075
# Additional seeds where discard order changed HP or delayed a win.
SHUFFLE_OFFSET = 141700810
FIXED_BATCHES = {
    "holdout": (HOLDOUT_OFFSET, "独立留出集"),
    "validation": (VALIDATION_OFFSET, "额外验证集"),
    "crosscheck": (CROSSCHECK_OFFSET, "合并后回归集"),
    "shuffle": (SHUFFLE_OFFSET, "洗牌回归集"),
}
FIXED_RUNS = {
    label: {label + "-" + spec[0]: spec for name, spec in CHALLENGE.items() if name != "guards"}
    for label in FIXED_BATCHES
}
HOLDOUT = FIXED_RUNS["holdout"]
VALIDATION = FIXED_RUNS["validation"]
CROSSCHECK = FIXED_RUNS["crosscheck"]
SHUFFLE = FIXED_RUNS["shuffle"]
RUN_OFFSETS = {name: FIXED_BATCHES[label][0] for label, batch in FIXED_RUNS.items() for name in batch}
VARIED = {"varied-field": ("field", 17, 10), "varied-midfight": ("midfight", 17, 10),
          "guards": FULL["guards"]}
CATALOG = {"catalog": ("catalog", 10, 10), "guards": FULL["guards"]}
CATALOG_CARDS = frozenset(("Bludgeon Clothesline Slice Deflect Dash Sucker_Punch Quick_Slash Backflip "
                           "Beam_Cell Leap Skim Sweeping_Beam Consecrate WheelKick Swift_Strike "
                           "Good_Instincts Finesse Flash_of_Steel").split())
SUITES = {"full": FULL, "challenge": CHALLENGE, "varied": VARIED, "catalog": CATALOG,
          **{label: CHALLENGE for label in FIXED_BATCHES}}
PROTOCOLS = {**FULL, **CHALLENGE, **VARIED, **CATALOG}
for _batch in FIXED_RUNS.values():
    PROTOCOLS.update(_batch)


# The benchmark creates each case in declaration order. Repeated timing
# runs intentionally reuse their seeds. Reject accidental changes to the
# fixed/independent grids before presenting a pooled performance number.
SCENARIOS = {
    "catalog": ("red-heavy red-slaver green-speed green-dash blue-beam blue-cycle "
                "purple-kick purple-group red-group green-nob"),
    "complex": "starter elite silent defect potion boss red-cultist sentries purple-nob forced-fire",
    "field": ("red-start red-nob red-bag red-sentries red-boss disabled-fire green-start green-poison "
              "blue-start blue-nob purple-start purple-elite red-louses red-lagavulin green-knives blue-powers red-sleep"),
    "mixed": ("lethal-1 lethal-3 two-turn starter elite multi silent defect watcher potion boss healing "
              "mixed-finish injured unsafe-feed armor"),
    "guards": ("bash-order eruption-order a20-two neow-pair unknown-relic missing-mod-list wounded-blood "
               "unknown-potion heal-bandage heal-strength"),
}
SCENARIOS["midfight"] = SCENARIOS["field"]
SEEDS = {
    "catalog": (5032571, 22147),
    **{key: (0, 1000) for key in TRIALS},
    "varied-field": (8864027, 32083), "varied-midfight": (8864027, 32083),
    "complex-continue": (0, 1000), "complex-independent": (374119, 4729),
    "field": (794177, 8587), "field-extra": (1818113, 7877),
    "midfight": (2514533, 9013), "midfight-continue": (2514533, 9013),
    "sentries": (844773, 137), "seed1000": (1000, 0),
    "mixed": (0, 0), "time": (0, 0), "complex-time": (0, 0), "guards": (0, 0),
}


def base_seed(mode, case):
    """Seed assigned by BattleBench.seedOf before the offset and repeat step."""
    index = SCENARIOS[mode].split().index(case)
    if mode == "complex":
        index = (3, 4, 6, 7, 9, 10, 16, 17, 18, 19)[index]
    return 101 + index


def expected_grid(name, challenge_offset=None):
    mode, _, repeats = PROTOCOLS[name]
    if name in RUN_OFFSETS:
        required = RUN_OFFSETS[name]
        if challenge_offset is not None and (type(challenge_offset) is not int or challenge_offset != required):
            raise ValueError(f"{name} 需要使用预设种子偏移 {required}")
        challenge_offset = required
    if name in RUN_OFFSETS or name.startswith("challenge-"):
        if type(challenge_offset) is not int or not 1 <= challenge_offset <= 900000000:
            raise ValueError("缺少有效挑战种子")
        offset, step = challenge_offset, 95047
    else:
        offset, step = SEEDS[name]
    expected = []
    opening = "turn2" if mode == "midfight" else "committed"
    for rep in range(repeats):
        for case in SCENARIOS[mode].split():
            if name == "sentries" and case != "sentries":
                continue
            expected.append((case, rep, base_seed(mode, case) + offset + step * rep, opening))
    return expected


def check_grid(name, pairs, challenge_offset=None):
    expected = expected_grid(name, challenge_offset)
    actual = [(p["case"], p["rep"], p["base"]["seed"], p["base"]["opening"]) for p in pairs]
    if actual != expected:
        raise ValueError(f"{name} 场景、种子或开局阶段不符合测试协议")


def challenge_offset(suite, first_seed):
    offset = first_seed - 104
    if suite in FIXED_BATCHES:
        required, title = FIXED_BATCHES[suite]
        if offset != required:
            raise ValueError(f"{title}需要使用预设种子偏移 {required}")
    return offset


def challenge_seeds(offset):
    return {seed for name in CHALLENGE if name != "guards"
            for _, _, seed, _ in expected_grid(name, offset)}


def disjoint_batches(offsets):
    seen = set()
    for label, offset in offsets.items():
        seeds = challenge_seeds(offset)
        if seen & seeds:
            raise ValueError(f"{label} 与其他挑战批次种子有重叠")
        seen.update(seeds)


def check_evidence(row):
    # report.parse can also read pre-0.4 logs where these fields were optional.
    # A current paired benchmark or replay must explicitly report the checks.
    if (str(row.get("errors")) != "0" or str(row.get("terminalLine")) not in ("0", "1")
            or str(row.get("paused")) not in ("0", "1")):
        raise ValueError("缺少通过的分支异常检查或终局状态")
    # A winning beam search can still be paused for further improvements.
    if str(row["win"]) == "1" and (str(row["terminalLine"]) != "1"
                                   or int(row["turn"]) <= 0 or int(row["hp"]) <= 0):
        raise ValueError("胜局的生命、回合或终局状态无效")


def read_pairs(data, expected_hash, spec, timed=False, continuation=False, varied=False):
    suite, cases, repeats = spec
    if data.get("solverSha256") != expected_hash:
        raise ValueError("报告与被测 JAR 不同")
    if not data["passed"] or data["runnerFailures"]:
        raise ValueError("配对测试未通过")
    lines = []
    for item in data["records"]:
        for variant in ("base", "opt"):
            row = item[variant]
            check_evidence(row)
            if type(row["us"]) is not int or row["us"] <= 0:
                raise ValueError("缺少有效计时")
            if (row["suite"] != suite or row["baseline"] != "v030" or not row.get("rootKey")
                    or ("deckKey" in row) != varied
                    or (row.get("lossMode") == "continue") != continuation
                    or row["spine"] != "shared" or row["sliceMs"] != 40
                    or row["budgetMs"] != (1500 if timed else 20000)
                    or row["nodeLimit"] != (0 if timed else 5200)):
                raise ValueError("预算、场景、起点或基线不匹配")
            parts = " ".join(f"{k}={v}" for k, v in row.items())
            lines.append(f"BENCH case={item['case']} rep={item['rep']} variant={variant} {parts}")
    lines.append(f"BENCH DONE pairs={cases * repeats} failures=0")
    checked = report.summarize(lines)
    if not checked["passed"] or checked != {k: v for k, v in data.items() if k != "solverSha256"}:
        raise ValueError("原始记录未通过质量核验或与摘要不一致")
    if len(checked["cases"]) != cases or any(v["pairs"] != repeats for v in checked["cases"].values()):
        raise ValueError("重复次数或场景数量与协议不符")
    return checked["records"]


def identity(p):
    return p["case"], p["base"]["seed"], p["base"]["rootKey"]


def joined(reports, names):
    return [p for name in names for p in reports[name]]


def group(pairs):
    result = report.totals(pairs)
    result["met100x"] = result["optUs"] > 0 and result["baseUs"] >= 100 * result["optUs"]
    result["distinctStarts"] = len({identity(p) for p in pairs})
    if pairs and "deckKey" in pairs[0]["base"]:
        result["distinctDecks"] = len({p["base"]["deckKey"] for p in pairs})
    result["bothWonSpeedup"] = report.totals([p for p in pairs if p["base"]["win"] and p["opt"]["win"]])["speedup"]
    result["firstSpeedup"] = report.totals([p for p in pairs if p["rep"] == 0])["speedup"]
    result["laterSpeedup"] = report.totals([p for p in pairs if p["rep"] > 0])["speedup"]
    return result


def catalog_coverage(rows):
    counts = {name: 0 for name in sorted(CATALOG_CARDS)}
    for row in rows:
        if not row.get("cards"):
            raise ValueError("扩展卡牌报告缺少实际出牌记录")
        for name in CATALOG_CARDS.intersection(row["cards"].split(",")):
            counts[name] += 1
    missing = [name for name, count in counts.items() if not count]
    if missing:
        raise ValueError("未实际打出扩展卡牌 " + ", ".join(missing))
    return counts


def rollup(reports, suite):
    if suite == "catalog":
        result = group(reports["catalog"])
        result["testedCards"] = catalog_coverage(p["opt"] for p in reports["catalog"])
        return {"扩展卡牌与多目标": result}
    if suite == "varied":
        # Deck upgrades are sampled once per seed. The second root is taken
        # after a real action and a turn transition in that same configuration.
        def decks(name):
            return [(p["case"], p["base"]["seed"], p["base"]["deckKey"]) for p in reports[name]]
        if decks("varied-field") != decks("varied-midfight"):
            raise ValueError("不同回合使用的牌组不一致")
        return {"变体牌组合计": group(joined(reports, ("varied-field", "varied-midfight")))}
    if suite == "challenge" or suite in FIXED_BATCHES:
        selected = [key for key in CHALLENGE if key != "guards"]
        title = FIXED_BATCHES[suite][1] + "合计" if suite in FIXED_BATCHES else "新种子合计"
        return {title: group(joined(reports, selected))}
    primary = [identity(p) for p in reports[TRIALS[0]]]
    if any([identity(p) for p in reports[key]] != primary for key in TRIALS[1:]):
        raise ValueError("独立进程的开局、顺序或种子不一致")
    for key in ("complex", "midfight"):
        if [identity(p) for p in reports[key]] != [identity(p) for p in reports[key + "-continue"]]:
            raise ValueError("未获胜后自动继续的对照起点不一致")
    sets = {
        "复杂与进阶 20 合计": PRIMARY,
        "固定 50 场，三个进程": TRIALS,
        "复杂战斗，首批与独立种子": ("complex", "complex-independent"),
        "进阶 20 开局": ("field", "field-extra"),
        "进阶 20 第二回合": ("midfight",),
        "固定 50 场，未获胜自动继续": ("complex-continue",),
        "第二回合，未获胜自动继续": ("midfight-continue",),
        "混合战斗，固定节点": ("mixed", "seed1000"),
        "复杂战斗，限时": ("complex-time",),
        "混合战斗，限时": ("time",),
    }
    return {title: group(joined(reports, keys)) for title, keys in sets.items()}


def speed(value):
    if value is None:
        return "—"
    for threshold in (100, 1000):
        if value < threshold and round(value, 2) == threshold:
            return f"＜{threshold:.2f}×"
    return f"{value:.2f}×"


def render(result):
    lines = ["# 单场求解验证汇总", "", f"JAR SHA-256 `{result['solverSha256']}`", "",
             f"共 {result['pairs']} 组配对，逐条复核通过。相同场景的重复测试按实际运行次数计入耗时。",
             "每组均从同一牌序、随机状态和药水策略出发。加速比用累计基线时间除以累计新版时间。",
             "胜局要求生命、用药和回合按优先级逐项比较。双方都没赢的结果只检查合法性。", "",
             "## 分组", "",
             "| 组别 | 配对 | 不同起点 | 胜场 基线 → 新版 | 基线秒 | 新版秒 | 整体 | 双方都赢 | 首轮 | 后续 |",
             "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|"]
    for name, g in result["groups"].items():
        lines.append(f"| {name} | {g['pairs']} | {g['distinctStarts']} | {g['baseWins']} → {g['optWins']} "
                     f"| {g['baseUs']/1e6:.3f} | {g['optUs']/1e6:.3f} | {speed(g['speedup'])} "
                     f"| {speed(g['bothWonSpeedup'])} | {speed(g['firstSpeedup'])} | {speed(g['laterSpeedup'])} |")
    if result["suite"] == "full":
        lines.extend(["", "合计行包括 250 场复杂战斗、340 场进阶 20 开局和 102 场第二回合战斗。"
                      "固定 50 场的三个进程使用相同开局。复杂战斗合计只使用第一次运行和另 200 个种子，"
                      "不重复计入第二、第三次运行。三哨卫压力测试和保护条件测试单列。"])
    if result["suite"] == "catalog":
        counts = result["groups"]["扩展卡牌与多目标"]["testedCards"]
        lines.extend(["", f"新版的原生复验路线实际打出以下 {len(counts)} 种新增卡牌。每场每种牌最多计一次。",
                      "种子偏移为 5032571，每批递增 22147。", "", "| 卡牌 ID | 出现场次 |", "|---|---:|"])
        lines.extend(f"| {card.replace('_', ' ')} | {amount} |" for card, amount in counts.items())
    if result["suite"] == "varied":
        decks = result["groups"]["变体牌组合计"]["distinctDecks"]
        lines.extend(["", f"按卡牌与升级状态去重，共 {decks} 种牌组。开局和第二回合使用相同的牌组配置。"
                      "种子偏移为 8864027，每批递增 32083。新增卡牌从受支持范围抽取。"])
    if result.get("challengeOffset") is not None:
        label = FIXED_BATCHES.get(result["suite"], (None, "挑战"))[1]
        lines.extend(["", f"{label}种子偏移为 `{result['challengeOffset']}`，每批递增 95047。"])
    lines.extend(["", "## 每个进程", "", *report.table(result["runs"]), ""])
    return "\n".join(lines)


def build_digest(directory):
    digest = hashlib.sha256((directory / "solver.jar").read_bytes()).hexdigest().upper()
    stamp = directory / "solver.sha256"
    if stamp.exists() and stamp.read_text(encoding="utf-8-sig").split() != [digest, "solver.jar"]:
        raise ValueError("测试目录中的 solver.sha256 与 JAR 不一致")
    return digest


def qualify(directory, suite, *, verified=None):
    digest = build_digest(directory)
    reports = {}
    for name, spec in SUITES[suite].items():
        source = json.loads((directory / f"{name}.json").read_text(encoding="utf-8-sig"))
        try:
            reports[name] = read_pairs(source, digest, spec, name in ("complex-time", "time"),
                                       name.endswith("-continue"), name.startswith("varied-"))
        except (ValueError, KeyError) as exc:
            raise ValueError(f"{name} {exc}") from exc
        if verified is not None:
            verified[name] = source
    offset = None
    if suite == "challenge" or suite in FIXED_BATCHES:
        offset = challenge_offset(suite, reports["challenge-complex"][0]["base"]["seed"])
    for name, pairs in reports.items():
        check_grid(name, pairs, offset)
    runs = {k: group(pairs) for k, pairs in reports.items()}
    return dict(suite=suite, solverSha256=digest, challengeOffset=offset, pairs=sum(len(v) for v in reports.values()),
                groups=rollup(reports, suite), runs=runs)


PRIMARY = ("complex", "complex-independent", "field", "field-extra", "midfight")
COVERAGE = PRIMARY + ("sentries", "mixed", "seed1000")


ADDITIONAL = tuple(name for group in (CHALLENGE, VARIED, CATALOG) for name in group if name != "guards")
EXTENSIONS = ADDITIONAL + tuple(RUN_OFFSETS)


def check_audit_rows(name, reference, rows, digest, offset=None):
    if any(row.get("solverSha256") != digest for row in rows):
        raise ValueError(f"{name} 待测版本不一致")
    for row in rows:
        check_evidence(row)
        if any(not re.fullmatch("[A-Za-z][A-Za-z0-9]*", key) or re.search(r"\s", str(value))
               for key, value in row.items()):
            raise ValueError(f"{name} 审计字段或取值无效")
    check_grid(name, reference["records"], offset)
    if any(("deckKey" in pair["base"]) != name.startswith("varied-") for pair in reference["records"]):
        raise ValueError(f"{name} 牌组配置与协议不一致")
    if name == "catalog":
        catalog_coverage(rows)
    result = audit.compare(reference, rows)
    if not result["passed"]:
        raise ValueError(f"{name} 相对于参考报告出现质量回退")
    return result


def references(reference_dir, extended=False, *, reference_files=None):
    """Validate the entire reference set before launching a potentially long regression."""
    if reference_dir is None and reference_files is None:
        raise ValueError("需要指定参考报告目录")

    # Regression testing can use an older reference build, but it must be
    # one consistent build. During release use the exact files being staged.
    def read_reference(name):
        raw = reference_files[name] if reference_files is not None else (reference_dir / name).read_bytes()
        result = json.loads(raw.decode("utf-8-sig"))
        if not isinstance(result, dict):
            raise ValueError(f"{name} 不是有效的参考报告")
        return result

    def present(name):
        return name in reference_files if reference_files is not None else (reference_dir / name).is_file()

    names = COVERAGE
    offset = reference_digest = None
    batches = {}
    if extended:
        metadata = read_reference("challenge-qualification-040.json")
        if metadata.get("suite") != "challenge":
            raise ValueError("扩展回归需要挑战集元数据")
        reference_digest = metadata["solverSha256"]
        offset = metadata["challengeOffset"]
        batches["challenge"] = metadata
        names += ADDITIONAL
        offsets = {"challenge": offset}
        for label, batch in FIXED_RUNS.items():
            expected, title = FIXED_BATCHES[label]
            required = [f"{name}-040.json" for name in (label + "-qualification", *batch)]
            if not any(present(name) for name in required + [label + "-guards-040.json"]):
                continue
            missing = [name for name in required if not present(name)]
            if missing:
                raise ValueError(f"{title}参考报告不完整，缺少 " + ", ".join(missing))
            meta = read_reference(required[0])
            if (meta.get("suite") != label or type(meta.get("challengeOffset")) is not int
                    or meta["challengeOffset"] != expected or meta.get("solverSha256") != reference_digest):
                raise ValueError(f"{title}与挑战集的构建或种子偏移不符合协议")
            batches[label] = meta
            offsets[label] = expected
            names += tuple(batch)
        disjoint_batches(offsets)

    reports = {}
    for name in names:
        reference = read_reference(f"{name}-040.json")
        if not extended and reference_digest is None:
            reference_digest = reference["solverSha256"]
        if not isinstance(reference_digest, str) or not re.fullmatch("[A-F0-9]{64}", reference_digest):
            raise ValueError("参考报告的构建指纹无效")
        try:
            pairs = read_pairs(reference, reference_digest, PROTOCOLS[name], varied=name.startswith("varied-"))
            check_grid(name, pairs, RUN_OFFSETS.get(name, offset))
        except (KeyError, ValueError) as exc:
            raise ValueError(f"参考报告 {name} 未通过复核，{exc}") from exc
        reports[name] = reference
    if present("qualification-040.json"):
        meta = read_reference("qualification-040.json")
        if (meta.get("suite") != "full" or meta.get("solverSha256") != reference_digest
                or meta.get("pairs") != sum(n * r for _, n, r in FULL.values())
                or not isinstance(meta.get("runs"), dict)
                or any(meta["runs"].get(k) != group(reports[k]["records"]) for k in COVERAGE)):
            raise ValueError("主测试汇总与回归参考明细不一致")
    if extended:
        for label in ("varied", "catalog"):
            key = f"{label}-qualification-040.json"
            # A minimal older reference omits these summaries and the guard files.
            batches[label] = read_reference(key) if present(key) else None
        starts = {identity(p) for name in PRIMARY for p in reports[name]["records"]}
        for label, meta in batches.items():
            # The staged filenames use the batch label. Summary keys keep the original names.
            spec = SUITES[label]
            data = {}
            for name in spec:
                if name != "guards":
                    key = label + "-" + spec[name][0] if label in FIXED_BATCHES else name
                    data[name] = reports[key]["records"]
            groups = rollup(data, label)  # Also check both deck grids and actual card coverage.
            for rows in data.values():
                for p in rows:
                    if identity(p) in starts:
                        raise ValueError(f"{label} 与其他参考战斗存在重复起点")
                    starts.add(identity(p))
            guard = f"{label}-guards-040.json"
            if present(guard):
                data["guards"] = read_pairs(read_reference(guard), reference_digest, spec["guards"])
                check_grid("guards", data["guards"])
            if meta is not None and (meta.get("suite") != label or meta.get("solverSha256") != reference_digest
                    or meta.get("challengeOffset") != offsets.get(label)
                    or meta.get("pairs") != sum(n * r for _, n, r in spec.values())
                    or meta.get("groups") != groups or not isinstance(meta.get("runs"), dict)
                    or set(meta["runs"]) != set(spec)
                    or any(meta["runs"].get(k) != group(rows) for k, rows in data.items())):
                raise ValueError(f"{label} 汇总与配对明细不一致")
    return reference_digest, offset, reports


def coverage(directory, reference_dir, extended=False, *, reference_files=None):
    digest = build_digest(directory)
    reference_digest, offset, reports = references(reference_dir, extended, reference_files=reference_files)
    if extended:
        for label, batch in FIXED_RUNS.items():
            found = {name for name in batch if (directory / (name + ".csv")).is_file()}
            target = set(batch).intersection(reports)
            if found != target:
                title = FIXED_BATCHES[label][1].replace("独立", "")
                if not target:
                    raise ValueError(f"存在{title} CSV，但缺少对应参考报告，发布时请同时提供 --{label}")
                raise ValueError(f"扩展回归缺少{title} CSV，需使用完整参考目录重新运行 extended")
    details = {}
    for name, reference in reports.items():
        with (directory / f"{name}.csv").open(encoding="utf-8-sig", newline="") as measurements:
            reader = csv.DictReader(measurements, strict=True)
            rows = list(reader)
            if (not reader.fieldnames or len(set(reader.fieldnames)) != len(reader.fieldnames)
                    or any(None in row or None in row.values() for row in rows)):
                raise ValueError(f"{name} 的 CSV 存在重复列或字段数量不符")
        details[name] = check_audit_rows(name, reference, rows, digest, RUN_OFFSETS.get(name, offset))
    totals = {key: sum(row[key] for row in details.values()) for key in ("pairs", "wins", "improved")}
    return dict(solverSha256=digest, referenceSha256=reference_digest,
                runs=details, extended=extended, passed=True, **totals)


def render_coverage(result):
    lines = ["# 固定局面回归检查", "", f"JAR SHA-256 `{result['solverSha256']}`", "",
             f"参考 JAR SHA-256 `{result['referenceSha256']}`", "",
             f"共复核 {result['pairs']} 场，胜利 {result['wins']} 场，{result['improved']} 场成绩改善。"
             "每个样本均通过原生回放和现场完整性检查。", "",
             "相同开局指纹与节点预算下，同时与已保存的基线和优化版比较。此处只衡量质量，不计算跨进程加速比。", "",
             "| 组别 | 样本 | 胜场 | 改善 | 回退 |", "|---|---:|---:|---:|---:|"]
    for name, run in result["runs"].items():
        lines.append(f"| {name} | {run['pairs']} | {run['wins']} | {run['improved']} | {len(run['failures'])} |")
    for label, batch in FIXED_RUNS.items():
        if set(batch).issubset(result["runs"]):
            count = sum(result["runs"][name]["pairs"] for name in batch)
            offset, title = FIXED_BATCHES[label]
            lines.extend(["", f"其中 {count} 场来自{title}，固定种子偏移 {offset}，与其他挑战批次不重叠。"])
    return "\n".join(lines) + "\n"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--suite", choices=(*SUITES, "coverage", "extended"), default="full")
    parser.add_argument("--reference-dir", type=Path)
    parser.add_argument("--plan", action="store_true", help="Check an extended reference directory and print its plan")
    args = parser.parse_args(argv)
    try:
        if args.plan:
            if args.suite != "extended":
                raise ValueError("--plan 仅用于检查 extended 参考目录")
            digest, offset, reports = references(args.directory, True)
            plan = dict(solverSha256=digest, challengeOffset=offset,
                        holdoutOffset=HOLDOUT_OFFSET if set(HOLDOUT).issubset(reports) else None,
                        pairs=sum(len(doc["records"]) for doc in reports.values()))
            for label, batch in FIXED_RUNS.items():
                if set(batch).issubset(reports):
                    plan[label + "Offset"] = FIXED_BATCHES[label][0]
            print(json.dumps(plan))
            return 0
        is_coverage = args.suite in ("coverage", "extended")
        result = (coverage(args.directory, args.reference_dir, args.suite == "extended") if is_coverage
                  else qualify(args.directory, args.suite))
        output = args.directory / ("coverage" if is_coverage else "qualification")
        output.with_suffix(".md").write_text(render_coverage(result) if is_coverage else render(result), encoding="utf-8")
        output.with_suffix(".json").write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        label = "Replayed cases verified" if is_coverage else "Paired runs verified"
        print(f"{label}: {result['pairs']} | {output}.md")
        return 0
    except (OSError, ValueError, KeyError, TypeError, csv.Error) as exc:
        print(f"Invalid suite: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
