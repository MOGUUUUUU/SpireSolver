# 搜索架构

求解器从已经开始的单场战斗读取牌序和随机状态。搜索在独立的 Java 数值内核中进行。选定胜局后，再用原版游戏引擎复核整条路线。

## 从战斗现场到可执行路线

1. [QuickSession](src/main/java/sts1solver/search/QuickSession.java) 管理搜索、暂停、续算和继续优化。按实际搜索时间扣减预算，帧间等待和暂停不计入。最终复核使用同一份预算。
2. [NativeTactics](src/main/java/sts1solver/search/NativeTactics.java) 在隔离的起点副本中检查规则和药水策略。能用专用模型表示的局面，分别交给 [TurnPlanner](src/main/java/sts1solver/fast/TurnPlanner.java)、[PhasePlanner](src/main/java/sts1solver/fast/PhasePlanner.java) 或 [HandOrderPlanner](src/main/java/sts1solver/fast/HandOrderPlanner.java)。其他局面在同一次读取中尝试导入[通用状态](src/main/java/sts1solver/search/VanillaSnapshot.java)和[单回合收尾模型](src/main/java/sts1solver/search/RecoverySnapshot.java)。
3. 规划器在数值状态上生成行动、结算效果、预测敌人并比较胜局。继续优化时，候选没有胜过已复核的路线就保留原路线。
4. [Solver](src/main/java/sts1solver/search/Solver.java) 在独立副本上重放选定的新胜局。通用路线通过 [VanillaReplay](src/main/java/sts1solver/search/VanillaReplay.java) 重建轨迹，由 [VanillaCompare](src/main/java/sts1solver/search/VanillaCompare.java) 核对各步状态。[World](src/main/java/sts1solver/mirror/World.java) 负责安装副本和恢复现场。

`verified` 表示胜局通过复核，仍可能有更好的解。`incomplete` 表示暂未找到胜局。只有特定局面通过 [StanceProof](src/main/java/sts1solver/fast/StanceProof.java) 的证明才会返回 `provenLoss`。规则不受支持（`unsupported`）或复核不一致（`mismatch`）时停止，不交付可执行路线。

## 胜局排序

胜局须满足强制用药要求。默认由 [VictoryOrder](src/main/java/sts1solver/fast/VictoryOrder.java) 依次比较以下各项，第一项差异决定优劣。

1. 结算战损加资源估值、减去[局外成长预算](src/main/java/sts1solver/fast/vanilla/GrowthPolicy.java)，越低越好。结算战损为起始生命减去战后实际生命。估值包含主动喝掉的智能药水，以及瓶中精灵、蜥蜴尾巴和御守的[被动消耗](src/main/java/sts1solver/fast/vanilla/ItemRules.java)。
2. 消耗次数越少越好。
3. 已达成的成长预算合计越高越好。每次实际成长按触发时的版本累加预算，包含同一来源的重复触发。炼制药水按保留的药水逐瓶计算，最多计入药水栏净增数量，优先取预算较高的瓶数。普通牌和遗物默认 2 HP，升级牌默认 3 HP，玩家可以在「成长」中逐项调整。
4. 结算战损越低越好。
5. 金币净收益越高越好。
6. 获胜回合越早越好。

盗贼战选择「金币优先」时，金币净收益排到首位。[固定回归评分](docs/benchmarks/local-guards.md#如何读成绩)另按实际结算生命、消耗和局外收益比较。药水估值和获胜回合均不参与回归评分。

## 通用战斗内核

[State](src/main/java/sts1solver/fast/vanilla/State.java) 用实体序号区分同名牌，保存各牌区顺序、能力、药水槽、敌人状态和随机流。[Combat](src/main/java/sts1solver/fast/vanilla/Combat.java) 处理一次动作的临时队列。[Choices](src/main/java/sts1solver/fast/vanilla/Choices.java) 记录各次选牌。允许取消选择时，可将指定牌移到手牌末尾，再完成正式选择。相同随机位置由此可能命中不同的牌。

[BattlePlanner](src/main/java/sts1solver/fast/vanilla/BattlePlanner.java) 用束搜索限制每层保留的候选。不同轮次可以改变探索顺序，共享已找到的胜局。中间评分决定哪些分支留下，最终选路仍按胜局排序。

- **跨轮复用**以开局立即胜利时的战后生命为参照。最佳胜局有战损时立即启用，累计生成 131,072 个候选仍未取胜时也启用。已有无损胜局时，候选数不会触发复用。缓存仅限本次求解，范围和命中率见[跨轮复用对照](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/pass-reuse.md)。
- **未找到胜局**时，若常规搜索已结束、裁剪过分支且候选达到上述门槛，可以从开局换排序补搜。
- **高战损胜局**满足重搜条件时，规划器在数值内核中重放路线，找出可回溯范围内净掉血最多的非开局回合。从该回合及其前一回合尝试不同操作，跳过开局。补搜取得的高损胜局还可以在局部重搜和开局搜索之间交替。局部重搜的替代路线须同时提高结算生命并符合胜局排序。各轮共用总时限。门槛、样本和对照结果见[胜局覆盖与战损实验](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/search-quality.md)。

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

输入与动作编码见[普通战斗测试](tests/CombatKernelTest.java)、[容量边界](tests/KernelCapacityTest.java)和[分裂战斗测试](tests/PhaseKernelTest.java)。[两回合示例](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/combat-kernel.md#只用-jdk-8-运行数值内核)包含起点构造和重放代码。

## 历史对照

- [原版差分与搜索实测](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/vanilla.md)和[中文名与 ID 对照](docs/numeric-coverage.md)
- [多轮搜索](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/adaptive-search.md)、[首胜搜索](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/first-victory.md)、[敌人与牌组排序](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/encounter-search.md)和[智能用药](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/potion-search.md)
