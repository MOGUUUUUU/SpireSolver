# Changelog

English | [中文](CHANGELOG.zh-CN.md)

## 1.0.0
- Search reuses equivalent branches and prioritizes moves that improved earlier wins. You can keep optimizing before playing the first action.
- Added the GitHub address and a button to open the repository in the combat panel settings.
- Added a [Workshop comparison and per-fight results (中文)](docs/workshop/comparison.zh-CN.md).
- Renamed the project to SpireSolver. New builds use `SpireSolver.jar` and keep the existing mod ID and settings.

## 0.5.0
- Play the first win as soon as it passes native replay. Background search continues and replaces it only when a better route passes replay.
- Native replay can yield between settled actions to reduce stalls. The solver rechecks the fight and potion settings before executing the displayed plan.
- Use opening search progress to start depth-first search more consistently across cold starts and different frame timings. The default search cache budget is 8 GiB, capped by the JVM heap limit.
- Set individual HP budgets for permanent gains. Fixed random stream predictions for some card offers and potions.
- Fixed thief priority controls in the combat panel and added support for Quick Restart Modified 2.1.3.
- Switched maintainer-owned code to the standard [MIT License](LICENSE).

## 0.4.1
- After finding a costly win, the solver can use the remaining time to look for a route that preserves more HP. Replacement routes must pass native replay.

## 0.4.0
- Improved combat search and potion choices, and added per-turn summaries to the battle panel.
- Added replay checks for individual encounters and comparisons against fixed winning results.
- Added English and Chinese documentation with language navigation.
- Adopted [MITNC-1.0](https://github.com/MOGUUUUUU/SpireSolver/blob/v0.4.0/LICENSE) for new maintainer-owned code.

## [0.4.0-dev.d894f3b3](https://github.com/MOGUUUUUU/SpireSolver/releases/tag/v0.4.0-dev.d894f3b3)
- Added numeric search across turns, potion decisions and hand reordering.
- Added native replay checks before execution.
- Won three more A20 challenge cases and reduced HP loss by 48.8% on shared wins. Both builds won 1,148 of 1,160 standard cases. Runtime rose 2.9%.

[Paired results](https://github.com/MOGUUUUUU/SpireSolver/blob/6fa2b3fb3a241eda1649ff7f75af97e875153d23/docs/benchmarks/vanilla.csv)
