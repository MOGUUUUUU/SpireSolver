# 搜索架构

求解器从已经开始的单场战斗读取牌序和随机状态。原版默认在独立的 Java 数值内核中搜索。两条路径都使用游戏引擎复核胜局。历史策略的工作量和收益见[搜索提交复核](docs/benchmarks/search-history.md)，后续工作见[搜索路线图](ROADMAP.md)。

## 双引擎与隔离检查

本地开发版的 [QuickSession](src/main/java/sts1solver/search/QuickSession.java) 在首次推进时确定路径。自动模式先检查 [CombatMods](src/main/java/sts1solver/modsupport/CombatMods.java)，通过原版规则检查时保留数值路径。只有 MOD 检查发现不兼容、且引擎检查通过时才改走兼容路径。手动极速始终使用数值路径，手动兼容始终先做引擎检查。搜索途中不切换、不开第二份预算。设置、药水策略、局面或角色变化时会丢弃失效结果。数值缓存区分自动和极速，兼容路线不进入跨作业缓存。

- [ContentJar](src/main/java/sts1solver/modsupport/ContentJar.java) 在本地读取新增内容包的全部类文件，包括内部类和匿名类，限制可引用的动作、字段和调用。当前只放行含新增卡牌且依赖有限的包。检查运行时类与本地 JAR 来源是否一致。允许部分原版卡牌和通用动作、静态标量、字符串和经检查的静态 final 一维 int 数组（至多 4096 项）。新增的可变实例字段无法逐步复核，会被拒绝。遇到不明来源、未覆盖的可变静态对象、补丁、动态调用或第三方战斗订阅等会拒绝。检查面向合作的内容 MOD，无法提供对任意代码的进程级隔离。
- [ModStatics](src/main/java/sts1solver/mirror/ModStatics.java) 将获准的数组交给 [World](src/main/java/sts1solver/mirror/World.java) 按内容镜像。采集、分支复制和回读各保留独立副本。安装前保存现场值，退出时逆序原地写回。静态计数参与战斗摘要，遗漏映射会在搜索前被拒绝。StaticWatch 只提供额外告警，是否可用不依赖抽样。
- 兼容路径在游戏线程上分片推进 [Solver.Session](src/main/java/sts1solver/search/Solver.java)。每条路线最多 160 个动作。所有候选都由游戏实际执行，关闭数值边预测和额外败局延伸。主动用药按槽位约束，比较胜局时考虑战后生命、智能用药估价和消耗。兼容路径也计入盗贼带走赃款和新增永久诅咒的预算，卡牌、遗物的成长预算仅用于数值路径。
- [EngineBeam](src/main/java/sts1solver/search/EngineBeam.java) 先每层保留至多 12 条路线，轮流选择综合、抢攻和保血表现好的候选。只在敌人当前意图为攻击时计入多段威胁，结合分裂、力量、中毒、易伤、姿态、留牌和能量排序。第一轮分配名额时优先选不同局面，分组只影响顺序，不用于判定两个局面相同。
- 主队列走完后，从较早被筛掉的分支中取下一批继续，普通束宽 24，窄束 16。两级候补队列合计最多 1,536 条路线，其中优先队列最多 160 条，最多为 64 条候补保留完整现场副本。其余按动作从根重新构建，逐步校验。搜索、重建和复核共用作业时钟与已验证胜局。暂停后可继续，队列耗尽或已排除剩余路线时可提前结束。宽度和队列上限仍可能剪掉可胜分支。
- 仅当原版规则检查能给出可靠回血上限，且已重放的胜局只用必喝药水、未消耗复活资源时，才根据战损排除即使回满允许的血量也无法胜出的分支。未知效果禁用这项剪枝。该规则不调用数值搜索。
- 每个引擎动作保留后继状态的校验值。每条待发布胜局都从根副本重新执行，逐步对照战斗摘要、随机状态、药水栏，终点核对生命、回合、胜利、战后回复及强制用药。复核也可分片，任何中间结果都不能执行。每片返回检查现场和恢复异常，执行时沿用现场比对与偏离停止。时间按活动分片累计，单个动作及锁定路线收尾可能超出时限。

在仓库根目录执行 `python tools/bench/hybrid/run.py build/hybrid-check --jar dist/SpireSolver.jar` 可单独复测。全量 `quick` 也会在独立 JVM 运行这些检查。测试包通过 [BaseMod 订阅](tools/bench/hybrid/Pack.java) 注册[合成卡牌](tools/bench/hybrid/Nova.java)，另有含共享 StringBuilder 的拒绝用例。两者均独立于玩家存档。详见[工坊横评](docs/workshop/comparison.zh-CN.md)。

## 数值路径从战斗现场到可执行路线

1. [QuickSession](src/main/java/sts1solver/search/QuickSession.java) 管理搜索、暂停、续算和继续优化。按实际搜索和复核时间扣减同一份预算，帧间等待和暂停不计入。
2. [NativeTactics](src/main/java/sts1solver/search/NativeTactics.java) 在隔离的起点副本中检查规则和药水策略。能用专用模型表示的局面，分别交给 [TurnPlanner](src/main/java/sts1solver/fast/TurnPlanner.java)、[PhasePlanner](src/main/java/sts1solver/fast/PhasePlanner.java) 或 [HandOrderPlanner](src/main/java/sts1solver/fast/HandOrderPlanner.java)。其他局面在同一次读取中尝试导入[通用状态](src/main/java/sts1solver/search/VanillaSnapshot.java)和[单回合收尾模型](src/main/java/sts1solver/search/RecoverySnapshot.java)。
3. 游戏中，通用规划器从首次推演起就由单个后台线程在脱离现场的数值状态上分片推进，每次授权最多 14 毫秒。游戏线程取回本片结果后才会访问该规划器。首胜复核通过后立即交付，后续仅对严格改善的路线再次复核和替换。玩家点击执行时会重新检查局面和策略，锁定屏幕上的胜局，正在计算的片段无法再提交结果。
4. [Solver](src/main/java/sts1solver/search/Solver.java) 在游戏线程上用同一个独立副本重放选定的新胜局。通用路线通过 [VanillaReplay](src/main/java/sts1solver/search/VanillaReplay.java) 重建轨迹，由 [VanillaCompare](src/main/java/sts1solver/search/VanillaCompare.java) 核对各步状态。[World](src/main/java/sts1solver/mirror/World.java) 负责安装副本和恢复现场。复核按游戏帧预算推进，单片目标最多 6 毫秒。建立副本后或一次动作及选牌全部结算后才可让出，返回前须卸载副本。单个原子动作、首次加载和现场恢复仍可能超时。暂停可保留已卸载的副本，未完成的路线不可执行。没有游戏帧循环的同步跑分仍连续完成整条复核。

模组初始化时预先解析静态字段、常用克隆路径和代理类，战斗现场仍在发起求解时读取。日志中的 `replaySlices` 和 `maxReplayUs` 记录复核片数和用时最长的一片（微秒）。原版 `DiscoveryAction` 在选牌倒计时重复生成并丢弃候选，独立跑分按驱动器的实际步长推演这些随机消耗。安装 `DiscoveryRandom` 补丁后只生成首轮候选。两种行为在回归中分开验证。

`verified` 表示胜局通过复核，仍可能有更好的解。`incomplete` 表示暂未找到胜局。专用的 [StanceProof](src/main/java/sts1solver/fast/StanceProof.java) 证明无解，或通用深搜在没有规则缺口的情况下穷尽全部分支且没有胜局，才会返回 `provenLoss`。规则不受支持（`unsupported`）或复核不一致（`mismatch`）时停止，不交付可执行路线。

## 胜局排序

胜局须满足强制用药要求。每名带着可追回赃款逃走的盗贼、每张新加入永久牌组的「寄生」各计一次负预算，默认均为 −5 HP，独立可调。御守拦截时只计被动消耗。极速默认由 [VictoryOrder](src/main/java/sts1solver/fast/VictoryOrder.java) 依次比较以下各项，第一项差异决定优劣。

1. 结算战损加资源估值、减去[局外成长预算](src/main/java/sts1solver/fast/vanilla/GrowthPolicy.java)，越低越好。结算战损为起始生命减去战后实际生命。估值包含主动喝掉的智能药水，以及瓶中精灵、蜥蜴尾巴和御守的[被动消耗](src/main/java/sts1solver/fast/vanilla/ItemRules.java)。
2. 消耗次数越少越好。
3. 新增的永久诅咒越少越好。
4. 成长和避损的预算合计越高越好。每次实际成长按触发时的版本累加预算，包含同一来源的重复触发。炼制药水按保留的药水逐瓶计算，最多计入药水栏净增数量，优先取预算较高的瓶数。普通牌和遗物默认 2 HP，升级牌默认 3 HP，玩家可以在「成长」中逐项调整。
5. 结算战损越低越好。
6. 金币净收益越高越好。

通用搜索同分时保留先找到的路线。获胜回合用于重放核对，不参与平局判定。通用搜索按资源估值分别保留候选。局外成长预算没有增加时，追加搜索不能只为省药而降低常规搜索已找到的结算生命。两种标准发生冲突时，日志会标记 `priceConflict=true`，不给出最优证明。[固定回归评分](docs/benchmarks/local-guards.md#如何读成绩)另按实际结算生命、消耗和局外收益比较。药水估值和获胜回合均不参与回归评分。

## 通用战斗内核

[State](src/main/java/sts1solver/fast/vanilla/State.java) 用实体序号区分同名牌，保存各牌区顺序、能力、药水槽、敌人状态和随机流。[Combat](src/main/java/sts1solver/fast/vanilla/Combat.java) 处理一次动作的临时队列。[Choices](src/main/java/sts1solver/fast/vanilla/Choices.java) 记录各次选牌。允许取消选择时，可将指定牌移到手牌末尾，再完成正式选择。相同随机位置由此可能命中不同的牌。

### 通用搜索的阶段

游戏通过 [BattlePlanner.searchToLimit()](src/main/java/sts1solver/fast/vanilla/BattlePlanner.java) 启用以下过程。专用规划器和单回合收尾仍保留。直接构造 BattlePlanner 的离线束搜索实验仍按原来的轮次推进。

1. 开局先用束搜索找胜局。长战斗在两轮独立的开局搜索结束后切到[深度优先搜索](src/main/java/sts1solver/fast/vanilla/DepthSearch.java)。其他战斗在首胜、本轮结束或累计 131,072 个候选中最早的一项触发时切换。日志中的 `handoff` 是切换时的候选数。这样可避免启动速度或帧间调度改变进入深搜时的排序。固定时限内能完成的候选数仍受吞吐量和内存压力影响。
2. 深搜从完整起点枚举合法动作，保留每个动作的选牌游标，按评分从高到低下探。连续偏离首选、选牌排列过多或达到栈深度时，暂存剩余分支。常规束搜索在深搜批次之间继续提供候选。两者共用时限，束搜索的淘汰记录不参与深搜判定。
3. [收益上界](src/main/java/sts1solver/fast/vanilla/VictoryBound.java) 随当前状态更新。只有最乐观的结算也无法胜过已有胜局时才剪枝。命中起点上界后直接复核。遇到未知机制、任意生成或许愿等可能反复获益的来源时，保留分支。
4. [搜索缓存](src/main/java/sts1solver/fast/vanilla/SearchMemory.java) 按需分配，默认预算 8192 MiB，可用 JVM 参数 `-Dsts1solver.searchMemoryMb=8192` 调整。有效预算最多为 JVM 最大堆的 60%。缓存估值达到预算的 90% 或整个堆占用达到 80% 时逐批释放快照和搜索缓存页，保留操作路径和游标。恢复时按原始随机流重放。紧凑记录也放不下时，扩大允许偏离首选的次数，从根重搜。此轮有缺口时不会声明穷尽。
5. [分支调度](src/main/java/sts1solver/fast/vanilla/BranchScheduler.java)在栈空时选择下一项任务。每条[队列](src/main/java/sts1solver/fast/vanilla/BranchQueue.java)内部先进先出，用分页整数数组存储相邻路径的差异、未试动作和选牌游标。各队列分别保留解码前缀、近期检查点和已重建的祖先，共用同一份内存预算。恢复途中暂停，续算时仍从同一任务的下一步开始。
6. 搜索缓存分开记录已经完成的子树和本轮已经安排的分支。命中后核对完整的战斗条件和随机流。只有满足生命单调条件时，才允许已覆盖的高血量状态代替低血量状态。结束后清空缓存。续算沿用未完的栈和队列。无限循环、规则缺口和有限时间都可能使最优性无法证明。

常规搜索结束且已有胜局后，新暂存的任务按以下规则分队。已有任务留在原队列，分类只改变探索顺序。

- 进入收尾队列需要玩家生命不低于胜局战斗结束时的生命。在此前提下，敌人剩余总生命不超过开局总量的四分之一与 18 点中的较大值，或当前路径与胜局前缀完全一致，即可进入。匹配前缀时同时核对动作、位置、目标和选牌序号。
- 其余任务中，下一步是喝药、切换攻击目标、尝试其他选牌答案或继续未完成的选牌时，进入选择队列。
- 普通任务继续按原顺序推进。三队都有任务时，按实际消耗的候选数分配进度。进入高消耗胜局重搜后，普通、收尾和选择队列的目标份额分别为 12、2、1，之前为 24、2、1。恢复前缀也计入消耗，空队列不积攒额度。每次完成整项任务后再调度。

日志里的 `published` 记录复核通过的首胜和更新总数。`finishQueued`、`finishTaken` 记录收尾任务的入队和取出次数，`choiceQueued`、`choiceTaken` 记录选择任务的对应次数。`packedBytes` 是累计写入的压缩分支记录字节数，`sharedMoves` 是借用前缀省去的动作数。`snapshotNew`、`snapshotReuse`、`hotHits`、`prefixHits` 分别记录池中新建与复用的快照、直接恢复的近期任务和命中共享祖先的次数。

运行日志中的 `dfs`、`backtracks`、`bounded`、`parked`、`reopened`、`compressed`、`restored` 分别记录深搜推演、回溯、上界剪枝、暂存、恢复任务、压缩和重放动作次数。`archivePeak` 和 `archiveLimit` 是缓存估计峰值和有效上限，单位为字节。它们不包含活动栈和游戏本身。只有 `ceiling` 或 `exhausted` 才表示达到当前数值目标上界或穷尽。

### 束搜索如何提供候选

- **跨轮复用**以开局立即胜利时的战后生命为参照。最佳胜局有战损时立即启用，累计生成 131,072 个候选仍未取胜时也启用。已有无损胜局时，候选数不会触发复用。缓存仅限本次求解，范围和命中率见[跨轮复用对照](https://github.com/MOGUUUUUU/SpireSolver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/pass-reuse.md)。
- **弃牌排列**只在同一轮的同一父状态、同一次手动出牌中复用。强制选择一张牌时，多个答案可能弃掉同一张实体牌，只改变其余手牌的顺序。确认没有后续选牌、额外出牌、影响手牌顺序的随机选择或其他手牌变化后，才按新答案重排余牌。每个答案仍计候选和内核步数。
- **未找到胜局**时，若常规搜索已结束、裁剪过分支且候选达到上述门槛，可以从开局换排序补搜。
- **高消耗胜局**的局部重搜把药水等消耗折成 HP。以开局立即获胜的结算生命为参照，损失加估值至少 10 点且达到开局生命的一半时，重放跨回合胜局。按回合净掉血加该回合新增估值，选出可回溯范围内消耗最大的非开局回合，尝试改变该回合及其前一回合的操作，跳过开局。
- **跟随最新胜局重搜**在常规搜索结束后检查束搜索和深搜合并选出的胜局。首次触发沿用高消耗门槛。保留原路线的选牌序号和随机流，尝试从消耗最大、次大的非开局回合、最大消耗前的一至两个回合或开局重新搜索。每次局部尝试结束时，若胜局已改变，就按新路线重新定位。相同排序和宽度会跳过与上次完全相同的起点。单次局部尝试最多 61,440 个候选，重放和所有追加尝试合计最多 460,800 个候选，仍受总时限约束。日志中的 `reviews`、`revisitPasses`、`revisitSkipped`、`revisitWork`、`revisitWins` 分别统计重放、重搜、跳过、候选消耗和找到改善路线的次数。
- **从开局重试**可以改变局部重搜之前的用药和被动消耗。常规胜局重搜后仍达到上述门槛且消耗了有估值的资源时，若遭遇排序可用且搜索仍有裁剪，可从局部重搜剩余额度拿出至多 57,600 个候选，从开局再试一次。补救搜索取得胜局后沿用局部和开局交替搜索。追加搜索要求新路线符合胜局排序，且结算生命提高或同血少消耗。各轮共用总时限。早期版本的对照见[胜局覆盖与战损实验](https://github.com/MOGUUUUUU/SpireSolver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/search-quality.md)。

### 等价状态和生命支配

- 深搜把出牌和抽牌顺序也纳入缓存索引。命中后仍逐项核对实体牌和牌区顺序、选牌名称、敌人、格挡、能力、遗物计数、各随机流、药水与策略、资源消耗和成长记录。哈希碰撞只影响命中率。起点指纹、束搜索和原版重放继续使用原有比较。
- 完整展开的节点退栈时，若有分支已经交给队列，只有同一轮的其他完整搜索可以复用这项记录。命中时，父节点也保留未完成标记。恢复任务只检查已完成的子树，避免跳过自己的剩余动作。队列空间不足而重新从根搜索时，上一轮的暂存记录失效。
- 生命支配要求格挡等其余条件完全相同。低血量路线能存活的每次受击，在高血量路线中会扣除相同生命，受上限约束的回复也不会使生命次序反转。遇到红头骨、带骨肉、六火亡魂、复活、可能与致命反伤同时回血的效果，或无法限定的生成机制，回退到生命也须相同的比较。
- `memoHits` 是总命中数，`memoDeferred` 是其中复用本轮暂存记录的次数，`memoDominated` 是其中复用更高生命状态的次数。后两项可能重叠。`memoStores` 和 `memoDeferredStores` 分别记录总写入次数和本轮暂存记录的写入次数。

### 动态收益上界

- 按实体序号检查回血和斩杀牌。死亡收割已消耗且无法找回时，移除它的回血额度。暂存的牌、梦魇模板和后来生成的副本也计入估算。仍能用发掘取回卡牌时，保留消耗区中的机会。自我修复打出后按已生效的能力结算。
- 狂宴、贪婪之手、勤学精进和仪式匕首按剩余有效斩杀次数估算。史莱姆老大分裂最多计四次，召唤的仆从不计。确认不能复制、重放或回收时，消耗牌的可用张数也限制收益次数。
- 再生按叠加后的层数逐次递减计算，魔法花逐次取整。瓶中精灵即使禁止手动饮用仍能复活。带骨肉同时检查半血触发点和可达生命上限，其他结算效果按原顺序计算。
- 分开估计无需额外资源的路线和需要额外回血或复活的路线。后者允许使用全部回血，但只计至少一次消耗及最低可能估值。必用药水已计入最低消耗，避免重复计费。各项收益可以分别取最乐观的值，实际路线未必能同时取得。

### 单场历史排序

[动作历史](src/main/java/sts1solver/fast/vanilla/ActionHistory.java)只保留在本场求解器中。常规束搜索和当次胜局重搜完成后，若进入深搜以来胜局有改善，或已经触发高消耗胜局重搜，深搜累计推演 1,048,576 个候选后可以开始学习。其余情况先给深搜四倍的探索量。首轮需要跨回合获胜，且战损加消耗估值达到开局生命的四分之一向下取整，门槛最低 4 点、最高 10 点。

重放当前胜局时，在每次决策前按牌种或药水种类记录上一张牌、所选目标和回合。能力牌和药水更看重使用时机。结束回合只记录前一张牌。相同特征在同一条路线中重复出现只算一次，最多累加四次。表满时允许覆盖旧记录，查询时检查完整特征键。

历史排序复用局部搜索的回溯位置，新胜局即使回到相同开局也可以重新排序。重放和历史重搜共用单独的 460,800 个候选上限，仍计入原有总预算。只有历史重搜找到更优路线后，收尾队列新展开的动作才获得历史加分。普通队列和选择队列沿用原评分。历史分不影响合法动作、胜局比较、剪枝和重放判定。

日志中的 `historyLines`、`historyPasses`、`historyHits`、`historyWork`、`historyWins` 分别统计学习的路线数、尝试次数、获得加分的候选数、重放与重搜的候选消耗，以及历史重搜找到改善路线的次数。

## 在游戏外推进战斗

运行 `./build.ps1 -KernelOnly -Test` 生成 `dist/STS1-CombatKernel.jar`。下例从已构造的 `TurnPlanner.Input` 枚举一步普通战斗。每次调用 [CombatKernel.step](src/main/java/sts1solver/fast/CombatKernel.java) 都会复用输出对象，保留分支时需另存状态。

```java
// input 已从稳定决策点导入。每个搜索线程独占一个输入和内核。
CombatKernel kernel = new CombatKernel(input);
TurnPlanner.State parent = kernel.root();
TurnPlanner.State next = new TurnPlanner.State();
int[] moves = new int[CombatKernel.MAX_MOVES];
int count = kernel.moves(parent, moves);
for (int i = 0; i < count; i++) {
    if (!kernel.step(parent, next, moves[i])) continue;
    // 读取 next。若要保留此分支，为下一次 step 换一个输出对象。
}
```

输入与动作编码见[普通战斗测试](tests/CombatKernelTest.java)、[容量边界](tests/KernelCapacityTest.java)和[分裂战斗测试](tests/PhaseKernelTest.java)。[两回合示例](https://github.com/MOGUUUUUU/SpireSolver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/combat-kernel.md#只用-jdk-8-运行数值内核)包含起点构造和重放代码。

## 历史对照

- [原版差分与搜索实测](https://github.com/MOGUUUUUU/SpireSolver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/vanilla.md)和[中文名与 ID 对照](docs/numeric-coverage.md)
- [多轮搜索](https://github.com/MOGUUUUUU/SpireSolver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/adaptive-search.md)、[首胜搜索](https://github.com/MOGUUUUUU/SpireSolver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/first-victory.md)、[敌人与牌组排序](https://github.com/MOGUUUUUU/SpireSolver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/encounter-search.md)和[智能用药](https://github.com/MOGUUUUUU/SpireSolver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/potion-search.md)
