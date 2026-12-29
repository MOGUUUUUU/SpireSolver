# 尖塔求解

[English](README.md) | 中文

尖塔求解（SpireSolver）是《杀戮尖塔》一代的单场战斗求解 Mod。从当前回合开始，它会列出每回合的出牌顺序、攻击目标和喝药时机，算出战后还剩多少血。你可以自己打、只执行本回合，或让它打完整场。

想留火焰药水打精英？给这瓶药设一个省血门槛。想让仪式匕首叠伤害？在「成长」里指定愿意为此多掉几滴血。第一条胜局通过原版重放后即可执行，也可以等求解器继续优化。

[下载已发布版本](https://github.com/MOGUUUUUU/SpireSolver/releases/latest) · [版本记录](CHANGELOG.zh-CN.md) · [玩家指南](docs/guide.zh-CN.md) · [工坊同类 MOD 横测](docs/workshop/comparison.zh-CN.md)

![战斗面板中的逐回合路线](docs/images/battle.png)

## 安装
1. 在 Steam 创意工坊订阅 [ModTheSpire](https://steamcommunity.com/sharedfiles/filedetails/?id=1605060445) 和 [BaseMod](https://steamcommunity.com/sharedfiles/filedetails/?id=1605833019)。
2. 订阅工坊版或手动安装，二选一。手动安装时退出游戏，将 1.0.0 的 `SpireSolver.jar` 放入游戏目录下的 `mods` 文件夹。升级时移走旧版 `STS1-Solver.jar`，已有设置会保留。
3. 从 Steam 选择带 Mod 启动，勾选 BaseMod 和「尖塔求解 · SpireSolver」，取消勾选 STS1 Engine Solver 和重复版本。

## 使用
起手抽牌结束后，求解器会自动开始搜索。推演会读取玩家通常看不到的牌序和随机状态。有限搜索无法保证全局最优，没找到胜局也不代表必败。修改战斗规则的其他 Mod 可能影响结果。

如果它帮你解开了一场难打的战斗，欢迎在 [GitHub 仓库](https://github.com/MOGUUUUUU/SpireSolver) 点个 Star。战斗面板的「设置」里也有入口。

## 工作原理
求解器跟踪每张牌、牌堆顺序和随机流，胜局通过隔离副本的整场重放后即可执行。

**本地开发版**在「设置」中增加了[求解模式](docs/guide.zh-CN.md#选择求解模式)。默认「自动」在原版使用数值内核，遇到通过隔离检查的新增卡牌包时调用游戏引擎。也可指定「极速」或「兼容」。两条路径都在同一个 JAR 中。

[搜索架构](SEARCH.md) · [构建与贡献](CONTRIBUTING.zh-CN.md)

## 许可
本项目采用 [MIT 许可证](LICENSE)。第三方材料的许可和版权声明见[第三方声明](THIRD-PARTY-NOTICES.zh-CN.md)。
