"""Validate the paired report and render two shareable Chinese charts (Python 3.11+, Pillow, YaHei)."""
from collections import Counter
from functools import lru_cache
from pathlib import Path
import csv
import json
import math
from statistics import median

from PIL import Image, ImageDraw, ImageFont

DIR = Path(__file__).resolve().parents[2] / "docs/workshop"
LABEL = {"spire": "尖塔求解 1.0.0", "engine": "Engine Solver 1.0.27", "v2": "Engine Solver 2.0.0"}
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
COLORS = dict(spire=TEAL, engine=BLUE, v2="#76548a")


def read(name):
    with (DIR / name).open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def load():
    data, hashes, roots = {}, {}, {}
    for r in read("results.csv"):
        s, c, seed, t = r["solver"], r["scenario"], int(r["seed"]), int(r["budgetMs"])
        key = (s, t, c, seed)
        if (s not in LABEL or c not in CASES or key in data or t not in (1000, 5000)
                or not r["root"] or roots.setdefault((c, seed), r["root"]) != r["root"]
                or hashes.setdefault(s, r["sha256"]) != r["sha256"] or int(r["elapsedUs"]) <= 0):
            raise ValueError(key)
        win = r["status"] == "won"
        if win:
            if not (0 < int(r["hp"]) <= 80 and int(r["turn"]) >= 1 and int(r["steps"]) > 0
                    and int(r["potions"]) in (0, 1)):
                raise ValueError(r)
        elif any(r[k] for k in ("hp", "turn", "potions", "steps")):
            raise ValueError(r)
        data[key] = r
    if (len(data) != 288 or len(set(roots.values())) != 48 or len(roots) != 48 or
            any(sum(k == c for k, _ in roots) != 3 for c in CASES) or len(set(hashes.values())) != 3):
        raise ValueError("Expected 16 x 3 identical starts across all six groups")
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


@lru_cache(None)
def font(size, bold):
    return ImageFont.truetype("msyhbd.ttc" if bold else "msyh.ttc", size)


class Chart:
    def __init__(self, height, section, title, subtitle):
        self.im = Image.new("RGB", (1600, height), PAPER)
        self.draw = ImageDraw.Draw(self.im)
        self.rect(0, 0, 1600, 265, INK)
        self.txt(74, 57, "尖塔求解     /     SPIRESOLVER     1.0.0", 25, GOLD, True)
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
    pic = Chart(1120, "工坊横测     /     2026.12.29", "同一批战斗，能找到多少条胜局？",
                "16 种局面 × 3 组种子。每个起点独立求解，整条路线通过原版重放才计入。")
    for i, t in enumerate((1000, 5000)):
        top = 316 + 333*i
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
        pic.rect(74, top+287, 1452, 2, RULE)
    pic.txt(74, 1000, "同机单会话测试，含未找到胜局的耗时。记录会话结束或暂停时间，首条提示可能更早。", 25, MUTED)
    pic.txt(74, 1055, "未测试 2.0 的四核调度、游戏帧率或整局通关率。样本仅覆盖第一幕构造战斗。", 25, MUTED)
    pic.save("workshop.png")


def viewer(data, target):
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
                    payload[t].append(dict(title=title, seed=int(rows[0]["seed"]), group=group, data=values))
    template = Path(__file__).with_name("view.html").read_text(encoding="utf-8")
    raw = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).replace("<", r"\u003c")
    target.write_text(template.replace("__DATA__", raw), encoding="utf-8")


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
    choices()
    groups = load()
    workshop(groups)
    viewer(groups, Path("workshop.html"))
    for t in (1000, 5000):
        for s in LABEL:
            rows = groups[s, t]
            print(t, s, summary(rows), Counter(r["status"] for r in rows))
            if s != "spire":
                print("paired, HP higher / tied / lower, net HP, potions used:", paired(groups["spire", t], rows))
        for c, title in CASES.items():
            print(title, *(summary([r for r in groups[s, t] if r["scenario"] == c])[:2] for s in LABEL))
