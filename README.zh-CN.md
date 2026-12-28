![本项目仍处于测试阶段 / Still in testing](docs/images/testing.svg)

# 尖塔求解

[English](README.md) | 中文
尖塔求解是一款《杀戮尖塔》单场战斗求解 Mod。它从当前回合开始寻找胜利路线，按回合列出出牌顺序、攻击目标和用药时机。

[下载 Mod](https://github.com/MOGUUUUUU/sts1-solver/releases/download/v0.4.1/STS1-Solver.jar) · [版本说明](https://github.com/MOGUUUUUU/sts1-solver/releases/tag/v0.4.1) · [玩家指南](docs/guide.zh-CN.md)

![战斗面板中的逐回合路线](docs/images/battle.png)

## 安装
1. 在 Steam 创意工坊订阅 ModTheSpire 和 BaseMod。
2. 退出游戏，将 [STS1-Solver.jar](https://github.com/MOGUUUUUU/sts1-solver/releases/download/v0.4.1/STS1-Solver.jar) 放入游戏目录下的 `mods` 文件夹。
3. 从 Steam 选择带 Mod 启动，勾选 BaseMod 和「尖塔求解」，取消勾选旧版 STS1 Engine Solver。

## 使用
起手抽牌结束后，求解器会自动开始搜索。先查看预计战损和用药数量，再按回合执行路线。药水策略、选牌和继续优化见[玩家指南](docs/guide.zh-CN.md)。

## 工作原理
求解器在跨回合推演中跟踪每张牌的实体、牌堆顺序和随机流。独立的 Java 内核负责搜索，选定胜局后由隔离的游戏副本重放整条路线，复核通过即可执行。

[搜索架构](SEARCH.md) · [实测报告](docs/benchmarks/vanilla.md) · [构建与贡献](CONTRIBUTING.zh-CN.md)

## 许可
[0.4.0 开发版](https://github.com/MOGUUUUUU/sts1-solver/releases/tag/v0.4.0-dev.d894f3b3)之后由维护者拥有版权的新增代码采用 [MITNC-1.0](LICENSE)。详见[许可范围与致谢](THIRD-PARTY-NOTICES.zh-CN.md)。
