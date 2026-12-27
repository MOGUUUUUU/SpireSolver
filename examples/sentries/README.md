# 三哨卫单场复盘

用离线浏览器打开开发包中 `dist/checks-*/sentries.html`，可以切换两个算法的实测出牌路线。每一步的右侧详情显示行动前后的生命、格挡、能量、各哨卫和牌堆。点击「行动后」看本次结算后的手牌。选择「结束回合」会看到敌方行动及下一手牌。窄屏点击牌名打开右侧详情。左右方向键可逐步切换。「导出 CSV」保存当前路线及其每一步的实际状态。

## 从原生记录重新生成

在项目根目录运行以下命令。需要已有的 `dist/STS1-Solver.jar`、Python 3.8 以上及本地无头测试依赖。校验工具只接受种子 3118 对应的固定手牌、敌人、默认时限和指定起点指纹。所有显示的数据都来自同一进程中的两条完整跟踪。启用跟踪的运行不计入测速。

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\bench.ps1 -Mode complex -Only sentries -SeedOffset 3000 -Repeats 1 -BudgetMs 10000 -Nodes 0 -Trace
```

以上命令会输出以 `Harness directory` 开头的一行。将该目录传给生成器。保留默认的输出位置，让跟踪日志与 `report.json` 存在同一个目录内。

```powershell
$run = 'build\bench\实际输出目录'
$sha = (Get-FileHash -LiteralPath 'dist\STS1-Solver.jar' -Algorithm SHA256).Hash
python -X utf8 -B examples/sentries/render.py $run --expected-sha $sha
```

生成的 `sentries.html` 位于本次运行目录内。页面包含所有数据和脚本，无需启动服务器。生成器会检查 JAR 指纹、基线、起点、胜负、同一进程的两条记录及每步状态。对跟踪不完整或未通过质量校验的对照，生成器返回错误。

## 单独测试

```powershell
python -X utf8 -B -m unittest discover -s examples/sentries -p "test_*.py"
node examples/sentries/check.js (Join-Path $run 'sentries.html') $sha
```

第二条命令需要 Node.js 18 以上。它在模拟网页控件中检查两条路线、全部步骤、牌堆、键盘导航、窄屏详情和 CSV 内容，不测浏览器绘制尺寸或游戏内鼠标操作。

这份复盘仅适用于该起点。测试和生成器均不会进入游戏 JAR，也不影响搜索顺序。
