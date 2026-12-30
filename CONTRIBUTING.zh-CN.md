# 参与贡献

[English](CONTRIBUTING.md) | 中文

## 构建

独立内核需要 JDK 8 或更高版本。在仓库根目录打开 PowerShell，运行 `./build.ps1 -KernelOnly -Test`。

构建完整 Mod 前，请通过 Steam 安装《杀戮尖塔》、ModTheSpire 和 BaseMod。验证脚本使用 Python 3。

```powershell
./verify.ps1 -Suite quick
```

该命令构建 `dist/SpireSolver.jar`，运行 Java 测试和完整战斗回归。报告位于 `build/verify/`。

研究已有胜局时，用 `./bench.ps1 -Mode loss-study -Candidates 6500000 -Repeats 3 -Trace` 按候选数做对照。`quick` 另外运行一遍这 30 个诊断起点及独立追踪，并按原候选上限检查 30 个重放起点。诊断与四组计时回归分开报告，见[诊断起点清单](tests/loss-study.tsv)。

## 如何判断路线回归
`quick` 比较 [201 个固定胜局](tests/guard-baselines.csv)。新路线通过原版独立重放后，按净值比较，即结算生命加上局外成长默认价值，再减去药水和被动消耗的默认价值。净值相同，先比较资源消耗次数，再比较消耗价值，越少越好。仍持平时依次比较金币净收益、生命上限增量、永久升级次数、仪式匕首伤害成长、遗传算法格挡成长和药水栏净增量。获胜回合只需与重放一致，不参与评分。`guardQuality` 用 `tied` 表示持平，用 `improved` 表示严格提升。两者都通过，退步则失败。缺失 Mod 列表的用例要求安全拒绝，记为 `unsupported`。

通过回归只能说明达到该基准。若要声称全局最优，需要对同一起点和规则穷举，或证明没有更好的可行解。

四组报告分别为 `guards.csv`、`native.csv`、`local-guards.csv` 和 `encounter-guards.csv`。本地组含 [24 个重建起点和 9 个收益用例](docs/benchmarks/local-guards.md)。运行 `./bench.ps1 -Mode local-guards` 可以只测这一组，追加 `-Only heart` 可以单测心脏。

[150 场独立战斗](docs/benchmarks/encounter-guards.md)覆盖全部常规精英和首领。每场精英或首领战都有战士、猎手、观者各至少两套构筑。运行 `./bench.ps1 -Mode encounter-guards` 只测这一组，追加 `-Only heart-w-scry` 可复现单场。单独测试本组时默认用四个隔离的游戏进程。`quick` 默认并发数是逻辑处理器数的一半，向下取整并限制在 1 到 7 之间。并行时留一个名额执行其他检查，两个计时战斗组共享其余名额。追加 `-Workers 1` 可串行复测。对负载敏感的战斗另做固定工作量对照，成绩单列在 `stability.csv`。

每次数值版发布运行 `./verify.ps1 -Suite numeric-release`。默认构建并跑压力测试，提供 `-SolverJar` 可跳过构建直接验证指定成品。全部通过后只更新严格改善的记录，附上版本号和 SHA-256。将更新后的 CSV 随版本提交。日常 `quick` 保持基准不变。

## 打包

使用安装了 Pillow 的 Python 3。数值版发布检查通过后，用验证脚本输出的报告目录替换 `<run>`。以下命令使用新目录，分别生成手动安装包和工坊私密草稿，不会上传。

~~~powershell
python tools/workshop/prepare.py "build/verify/<run>" dist/release/SpireSolver-1.0.3 --manual
python tools/workshop/prepare.py "build/verify/<run>" dist/release/SpireSolver-1.0.3-Workshop
~~~

[工坊文案](docs/workshop/steam.zh-CN.txt)与[项目首页](README.md)同步更新。生成的压缩包、玩家数据和本机诊断记录不要提交到 Git。

## 提交更改
描述改动前后的行为，附上复现步骤、测试命令和结果。

修改战斗规则时，对照游戏检查牌序、随机流、生命和用药。修改搜索时，使用相同的起点、时限和药水策略，分别报告胜局、战损、耗时、展开节点、候选数和内核步数。

独立贡献默认采用 MIT 许可，另有约定的除外。详见[许可范围](THIRD-PARTY-NOTICES.zh-CN.md)。
