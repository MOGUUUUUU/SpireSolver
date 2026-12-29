# 《杀戮尖塔 1》单场战斗求解器对比

面向玩家的 [双引擎开发版与 1.0.0 创意工坊横测](docs/workshop/comparison.zh-CN.md)列出了同起点实测、逐场数据和各款 MOD 的适用场景。下文保留开发时的项目调研。

本项目选用 [zck070718/sts1-engine-solver](https://github.com/zck070718/sts1-engine-solver) 作为原版重放引擎的基础，参考 [rank-Yu/sts2-solver](https://github.com/rank-Yu/sts2-solver) 的面板和操作流程。目标是从当前战斗快照出发，在搜索预算内找出最好的获胜路线。地图、选牌奖励和整局胜率不参与比较。

## 七个一代项目

以下依据各项目的说明和源码整理，未在同一批战斗中实测速度或胜率。

| 项目 | 搜索方式与范围 | 对本项目的意义 |
| --- | --- | --- |
| [zck070718/sts1-engine-solver](https://github.com/zck070718/sts1-engine-solver#how-it-works) | 复制战斗状态和随机数生成器，调用一代游戏代码，用束搜索规划整场战斗 | 可逐步核对预测与实战。时间、节点预算和不支持的交互会限制搜索覆盖范围。 |
| [Yongzhaooo/sts1-combat-solver](https://github.com/Yongzhaooo/sts1-combat-solver/blob/main/docs/architecture.md) | 四角色整场求解，Java 面板连接 Python 和 C++ 模拟器，结合束搜索与蒙特卡洛树搜索 | 可参考多阶段搜索和药水方案比较。独立模拟器需要额外校验规则与实战是否一致。 |
| [timkostka/solve_the_spire](https://github.com/timkostka/solve_the_spire#game-tree) | 按抽牌和敌人意图的概率计算战后期望生命值，不读取种子 | 适合研究未知牌序下的决策。优先期望血量可能牺牲胜率，[默认模型](https://github.com/timkostka/solve_the_spire/blob/main/solve_the_spire/defines.h)最多容纳两个敌人。 |
| [MANGO1234/AlphaStS](https://github.com/MANGO1234/AlphaStS) | 针对指定战斗训练神经网络，通过蒙特卡洛树搜索综合评估胜率、血量和用药代价 | 可借鉴动作排序。有限次模拟无法证明最优。 |
| [stephen5ng/stsolve](https://github.com/stephen5ng/stsolve) | 枚举当前回合已建模的操作，列出伤害与掉血之间的权衡 | 可借鉴实战日志验证。无法评估这回合蓄力、下回合击杀的收益。 |
| [cvennevik/slay-the-spire-solver](https://github.com/cvennevik/slay-the-spire-solver/blob/main/SlayTheSpireSolver.AI/Solver.cs) | C# 限深期望搜索，使用状态缓存和剪枝 | 可研究概率分支。深度耗尽时未结束的战斗按零处理，可能低估慢速路线。 |
| [cvennevik/sts-rust-solver](https://github.com/cvennevik/sts-rust-solver/blob/main/src/card.rs) | Rust 重写原型，卡牌枚举仅含打击和防御 | [战斗状态](https://github.com/cvennevik/sts-rust-solver/blob/main/src/lib.rs)仅含玩家血量、格挡和手牌，尚不足以搜索整场战斗。 |

## 为什么用一代引擎复核路线

同一张牌的结算可能受遗物、能力和行动队列共同影响。直接调用游戏代码，能减少重复实现这些交互造成的误差。上游还提供逐步比对机制，便于定位路线从哪一步开始偏离实战，并采用 [MIT 许可](https://github.com/zck070718/sts1-engine-solver/blob/master/LICENSE)。代价是必须正确复制和恢复全局状态，修改战斗规则的其他 Mod 仍可能造成偏差。

## 如何理解“最优”

游戏内的[胜局排序](SEARCH.md#胜局排序)会考虑智能药水的预期省血量。[固定回归](docs/benchmarks/local-guards.md#如何读成绩)按实际结算结果比较，不扣除药水估值，也不用获胜回合打破平局。

**已知随机状态与期望最优有不同的信息条件。** 当前快照包含随机数状态，搜索可以预测某个操作之后的抽牌。这可能使用玩家平时看不到的信息。只知道牌堆组成时，则需按每种抽牌结果的概率评估后续决策，求得一套随观察结果调整的策略。

**搜索结果是已找到的最佳路线。** 束搜索优先扩展评分靠前的候选，预算用完时可能仍有未检查的分支。除非穷尽所有合法路线，或能证明每个剩余分支都不可能更好，否则不能宣称全局最优。未搜到胜利同样无法证明必败。

## 二代界面的参考范围

[rank-Yu/sts2-solver 的使用说明](https://github.com/rank-Yu/sts2-solver#使用)是交互设计参考，重点包括左上角可折叠面板、搜索进度、分回合路线、当前执行位置，以及分开的自动搜索和自动执行开关。二代项目有独立的[模拟内核与搜索优化](https://rank-yu.github.io/sts2-solver)。一代的动作结算和路线评分由一代引擎与本项目的规则决定，二代的性能数据不能直接用于一代。
