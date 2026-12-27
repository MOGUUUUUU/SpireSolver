# Contributing

English | [中文](CONTRIBUTING.zh-CN.md)
## Build
For the standalone kernel, install JDK 8 or later and run `./build.ps1 -KernelOnly -Test` in PowerShell at the repository root.

For the mod, install Slay the Spire, ModTheSpire and BaseMod through Steam. Install Python 3 for the verification scripts.

```powershell
./build.ps1 -Test
./verify.ps1 -Suite quick -SolverJar dist/STS1-Solver.jar
```

## Submit a change
Describe the observed behavior and provide a reproducible example. Include the commands you ran and their results.

For combat rules, compare card order, random streams, HP and potions against the game. For search changes, use identical starting states, time budgets and potion policies. Report wins and HP loss alongside elapsed time, expansions, candidates and kernel steps.

Independent contributions use MIT unless separately agreed. See [license scope](THIRD-PARTY-NOTICES.md).
