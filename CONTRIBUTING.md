# Contributing

English | [中文](CONTRIBUTING.zh-CN.md)

## Build

For the standalone kernel, install JDK 8 or later and run `./build.ps1 -KernelOnly -Test` in PowerShell at the repository root.

For the mod, install Slay the Spire, ModTheSpire and BaseMod through Steam. Install Python 3 for the verification scripts.

```powershell
./verify.ps1 -Suite quick
```

This builds `dist/SpireSolver.jar`, runs the Java tests and checks all four combat groups. Reports go under `build/verify/`.

For a fixed-work comparison, run `./bench.ps1 -Mode loss-study -Candidates 6500000 -Repeats 3 -Trace`. The [fixture list](tests/loss-study.tsv) contains the 30 diagnostic openings. Each `quick` run also solves them once and checks a separate traced run. It also checks 30 seeded replays with their original candidate limits. These results are reported separately from the four timed groups.

## How route regression checks work
`quick` compares 201 independently replayed wins with [historical scores](tests/guard-baselines.csv). It ranks wins by net HP (HP after victory healing plus the default value of permanent gains minus default resource costs). Ties favor fewer resources spent, then lower default cost, then higher net gold, max HP gain, permanent upgrades, Ritual Dagger damage growth, Genetic Algorithm block growth and net potion inventory change, in that order. Victory turn is recorded and checked against replay but does not affect the score. Both `tied` and `improved` pass. A worse score fails. The missing-mod-list case must safely refuse the request and reports `unsupported`.

Passing establishes that the route meets this baseline. Claiming global optimality requires exhaustive search or a proof that no better legal route exists under the same opening and rules.

The four reports are `guards.csv`, `native.csv`, `local-guards.csv` and `encounter-guards.csv`. The local group covers 24 [reconstructed battles](docs/benchmarks/local-guards.md) and 9 reward fixtures. Run `./bench.ps1 -Mode local-guards` for this group alone, or add `-Only heart` for the Heart opening and its two independent replay checks.

The [150 encounter fixtures](tests/encounter-guards.tsv) include every elite and boss, with at least two builds per fight for each of Ironclad, Silent and Watcher. Run `./bench.ps1 -Mode encounter-guards` for this group or add `-Only heart-w-scry` for a single opening. The standalone benchmark defaults to four isolated game processes. In `quick`, the timed groups share a pool while one slot runs the other checks. The total defaults to half the logical processors, rounded down and limited to 1–7. Pass `-Workers 1` for a serial run. For the load-sensitive openings, `stability.csv` records repeated fixed-work DFS results separately from timed scores. The [coverage notes](docs/benchmarks/encounter-guards.md) describe the deck quotas, initial losses and five three-potion checks.

Run `./verify.ps1 -Suite numeric-release` for each numeric release. It builds with stress tests by default. Supply `-SolverJar` to check a frozen artifact without rebuilding. Once all checks pass, it updates only strictly improved scores and records the version and SHA-256. Include the updated CSV in the release commit. Ordinary `quick` runs leave baselines unchanged.

## Package a verified build

Use Python 3 with Pillow. After a successful numeric release, replace `<run>` with the report directory printed by the verifier. Use new output directories. Neither command publishes files.

~~~powershell
python tools/workshop/prepare.py "build/verify/<run>" dist/release/SpireSolver-1.0.3 --manual
python tools/workshop/prepare.py "build/verify/<run>" dist/release/SpireSolver-1.0.3-Workshop
~~~

Keep [Workshop text](docs/workshop/steam.zh-CN.txt) and [the project page](README.md) in sync. Never commit generated packages, user data or local diagnostics.

## Submit a change
Describe the observed behavior and provide a reproducible example. Include the commands you ran and their results.

For combat rules, compare card order, random streams, HP and potions against the game. For search changes, use identical starting states, time budgets and potion policies. Report wins and HP loss alongside elapsed time, expansions, candidates and kernel steps.

Independent contributions use MIT unless separately agreed. See [license scope](THIRD-PARTY-NOTICES.md).
