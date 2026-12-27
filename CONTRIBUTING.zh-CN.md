# 参与贡献

[English](CONTRIBUTING.md) | 中文
## 构建
独立内核需要 JDK 8 或更高版本。在仓库根目录打开 PowerShell，运行 `./build.ps1 -KernelOnly -Test`。

构建完整 Mod 前，请通过 Steam 安装《杀戮尖塔》、ModTheSpire 和 BaseMod。验证脚本使用 Python 3。

```powershell
./build.ps1 -Test
./verify.ps1 -Suite quick -SolverJar dist/STS1-Solver.jar
```

## 提交更改
描述改动前后的行为，附上复现步骤、测试命令和结果。

修改战斗规则时，对照游戏检查牌序、随机流、生命和用药。修改搜索时，使用相同的起点、时限和药水策略，分别报告胜局、战损、耗时、展开节点、候选数和内核步数。

独立贡献默认采用 MIT 许可，另有约定的除外。详见[许可范围](THIRD-PARTY-NOTICES.zh-CN.md)。
