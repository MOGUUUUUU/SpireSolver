# 第三方声明 / Third-Party Notices

## STS1 Solver

基于 https://github.com/zck070718/sts1-engine-solver 的 Java 引擎、游戏接入及工具
（MIT，版权和条款见本项目 LICENSE）。本分支调整了搜索目标、执行控制和战斗面板。

界面布局、控件尺寸、配色和中文标签依据 https://github.com/rank-Yu/sts2-solver
的 src/Mod/UI/Panel 与 Locales/zhs.json 重新实现，含源自 CombatSolver 的设计。

MIT License

Copyright (c) 2026 rank-Yu
Copyright (c) 2026 Torch1230 and contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

本项目（STS1 战斗求解器 / STS1 Engine Solver）在架构与部分实现思路参考、并引用了以下项目的部分内容。
其版权归原作者所有，并按其原许可分发；本项目的 MIT 许可不改变这些部分的归属。

---

## Combat Solver（《杀戮尖塔 2》战斗求解器）

- 作者：Torch
- 许可：MIT
- 来源：https://github.com/Torch-burn/CombatSolver （Steam 创意工坊条目 3790899961）
- 本项目引用的内容与用途：
  - 整体求解流程的架构：抓取根状态 → 在隔离副本中模拟 → 输出路线 → 经游戏原生入口执行 → 执行时比对状态摘要、偏离即作废重算。
  - 「沙盒模拟而不是重写卡牌规则」的方向，以及路线按回合与动作展开的面板呈现形式。
  - 具体工程实现必须不同：本项目针对 Java 引擎的进程级静态状态做了静态槽位替换与对象图深拷贝，这条路不来自原项目。

原项目版权声明：

    MIT License

    Copyright (c) Torch

    此处以其仓库内 LICENSE 原文为准，完整许可全文见原仓库。
