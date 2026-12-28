# 一代原版敌人的数值验证（构建 `79E93737`）

本机一代游戏有 **66 个具体敌人类**，其中第一幕 26、第二幕 20、第三幕 17、终幕 3。这里按类计数，包含召唤物、不同体型的史莱姆和 `ApologySlime`。导入时核对完整类名，数值分支保留基础伤害、当前意图、历史动作、能力、特殊计数器和召唤槽位。

## 正式求解入口

`EnemyRouteCheck` 在进阶 0 和 20 各测 66 个起点。各局使用相同的 115 血铁甲战士，牌组为三张旋风斩、突破极限和岿然不动，五张均升级。携带 11 件遗物，详见 `EnemyRouteCheck.setup`。敌人按原版生成满血和初始意图。需要同伴的敌人放在编组里，例如铜球搭配铜制机械人偶、三只小黑同场、高塔之矛搭配高塔之盾。部分编组按不同目标类分别取种子。

| 进阶 | 复核胜局 | 跨回合 | 总战损 | 回合 | 动作 | 候选 | 展开 | 内核步 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 0 | 66/66 | 28 | 186 | 126 | 388 | 400,681 | 117,668 | 538,937 |
| 20 | 66/66 | 28 | 381 | 131 | 404 | 351,634 | 110,510 | 480,653 |
| 合计 | **132/132** | 56 | 567 | 257 | 792 | 752,315 | 228,178 | 1,019,590 |

每局通过 `QuickSession` 的通用数值路径求解。原生搜索节点和意图取样均为 0，每局只对锁定的胜局执行一次原生复核，拒绝次数为 0。计时从捕获根局面开始，包含这次复核。按逐局日志合计 6,141.5 毫秒，含首次加载且同时运行其他验证，仅作量级参考。计时后再从同一根独立执行返回的行动，核对逐步生命、格挡、能量、敌人生命、回合、胜负、状态摘要和随机流，确认根局面不变。

## 逐步差分

| 入口 | 计数单位 | 通过 | 同步核对的动作 |
|---|---|---:|---:|
| `EnemyCheck -Mode all` | 66 类、进阶 0 至 20 的常规及条件场景 | 6,678 局 | 71,672 |
| `EnemyCheck -Mode groups` | 44 个原版遭遇键、进阶 0 至 20 | 924 局 | 10,906 |
| `EnemyBossCheck` | 首领、终幕、半死、逃跑及双首领顺序 | 896 项 | 6,820 |

共核对 **89,398 个动作**。另对每类每档进阶连续调用原版 `rollMove` 和 `createIntent` 各 100 次，核对 **138,600 次意图预测**。被动长回合测试提高了玩家生命，部分边界用例在导入前设置临界血量、能力层数或指定意图。每步同时检查沿用上一预测状态和从原生局面重新导入的结果。检查敌人槽位、阶段、隐藏计数器、基础伤害、意图和历史动作，比较随机流的计数及两个状态字。战斗中还核对五个牌区、玩家、能力、能量、遗物和药水。终局侧重胜负、生命、格挡和随机流。

- 编组测试携带贤者之石、地精之角和生物样本，偶数进阶给无人工制品的敌人施毒。覆盖同批毒伤、击杀奖励、重洗、孢子云、召唤和复活。
- 首领组包含 546 次喝药和 693 次主动使用能力牌。核对守护者与腐化之心的致死反击、时间吞噬者第 12 张牌取消待执行的复制、觉醒者的好奇和第二形态、故障机器人在高塔之矛和高塔之盾战斗中的转向与集中。铜球的凝滞用原生对象引用核对同名牌位置，检验回手和满手转入弃牌时的新实体及原 UUID。
- 逐进阶切换三只黑暗之子最后一个活体的物理位置，分别用毒伤和荆棘在等待、复活两种状态下击杀。核对半死单位能否先复活，以及队列中尚未行动者消耗的 AI 随机数。地精首领和觉醒者死亡测试同时携带地精之角和生物样本，核对随从逃跑前的毒转移与抽牌。
- 进阶 20 第三幕六种双首领出场顺序各测两场，12 场全胜。测试在首战完成后建立下一首领房，继承角色、生命、牌库、遗物和随机流，另开一次求解。四次觉醒者半死均保持战斗进行。生产路线止于本场胜利，跨房流程仅在测试中衔接。
- 原版回合末用无种子的 `Collections.shuffle` 打乱虚无触发列表。敌人测试只允许同一次结束回合的晕眩和虚空在消耗区内互换，核对成员及其余位置，保留数值分支原顺序。正式 132 局的独立重放中本轮未观察到交换，次数可随运行变化。

## 中途接手

`EnemyResumeCheck` 用原生合法动作列表选择一条可复现的操作序列。每一步先由纯数值分支预测，再在同一原生镜像执行一次。测试保留从首回合开始的分支，每步另从当前状态重新导入一次，同时在首个动作后、每五步、敌人阶段或阵容变化时分别建立继续推演的分支。各自跟踪卡牌实体和随机流，后续数值状态不从原生结果回填。

| 固定操作组 | 局数 | 原生动作 | 中途重抓 | 分支后续动作 | 胜 | 负 | 到达回合上限 |
|---|---:|---:|---:|---:|---:|---:|---:|
| 四职业基础组，含长局、80 血、10 血 | 2,112 | 28,558 | 8,128 | 53,893 | 1,707 | 314 | 91 |
| 出牌历史和连锁触发 | 1,056 | 17,912 | 4,888 | 34,723 | 868 | 120 | 68 |
| 44 个遭遇键分别用三套四职业牌组 | 1,056 | 19,138 | 6,084 | 40,306 | 869 | 142 | 45 |
| 蛇眼、腐化与内脏切除 | 264 | 4,202 | 1,189 | 8,302 | 203 | 33 | 28 |
| 合计 | **4,488** | **69,810** | **20,289** | **137,224** | 3,647 | 609 | 232 |

其中 3,761 次重抓由敌人阶段或阵容变化触发，17,020 个分支继续了至少 3 步，最长 67 步。分支后续动作共用同一条原生记录，不重复计入原生动作数。每回合按牌组顺序选最多五张牌，战斗到达设定回合上限即停。胜负仅描述这些固定序列的终点，正式求解胜局另列在上方。玩家死亡时原生死亡画面有时会冻结最后的意图显示，此时跳过显示字段，继续核对存活敌人已记录的动作历史、生命和所有战斗随机流。

### 内脏切除费用回归

进阶 20、红奴隶贩子、静默猎手、种子 65621 的首回合先打出 `All Out Attack+`，再打出 `Calculated Gamble`。较早构建在弃牌区报出 `Eviscerate/2`，原生为 `Eviscerate/0`。两边的战斗费用均为 2，差异发生在回合费用。数值分支记录了 `flightCost=0`，但原生镜像中已经没有该实体飞往弃牌堆的活动 `Soul`。随机弃牌被误当作前一次手动选择后仍在移动的牌，导致后续弃牌的降费没有保留。回归检查直接比较牌堆费用，动画记录仅用于输出失败原因，不能抵消差异。

## 复现

记录使用同一份冻结构建 `vanilla30.jar`，SHA-256 为 `79E937375B4E341D5955355324A61C405475AF8A537167E7B99C00CD73A56671`，本机 `desktop-1.0.jar` 为 `CFAD868AC8D65A88E71A0BF096FB09F78811E553EFFE0787C5309A655E081673`。从仓库根目录运行，令 `$solver` 指向该构建。脚本只编译测试入口，直接加载指定的求解器。

```powershell
$solver = 'build/numeric/vanilla30.jar'
$check = './tools/bench/vanilla/check.ps1'
$enemy = './tools/bench/vanilla/EnemyCheck.ps1'
& $enemy -Jar $solver -Mode all -Turns 12
& $enemy -Jar $solver -Mode groups -Turns 7
& $check -Entry EnemyRouteCheck -Compiled -Jar $solver
& $check -Entry EnemyBossCheck -Compiled -Jar $solver -Properties "-Denemy.levels=$((0..20) -join ',')"
$resume = @{Entry='EnemyResumeCheck'; Compiled=$true; Jar=$solver; Cases='all'}
& $check @resume
& $check @resume -Properties @('-Denemy.levels=3,17,19','-Denemy.turns=13','-Denemy.seed=771830')
& $check @resume -Properties @('-Denemy.levels=20','-Denemy.turns=11','-Denemy.seed=51301','-Denemy.hp=80')
& $check @resume -Properties @('-Denemy.turns=11','-Denemy.seed=40456','-Denemy.hp=10')
foreach ($deck in 'history','triggers') {
    & $check @resume -Properties @("-Denemy.deck=$deck",'-Denemy.hp=125')
}
foreach ($deck in 'core','history','triggers') {
    & $check @resume -Properties @("-Denemy.deck=$deck",'-Denemy.groups=true','-Denemy.seed=33405','-Denemy.hp=125')
}
$eye = @('-Denemy.eye=true','-Denemy.seed=59021','-Denemy.hp=125')
& $check @resume -Properties ($eye + @('-Denemy.deck=triggers','-Denemy.heroes=0'))
& $check @resume -Properties ($eye + @('-Denemy.deck=history','-Denemy.heroes=1'))
& $check -Entry EnemyResumeCheck -Compiled -Jar $solver -Cases SlaverRed -Properties ($eye + @('-Denemy.deck=history','-Denemy.heroes=1','-Denemy.levels=20','-Denemy.audit=true'))
& $check -Entry EnemyBossCheck -Compiled -Jar $solver -Cases Pair
& $check -Entry EnemyRouteCheck -Compiled -Jar $solver -Cases CorruptHeart -Properties '-Denemy.levels=0,0,0,0,20,20,20,20'
```

最后三行单独复查内脏切除费用、双首领与虚无乱序，未重复计入上表。逐类日志在 `build/vanilla/enemy/`，正式路线和逐局用时在 `build/vanilla/EnemyRouteCheck/<运行目录>/enemy-routes.tsv`。这些是固定种子的合成战斗，覆盖指定分支。测试结果不能外推为普通牌组胜率、全局最优证明或对所有触发组合和第三方 Mod 的保证。
