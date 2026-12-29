"""Render a standalone Chinese report from the same verified pairs being released."""
import base64
import hashlib
import json
import re

if __package__:
    from . import qualification as q
else:
    import qualification as q


PRIMARY = q.PRIMARY
GROUPS = {
    "full": ("主测试", "250 场复杂战斗、340 场进阶 20 开局和 102 场第二回合。剔除重复进程、限时、保护条件、专项压力和自动继续组。"),
    "challenge": ("挑战集", "更换种子后复测复杂战斗、进阶 20 开局与第二回合。"),
    "varied": ("变体牌组", "在受支持范围内更换卡牌和升级状态。相同牌组分别从开局和第二回合求解。"),
    "catalog": ("扩展卡牌", "进阶 20 的新增卡牌与多目标战斗。展开明细可看新版路线实际打出的卡牌。"),
    "holdout": ("独立留出集", "固定偏移的 440 场与挑战集分开统计。开发中已用于发现问题，现作为回归测试。"),
    "validation": ("额外验证集", "按开发版构建指纹预先确定 440 个起点。种子与前两批均无重叠。"),
    "shuffle": ("洗牌回归集", "第二批复查种子，曾查出两条三哨卫路线可以多留生命或更早取胜。包含 440 个起点。"),
    "crosscheck": ("合并后回归集", "合并优化后加入的 440 个起点。已用于定位三哨卫和史莱姆首领的回退，保留整批结果。"),
}
RUN_NAMES = {
    "complex": "固定复杂战斗", "complex-run2": "固定复杂战斗 · 进程 2",
    "complex-run3": "固定复杂战斗 · 进程 3", "complex-independent": "独立复杂战斗",
    "field": "进阶 20 开局", "field-extra": "进阶 20 开局 · 第二批",
    "midfight": "进阶 20 第二回合", "complex-continue": "固定复杂战斗 · 自动继续",
    "midfight-continue": "第二回合 · 自动继续", "sentries": "三哨卫压力测试",
    "mixed": "混合战斗", "seed1000": "混合战斗 · 偏移 1000",
    "complex-time": "复杂战斗 · 限时", "time": "混合战斗 · 限时",
    "guards": "保护条件", "catalog": "扩展卡牌与多目标",
}
CASES = {
    "starter": "战士 · 基础牌组", "elite": "战士 · 地精大块头", "silent": "猎人 · 毒",
    "defect": "机器人 · 充能球", "potion": "火焰药水", "boss": "史莱姆首领 · 基础牌组",
    "red-cultist": "战士 · 邪教徒", "sentries": "三哨卫", "purple-nob": "观者 · 地精大块头",
    "forced-fire": "强制使用火焰药水", "disabled-fire": "禁用火焰药水",
    "red-start": "战士 · 开局牌组", "red-nob": "战士 · 大块头", "red-bag": "战士 · 背包",
    "red-sentries": "战士 · 三哨卫", "red-boss": "史莱姆首领 · 强化牌组",
    "red-louses": "战士 · 双虱虫", "red-lagavulin": "乐加维林 · 已苏醒", "red-sleep": "乐加维林 · 沉睡",
    "green-start": "猎人 · 开局牌组", "green-poison": "猎人 · 叠毒", "green-knives": "猎人 · 小刀",
    "blue-start": "机器人 · 开局牌组", "blue-nob": "机器人 · 大块头", "blue-powers": "机器人 · 能力牌",
    "purple-start": "观者 · 开局牌组", "purple-elite": "观者 · 大块头",
    "red-heavy": "战士 · 重击", "red-slaver": "战士 · 蓝奴隶贩子", "green-speed": "猎人 · 蓝奴隶贩子",
    "green-dash": "猎人 · 冲刺", "blue-beam": "机器人 · 扫荡射线", "blue-cycle": "机器人 · 过牌",
    "purple-kick": "观者 · 回旋踢", "purple-group": "观者 · 三邪教徒", "red-group": "战士 · 三邪教徒",
    "green-nob": "猎人 · 地精大块头", "lethal-1": "单牌斩杀", "lethal-3": "三牌斩杀",
    "two-turn": "两回合战斗", "multi": "多目标", "watcher": "观者 · 姿态", "healing": "战斗中回复",
    "mixed-finish": "混合斩杀", "injured": "受伤开局", "unsafe-feed": "狂宴", "armor": "已有格挡",
    "bash-order": "痛击顺序", "eruption-order": "暴怒顺序", "a20-two": "进阶 20 双回合",
    "neow-pair": "涅奥的悲恸", "unknown-relic": "未知遗物", "missing-mod-list": "缺少模组清单",
    "wounded-blood": "受伤与战后回复", "unknown-potion": "可选力量药水", "heal-bandage": "绷带回复",
    "heal-strength": "力量与回复",
}


def stem(label, name):
    if name == "guards" and label != "full":
        return label + "-guards"
    if label in q.FIXED_BATCHES:
        return label + "-" + name[len("challenge-"):]
    return name


def replay_command(pair):
    """Recreate one validated start. No shell evaluation or user-provided paths."""
    row = pair["base"]
    case, suite = pair["case"], row["suite"]
    offset = int(row["seed"]) - q.base_seed(suite, case)
    mode = "battle-bench" if suite == "mixed" else suite
    if not 0 <= offset <= 1000000000:
        raise ValueError("战斗种子偏移超出可复现范围")
    command = (f".\\bench.ps1 -Mode {mode} -Only {case} -SeedOffset {offset} -Repeats 1"
               f" -BudgetMs {int(row['budgetMs'])} -Nodes {int(row['nodeLimit'])}")
    if row.get("deckKey"):
        command += " -VaryDecks"
    if row.get("lossMode") == "continue":
        command += " -ContinueNoWin"
    return command + " -Trace"


def compact(pair):
    base, opt = pair["base"], pair["opt"]
    fields = ("us", "nodes", "win", "hp", "potions", "turn", "path", "verified", "clean")
    return dict(case=pair["case"], rep=pair["rep"], seed=base["seed"], root=base["rootKey"], replay=replay_command(pair),
                deck=base.get("deckKey"), cards=opt.get("cards"), paused=opt.get("paused", 0),
                b={k: base[k] for k in fields}, o={k: opt[k] for k in fields},
                tactics=opt.get("tactics"), candidates=opt.get("proposals"), rejected=opt.get("rejected"),
                attempts=opt.get("attempts"), inert=opt.get("inertPermutations", 0))


def collect(version, digest, files):
    """Do not scan dist. References here are the checked JSON bytes from one release."""
    if not re.fullmatch("[0-9A-F]{64}", digest):
        raise ValueError("构建指纹无效")
    suffix = "-" + version.replace(".", "") + ".json"

    def read(name):
        source = json.loads(files[name + suffix].decode("utf-8-sig"))
        if source.get("solverSha256") != digest:
            raise ValueError(f"{name} 与查看页的构建不同")
        return source

    groups, runs, starts = [], {}, set()
    for label, (title, note) in GROUPS.items():
        meta = (label + "-" if label != "full" else "") + "qualification"
        if label != "full" and meta + suffix not in files:
            continue
        data = read(meta)
        if data["suite"] != label or set(data["runs"]) != set(q.SUITES[label]):
            raise ValueError(f"组别 {label} 不完整")
        offset = data["challengeOffset"]
        if label in q.FIXED_BATCHES and offset != q.FIXED_BATCHES[label][0]:
            raise ValueError(f"{label} 留出集种子不符")
        if offset is not None:
            note += f"种子偏移 {offset}。"
        batch = {}
        for name, protocol in q.SUITES[label].items():
            key = stem(label, name)
            source = read(key)
            pairs = q.read_pairs(source, digest, protocol, name in ("complex-time", "time"),
                                 name.endswith("-continue"), name.startswith("varied-"))
            q.check_grid(name, pairs, offset)
            if q.group(pairs) != data["runs"][name]:
                raise ValueError(f"{key} 汇总与明细不符")
            batch[name] = pairs
            base = pairs[0]["base"]
            title_key = name.split("-", 1)[1] if name.startswith(("varied-", "challenge-")) else name
            runs[key] = dict(name=RUN_NAMES[title_key], suite=label, budget=base["budgetMs"],
                             nodes=base["nodeLimit"], auto=base.get("lossMode") == "continue",
                             opening=base["opening"], rows=[compact(p) for p in pairs])
        if (q.rollup(batch, label) != data["groups"]
                or sum(len(v) for v in batch.values()) != data["pairs"]):
            raise ValueError(f"{label} 汇总与明细不符")
        selected = PRIMARY if label == "full" else tuple(k for k in batch if k != "guards")
        pooled = q.joined(batch, selected)
        if len({q.identity(p) for p in pooled}) != len(pooled) or label == "full" and len(pooled) != 692:
            raise ValueError(f"{label} 不同起点数量不符")
        identities = {q.identity(p) for p in pooled}
        if starts.intersection(identities):
            raise ValueError(f"{label} 与其他测试批次存在相同起点")
        starts.update(identities)
        groups.append(dict(id=label, title=title, note=note, keys=[stem(label, k) for k in selected]))
    return dict(version=version, digest=digest, groups=groups, runs=runs, cases=CASES)


def render(version, digest, files):
    data = json.dumps(collect(version, digest, files), ensure_ascii=False, allow_nan=False,
                      separators=(",", ":"))
    # JSON remains text even if a mod identifier includes an HTML closing tag.
    data = data.replace("&", r"\u0026").replace("<", r"\u003c").replace(">", r"\u003e")
    tag = base64.b64encode(hashlib.sha256(JS.encode("utf-8")).digest()).decode("ascii")
    return (PAGE.replace("@@CSS@@", CSS).replace("@@SCRIPT_HASH@@", tag)
            .replace("@@JS@@", JS).replace("@@DATA@@", data)).encode("utf-8")


PAGE = """<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'sha256-@@SCRIPT_HASH@@'; style-src 'unsafe-inline'; object-src 'none'; base-uri 'none'; form-action 'none'">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>单场战斗实测 · 尖塔求解</title>
<style>@@CSS@@</style>
</head>
<body>
<header>
  <div class="wrap mast">
    <div class="brand">
      <svg width="29" height="32" viewBox="0 0 32 36" aria-hidden="true">
        <path d="M16 0 31 31 16 25 1 31Z" fill="#087869"/>
        <path d="M16 0 16 25 31 31Z" fill="#164141"/>
        <path d="M16 13 12 24 16 22 20 24Z" fill="white"/>
        <path d="m4 35 12-5 12 5" stroke="#087869" stroke-width="2.4" fill="none"/>
      </svg>
      尖塔求解 <span>SpireSolver</span>
    </div>
    <div class="build"><span id="version"></span><details>
      <summary aria-label="查看完整构建指纹">JAR <code id="shortHash"></code></summary>
      <div class="digest"><strong>构建指纹 · SHA-256</strong><code id="digest"></code>此页所有流程使用同一份模组。</div>
    </details></div>
  </div>
</header>
<main class="wrap">
  <noscript>请在浏览器中打开并启用 JavaScript，或阅读同目录中的 Markdown 报告。</noscript>
  <div class="titlebar">
    <div><h1>单场战斗实测</h1><p id="scope"></p></div>
    <label class="dataset">数据集<select id="source" aria-label="选择汇总或单组数据"></select></label>
  </div>
  <div class="filters" role="search" aria-label="筛选战斗">
    <label class="search">
      <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2">
        <circle cx="10" cy="10" r="6.5"/><path d="m15 15 6 6"/>
      </svg>
      <input type="search" id="query" aria-label="查找场景、编号或种子" placeholder="查找场景、编号或种子">
    </label>
    <select id="result" aria-label="胜负与质量">
      <option value="">全部结果</option><option value="both">双方获胜</option><option value="gain">新版新增胜局</option>
      <option value="better">双方获胜且新版更优</option><option value="tie">胜局成绩相同</option>
      <option value="lost">双方均未获胜</option><option value="paused">未获胜且暂停待续</option>
    </select>
    <select id="speed" aria-label="加速比">
      <option value="">全部加速比</option><option value="1000">1,000 倍及以上</option>
      <option value="100">100 倍及以上</option>
      <option value="10">10 至不足 100 倍</option><option value="1">1 至不足 10 倍</option>
      <option value="slow">不足 1 倍</option>
    </select>
    <select id="round" aria-label="计时轮次">
      <option value="">全部轮次</option><option value="first">首轮</option><option value="later">后续轮次</option>
    </select>
    <button id="reset" class="quiet">重置筛选</button>
  </div>
  <div id="notice" aria-live="polite"></div>
  <section class="board" aria-label="当前筛选范围统计" id="board">
    <div class="metrics">
      <div><span>累计耗时加速比</span><strong id="ratio"></strong><p id="time"></p></div>
      <div><span>胜场 · 基线 → 新版</span><strong id="wins"></strong><p id="gain"></p></div>
      <div><span>新版耗时 P95</span><strong id="p95"></strong><p id="median"></p></div>
      <div><span>逐场复核通过</span><strong id="verified"></strong><p id="paused"></p></div>
    </div>
    <div class="strata" id="strata"></div>
    <div class="graphs">
      <section>
        <div class="subhead"><h2>单场耗时分布</h2>
          <div class="switch" role="group" aria-label="显示分布的版本">
            <button id="old" aria-pressed="false">基线</button>
            <button id="new" aria-pressed="true">新版</button>
          </div>
        </div>
        <div id="hist" role="img"></div>
        <p class="hint">横轴为毫秒区间，含下限、未含上限。柱高为配对数。</p>
      </section>
      <section>
        <div class="subhead"><h2>新版累计耗时前五</h2><span>点击查看场景</span></div>
        <div id="ranking"></div>
      </section>
    </div>
  </section>
  <section class="records">
    <div class="subhead">
      <h2>逐场明细 <span id="count"></span></h2>
      <button class="outline" id="export">导出筛选 CSV</button>
    </div>
    <p class="caption" id="limits"></p>
    <div class="tablewrap">
      <table>
        <thead><tr id="headers"></tr></thead>
        <tbody id="rows"></tbody>
      </table>
      <div class="empty" id="empty" hidden>没有符合条件的战斗。<button class="quiet" id="clear">清除筛选</button></div>
    </div>
    <nav aria-label="翻页">
      <span id="range"></span>
      <div><button id="back" class="outline">上一页</button>
        <span id="page"></span><button id="next" class="outline">下一页</button></div>
    </nav>
  </section>
  <footer>
    <h2>如何读这份报告</h2>
    <p>在本机无头游戏引擎中，从相同牌序、随机状态与药水策略出发。计时包括快照、搜索及出解前的原生复核。额外独立回放与现场完整性检查在计时外进行。</p>
    <p>加速比为基线累计微秒数除以新版累计微秒数。P95 取排序后向上取整的第 95 百分位。首轮为每个进程每种场景的首次计时，包含部分首次加载成本。引擎在计时前已预热，未测完整冷启动。</p>
    <p>胜局依次比较生命较高、主动用药较少和回合较早。双方均未获胜时，只检查路线合法性。暂停表示仍可继续搜索，自动继续组包括后续原生搜索耗时。测试未覆盖全部卡牌与模组，结果不能证明全局最优。</p>
  </footer>
</main>
<script id="payload" type="application/json">@@DATA@@</script>
<script>@@JS@@</script>
</body>
</html>
"""


CSS = """
:root{color-scheme:light;--ink:#162e31;--muted:#5d6e71;--teal:#006c60;--soft:#e7f5f0;--line:#dae3e0;--page:#f4f7f6;--amber:#98521f}
*{box-sizing:border-box}
body{margin:0;background:var(--page);color:var(--ink);font:14px/1.6 "Segoe UI","PingFang SC","Microsoft YaHei UI","Microsoft YaHei",sans-serif;font-variant-numeric:tabular-nums}
button,input,select{font:inherit;color:inherit}
button,select,summary{cursor:pointer}
button,select,.search{min-height:38px;border:1px solid #cbd8d5;border-radius:8px;background:white;padding:6px 12px}
select{padding-right:8px;max-width:100%}
button:hover:not(:disabled),select:hover{background-color:#edf6f3;border-color:#97bcb5}
button:disabled{opacity:.43;cursor:default}
button:focus-visible,select:focus-visible,summary:focus-visible,.search:focus-within{outline:3px solid #96d6c8;outline-offset:2px}
code{font:13px Consolas,Monaco,monospace}
p,h1,h2{margin:0}
p{color:var(--muted)}
[hidden]{display:none!important}
.wrap{max-width:1260px;width:92%;margin:auto}
header{border-bottom:1px solid var(--line);background:#fff}
.mast,.brand,.build,.titlebar,.subhead,.switch,.filters,.search,nav,nav>div,.strata,.value,.reveal{display:flex;align-items:center}
.mast,.titlebar,.subhead,nav{justify-content:space-between;gap:16px}
.mast{height:62px}
.brand{font-size:17px;letter-spacing:.025em;gap:10px;font-weight:700}
.brand span{font-size:13px;color:var(--teal);letter-spacing:.06em}
.build{font-size:13px;color:var(--muted);gap:15px}
.build>span{border-right:1px solid var(--line);padding-right:15px}
details{position:relative}
summary{color:var(--teal)}
.digest{position:absolute;top:32px;right:0;background:white;border:1px solid var(--line);border-radius:10px;padding:16px;width:min(340px,86vw);box-shadow:0 10px 34px #183b3420;z-index:3}
.digest code{color:var(--ink);display:block;overflow-wrap:anywhere;margin:6px 0 10px;line-height:1.6}
.titlebar{padding:31px 0 22px;align-items:end}
.titlebar p{margin-top:6px;font-size:13px;max-width:770px}
h1{font-size:32px;letter-spacing:-.025em;line-height:1.28}
h2{font-size:16px;letter-spacing:.01em}
.dataset{display:grid;gap:3px;color:var(--muted);font-size:12px;min-width:300px}
.dataset select{font-size:14px;color:var(--ink);font-weight:600;max-width:345px;width:100%}
.filters{gap:10px;margin-bottom:16px;flex-wrap:wrap}
.filters select{min-width:125px}
.search{flex:1;min-width:185px;gap:9px;color:#6b7d7e}
input{outline:0;border:0;width:100%;background:transparent;color:var(--ink);padding:0;min-width:110px}
input::placeholder{color:#728080}
.quiet{border:0;background:none;color:var(--teal);font-weight:600}
#notice{font-size:13px;color:var(--muted);display:flex;gap:10px;align-items:center;flex-wrap:wrap}
#notice:not(:empty){padding-bottom:12px}
#notice button{font-size:12px;min-height:28px;padding:3px 10px;border-radius:20px;color:var(--teal);background:var(--soft)}
.board,.tablewrap{border:1px solid var(--line);border-radius:15px;background:white;box-shadow:0 2px 5px #15333304;overflow:hidden}
.metrics{display:grid;grid-template-columns:1.17fr 1fr 1fr 1fr;padding:23px 0}
.metrics>div{padding:0 25px;display:flex;flex-direction:column;gap:6px}
.metrics>div+div{border-left:1px solid var(--line)}
.metrics span,.metrics p,.caption,.hint,.subhead>span,h2 span,nav{font-size:13px;font-weight:400;color:var(--muted)}
.metrics strong{font-size:clamp(26px,2.55vw,36px);line-height:1.27;letter-spacing:-.035em;white-space:nowrap}
.metrics small{font-size:.58em;font-weight:600;letter-spacing:0;margin-left:3px}
#ratio,.positive{color:var(--teal)}
#verified:before{content:"✓";color:var(--teal);font-size:.62em;margin-right:8px;vertical-align:12%}
.strata{border-top:1px solid var(--line);border-bottom:1px solid var(--line);padding:10px 25px;background:#f7faf9;gap:12px 35px;font-size:13px;flex-wrap:wrap;color:var(--muted)}
.strata strong{color:var(--ink);font-weight:600;margin-left:7px}
.graphs{display:grid;grid-template-columns:1fr 1fr;gap:2px}
.graphs>section{padding:20px 26px}
.graphs>section+section{border-left:1px solid var(--line)}
.subhead{min-height:30px}
.switch{background:#f1f5f4;border-radius:8px;padding:3px;font-size:12px}
.switch button{min-height:24px;border:0;background:transparent;color:var(--muted);padding:2px 12px;border-radius:6px}
.switch button[aria-pressed=true]{background:white;color:var(--teal);font-weight:600;box-shadow:0 1px 3px #14383025}
#hist{display:grid;grid-template-columns:repeat(8,minmax(0,1fr));gap:2px;height:118px;margin-top:13px;background:linear-gradient(to top,transparent 20px,#dfe8e6 20px,#dfe8e6 21px,transparent 21px,transparent 62px,#eef3f1 62px,#eef3f1 63px,transparent 63px)}
.bin{display:flex;flex-direction:column;justify-content:flex-end;align-items:center;font-size:12px}
.bin span{color:var(--muted);font-size:11px;line-height:20px;white-space:nowrap}
.bar{width:60%;background:#299c88;border-radius:4px 4px 0 0;min-width:8px;max-width:40px}
.baseline .bar{background:#607c91}
.hint{font-size:12px;margin-top:8px}
#ranking{display:grid;gap:3px;margin-top:10px}
.scenario{display:grid;width:100%;grid-template-columns:minmax(100px,40%) 1fr 89px;align-items:center;gap:12px;border:0;min-height:25px;padding:1px 0;text-align:left;font-size:13px}
.scenario>:first-child{white-space:nowrap;text-overflow:ellipsis;overflow:hidden}
.track{background:#eef3f1;border-radius:4px;height:8px;overflow:hidden}
.track i{display:block;background:#299c88;height:100%;border-radius:4px}
.scenario>:last-child{text-align:right}
.records{margin-top:26px}
.records h2{font-size:19px}
.records h2 span{margin-left:10px}
.outline{font-size:13px;min-height:33px;padding:4px 12px}
.caption{margin:7px 0 12px}
.tablewrap{overflow-x:auto;border-radius:12px}
table{border-collapse:collapse;width:100%;text-align:left;white-space:nowrap;font-size:13px}
th,td{padding:11px 12px;border-bottom:1px solid #e8eeec}
th:first-child,td:first-child{padding-left:19px}
th:last-child,td:last-child{padding-right:19px;text-align:center}
th{font-size:12px;font-weight:500;background:#f9fbfa;color:var(--muted);padding-top:7px;padding-bottom:7px}
th button,.reveal{font:inherit;border:0;background:none;color:inherit;padding:0;min-height:26px}
th button{font-weight:600}
th button:hover:not(:disabled),.reveal:hover:not(:disabled){background:transparent;color:var(--teal)}
th[aria-sort]:not([aria-sort=none]) button{color:var(--teal)}
th button::after{content:" ↕";opacity:.45}
th[aria-sort=ascending] button::after{content:" ↑";opacity:1}
th[aria-sort=descending] button::after{content:" ↓";opacity:1}
tbody tr:last-child td{border:0}
tbody tr:hover td{background:#fbfcfc}
.reveal{gap:10px;font-weight:600;text-align:left}
.reveal::before{content:"›";font-size:21px;color:var(--teal);font-weight:400}
.reveal[aria-expanded=true]::before{transform:rotate(90deg)}
td small{display:block;color:var(--muted);font-size:11px;font-weight:400}
.tag{display:inline-block;font-size:12px;border-radius:5px;padding:2px 7px;background:#f0f4f4;color:#415956}
.tag.gain{color:#006252;background:#e0f4eb}
.warn,.tag.lost{color:var(--amber)}
.tag.lost{background:#fff1df}
.value{gap:6px}
.value span{color:var(--muted)}
.value i{font-style:normal;color:#809a97}
.detail{background:#f7faf9}
.detail td{text-align:left!important}
.detail div{max-width:90vw;white-space:normal;overflow-wrap:anywhere;line-height:2}
.detail p{font-size:12px}
.detail code{display:block;margin-top:4px;padding:8px 12px;line-height:1.6;background:#e5eeec;border-radius:6px;
 color:#183c38;font:12px/1.6 Consolas,monospace;user-select:all;white-space:pre-wrap;overflow-wrap:anywhere}
.detail strong{color:var(--ink);font-weight:600;margin-right:9px}
.empty{padding:30px;text-align:center;color:var(--muted)}
nav{margin:16px 0 30px}
nav>div{gap:15px}
footer{margin-bottom:40px;border-top:1px solid var(--line);padding:19px 0;font-size:13px;line-height:1.85}
footer p{margin-top:7px}
@media(max-width:1000px){
  .wrap{width:94%}.titlebar{align-items:center}.dataset{min-width:250px}
  .metrics>div{padding:0 15px}.strata{padding:10px 15px;gap:6px 22px}
  .graphs{grid-template-columns:1fr}.graphs>section+section{border-left:0;border-top:1px solid var(--line)}
}
@media(max-width:760px){
  .wrap{width:92%}.mast{height:54px}.brand{font-size:15px;gap:7px}.brand span,.build>span{display:none}
  h1{font-size:27px}.titlebar{display:grid;padding:23px 0 14px;gap:12px}
  .dataset{min-width:0}.dataset select{max-width:100%}
  .filters{display:grid;grid-template-columns:1fr 1fr;gap:8px}.filters .search{grid-column:1/-1}
  .filters select{min-width:0;font-size:13px}
  .metrics{grid-template-columns:1fr 1fr;padding:0}
  .metrics>div{padding:14px 12px;gap:3px}
  .metrics>div:nth-child(3){border-left:0}.metrics>div:nth-child(n+3){border-top:1px solid var(--line)}
  .metrics strong{font-size:23px}.metrics span,.metrics p,.strata{font-size:12px}
  .strata{display:grid;grid-template-columns:1fr 1fr;gap:5px;font-size:11px}
  .graphs>section{padding:15px 12px}.bin span{font-size:10px}
  .scenario{gap:5px;grid-template-columns:44% 1fr 78px;font-size:12px}
  .records .subhead{gap:6px}.records h2{font-size:17px}.records h2 span{display:block;margin:0;font-size:12px}
  .caption{font-size:12px}.outline{padding:4px 8px}
  nav{flex-wrap:wrap;gap:9px}nav>div{gap:10px}
}
"""


JS = r"""
"use strict";
(() => {
  const get = id => document.getElementById(id);
  const data = JSON.parse(get("payload").textContent);
  const make = (tag, content, style) => {
    const el = document.createElement(tag);
    if (content !== null && content !== undefined) el.textContent = content;
    if (style) el.className = style;
    return el;
  };
  const text = (id, value) => get(id).textContent = value;
  const amount = n => n.toLocaleString("zh-CN");
  const num = (value, digits) => value.toLocaleString("zh-CN", {
    minimumFractionDigits: digits, maximumFractionDigits: digits
  });
  const ms = us => num(us / 1000, us < 1000 ? 3 : 2);
  const duration = us => us >= 1000000 ? num(us / 1e6, 3) + " 秒" : ms(us) + " ms";
  const ratio = (b, o) => {
    if (o <= 0) return "—";
    const shown = num(b / o, 2);
    for (const limit of [100, 1000]) {
      if (b < limit * o && shown === num(limit, 2)) return "＜" + shown + "×";
    }
    return shown + "×";
  };
  const better = r => r.b.win && r.o.win && (r.o.hp !== r.b.hp ||
    r.o.potions !== r.b.potions || r.o.turn !== r.b.turn);
  const verified = r => r.b.verified && r.b.clean && r.o.verified && r.o.clean;
  const pending = r => !r.o.win && r.paused && ["phase", "attrition"].includes(r.o.path);
  const tag = r => !r.o.win ? "lost" : r.b.win ? "both" : "gain";
  const status = r => ({both:"双方获胜", lost:"均未获胜", gain:"新增胜局"})[tag(r)];
  const title = id => data.cases[id] || id;
  const metric = rows => ratio(rows.reduce((s, r) => s + r.b.us, 0), rows.reduce((s, r) => s + r.o.us, 0));
  const states = new Map();
  const names = new Map(data.groups.map(g => [g.id, g.title]));
  const source = get("source"), pageSize = 20;
  let current, all = [], shown = [], page = 0, order = "", ascending = true, side = "o", scenario = "";
  text("version", "0.3.0 基线  →  " + data.version);
  text("shortHash", data.digest.slice(0, 10));
  text("digest", data.digest);

  function register(parent, group, key) {
    group.rows = group.keys.flatMap(k => data.runs[k].rows);
    const option = make("option", group.title + " · " + amount(group.rows.length) + " 组");
    option.value = key;
    parent.append(option);
    states.set(key, group);
  }
  const combined = make("optgroup");
  combined.label = "汇总数据";
  source.append(combined);
  for (const g of data.groups) register(combined, g, g.id);
  if (data.groups.length > 1) {
    register(combined, {title:"主测试和外部批次", keys:data.groups.flatMap(g => g.keys),
      note:"固定节点预算。合并主测试与所有外部批次的不同起点，不含压力、重复、限时、自动继续及保护条件。"}, "pooled");
  }
  for (const g of data.groups) {
    const block = make("optgroup");
    block.label = g.title + " · 单组原始报告";
    source.append(block);
    for (const [key, run] of Object.entries(data.runs)) {
      if (run.suite !== g.id) continue;
      for (const r of run.rows) r.key = key;
      const note = run.auto ? "未获胜时自动转入原生搜索，包含这一过程的耗时。" :
        !run.nodes ? "限时测试。按计时上限运行，未指定原生节点数上限。" :
        key.endsWith("guards") ? "核对提前斩杀、原生回退和战斗中回复的保护条件。" :
        key.startsWith("complex-run") ? "与第一进程使用相同起点。该批次没有重复纳入主测试。" :
        run.opening === "turn2" ? "额外携带一件遗物，先扣除 7 点生命，经原生引擎结算首回合后开始求解。" :
        "敌人意图已确定，从当前战斗的初始手牌开始求解。";
      register(block, {title:run.name, note:key + " · " + note, keys:[key]}, "run/" + key);
    }
  }

  const verdict = {
    both: r => r.b.win && r.o.win, gain: r => !r.b.win && r.o.win,
    better, tie: r => r.b.win && r.o.win && !better(r), lost: r => !r.b.win && !r.o.win,
    paused: pending
  };
  function filter() {
    const query = get("query").value.trim().toLowerCase();
    const accept = verdict[get("result").value], threshold = get("speed").value, round = get("round").value;
    shown = all.filter(r => {
      if (scenario && r.case !== scenario) return false;
      if (query && ![title(r.case), r.case, String(r.seed), r.key, r.o.path].some(t => t.toLowerCase().includes(query))) return false;
      if (accept && !accept(r)) return false;
      if (round === "first" && r.rep || round === "later" && !r.rep) return false;
      if (!threshold) return true;
      if (r.o.us <= 0) return false;
      if (threshold === "slow") return r.b.us < r.o.us;
      const low = Number(threshold);
      return r.b.us >= low * r.o.us && (low >= 100 || r.b.us < low * 10 * r.o.us);
    });
    get("reset").disabled = !(query || accept || threshold || round || scenario);
    const notice = get("notice");
    notice.replaceChildren();
    if (scenario) {
      const active = make("button", title(scenario) + "  ×");
      active.setAttribute("aria-label", "取消场景筛选");
      active.addEventListener("click", () => {scenario = ""; filter();});
      notice.append(active);
    }
    if (!get("reset").disabled) notice.append(make("span", "筛选后 " + amount(shown.length) + " / " + amount(all.length) + " 组，所有指标同步更新。"));
    get("board").hidden = !shown.length;
    get("empty").hidden = !!shown.length;
    get("export").disabled = !shown.length;
    if (shown.length) {
      stats();
      histogram();
      ranking();
    }
    sortRows();
  }
  function reset() {
    for (const id of ["query","result","speed","round"]) get(id).value = "";
    scenario = "";
    order = "";
    filter();
  }
  function selectGroup() {
    current = states.get(source.value);
    all = current.rows;
    text("scope", current.note);
    const meta = data.runs[current.keys[0]];
    const budget = meta.nodes ? "原生束搜索预算 " + amount(meta.nodes) + " 节点，目标时限 " + (meta.budget/1000) + " 秒" :
      "目标时限 " + (meta.budget/1000) + " 秒，无固定节点预算";
    text("limits", budget + "。明细按基线 → 新版显示。点击场景名展开路径和校验信息。");
    reset();
  }
  function stats() {
    const n = shown.length;
    const baseUs = shown.reduce((sum,r) => sum + r.b.us, 0), optUs = shown.reduce((sum,r) => sum + r.o.us, 0);
    const wins0 = shown.filter(r => r.b.win).length, wins1 = shown.filter(r => r.o.win).length;
    const times = shown.map(r => r.o.us).sort((a,b) => a - b);
    text("ratio", ratio(baseUs, optUs));
    text("time", duration(baseUs) + " → " + duration(optUs));
    text("wins", amount(wins0) + " → " + amount(wins1));
    text("gain", "新增 " + (wins1 - wins0) + " 场 · 另有 " + shown.filter(better).length + " 场更优");
    text("p95", ms(times[Math.ceil(n * .95)-1]));
    get("p95").append(make("small", "ms"));
    text("median", "中位数 " + ms((times[(n-1) >> 1] + times[n >> 1]) / 2) + " ms");
    text("verified", amount(shown.filter(verified).length) + " / " + amount(n));
    const pause = shown.filter(pending).length;
    text("paused", pause ? "未获胜且暂停待续 " + pause + " 场" : "原生回放和现场检查通过");
    const strata = get("strata");
    strata.replaceChildren();
    for (const [label, value] of [
      ["不同起点", amount(new Set(shown.map(r => [r.case,r.seed,r.root].join("/"))).size)],
      ["双方获胜", metric(shown.filter(r => r.b.win && r.o.win))],
      ["首轮计时", metric(shown.filter(r => r.rep === 0))],
      ["后续轮次", metric(shown.filter(r => r.rep > 0))]
    ]) {
      const piece = make("span", label);
      piece.append(make("strong", value));
      strata.append(piece);
    }
  }
  function histogram() {
    const edges = [1,3,10,30,100,300,1000,Infinity];
    const counts = edges.map(() => 0);
    for (const r of shown) counts[edges.findIndex(v => r[side].us < 1000*v)]++;
    const max = Math.max(1, ...counts), graph = get("hist");
    graph.className = side === "b" ? "baseline" : "";
    get("old").setAttribute("aria-pressed", String(side === "b"));
    get("new").setAttribute("aria-pressed", String(side === "o"));
    graph.replaceChildren();
    const messages = [];
    counts.forEach((v,i) => {
      const bin = make("div", null, "bin"), bar = make("i", null, "bar");
      const label = i === 0 ? "<1" : i === 7 ? "≥1000" : edges[i-1] + "–" + edges[i];
      bar.style.height = (v > 0 ? Math.max(2, 74*v/max) : 0) + "px";
      bin.title = label + " ms · " + v + " 组 · " + num(100*v/shown.length,1) + "%";
      bin.append(make("b", amount(v)), bar, make("span", label));
      graph.append(bin);
      messages.push(bin.title);
    });
    graph.setAttribute("aria-label", messages.join("，"));
  }
  function ranking() {
    const sums = new Map(), area = get("ranking");
    for (const r of shown) sums.set(r.case, (sums.get(r.case) || 0) + r.o.us);
    const entries = [...sums].sort((a,b) => b[1]-a[1]).slice(0,5);
    area.replaceChildren();
    for (const [name,time] of entries) {
      const entry = make("button", null, "scenario"), track = make("span", null, "track"), bar = make("i");
      bar.style.width = (100*time/Math.max(1,entries[0][1])) + "%";
      track.append(bar);
      entry.title = title(name) + " · " + name;
      entry.append(make("span", title(name)), track, make("span", duration(time)));
      entry.addEventListener("click", () => {scenario = scenario === name ? "" : name; filter();});
      area.append(entry);
    }
  }


  const columns = [
    ["case", "场景", r => title(r.case)], ["seed", "种子", r => r.seed],
    ["result", "结果", r => tag(r)], ["time", "耗时 ms", r => r.o.us],
    ["speed", "加速比", r => r.o.us ? r.b.us/r.o.us : -1],
    ["hp", "余血", r => r.o.hp-r.b.hp], ["turn", "回合", r => r.o.turn-r.b.turn],
    ["potions", "用药", r => r.o.potions-r.b.potions], ["", "复核"]
  ];
  for (const [key,label] of columns) {
    const th = make("th");
    th.scope = "col";
    if (key) {
      const btn = make("button", label);
      btn.addEventListener("click", () => {
        ascending = order === key ? !ascending : ["case","seed","result"].includes(key);
        order = key;
        sortRows();
      });
      th.id = "sort-" + key;
      if (["hp","potions","turn"].includes(key)) btn.title = "按差值排序（新版减基线）";
      else if (key === "time") btn.title = "按新版耗时排序";
      th.append(btn);
    } else th.textContent = label;
    get("headers").append(th);
  }
  function sortRows() {
    for (const [key] of columns) if (key) {
      get("sort-" + key).setAttribute("aria-sort", key !== order ? "none" : ascending ? "ascending" : "descending");
    }
    if (order) {
      const read = columns.find(c => c[0] === order)[2];
      shown.sort((a,b) => {
        const x = read(a), y = read(b);
        return (ascending ? 1 : -1) * (typeof x === "number" ? x-y : x.localeCompare(y, "zh-CN"));
      });
    }
    page = 0;
    populate();
  }
  function compare(r, field) {
    const fmt = field === "us" ? ms : value => value < 0 ? "—" : String(value);
    const cell = make("td"), pair = make("div", null, "value");
    pair.append(make("span", fmt(r.b[field])), make("i", "→"), make("b", fmt(r.o[field])));
    cell.append(pair);
    return cell;
  }
  function explain(row, r, id, button) {
    if (button.getAttribute("aria-expanded") === "true") {
      get(id).remove();
      button.setAttribute("aria-expanded", "false");
      return;
    }
    const tr = make("tr", null, "detail"), cell = make("td"), details = make("div");
    const info = (name, value) => {
      const p = make("p");
      p.append(make("strong", name), document.createTextNode(value));
      details.append(p);
    };
    tr.id = id;
    cell.colSpan = columns.length;
    const unit = data.runs[r.key];
    info("原始记录", names.get(unit.suite) + " · " + r.key + " · " + (unit.opening === "turn2" ? "第二回合" : "开局")
      + " · 第 " + (r.rep+1) + " 轮 · 种子 " + r.seed + (unit.auto ? " · 未获胜自动继续" : ""));
    for (const [name, p] of [["基线",r.b], ["新版",r.o]]) {
      info(name, (p.win ? "获胜" : "未获胜") + " · " + p.path + " · " + amount(p.us) + " µs · "
        + amount(p.nodes) + " 个原生节点 · " + (p.verified ? "回放通过" : "回放未通过")
        + " · " + (p.clean ? "根状态不变" : "根状态变化"));
    }
    if (r.candidates != null) info("数值候选", amount(r.candidates) + " 个 · 复验 " + r.attempts + " 次 · 拒绝 " + r.rejected + " 次 · " + r.tactics);
    if (pending(r)) info("暂停", "已原生复核战败路线。仍可继续搜索，不能断言必败。");
    if (r.inert) info("消耗堆", "新版有 " + r.inert + " 步出现了不影响后续操作的进阶之灾与晕眩排列差异。");
    if (r.cards) info("新版实际出牌 ID", r.cards.split(",").join(" · "));
    info("开局指纹", r.root);
    if (r.deck) info("牌组指纹", r.deck);
    info("单场复现", "在源码目录用 PowerShell 运行。仅复现起点和预算，单轮跟踪的耗时不用于测速。");
    details.append(make("code", r.replay));
    cell.append(details);
    tr.append(cell);
    button.setAttribute("aria-expanded", "true");
    row.after(tr);
  }
  function populate() {
    const rows = get("rows"), n = shown.length, start = page * pageSize, end = Math.min(n, start + pageSize);
    text("count", amount(n) + " 组配对");
    rows.replaceChildren();
    for (let i = start; i < end; i++) {
      const r = shown[i], row = make("tr"), label = make("td"), seed = make("td", String(r.seed));
      const reveal = make("button", null, "reveal");
      const name = make("span", title(r.case));
      name.append(make("small", r.case));
      reveal.append(name);
      reveal.setAttribute("aria-expanded", "false");
      reveal.setAttribute("aria-label", "查看" + title(r.case) + "，种子 " + r.seed + " 的原始记录");
      reveal.addEventListener("click", () => explain(row, r, "line-" + i, reveal));
      label.append(reveal);
      seed.append(make("small", "第 " + (r.rep + 1) + " 轮"));
      const result = make("td"), speed = make("td");
      result.append(make("span", status(r), "tag " + tag(r)));
      if (pending(r)) result.append(make("small", "暂停待续"));
      const level = r.o.us <= 0 ? "" : r.b.us >= 100*r.o.us ? "positive" : r.b.us < r.o.us ? "warn" : "";
      speed.append(make("strong", ratio(r.b.us, r.o.us), level));
      row.append(label, seed, result, compare(r,"us"), speed, compare(r,"hp"), compare(r,"turn"),
        compare(r,"potions"), make("td", verified(r) ? "✓ 通过" : "未通过", verified(r) ? "positive" : "warn"));
      rows.append(row);
    }
    text("range", n ? "第 " + amount(start+1) + " – " + amount(end) + " 组，共 " + amount(n) + " 组" : "暂无数据");
    text("page", n ? page+1 + " / " + Math.ceil(n/pageSize) : "0 / 0");
    get("back").disabled = page <= 0;
    get("next").disabled = end >= n;
  }
  function exportCsv() {
    const safe = value => {
      let s = String(value ?? "");
      if (typeof value !== "number" && /^\s*[=+\-@]/.test(s)) s = "'" + s;
      return '"' + s.replace(/"/g, '""') + '"';
    };
    const records = [["报告","场景","场景编号","种子","计时轮次","基线胜","新版胜","基线微秒","新版微秒","加速比",
      "基线余血","新版余血","基线回合","新版回合","基线用药","新版用药","原生复验","暂停待续","基线路径","新版路径",
      "开局指纹","牌组指纹","构建SHA256"]];
    for (const r of shown) records.push([r.key,title(r.case),r.case,r.seed,r.rep+1,r.b.win,r.o.win,r.b.us,r.o.us,
      r.o.us ? r.b.us/r.o.us : "",r.b.hp,r.o.hp,r.b.turn,r.o.turn,r.b.potions,r.o.potions,Number(verified(r)),
      Number(pending(r)),r.b.path,r.o.path,r.root,r.deck,data.digest]);
    const csv = records.map(row => row.map(safe).join(",")).join("\r\n") + "\r\n";
    const download = make("a");
    download.href = URL.createObjectURL(new Blob(["\ufeff", csv], {type:"text/csv;charset=utf-8"}));
    download.download = "STS1-" + source.value.replace("/", "-") + "-" + shown.length + ".csv";
    document.body.append(download);
    download.click();
    download.remove();
    setTimeout(() => URL.revokeObjectURL(download.href), 2000);
  }
  source.addEventListener("change", selectGroup);
  get("query").addEventListener("input", filter);
  for (const id of ["result","speed","round"]) get(id).addEventListener("change", filter);
  for (const id of ["reset","clear"]) get(id).addEventListener("click", reset);
  get("old").addEventListener("click", () => {side = "b"; histogram();});
  get("new").addEventListener("click", () => {side = "o"; histogram();});
  get("back").addEventListener("click", () => {page--; populate();});
  get("next").addEventListener("click", () => {page++; populate();});
  get("export").addEventListener("click", exportCsv);
  source.value = "full";
  selectGroup();
})();
"""
