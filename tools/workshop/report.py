"""Validate the paired report and render two shareable Chinese charts (Python 3.11+, Pillow, YaHei)."""
from collections import Counter
from functools import lru_cache
from pathlib import Path
import csv
import json
import math
import re
from statistics import median

from PIL import Image, ImageDraw, ImageFont

DIR = Path(__file__).resolve().parents[2] / "docs/workshop"
LABEL = {"spire": "尖塔求解 · 自动（极速）", "compat": "尖塔求解 · 兼容",
         "before": "尖塔求解 · 旧版 1.0.0", "engine": "Engine Solver 1.0.27", "v2": "Engine Solver 2.0.0"}
SHORT = ["自动（极速）", "兼容", "旧版 1.0.0", "Engine 1.0.27", "Engine 2.0.0"]
PATHS = dict(spire="numeric", compat="engine", before="numeric", engine="external", v2="external")
# The order here defines the fixed seeds in WorkshopBench. CASES below is display order.
SEEDS = ("starter multi silent defect watcher cultist elite sentries purple-nob boss potion forced-fire "
         "red-boss green-knives blue-nob purple-elite").split()
CASES = {
    "starter": "战士 · 起始牌组", "multi": "战士 · 双虱虫", "silent": "猎手 · 毒",
    "defect": "机器人 · 冰电", "watcher": "观者 · 姿态", "cultist": "战士 · 邪教徒",
    "green-knives": "A20 猎手 · 小刀", "potion": "战士 · 智能火焰药水", "forced-fire": "战士 · 强制火焰药水",
    "elite": "A20 战士 · 大块头", "sentries": "战士 · 三哨卫", "purple-nob": "观者 · 大块头",
    "blue-nob": "A20 机器人 · 大块头", "purple-elite": "A20 观者 · 大块头",
    "boss": "A10 战士 · 史莱姆老大", "red-boss": "A20 战士 · 史莱姆老大",
}
INK, MUTED, RULE, PAPER = "#102e38", "#486570", "#d2ddda", "#f9faf6"
TEAL, GOLD, BLUE = "#077666", "#ffc66d", "#456584"
COLORS = dict(spire=TEAL, compat="#b1521e", before="#5e706e", engine=BLUE, v2="#76548a")


def read(name):
    with (DIR / name).open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def validate_result(row):
    if row["status"] == "won":
        options = {"potion": (0, 1), "forced-fire": (1,)}.get(row["scenario"], (0,))
        if not (0 < int(row["hp"]) <= 80 and int(row["turn"]) >= 1 and int(row["steps"]) > 0
                and int(row["potions"]) in options):
            raise ValueError(row)
    elif row["status"] != "no-win" or any(row[k] for k in ("hp", "turn", "potions", "steps")):
        raise ValueError(row)


def load():
    data, hashes, roots = {}, {}, {}
    starts = {(c, 202612290 + 1009*b + k) for b in range(3) for k, c in enumerate(SEEDS)}
    for r in read("results.csv"):
        s, c, seed, t = r["solver"], r["scenario"], int(r["seed"]), int(r["budgetMs"])
        key = (s, t, c, seed)
        if (s not in LABEL or c not in CASES or key in data or t not in (1000, 5000)
                or (c, seed) not in starts or r["path"] != PATHS[s]
                or not re.fullmatch("[0-9a-f]{64}", r["sha256"])
                or not re.fullmatch("[A-Za-z0-9_-]{43}", r["root"]) or roots.setdefault((c, seed), r["root"]) != r["root"]
                or hashes.setdefault(s, r["sha256"]) != r["sha256"] or int(r["elapsedUs"]) <= 0):
            raise ValueError(key)
        validate_result(r)
        data[key] = r
    if (len(data) != len(starts)*2*len(LABEL) or len(set(roots.values())) != 48 or set(roots) != starts
            or len(set(hashes.values())) != 4 or hashes["spire"] != hashes["compat"]
            or hashes["before"] != "47e00e6cdf29f14183c08b816f7cf955199c2401ff3d867a32a07769b153873a"):
        raise ValueError("Expected 48 identical starts across both budgets, five columns and four binaries")
    return {(s, t): [data[s, t, *k] for k in sorted(roots)] for s in LABEL for t in (1000, 5000)}


def summary(rows):
    wins = [r for r in rows if r["status"] == "won"]
    times = sorted(int(r["elapsedUs"]) / 1000 for r in rows)
    return len(wins), median(times), times[math.ceil(len(times)*.9)-1]


def paired(a, b):
    both = [(x, y) for x, y in zip(a, b) if x["status"] == y["status"] == "won"]
    diffs = [int(x["hp"]) - int(y["hp"]) for x, y in both]
    return (len(both), sum(d > 0 for d in diffs), diffs.count(0), sum(d < 0 for d in diffs),
            sum(diffs), *(sum(int(pair[i]["potions"]) for pair in both) for i in (0, 1)))


PRIOR = "c72a8282f67b8bb20a600734112ee4c6343eb7342d6c2cc3fc8677ebfa239400"


def prior_compat(data):
    """Pair archived engine sessions with the current runs by budget and exact starting state."""
    main = {(t, r["root"]): r for t in (1000, 5000) for r in data["compat", t]}
    rows = {}
    for r in read("compat-before.csv"):
        key = int(r["budgetMs"]), r["root"]
        if (key not in main or key in rows or r["sha256"] != PRIOR or int(r["elapsedUs"]) <= 0
                or any(r[k] != main[key][k] for k in ("solver", "path", "scenario", "seed"))):
            raise ValueError(r)
        validate_result(r)
        rows[key] = r
    if rows.keys() != main.keys():
        raise ValueError("Expected 96 previous engine sessions")
    return rows


def numeric_repeats(data, previous=False):
    """Compare per-opening median wall time, giving each opening one vote."""
    base = "prior" if previous else "before"
    modes = (base, "spire")
    main = {(s, r["root"]): dict(r, sha256=PRIOR) if s == "prior" else r
            for s in modes for r in data["spire" if s == "prior" else s, 1000]}
    rows = {}
    for r in read("numeric-vs-prior.csv" if previous else "numeric-repeats.csv"):
        key = r["solver"], r["root"]
        rep = int(r["repeat"])
        if (key not in main or not 1 <= rep <= 4 or (key, rep) in rows or int(r["elapsedUs"]) <= 0
                or any(r[k] != main[key][k] for k in ("sha256", "scenario", "seed", "budgetMs", "path"))):
            raise ValueError(r)
        validate_result(r)
        rows[key, rep] = r
    if len(rows) != 4 * len(main):
        raise ValueError("Expected four pairs of 48 starts")
    times = {k: median(int(rows[k, rep]["elapsedUs"]) for rep in range(1, 5)) for k in main}
    ratios, changes = [], []
    for r in data["spire", 1000]:
        root = r["root"]
        ratios.append(times["spire", root] / times[base, root])
        for rep in range(1, 5):
            a, b = (rows[(s, root), rep] for s in modes)
            if any(a[k] != b[k] for k in ("status", "hp", "potions")):
                changes.append((rep, a["scenario"], a["seed"]))
    print("Numeric repeats, median of opening medians (ms):",
          {s: median(t for (m, _), t in times.items() if s == m) / 1000 for s in modes})
    print("Paired median time ratio AUTO / archived:", median(ratios), "changed results:", changes)
    for rep in range(1, 5):
        print("Pair", rep, *(summary([rows[k, rep] for k in main if k[0] == s]) for s in modes))


@lru_cache(None)
def font(size, bold):
    return ImageFont.truetype("msyhbd.ttc" if bold else "msyh.ttc", size)


class Chart:
    def __init__(self, height, section, title, subtitle, version="1.0.0"):
        self.im = Image.new("RGB", (1600, height), PAPER)
        self.draw = ImageDraw.Draw(self.im)
        self.rect(0, 0, 1600, 265, INK)
        self.txt(74, 57, "尖塔求解     /     SPIRESOLVER     " + version, 25, GOLD, True)
        self.txt(1526, 57, section, 25, "#b3d6d2", True, "r")
        self.txt(72, 135, title, 56, PAPER, True)
        self.txt(74, 210, subtitle, 29, "#d7e6e5")

    def rect(self, x, y, w, h, color):
        self.draw.rectangle((x, y, x + w - 1, y + h - 1), fill=color)

    def txt(self, x, y, text, size, color=INK, bold=False, align="l"):
        f = font(size, bold)
        l, t, r, b = self.draw.textbbox((0, 0), text, font=f)
        x = x - {"r": r, "l": l, "m": (r+l)/2}[align]
        self.draw.text((x, y - (t+b)/2), text, fill=color, font=f)

    def save(self, name):
        self.im.save(DIR / name, optimize=True)


def workshop(data):
    prior = prior_compat(data)
    pic = Chart(1670, "工坊横测     /     2026.12.29", "同一批战斗，能找到多少条胜局？",
                "原版 48 个起点，逐场独立求解并重放。自动与兼容使用同一个开发版 JAR，分别计时。", "双引擎开发版")
    for i, t in enumerate((1000, 5000)):
        top = 316 + 489*i
        pic.txt(74, top, f"搜索预算  {t//1000} 秒", 35, INK, True)
        pic.txt(535, top, "通过重放的胜局数", 26, MUTED)
        pic.txt(1526, top, "会话耗时中位数", 26, MUTED, False, "r")
        for j, (s, title) in enumerate(LABEL.items()):
            n, ms, _ = summary(data[s, t])
            y = top + 81 + j*78
            pic.txt(74, y, title, 32, COLORS[s], True)
            pic.rect(535, y-13, 585, 26, "#dfe7e4")
            if n:
                pic.rect(535, y-13, round(585*n/48), 26, COLORS[s])
            pic.txt(1252, y, f"{n} / 48", 32, INK, True, "r")
            pic.txt(1526, y, f"{ms:,.1f} ms", 32, INK, True, "r")
        pic.rect(74, top+443, 1452, 2, RULE)
    pic.rect(74, 1282, 1452, 222, "#e8efeb")
    pic.txt(104, 1327, "兼容模式优化前后", 32, INK, True)
    pic.txt(1496, 1327, "战损只统计两个版本都能赢的相同起点", 25, MUTED, False, "r")
    for i, t in enumerate((1000, 5000)):
        rows = data["compat", t]
        old = [prior[t, r["root"]] for r in rows]
        both = [(a, b) for a, b in zip(old, rows) if a["status"] == b["status"] == "won"]
        loss = [sum(80-int(pair[j]["hp"]) for pair in both) for j in (0, 1)]
        y = 1392 + i*64
        pic.txt(104, y, f"{t//1000} 秒", 29)
        pic.txt(310, y, f"胜局  {summary(old)[0]} → {summary(rows)[0]}", 30, COLORS["compat"], True)
        pic.txt(675, y, f"共同胜局  {len(both)} 场", 29)
        pic.txt(1496, y, f"合计战损  {loss[0]} → {loss[1]}", 30, TEAL, True, "r")
    pic.txt(74, 1550, "同机单会话测试，含未找到胜局的耗时。记录会话结束或暂停时间，首条提示可能更早。", 25, MUTED)
    pic.txt(74, 1605, "未测试 2.0 的四核调度、游戏帧率或整局通关率。样本仅覆盖第一幕构造战斗。", 25, MUTED)
    pic.save("workshop.png")


def viewer(data, target):
    prior = prior_compat(data)
    payload = {}
    for t in (1000, 5000):
        payload[t] = []
        for c, title in CASES.items():
            if c in ("potion", "forced-fire"):
                group = "potion"
            elif c in ("boss", "red-boss"):
                group = "boss"
            elif c in ("elite", "sentries", "purple-nob", "blue-nob", "purple-elite"):
                group = "elite"
            else:
                group = "easy"
            for rows in zip(*(data[s, t] for s in LABEL)):
                if rows[0]["scenario"] == c:
                    values = [[int(r["hp"] or 0), int(r["potions"] or 0), int(r["elapsedUs"]), r["status"]]
                              for r in rows]
                    old = prior[t, rows[0]["root"]]
                    prev = [int(old[k] or 0) for k in ("hp", "potions", "elapsedUs")]
                    payload[t].append(dict(title=title, seed=int(rows[0]["seed"]), group=group,
                                           data=values, prior=prev))
    template = Path(__file__).with_name("view.html").read_text(encoding="utf-8")
    raw = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).replace("<", r"\u003c")
    meta = dict(labels=list(LABEL.values()), short=SHORT, colors=[COLORS[s] for s in LABEL],
                compat=list(LABEL).index("compat"))
    target.write_text(template.replace("__DATA__", raw).replace("__META__", json.dumps(meta, ensure_ascii=False)),
                      encoding="utf-8", newline="\n")


def choices():
    rows = {r["case"]: r for r in read("examples.csv")}
    pot, save, gold = (rows[k] for k in ("lagavulin", "lagavulin-disabled", "growth-gold"))
    hp = lambda r: int(r["hp"]) + int(r["postHeal"])
    diff = hp(pot)-hp(save)
    coin = int(gold["defaultGold"])-int(gold["gold"])
    cost = hp(gold)-int(gold["defaultVictoryHp"])
    pic = Chart(1080, "战斗复盘     /     原版重放", "一瓶药能省几滴血？多赚金币呢？",
                "同一个起点，换个设置再求解。图中显示胜利结算后的实际生命。")
    for index, (title, desc, values) in enumerate([
        ("A20 猎手   /   乐加维林", f"喝 1 瓶药，多留 {diff} 血",
         [("智能用药", hp(pot), "喝 1 瓶"), ("全部禁用", hp(save), "留住两瓶")]),
        ("猎手   /   两只真菌兽", f"多掉 {cost} 血，多赚 {coin} 金",
         [("默认成长预算", int(gold["defaultVictoryHp"]), f"+{gold['defaultGold']} 金"),
          ("成长预算设为 0", hp(gold), f"+{gold['gold']} 金")])]):
        y = 332 + index*308
        pic.txt(74, y, title, 39, INK, True)
        pic.txt(1526, y, desc, 38, TEAL, True, "r")
        for i, (choice, health, result) in enumerate(values):
            cy = y + 90 + 81*i
            pic.txt(74, cy, choice, 31, INK, True)
            pic.rect(392, cy-16, 710, 32, "#e0e7e4")
            pic.rect(392, cy-16, round(710*health/80), 32, BLUE if i else TEAL)
            pic.txt(1254, cy, f"{health} HP", 34, INK, True, "r")
            pic.txt(1526, cy, result, 31, MUTED, False, "r")
        pic.rect(74, y+237, 1452, 2, RULE)
    pic.txt(74, 948, "第一场从 49 血起算。第二场从 75 血起算，默认设置下「贪婪之手+」完成两次击杀。", 25, MUTED)
    pic.txt(74, 1007, "每条路线独立搜索，预算各 30 秒。图中是这两场的已验证结果，其他牌组和牌序可能不同。", 25, MUTED)
    pic.save("choices.png")


if __name__ == "__main__":
    groups = load()
    numeric_repeats(groups)
    numeric_repeats(groups, previous=True)
    choices()
    workshop(groups)
    viewer(groups, DIR / "workshop.html")
    for t in (1000, 5000):
        for s in LABEL:
            rows = groups[s, t]
            print(t, s, summary(rows), Counter(r["status"] for r in rows))
            for ref in ("spire", "compat"):
                if s != ref:
                    print(ref, "vs", s, "common, higher / tied / lower, net HP, potions:", paired(groups[ref, t], rows))
        for c, title in CASES.items():
            print(title, *(summary([r for r in groups[s, t] if r["scenario"] == c])[:2] for s in LABEL))
