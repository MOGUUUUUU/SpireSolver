# 尖塔求解 · SpireSolver | 高速 SL 战斗求解器 & 自动出牌

**1.0.5** · [English](#english--spiresolver) · [手动安装](docs/guide.zh-CN.md#安装) · [Manual installation](docs/guide.md#installation) · [Releases](https://github.com/MOGUUUUUU/SpireSolver/releases)

《杀戮尖塔》一代的单场战斗求解器，支持原版四职业，界面为中文。

## 特性

- **SL 求解** 从当前回合推演到战斗结束，列出出牌顺序、目标和战后剩余生命。
- **局外成长** 可为每种成长单独设置血量预算。
- **智能用药** 逐瓶设置省血门槛，也可强制使用或禁用。
- **高速求解** 首条胜局通过复核后即可执行，也可继续搜索更省血的打法。
- **自动寻找无限** 通过烧牌、过牌和降费尝试启动循环，复核后继续寻找收尾路线。[搜索架构](docs/infinite-search.zh-CN.md)
- **本地战斗模拟** 用原版引擎重放验证，可自动执行本回合或整场战斗。
- **卡牌 MOD 支持（测试中）** 检测到受支持的新增卡牌包时，自动切换到兼容模式。

![战斗面板 · Battle panel](docs/images/battle.png)

## 安装与使用

1. **订阅** [ModTheSpire](https://steamcommunity.com/sharedfiles/filedetails/?id=1605060445)、[BaseMod](https://steamcommunity.com/sharedfiles/filedetails/?id=1605833019) 和本 MOD。手动安装请按[玩家指南](docs/guide.zh-CN.md#安装)操作。
2. **启动** 移走 mods 中的旧版或重复 JAR，只保留一份求解器。带 Mod 启动，启用 BaseMod 和尖塔求解，关闭其他战斗求解器。
3. **求解** 开启「自动搜索」，起手抽牌后查看路线。手动出牌请关闭「自动执行」，待动画结束后可点「重新搜索」。

## 使用须知

**运行范围** 仅模拟单场战斗，读取隐藏牌序和随机状态。

**求解结果** 未找到胜局不代表必败，已找到的路线不保证最优。

**MOD 限制** 仅测试过自制卡牌包。修改战斗规则或无法安全隔离的 MOD 不受支持。

**问题反馈** 在「设置」中导出日志，移除个人信息后再提交到 [GitHub Issues](https://github.com/MOGUUUUUU/SpireSolver/issues)。

## 致谢与开源

战斗重放基于 zck070718/sts1-engine-solver，面板参考 rank-Yu/sts2-solver，灵感来自 Torch's Combat Solver。

[玩家指南](docs/guide.zh-CN.md) · [源代码](https://github.com/MOGUUUUUU/SpireSolver) · [致谢与许可](THIRD-PARTY-NOTICES.zh-CN.md)

---

## English | SpireSolver

Combat solver for all four original Slay the Spire characters. Chinese UI.

- **Combat planning** Plan from any turn. See card order, targets and projected HP after combat.
- **Permanent gains** In Fast mode, set an HP budget for each type of gain.
- **Potions** Set how much HP each potion should save, require its use or disable it.
- **Fast search** Use the first verified win or keep searching to save more HP.
- **Automatic loop search** Explore deck thinning, draw timing and discounts, verify repeatable sequences and look for a finisher. [How it works](docs/guide.md#automatic-loop-search)
- **Local simulation** The game engine verifies each route. Auto-play one turn or the whole fight.
- **Card mods (experimental)** Auto mode selects Compatibility mode for supported packs.

**Setup** Subscribe to ModTheSpire, BaseMod and SpireSolver. Remove duplicate or older copies from mods. Launch with mods, enable BaseMod and SpireSolver, and disable other solvers.

**Controls** Enable 自动搜索 for automatic search. For manual play, turn off 自动执行. Click 重新搜索 after animations finish to recalculate.

**Limits** Uses hidden draw order and RNG state. Search may miss a win or a better route.

**Mod support** Tested only on sample card packs. Mods that change combat rules or fail isolation checks are unsupported.

**Bug reports** Export logs from 设置, remove personal information and attach them to a [GitHub issue](https://github.com/MOGUUUUUU/SpireSolver/issues).

[Player guide](docs/guide.md) · [Source code](https://github.com/MOGUUUUUU/SpireSolver) · [Credits and licenses](THIRD-PARTY-NOTICES.md)

[MIT License](LICENSE) · [参与贡献](CONTRIBUTING.zh-CN.md) · [Contributing](CONTRIBUTING.md)
