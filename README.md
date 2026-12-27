# 尖塔求解 · STS1

这是《杀戮尖塔 1》的中文单场战斗 Mod。以当前牌序、敌人状态和游戏随机数为起点，搜索从现在到战斗结束的操作序列。默认自动搜索、手动执行。不会替你走地图或选择奖励。

**当前源码使用纯数值战斗求解。** 读入起点后，搜索、继续优化、用药、手牌重排和敌人预测都在数值内核中完成。选定胜局后才在隔离的游戏副本中复核。对照本机原版名录，已接入 370 个卡牌及选项 ID、178 件遗物、42 种药水和 66 类敌人。具体交互有测试边界，复核不一致时禁止执行。详见[实测与限制](docs/benchmarks/vanilla.md)、[卡牌](docs/benchmarks/vanilla-cards.md)、[遗物和药水](docs/benchmarks/vanilla-items.md)、[敌人](docs/benchmarks/vanilla-enemies.md)。

**[下载实测版](https://github.com/MOGUUUUUU/sts1-solver/releases/tag/v0.4.0-dev.d894f3b3)** · [开发进度与测试数据](docs/STATUS.md) · [搜索架构](SEARCH.md) · [项目对比](COMPARISON.md) · [设置面板](docs/images/settings.png) · [药水侧栏](docs/images/potions.png) · [许可与致谢](THIRD-PARTY-NOTICES.md)

![战斗面板示例数据，由面板自身的绘制代码生成](docs/images/battle.png)

图中路线及性能数字来自界面测试样例。截图和操作说明对应当前源码，下方的历史下载快照尚未包含新版面板、药水预期和帧调度调整。

## 安装 0.4.0 开发快照 D894F3B3

[单独下载 Mod](https://github.com/MOGUUUUUU/sts1-solver/releases/download/v0.4.0-dev.d894f3b3/STS1-Solver.jar) · [安装压缩包](https://github.com/MOGUUUUUU/sts1-solver/releases/download/v0.4.0-dev.d894f3b3/STS1-Solver-0.4.0-dev.d894f3b3.zip) · [SHA-256](https://github.com/MOGUUUUUU/sts1-solver/releases/download/v0.4.0-dev.d894f3b3/SHA256SUMS.txt)

此预发布版已通过无头测试，仍待图形客户端验证。启动器显示的版本号为 `0.4.0`，请按构建摘要区分历史版本。先关闭自动执行，手动核对建议。更改药水策略、手动出牌或发现选择弹窗与预测不同后，请停止执行并重新搜索。

1. 确认已安装一代的 ModTheSpire 和 BaseMod。本版按 Steam 游戏版本 `12-18-2022` 编译。
2. 退出游戏。将 `STS1-Solver.jar` 放入游戏根目录下的 `mods` 文件夹，没有就新建。默认位置为 `C:\Program Files (x86)\Steam\steamapps\common\SlayTheSpire\mods`。
3. 从 Steam 选择带 Mod 启动。**取消勾选所有旧的 STS1 Engine Solver / sts1-engine-solver**，再勾选 BaseMod 和「尖塔求解 · STS1」。两版共享 Java 类名，同时加载可能冲突。无需覆盖或删除创意工坊文件。
4. 首次建议仅启用 BaseMod 和本 Mod，进入一场普通战斗，保持自动执行关闭，核对第一回合路线、目标和预计战损。

## 操作

- 「药水」「成长」「设置」在主面板右侧打开。贴近屏幕右边缘时，主面板会临时左移或缩窄。关闭子面板后恢复原布局。
- 「当前路线摘要」显示预计回合数、扣血或净回复、用药瓶数和药名、剩余生命。扣血和本轮未找到胜局的提示标红。搜索中会标明候选是否已经回放校验。
- 回合明细列出生命和能量变化以及当回合使用的药水。同名药水会合并显示，例如「火焰药水 ×2」。HP 包含敌方结算，能量从本回合第一步前算到点击结束回合前或击杀时。
- 「节点/秒」按本次求解生成的数值候选计，扣除暂停等待时间。不同规划器可能按动作或整手牌展开。这个数值不能直接换算成每秒内核步数。
- 手动跟打时，看到「手牌 3 · 打击」就选这一步开始时手牌区的第 3 张。相同的牌被其他手牌隔开时，先打哪一张会改变弃牌顺序，可能影响下次洗牌。标出牌位的步骤会分开显示，复制路线也保留位置。药水会标出从左起的槽号及需要选择的目标。复制路线时会列出当前剩余能量，连续相同动作会标出下一次该执行第几次。搜索中的候选路线不能复制。
- 拖动标题栏移动，拖右边、底边或右下角调整尺寸。滚轮查看回合，Home 键回到当前步骤。收起后仍可操作搜索和执行。
- 「自动搜索」在玩家操作阶段检测稳定局面。新安装时普通战默认 10 秒，首领战翻倍，上限 600 秒。升级时沿用已有配置，旧配置缺少 `deepSeconds` 时默认不限时。求解器按帧率和实际帧耗时，每帧分配约 4–9 毫秒给搜索。初始化、单次动作结算和回放仍可能超时。相同时限内可检查的节点可能减少。选牌弹窗可能需要先手动处理。
- 「停止搜索」暂停并尽量保留已有候选。同一局面下可以继续搜索。「重新搜索」会丢弃该局面的缓存并重算。修改药水策略后请重新搜索。
- 在第一步之前点「继续优化」，会保留已复核胜局，尝试更多数值分支。只有评分更高且通过复核的新路线才能替换原路线。
- 「暂未找到胜局」可能由时间、容量或搜索范围限制引起。有保留进度时可以继续。只有完整覆盖受支持的特例并完成证明，才显示「已证明无胜解」。
- 部分选牌窗口允许选中再取消，把一张牌移到最右边。照路线依次操作，按**每次点击时**的牌位辨认目标。「早有准备+」的最终弃牌顺序也会影响之后的洗牌。快速确认设置改变后请重新计算。
- 「执行本回合」包含计划中的回合结束动作。「执行本场战斗」部署整条路线。「自动执行」需先开启自动搜索，启用后会保留到下次启动。停止执行会关闭该开关，已经提交的动作可能仍会结算。停止后新弹出的选牌交给玩家处理，面板会等待结算并核对局面。若实际选择改变了路线，请重新搜索。
- 仅允许执行通过模拟回放校验且符合药水策略的胜利路线。实战状态与预测不符时会停止。回放通过并不保证每个原版或第三方 Mod 交互都与预测一致。
- 「设置」中用下拉列表选择搜索时限、出牌间隔和面板不透明度。还可以恢复布局、复制路线和开启出牌指引。「成长」说明本场计分规则。
- 「药水」可整栏禁用，也可逐槽选择智能、强制或禁用。智能模式下，打开「预期省血」下拉列表，滚轮浏览 0–99 HP。默认按药水种类设为 9、14 或 18 HP。两个同名药槽可以设置不同预期。更换药水种类后使用新药水的默认值。
- 遇到异常时，打开「设置」点击「导出日志」。求解器在后台生成 ZIP 并尝试在资源管理器中定位。文件保存在 `%USERPROFILE%\sts1-battle-solver\reports`，包含最近 2 MiB 求解器日志、本次启动最近 8 条错误的堆栈、当前战斗和路线、配置及运行环境。日志只保存在本机，分享前请先检查内容。

## 求解口径

优先找到符合强制用药要求的胜局。比较胜局时，从终局生命中减去主动喝掉的各瓶智能药水的预期省血量。同分时先选用药少的路线，再比较终局生命和获胜回合。比如预期为 9 HP，喝药能省 9 HP 就留药，能省 10 HP 才喝。如果已找到的胜局都需要用药，优先保住胜局。面板上的扣血和剩余生命只反映战斗中实际模拟的变化。

求解器能看到内部牌序和随机状态。被动消耗的瓶中精灵不计为主动喝药。逃离不计胜利。评分不额外估算战后回复，也不为永久成长、金币和后续关卡赋值。

遇到未支持的规则、未知 Mod 或复核不一致，求解器会停止并给出原因。若实际执行与已验证步骤不同，也会停止。开发用的原生束搜索和独立差分工具保留在仓库中。

面板中的“当前最佳”只覆盖已经找到的路线。未校验的候选仅供预览，不能执行或复制。限时、束宽、隐藏状态和第三方 Mod 交互都可能影响结果。即使选择不限时，也不保证数学上的全局最优。

## 开发与验证

[数值战斗内核](SEARCH.md#通用战斗内核)支持多回合、开局选牌、手牌重排、敌人预测、生成牌、药水与遗物。参见[当前实测](docs/benchmarks/vanilla.md)、[预览版对照](docs/benchmarks/numeric-search.md)和[早期混合版对照](docs/benchmarks/combat-kernel.md)。

只使用数值内核时，运行 `powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -KernelOnly -Test`。它只需要 JDK，生成的 `dist\STS1-CombatKernel.jar` 可直接放入 Java 8 项目的类路径。[两回合独立示例](docs/benchmarks/combat-kernel.md#只用-jdk-8-运行数值内核)给出了构造起点、求解和重放的代码。

在 Windows 上安装 JDK 8 和游戏依赖后，可在仓库根目录运行 `powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -Test`。输出为 `dist\STS1-Solver.jar`。源码和安装包均不含游戏、ModTheSpire 或 BaseMod。

全新克隆可直接跑 `unit` 或 `quick`。运行 `coverage`、`extended`、`defaults` 或 `belt` 前，将[历史参考数据](https://github.com/MOGUUUUUU/sts1-solver/releases/download/v0.4.0-dev.bdc8e3aa/STS1-Solver-references.zip)解压到仓库的 `dist` 目录。压缩包只含 JSON，不会替换 JAR。

先运行与改动相符的最小测试，再进入整套对照。只有同一次测试里从相同起点运行的两版才用于计算加速比。

历史成绩按实际生命排序。为对齐这个目标，`complex`、`battle-bench` 的配对、历史对照和批量审计在独立测试目录内把可选火焰药水的预期设为 0。`belt` 组对各瓶药也采用 0。强制和禁用规则照常生效。要观察当前默认药水预期，可单独运行 `bench.ps1 -Mode complex -Audit -Only potion`。这些测试不改玩家的配置。

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\verify.ps1 -Suite quick
powershell -NoProfile -ExecutionPolicy Bypass -File .\verify.ps1 -Suite coverage
powershell -NoProfile -ExecutionPolicy Bypass -File .\verify.ps1 -Suite extended
powershell -NoProfile -ExecutionPolicy Bypass -File .\verify.ps1 -Suite complex
powershell -NoProfile -ExecutionPolicy Bypass -File .\verify.ps1 -Suite full
```

需要 JDK 8 或以上、Python 3.8+ 及 Steam 本地游戏、ModTheSpire、BaseMod。可传 `-SteamDir` 或分别传 `-GameDir`、`-WorkshopDir`。报告写入 `build/verify` 的独立子目录。所有命令均只构建和测试，不会自动安装 Mod。

| 测试套件 | 用途 |
|---|---|
| `unit` | Java 单元测试、独立穷举、界面绘制检查及 Python 报告测试 |
| `stress` | 在 `unit` 基础上把单敌差分扩到 30,000 场、三敌差分扩到 2,400 场，另用独立代码检查一场跨两次洗牌的三哨卫。发布时自动运行，单独跑不启动游戏引擎 |
| `quick` | 数值执行、内核逐步差分、现场状态、原生引擎调用插桩及安全边界检查。可用 `-SolverJar` 指定待测 JAR，另加 `-BaselineJar` 做小规模同起点对照 |
| `legacy` | 通过 `-SolverJar` 指定历史混合版，保留原先的回退行为检查。下列历史基准也有专用旧口径，不能用作纯数值版通过的证据 |
| `coverage` | 使用发布包中 856 组固定节点记录，只重跑新版并校验原生回放、开局指纹和成绩。可用 `-ReferenceDir` 指定一套已验证的报告 |
| `extended` | 使用随包报告复核 3,496 场。旧参考目录可兼容 3,056、2,616、2,176 或 1,736 场，已存在的批次必须完整。默认合并审计进程，可用 `-SeparateProcesses` 分开定位问题 |
| `complex` | 增加 50 场固定节点和 20 场限时对照 |
| `defaults` | 只测原有 50 个复杂起点，每种场景单独启动。使用新安装的默认时限，普通战 10 秒，首领战 20 秒，不限原生节点。5 局指定必须使用火焰药水。只计时到首次返回或暂停，不含画面调度和手动继续。与 `dist/complex-040.json` 核对起点。另存 `defaults.md` 和 `defaults.json` |
| `full` | 独立进程复测、四角色进阶 20 开局与第二回合、三哨卫、混合场景、未获胜自动继续，共 1,186 组配对 |
| `challenge` | 另测 440 组配对和 10 项保护条件。用 `-ChallengeSeed` 更换整批种子 |
| `varied` | 同一批变体牌组在开局与第二回合配对，共 340 场，另有 10 项保护条件 |
| `catalog` | 四名角色打 100 场进阶 20 战斗。核对新增的 18 种牌是否在原生验证路线中实际打出，另有 10 项保护条件 |
| `holdout` | 固定偏移 77118823，配对 440 场并复测 10 项保护条件。开发阶段已用该批发现并纠正回退，现作为固定回归集 |
| `validation` | 额外 440 场和 10 项保护条件。由开发版 JAR 指纹的前七位 `DD379DB` 确定偏移 231963099，与前两批种子不重叠 |
| `crosscheck` | 保留合并后首次查出三哨卫和史莱姆首领评分回退的 440 场及 10 项保护条件。偏移 80377075 来自先前构建的前七位 `4CA74F3` |
| `shuffle` | 固定偏移 141700810，来自构建指纹的前七位 `8722ECA`。保留查出三哨卫弃牌顺序影响血量和回合数的 440 场及 10 项保护条件 |
| `release` | 构建并测试一次，冻结 JAR，依次运行八批配对和扩展回归。在本地更新 `PERFORMANCE.md`、`dist` 报告与 ZIP，不安装或上传 |

### 可选药水与实战覆盖

已接入原版 42 种药水。通用规划按实物槽位比较多瓶组合、禁用、强制与预期代价，处理自动复活、战中生成与空槽再利用。普通决斗保留单瓶专用加速。见[物品验证与边界](docs/benchmarks/vanilla-items.md)。

[实战日志工具](examples/live/README.md)可读取指定文件，查看历史路线和执行偏离。旧统计中的原生回退只适用于混合版。未选中文件时不会扫描玩家目录。

```powershell
python -X utf8 -B examples/live/summary.py (Join-Path $env:USERPROFILE "sts1-battle-solver\solver.log")
```

单独比较带药水的原生引擎战斗，可在已有 JAR 时运行下列测试。8 个进阶 20 固定场景各运行 12 轮，种子偏移取前一构建指纹前七位 `0988FCA` 对应的十进制数。双方都携带相同的可选药水，统计时保留转入原生搜索或未获胜的局面。此组不加入常规的 692 个主测试起点。

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\bench.ps1 -Mode belt -BudgetMs 20000 -Nodes 5200 -SeedOffset 9998282 -SeedStep 9013 -Repeats 12 -TimeoutSeconds 600
```

默认在命令开头输出的测试目录中生成 `belt.md` 和 `belt.json`。用同一脚本和 `-SolverJar` 选项运行前一构建后，可通过 `python -X utf8 -B tools/belt.py 新目录 --prior 旧目录` 比较各场评分。测试沿用 `field` 起点和计时方法，用附加的 `BELT` 日志区分开局生命和药水类别。评分对照要求开局指纹一致，耗时只在同一进程内比较。

历史参考数据包附有三批允许主动用药的参考记录。运行 `powershell -NoProfile -ExecutionPolicy Bypass -File .\verify.ps1 -Suite belt` 可一次检查 384 个不同起点。脚本构建一次，按批复核两套历史成绩，只运行待测求解器。每批保存 CSV 和质量汇总。多个构建共存时可用 `-ReferenceDir` 指定含三份参考报告的 `checks-*` 目录。这项检查只对照成绩，不计算提速。

排查问题时可以给上面的 `bench.ps1` 命令加 `-Audit`，只搜索新版。加 `-Against 已通过配对测试的目录\report.json` 可以核对起点、预算和两套历史成绩。排查单一场景时可用 `-Audit -Only green-start -Trace -Against 已通过配对测试的目录\report.json`，固定节点数、时间预算、起始种子、步长和轮次均要与参考批次一致。审计会核对开局生命、药水、战损标记和参考报告两侧的搜索预算。第二批测试将偏移改成 `42637898`、步长改成 `32083`，其余参数相同。

### 历史混合版测试路线

当前源码使用 `unit`、`quick` 和[同起点验证流程](docs/benchmarks/vanilla.md)。下面保留混合版参考数据及流程。

1. 调整状态转换、剪枝或界面时先跑 `unit`。用小局面的独立穷举检查伤害上界、最低战损与最佳路线，并对洗牌顺序、弃牌、能量、虚弱、易伤和攻防组合做专项检查。
2. 改动原生接入时跑 `quick`。同一套构建会检查现场还原、失败回退、困难胜局、分片及恢复。只检查出牌与选牌时，可对已构建 JAR 单独运行 `.\bench.ps1 -Mode execution-check -TimeoutSeconds 60`。测试使用独立设置目录，检查出牌后停止、玩家接手弃牌、同名药水和换药保护。用同一份已结算的战斗分别核对 31 种战斗外遗物和 17 种被禁用的药水，检查原生复核后的出牌、耗药与终局成绩。再对照涅奥的悲恸、模组列表以及各槽位的可选药水。另用 9 个曾退步的固定测试起点快速复核三哨卫、史莱姆首领和猎人飞刀。其中一场三哨卫，旧版在默认时限下以 71 生命、不用药、第 5 回合获胜。新版的目标成绩按独立验证结果固定为 72 生命、不用药、第 7 回合获胜。先对起点指纹，再按胜负、血量、用药和回合数检查成绩，最后用旧复制器完整回放。另外在四名角色共 15 个小型战斗中用原生引擎穷举全部出牌和结束回合的选择，比较最优成绩。对格挡和力量药水再各做三场独立原生穷举，比较省药、用药、无伤和带伤获胜。还会对照正常发牌和省略发牌时的敌人预测，主动触发副本安装和卸载错误，核对原生状态、随机流与存档目标。
   三哨卫的独立测试见 [Sentry3118.java](tests/Sentry3118.java)。日常测试检查已知胜局。原生检查核对起点指纹、牌序、卡牌数值、洗牌随机数和敌人意图。`stress` 和 `release` 还会逐张尝试合法牌位、目标和提前结束回合，检查能否以至少 72 生命在第 6 回合内获胜，或以至少 73 生命获胜。只在给定规则和起点内比较。超出枚举上限会报告证据不足并失败。

   想单独检查跨多回合的攻防和洗牌，在已有 JAR 的情况下运行 `.\bench.ps1 -Mode execution-check -ExactAttrition -TimeoutSeconds 180`。它会读取六场进阶 20 乐加维林第二回合的输入，用独立枚举核对胜负、终局生命与胜利回合。执行检查的私有目录中还会生成 `verified-route.png`，展示同名牌位测试中实际交给面板的路线。`attrition-optima.csv` 另列枚举结果和求解器实际回放后的敌方血量。
3. 日常跑 `coverage`，涉及搜索、卡牌、复制器或发布时再跑 `extended`。合并进程只用来复核成绩和回放，逐场与两套旧记录比较。这一步省去了重新计算原生基线的时间。
4. 对比速度时跑 `full` 和目标外部批次。每个计时组都新启游戏引擎，按预设和轮次交替两版顺序，保留首轮记录。需要验证新局面时，在调整搜索前确定新的 `-ChallengeSeed`，保留整批结果。

`full`、`challenge -ChallengeSeed 137420159`、`holdout`、`varied`、`catalog`、`validation`、`crosscheck`、`shuffle` 共运行 3,896 组新旧版配对，包含重复起点和多种预算。扩展回归复用其中的固定节点起点，不重复计作新战斗。

完整复测和打包可运行 `powershell -NoProfile -ExecutionPolicy Bypass -File .\verify.ps1 -Suite release`。每批数据在 `build/verify` 同一目录下分开保存。扩展回归只读本次生成的参考，避免混入已有报告。此流程会重建本机报告和安装包。当前战斗内核的本地检查及独立对照见[内核实测](docs/benchmarks/combat-kernel.md)。可用 Node.js 18 或更高版本运行 `node tools/test_dashboard.js` 检查生成的网页报告。

需要检查新版是否保住了上一个优化版的成绩时，可复用两次发布已生成的数据。将旧批次的 `reference` 目录（或之前备份的 `dist`）和新批次的 `extended` 目录传给下列命令，无需再次启动游戏引擎。请把目录名替换为实际测试目录。

```powershell
python -X utf8 -B tools/compare_revisions.py build/verify/旧批次/reference build/verify/新批次/extended
```

工具逐场核对种子、开局指纹和成绩。退出码 0 表示通过，1 表示有退步，2 表示证据不足或起点不一致。只在新版出现的场次单列。跨批次用时不用于计算加速比。

以下示例检查参考文件及三哨卫、首领和飞刀的回归起点。单场跟踪会写出分步日志，不能用它估计正常耗时。

```powershell
python -B tools/qualification.py dist --suite extended --plan
.\bench.ps1 -Mode complex -Only sentries -SeedOffset 77213870 -Repeats 1 -BudgetMs 20000 -Nodes 5200 -Trace -Report build/sentries.md
.\bench.ps1 -Mode field -Only red-boss -SeedOffset 77118823 -Repeats 1 -BudgetMs 20000 -Nodes 5200 -Trace -Report build/boss.md
.\bench.ps1 -Mode field -Only green-knives -SeedOffset 77213870 -Repeats 1 -BudgetMs 20000 -Nodes 5200 -Trace -Report build/knives.md
```

完整差分测试可用 `powershell -NoProfile -ExecutionPolicy Bypass -File .\verify.ps1 -Suite stress` 一次运行。只需运行其中的两个程序时，可以使用下方命令。

飞刀与过牌的差分测试默认抽取 400 场短战，可单独扩到 30,000 场。两次搜索必须都到达可判定结果，再逐场比较胜负、血量、药水和回合数。三敌差分默认 96 场，扩展到 2,400 场时会对照两种回合末计算方法，检查出牌序列、成绩、候选数和展开数。

```powershell
New-Item -ItemType Directory -Force -Path build/duel-check | Out-Null
$planner = Get-ChildItem src/main/java/sts1solver/fast/*.java
javac -encoding UTF-8 -proc:none -d build/duel-check $planner.FullName tests/DuelDifferentialTest.java tests/GroupTransitionTest.java
java -ea "-Dsts1solver.duelCases=30000" -cp build/duel-check sts1solver.fast.DuelDifferentialTest
java -ea "-Dsts1solver.groupCases=2400" -cp build/duel-check sts1solver.fast.GroupTransitionTest
```

[测试记录](docs/STATUS.md) 解释预算、用时和适用范围。完整发布流程生成的离线查看页可按场景、种子、胜负、轮次与加速比筛选。

Java 引擎源自 [sts1-engine-solver 1.0.27](https://github.com/zck070718/sts1-engine-solver/tree/591869543b240ba5c5576fc8057544fb91b70ea3)，界面参考 [rank-Yu/sts2-solver 的面板源码](https://github.com/rank-Yu/sts2-solver/tree/66e2d1060b58236188458e75f3bb310e47964c2b/src/Mod/UI/Panel)。Java 端用 Java2D 绘制面板并交给 libGDX 显示。尺寸、配色、动作标签和双行底栏参照二代布局，内存条显示一代 JVM 堆使用量。未移植二代特有的成长估价、遗物策略编辑和多语言设置。
