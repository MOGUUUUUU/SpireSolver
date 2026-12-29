# 版本记录

[English](CHANGELOG.md) | 中文
## 未发布
- 将维护者拥有版权的代码改为采用标准 [MIT 许可证](LICENSE)。

## 0.4.1
- 找到高战损胜局后，求解器会利用剩余时间继续寻找结算生命更高的路线。新路线须通过原版重放。

## 0.4.0
- 改进战斗搜索和药水选择，在战斗面板展示逐回合摘要。
- 新增独立遭遇重放检查，逐场对比固定胜局成绩。
- 提供独立的中文和英文文档，可在页面顶部切换语言。
- 维护者拥有版权的新增代码采用 [MITNC-1.0](https://github.com/MOGUUUUUU/sts1-solver/blob/v0.4.0/LICENSE)。

## [0.4.0-dev.d894f3b3](https://github.com/MOGUUUUUU/sts1-solver/releases/tag/v0.4.0-dev.d894f3b3)
- 支持跨回合数值搜索、药水决策和手牌重排。
- 执行前由原生引擎复核整条路线。
- A20 挑战组新增 3 胜，共同胜局战损降低 48.8%。常规组两版均为 1,160 局中获胜 1,148 局，耗时增加 2.9%。

[实测报告](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/vanilla.md)
