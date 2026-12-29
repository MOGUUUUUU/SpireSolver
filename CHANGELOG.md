# Changelog

English | [中文](CHANGELOG.zh-CN.md)
## Unreleased
- Switched maintainer-owned code to the standard [MIT License](LICENSE).

## 0.4.1
- After finding a costly win, the solver can use the remaining time to look for a route that preserves more HP. Replacement routes must pass native replay.

## 0.4.0
- Improved combat search and potion choices, and added per-turn summaries to the battle panel.
- Added replay checks for individual encounters and comparisons against fixed winning results.
- Added English and Chinese documentation with language navigation.
- Adopted [MITNC-1.0](https://github.com/MOGUUUUUU/sts1-solver/blob/v0.4.0/LICENSE) for new maintainer-owned code.

## [0.4.0-dev.d894f3b3](https://github.com/MOGUUUUUU/sts1-solver/releases/tag/v0.4.0-dev.d894f3b3)
- Added numeric search across turns, potion decisions and hand reordering.
- Added native replay checks before execution.
- Won three more A20 challenge cases and reduced HP loss by 48.8% on shared wins. Both builds won 1,148 of 1,160 standard cases. Runtime rose 2.9%.

[Paired results](https://github.com/MOGUUUUUU/sts1-solver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/vanilla.csv)
