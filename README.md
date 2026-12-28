![本项目仍处于测试阶段 / Still in testing](docs/images/testing.svg)

# STS1 Solver

English | [中文](README.zh-CN.md)
STS1 Solver finds winning lines in *Slay the Spire*. It starts from the current turn and shows which cards to play, which enemies to target, and when to use potions.

[Download the mod](https://github.com/MOGUUUUUU/sts1-solver/releases/download/v0.4.0/STS1-Solver.jar) · [Release notes](https://github.com/MOGUUUUUU/sts1-solver/releases/tag/v0.4.0) · [Player guide](docs/guide.md)

![A turn-by-turn combat plan in the game panel](docs/images/battle.png)

## Install
1. Install ModTheSpire and BaseMod from the Steam Workshop.
2. Close the game and place [STS1-Solver.jar](https://github.com/MOGUUUUUU/sts1-solver/releases/download/v0.4.0/STS1-Solver.jar) in the game's `mods` folder.
3. Launch with mods on Steam. Enable BaseMod and **尖塔求解**. Disable older copies of STS1 Engine Solver.

## Play
Search starts automatically once the opening hand is ready. Review the expected HP loss and potion use, then follow the plan one turn at a time. The [panel guide](docs/guide.md) translates the Chinese controls.

## How it works
The solver tracks individual cards, pile order and random streams across turns. It explores branches in a standalone Java kernel, then replays the selected winning line in an isolated copy of the game before execution.

[Search architecture](SEARCH.md) · [Benchmark data](docs/benchmarks/vanilla.csv) · [Build and contribute](CONTRIBUTING.md)

## License
[MITNC-1.0](LICENSE) applies to new code owned by the maintainer after the [0.4.0 development release](https://github.com/MOGUUUUUU/sts1-solver/releases/tag/v0.4.0-dev.d894f3b3). See [license scope and credits](THIRD-PARTY-NOTICES.md).
