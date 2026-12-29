# SpireSolver

English | [中文](README.zh-CN.md)

SpireSolver finds winning lines in *Slay the Spire*. It starts from the current turn and shows which cards to play, which enemies to target, and when to use potions.

Set how much HP a potion should save or how much damage you would take to grow Ritual Dagger. Play the first verified win yourself, execute one turn or the whole fight, or wait for a better plan.

[Latest published release](https://github.com/MOGUUUUUU/SpireSolver/releases/latest) · [Changelog](CHANGELOG.md) · [Player guide](docs/guide.md) · [Workshop comparison (中文)](docs/workshop/comparison.zh-CN.md)

![A turn-by-turn combat plan in the game panel](docs/images/battle.png)

## Install
1. Install ModTheSpire and BaseMod from the Steam Workshop.
2. Use one installation method. For a manual 1.0.0 install, close the game and place `SpireSolver.jar` in the game's `mods` folder. Remove the old `STS1-Solver.jar` when upgrading. Your settings carry over.
3. Launch with mods on Steam. Enable BaseMod and **尖塔求解 · SpireSolver**. Disable STS1 Engine Solver and any duplicate copies.

## Play
Search starts automatically once the opening hand is ready. Review the expected HP loss and potion use, then follow the plan one turn at a time. The [panel guide](docs/guide.md) translates the Chinese controls.

Search uses hidden draw order and random state. A limited search can miss better lines or even a win. Mods that change combat rules can affect predictions.

If the solver helped you through a tough fight, please consider giving [SpireSolver](https://github.com/MOGUUUUUU/SpireSolver) a Star. The settings panel also links to the repository.

## How it works
The solver tracks individual cards, pile order and random streams across turns. It replays winning lines in an isolated copy of the game before execution.

The **local development build** adds [three search modes](docs/guide.md#choose-a-search-mode). Auto keeps vanilla battles on the numeric kernel and uses game actions for supported custom card packs that pass isolation checks. Both paths ship in the same JAR.

[Search architecture](SEARCH.md) · [Build and contribute](CONTRIBUTING.md)

## License
This project uses the [MIT License](LICENSE). See [third-party notices](THIRD-PARTY-NOTICES.md) for other licenses and credits.
