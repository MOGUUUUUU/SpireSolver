# 一代原版卡牌的数值对拍（构建 `79E93737`）

本机一代 `CardLibrary` 注册了 **370 个 ID**。铁甲战士、静默猎手、故障机器人、观者各 75 个。其余为无色 39、临时 9、诅咒 14、状态 5 和许愿选项 3。按游戏的 `color` 字段统计时，无色为 56，已经包含临时牌、状态牌和许愿选项。

## 正式求解入口

两轮共 **740 个起点，740 条胜局通过独立重放**。每个起点用 `QuickSession` 数值求解，经过正式复核，再由 `BattleBench.check` 从原始镜像重新执行。每轮均无导入拒绝、复核偏差或未完成，原生搜索节点为 0。求解和重放前后还核对现场摘要与随机流，检查镜像和操作驱动已卸载。

| 测试批次 | 验证胜局 | 点击目标实体 | 跨回合 | 动作 | 选牌窗口 |
|---|---:|---:|---:|---:|---:|
| 基础牌，种子 73405 | 370/370 | 212 | 309 | 2888 | 27 |
| 优先升级，种子 1842237 | 370/370 | 219 | 274 | 2063 | 22 |

[逐卡求解记录](vanilla-cards.csv) 列出每个用例的 ID、职业、升级状态和重放结果。`clicked` 要求路线上的卡牌 ID 和起点实体的 UUID 同时匹配，排除同名替身、被动触发和自动打出。两轮合计主动打出 **244 个不同的目标 ID**。`used` 还计入选中的许愿奖励，共 245 个不同 ID。`verified` 只表示整条路线通过独立重放。一次胜局可能完全没用到被测牌。

每轮 367 个 ID 放在手牌或抽牌堆中。余下 3 个是许愿选项，用 `wishOffered` 记录实际展示，`wishSelected` 记录实际选中。两轮均选中永生不死（`LiveForever`）。下面的逐步对拍另行指定全部三种选择。升级轮包括 351 种可正常升级的牌和敌人可以生成的灼伤+，其余 18 个 ID 沿用基础牌。

这组样本使用合成局面，敌人为剩余 18 血的颚虫，配本职业打击与防御，并按被测牌补足前提。结果只说明这些起点的可解性。表中两轮及 CSV 均按每局 1500 毫秒运行，复跑时可能选中其他胜局。每次运行的 `survey-cards.tsv` 保留求解路径、耗时和逐步路线。

此前用 `EF894F08` 版本按每局 400 毫秒测试基础批，369/370 条路线通过。磁力（`Magnetism`）一局检查了 122118 个候选，到达时限时尚未找到胜局，也没有产生复核偏差。随后给所有起点统一分配 1500 毫秒，基础和优先升级两轮均通过。上表只计入本页复现段所列冻结版的结果。

## 逐步检查

数值内核先预测动作，镜像再执行同一步。核对玩家、敌人、能力、姿态、球、能量、五牌区、实体顺序、选牌窗口、出牌记录、弃牌与受伤计数、随机流状态。战斗结束后按可观察的终局字段核对胜负、生命与随机流。原生的同批虚无牌消耗顺序不受战斗种子控制，飞行动画可能暂时显示旧费用。重启洗牌时离手的堆栈、移出保留牌后首张弃掉的精神护盾也可能显示上次刷新的格挡。比较器仅在对应区域接受这些有记录的差异，手牌及实际出牌严格核对。

| 入口与条件 | 起点 | 已通过的原生动作 |
|---|---:|---:|
| CardProbe 基础与升级 | 722 | 1427 |
| 同时测试力量、敏捷、虚弱、脆弱、易伤及末位选项 | 722 | 1427 |
| 空抽牌堆，抽牌动作需先洗牌 | 722 | 1423 |
| 单牌起手、人工制品、X 费可用能量为零 | 722 | 1427 |
| 两个敌人各剩 1 血 | 722 | 1377 |
| 化学物 X，10 张 X 费牌各测基础和升级，分别 5 和 0 能量 | 40 | 80 |
| CardInteractions 固定组合，含中途重抓和兄弟分支隔离 | 201 | 750 |
| 手牌选择及重排，同名同费和同名异费各一批 | 1872 | 4944 |
| CardWalk 五组独立种子，每局最多 12、16、20、24 或 25 步 | 1215 | 24764 |
| CardWalk 四组混合牌组，每局最多 27、30、30 或 33 步 | 1600 | 48665 |

合计 **8538 个测试起点、86284 步原生动作，差异为 0**。同一动作的分支重算、中途重新导入和前面的 740 条正式路线均不计入这个步数。另用 `CardCheck` 对本机注册表核对 1082 次构造与升级结果，包括灼伤+和连续升级 10 次的灼热攻击。

- 逐卡检查按规则选择合法动作。不可打出的牌通过抽到、弃掉或结束回合等路径核对。固定组合包括从消耗区发掘时排除发掘本身、同名异费的取回与复制、回响形态复制后的球数，以及心脏反伤后全身撞击的手牌显示值和实际伤害。
- 重排检查分两批，每批枚举早有准备+的 720 种、净化的 96 种和预谋+的 120 种有序回答。随后若手里还有疯狂就打出，最后结束回合，继续检查随机降费目标和洗牌顺序。
- 混合牌组使用固定起手组合和随机后续牌，手中包含两张本回合费用相同、战斗内基础费用不同的同名牌。共经历 11866 次选择窗口，其中 4512 次涉及移动手牌，534 个动作连续出现多个窗口。有 47065 个非起手步骤另从当前镜像重新导入，核对重算结果、候选牌和点击顺序。

## 复现

以下 PowerShell 命令从仓库根目录运行。冻结版完整求解器 SHA-256 为 `79E937375B4E341D5955355324A61C405475AF8A537167E7B99C00CD73A56671`。`-Compiled` 仅编译测试入口，求解器类全部从同一 JAR 加载。脚本用本机 Steam 一代游戏及依赖启动隔离 JVM，输出在 `build/vanilla/<入口>/<运行目录>/`，无需安装 Mod。`CardReport.ps1` 会执行两轮正式求解并更新逐卡 CSV，如需另存可传 `-OutputFile`。

```powershell
$solver = 'build/numeric/vanilla30.jar'
$check = './tools/bench/vanilla/check.ps1'
& $check -Compiled -Jar $solver -Entry CardCheck
& ./tools/bench/vanilla/CardReport.ps1 -Jar $solver -BudgetMs 1500
& $check -Compiled -Jar $solver -Entry CardProbe
& $check -Compiled -Jar $solver -Entry CardProbe -Properties @('-Dcards.seed=86121','-Dcards.modifiers=true','-Dcards.lastChoice=true')
& $check -Compiled -Jar $solver -Entry CardProbe -Properties @('-Dcards.seed=932139','-Dcards.thin=true')
& $check -Compiled -Jar $solver -Entry CardProbe -Properties @('-Dcards.seed=60011','-Dcards.solo=true','-Dcards.artifact=true','-Dcards.zeroX=true')
& $check -Compiled -Jar $solver -Entry CardProbe -Properties @('-Dcards.seed=223008','-Dcards.fatal=true')
$x = '74,108,123,138,199,206,221,232,234,337'
& $check -Compiled -Jar $solver -Entry CardProbe -Cases $x -Properties @('-Dcards.chemical=true')
& $check -Compiled -Jar $solver -Entry CardProbe -Cases $x -Properties @('-Dcards.chemical=true','-Dcards.zeroX=true')
& $check -Compiled -Jar $solver -Entry CardInteractions
& $check -Compiled -Jar $solver -Entry CardInteractions -Properties @('-Dcards.orders=true')
& $check -Compiled -Jar $solver -Entry CardInteractions -Properties @('-Dcards.orders=true','-Dcards.orderCosts=true')
& $check -Compiled -Jar $solver -Entry CardWalk
& $check -Compiled -Jar $solver -Entry CardWalk -Properties @('-Dcards.seed=1842237','-Dcards.actions=16')
& $check -Compiled -Jar $solver -Entry CardWalk -Properties @('-Dcards.seed=624457','-Dcards.actions=20','-Dcards.walks=55')
& $check -Compiled -Jar $solver -Entry CardWalk -Properties @('-Dcards.seed=1230509','-Dcards.walks=60','-Dcards.actions=24')
& $check -Compiled -Jar $solver -Entry CardWalk -Properties @('-Dcards.seed=923011','-Dcards.walks=64','-Dcards.actions=25')
& $check -Compiled -Jar $solver -Entry CardWalk -Properties @('-Dcards.mix=true','-Dcards.seed=294813','-Dcards.walks=48','-Dcards.actions=27')
& $check -Compiled -Jar $solver -Entry CardWalk -Properties @('-Dcards.mix=true','-Dcards.seed=289135','-Dcards.walks=80','-Dcards.actions=30')
& $check -Compiled -Jar $solver -Entry CardWalk -Properties @('-Dcards.mix=true','-Dcards.seed=3169879','-Dcards.walks=90','-Dcards.actions=30')
& $check -Compiled -Jar $solver -Entry CardWalk -Properties @('-Dcards.mix=true','-Dcards.seed=3884053','-Dcards.walks=102','-Dcards.actions=33')
```

`CardProbe` 可以用 `-Cases red`、`green`、`blue`、`purple` 或 `colorless` 单独测一批，最后一批包括诅咒和状态。复现单条随机轨迹时保留种子和步数，增加 `-Cases '2.27'` 和 JVM 属性 `-Dcards.trace=true` 即可查看每步实体与牌区。以上对拍覆盖指定动作和组合，未穷举所有战斗状态、触发顺序或第三方 Mod。
