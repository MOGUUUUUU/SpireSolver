![本项目仍处于测试阶段 / Still in testing](docs/images/testing.svg)

# SpireSolver

English | [中文](README.zh-CN.md)

SpireSolver finds winning lines in *Slay the Spire*. It starts from the current turn and shows which cards to play, which enemies to target, and when to use potions.

[Download the mod](https://github.com/MOGUUUUUU/SpireSolver/releases/download/v0.5.0/STS1-Solver.jar) · [Release notes](https://github.com/MOGUUUUUU/SpireSolver/releases/tag/v0.5.0) · [Player guide](docs/guide.md)

![A turn-by-turn combat plan in the game panel](docs/images/battle.png)

## Install
1. Install ModTheSpire and BaseMod from the Steam Workshop.
2. Close the game and place [STS1-Solver.jar](https://github.com/MOGUUUUUU/SpireSolver/releases/download/v0.5.0/STS1-Solver.jar) in the game's `mods` folder.
3. Launch with mods on Steam. Enable BaseMod and **尖塔求解 · STS1** (v0.5.0). Disable STS1 Engine Solver and any duplicate copies.

Current source builds produce `SpireSolver.jar`, listed as **尖塔求解 · SpireSolver**. Remove the old JAR before installing a source build. Your settings carry over.

## Play
Search starts automatically once the opening hand is ready. Review the expected HP loss and potion use, then follow the plan one turn at a time. The [panel guide](docs/guide.md) translates the Chinese controls.

## How it works
The solver tracks individual cards, pile order and random streams across turns. It explores branches in a standalone Java kernel, then replays the selected winning line in an isolated copy of the game before execution.

[Search architecture](SEARCH.md) · [Build and contribute](CONTRIBUTING.md)

## License
This project uses the [MIT License](LICENSE). See [third-party notices](THIRD-PARTY-NOTICES.md) for other licenses and credits.
