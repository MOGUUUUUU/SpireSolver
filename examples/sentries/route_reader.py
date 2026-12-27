"""Decode the native three-Sentry replay for seed 3118. No game or network required."""

from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import runpy


ROOT_KEY = "wzyyZJZM5VrevKTeQxHo84j4kSMQYvs8GTu3wr3XvAA"
SEED = 3118
_RUN = dict(mode="complex", only="sentries", trace=True, baseline="v030", repeats=1,
            seedOffset=3000, seedStep=0, budgetMs=10000, sliceMs=40, nodeLimit=0,
            audit=False, groups="", against="", checkResume=False, strict=False,
            requireWin=False, continueNoWin=False, varyDecks=False, rawSpine=False,
            exactAttrition=False, phaseMs=0, phaseWidth=0, phaseSafety=0)

# rootKey includes full RNG state, ascension and potion directives. TRACE prints
# only compact RNG counters, so check the actual opening as well as both BENCH keys.
_OPENING = (
    "root t=1 ph=WAITING_ON_USER q=0/0/0 use=0 end=0 | P hp=80/80 b=0 e=3 st=null pw=- rl=- or=- "
    "H=Strike_R,Bash,Strike_R,Defend_R,Anger D=Defend_R,Cleave,Iron Wave,Shrug It Off,Defend_R,Cleave,Strike_R X= E= "
    "| M0=Sentry:41/41 b=0 in=DEBUFF mv=1 dm=-1 pw=Artifact1 d=00 "
    "| M1=Sentry:42/42 b=0 in=ATTACK mv=1 dm=9 pw=Artifact1 d=00 "
    "| M2=Sentry:41/41 b=0 in=DEBUFF mv=1 dm=-1 pw=Artifact1 d=00 c=0,s=1,a=3,m=0,h=3"
)
_STAMP = re.compile(r"^[0-9]{2}:[0-9]{2}:[0-9]{2}\.[0-9]{3} INFO ")
_ACTION = re.compile(r"(root|结束回合|Strike|Defend|Bash|Cleave|Iron Wave|Shrug It Off|Anger)"
                     r"(?: → Sentry（左起([123])）)?")
_STATE = re.compile(r"([0-9]+) ph=WAITING_ON_USER q=0/0/0 use=0 end=0")
_PLAYER = re.compile(r"P hp=([0-9]+)/80 b=([0-9]+) e=([0-3]) st=null pw=- rl=- or=- "
                     r"H=(.*?) D=(.*?) X=(.*?) E=(.*)")
_ENEMY = re.compile(r"M([012])=Sentry:([0-9]+)/([0-9]+) b=0 in=(ATTACK|DEBUFF) "
                    r"mv=1 dm=(-1|9) pw=(-|Artifact1|Vulnerable[1-9][0-9]*) d=(00|11)")
_LABELS = {"root": "ROOT", "结束回合": "END", "Strike": "Strike_R", "Defend": "Defend_R"}
_DAMAGE = {"Strike_R": 6, "Bash": 8, "Iron Wave": 5, "Anger": 6}
_CARDS = set(_DAMAGE) | {"Cleave", "Defend_R", "Shrug It Off", "Dazed"}
_PILES = ("hand", "draw", "discard", "exhaust")


def _require(condition, message):
    if not condition:
        raise ValueError(message)


def _enemy(raw, index, turn):
    m = _ENEMY.fullmatch(raw)
    _require(m and int(m[1]) == index, f"哨卫槽位 {index + 1} 不完整")
    hp, maximum = int(m[2]), int(m[3])
    dead = m[7] == "11"
    _require(maximum == (41, 42, 41)[index] and hp <= maximum and dead == (hp == 0),
             "哨卫血量或死亡标记不符")
    # DEBUFF can retain the last attack's dm=9. A corpse can still display ATTACK.
    attack = -1 if dead else 9 if m[4] == "ATTACK" else 0
    if not dead:
        _require((attack == 9) == (turn % 2 == index % 2) and (not attack or m[5] == "9"),
                 "哨卫意图与回合不符")
    return dict(hp=hp, max=maximum, attack=attack, artifact=int(m[6] == "Artifact1"),
                _vulnerable=m[6].startswith("Vulnerable"))


def _frame(body):
    label, _, state = body.partition(" t=")
    action = _ACTION.fullmatch(label.rstrip())
    _require(action, "未知出牌动作或目标")
    card = _LABELS.get(action[1], action[1])
    target = int(action[2] or 0) - 1
    _require((target >= 0) == (card in _DAMAGE), "出牌目标不符")
    if card == "ROOT":
        _require(body == _OPENING, "牌序、敌人或随机计数与 3118 开局不符")
        state = state.rsplit(" ", 1)[0]
    parts = state.split(" | ")
    _require(len(parts) == 5, "缺失玩家或哨卫状态")
    header, player = _STATE.fullmatch(parts[0]), _PLAYER.fullmatch(parts[1])
    _require(header and player, "未完成结算或玩家状态不完整")
    turn = int(header[1])
    frame = dict(turn=turn, hp=int(player[1]), block=int(player[2]), energy=int(player[3]),
                 enemies=[_enemy(s, i, turn) for i, s in enumerate(parts[2:])],
                 card=card, target=target)
    for name, raw in zip(_PILES, player.groups()[3:]):
        cards = raw.split(",") if raw else []
        _require(all(c in _CARDS for c in cards), f"{name} 包含未知卡牌")
        frame[name] = cards
    return frame


def _transition(before, after):
    """Reject skipped or mislabelled snapshots. Never generate a frame from these checks."""
    card, target = after["card"], after["target"]
    enemies = before["enemies"]
    _require(card != "ROOT" and any(e["hp"] for e in enemies), "重复开局或终局后仍有动作")
    _require(target < 0 or enemies[target]["hp"], "目标已经死亡")
    end = card == "END"
    hp, energy, block = before["hp"], before["energy"], before["block"]
    hand, draw, discard, exhaust = (before[k] for k in _PILES)
    if end:
        hp -= max(0, sum(max(e["attack"], 0) for e in enemies) - block)
        energy, block = 3, 0
        exhaust = exhaust + ["Dazed"] * hand.count("Dazed")
        discard = discard + [c for c in reversed(hand) if c != "Dazed"]
        discard += ["Dazed"] * (2 * sum(e["attack"] == 0 for e in enemies))
        held, deal, played = [], 5, []
    else:
        energy -= {"Bash": 2, "Anger": 0}.get(card, 1)
        block += {"Defend_R": 5, "Iron Wave": 5, "Shrug It Off": 8}.get(card, 0)
        held, deal = after["hand"][:len(hand) - 1], int(card == "Shrug It Off")
        _require(any(c == card and hand[:i] + hand[i + 1:] == held for i, c in enumerate(hand)),
                 "所出牌或剩余手牌顺序不符")
        # A lethal Anger ends combat before the copy action runs.
        copies = card == "Anger" and any(e["hp"] for e in after["enemies"])
        played = [card] * (1 + copies)
    _require([after[k] for k in ("turn", "hp", "energy", "block", "exhaust")] ==
             [before["turn"] + end, hp, energy, block, exhaust] and hp > 0, "玩家状态不连续")
    for i, (old, new) in enumerate(zip(enemies, after["enemies"])):
        hits = old["hp"] > 0 and (i == target or card == "Cleave")
        damage = _DAMAGE.get(card, 8) if hits else 0
        if old["_vulnerable"]:
            damage = damage * 3 // 2
        _require(new["hp"] == max(0, old["hp"] - damage), "受击槽位或伤害与出牌不符")
        artifact = old["artifact"] if new["hp"] and not (hits and card == "Bash") else 0
        _require(new["artifact"] == artifact, "人工制品层数不连续")
    # Native piles are bottom to top. Shrug draws before it enters discard.
    # Across a shuffle only check conservation. Preserve the recorded permutation.
    taken = min(deal, len(draw))
    held = held + list(reversed(draw[len(draw) - taken:]))
    if deal > taken:
        _require(after["hand"][:len(held)] == held and len(after["hand"]) == len(held) + deal - taken
                 and Counter(after["draw"] + after["hand"][len(held):]) == Counter(discard)
                 and after["discard"] == played, "洗牌前后牌张不符")
    else:
        _require(after["hand"] == held and after["draw"] == draw[:len(draw) - taken]
                 and after["discard"] == discard + played, "手牌、抽牌或弃牌顺序不连续")


def parse_frames(text, variant, rep=0):
    """Preview one complete route from a native log, including a multi-rep audit."""
    _require(variant in ("base", "opt") and type(rep) is int and rep >= 0, "路线参数无效")
    prefix = f"TRACE sentries {variant} {rep} "
    frames = []
    for number, raw in enumerate(text.splitlines(), 1):
        line = _STAMP.sub("", raw)
        if not line.startswith(prefix):
            continue
        try:
            frame = _frame(line[len(prefix):])
            if frames:
                _transition(frames[-1], frame)
            else:
                _require(frame["card"] == "ROOT", "缺少开局")
            frames.append(frame)
        except ValueError as exc:
            raise ValueError(f"{variant} 第 {number} 行，{exc}") from exc
    _require(frames and not any(e["hp"] for e in frames[-1]["enemies"]), f"{variant} 缺少获胜终局")
    for frame in frames:
        for enemy in frame["enemies"]:
            del enemy["_vulnerable"]
    return frames


def _json(path):
    def unique(pairs):
        obj = dict(pairs)
        _require(len(pairs) == len(obj), f"{path.name} 存在重复键")
        return obj
    obj = json.loads(path.read_text(encoding="utf-8-sig"), object_pairs_hook=unique)
    _require(isinstance(obj, dict), f"{path.name} 缺少对象")
    return obj


def _check_log(lines):
    """Require one process and two contiguous TRACE blocks, each followed by its own result."""
    _require(sum(line.startswith("# sts1-solver log ") for line in lines) == 1, "需要单次进程日志")
    events = []
    for raw in lines:
        line = _STAMP.sub("", raw)
        if line.startswith("TRACE "):
            m = re.match(r"TRACE sentries (base|opt) 0 ", line)
            _require(m, "混入其他 TRACE 场景或批次")
            if not events or events[-1] != m[1]:
                events.append(m[1])
        elif line.startswith("BENCH case="):
            m = re.match(r"BENCH case=sentries rep=0 variant=(base|opt) ", line)
            _require(m, "混入其他 BENCH 场景或批次")
            events.append("result-" + m[1])
        elif line.startswith(("BENCH ", "AUDIT ", "HARNESS ready", "HARNESS complete")):
            events.append(line)
    expected = ["HARNESS ready complex", "opt", "result-opt", "base", "result-base",
                "BENCH DONE pairs=1 failures=0", "HARNESS complete"]
    _require(events == expected or events == expected[:1] + expected[3:5] + expected[1:3] + expected[5:],
             "日志不是完整的同进程双路线配对")


def read_trace(directory: Path):
    """Read the unmodified benchmark directory produced by bench.ps1 with -Trace."""
    directory = Path(directory)
    run = _json(directory / "run.json")
    sha = hashlib.sha256((directory / "solver.jar").read_bytes()).hexdigest().upper()
    for key, value in dict(_RUN, solverSha256=sha).items():
        _require(type(run.get(key)) is type(value) and run[key] == value, f"run.json 的 {key} 不符")
    text = (directory / "home" / "sts1-battle-solver" / "solver.log").read_text(encoding="utf-8-sig")
    lines = text.splitlines()
    _check_log(lines)
    # Resolve project code relative to this module, never relative to the supplied run.
    tool = Path(__file__).resolve().parents[2] / "tools" / "report.py"
    summary = runpy.run_path(str(tool))["summarize"](lines)
    summary["solverSha256"] = sha
    stored = _json(directory / "report.json")
    _require(json.dumps(summary, sort_keys=True) == json.dumps(stored, sort_keys=True),
             "report.json 与原始 BENCH 或 JAR 指纹不符")
    _require(summary["passed"] and len(summary["records"]) == 1, "原始配对未通过")
    pair = summary["records"][0]
    result = dict(sha=sha, seed=SEED, root=ROOT_KEY)
    for variant, path in (("base", "beam"), ("opt", "tactical")):
        row = pair[variant]
        frames = parse_frames(text, variant)
        expected = dict(seed=SEED, rootKey=ROOT_KEY, path=path, suite="complex", baseline="v030",
                        opening="committed", spine="shared", nodeLimit=0, sliceMs=40, budgetMs=10000,
                        win=1, clean=1, verified=1, errors=0, paused=0, terminalLine=1, potions=0,
                        turn=frames[-1]["turn"], hp=frames[-1]["hp"])
        for key, value in expected.items():
            _require(row.get(key) == value, f"{variant} 的 BENCH {key} 与路线或运行条件不符")
        _require(row["us"] > 0 and row.get("slices", 0) > 0 and "lossMode" not in row
                 and "deckKey" not in row, f"{variant} 计时或协议不符")
        result[variant] = frames
    return result
