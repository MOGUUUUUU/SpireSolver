# 三哨卫历史路线复盘

[读取器](route_reader.py)要求种子 3118 的同一次旧版配对测试，基线走 `beam`，对照走 `tactical`。当前 [QuickSession](../../src/main/java/sts1solver/search/QuickSession.java) 只做数值搜索。复盘需要保存下来的旧版跟踪目录，内含原始日志和 `report.json`。

在仓库根目录用 Python 3 运行，替换为实际目录。若已知当时的 JAR 指纹，可追加 `--expected-sha` 和 SHA-256。

```powershell
python -X utf8 -B examples/sentries/render.py '旧版跟踪目录'
```

用浏览器打开该目录下的 `sentries.html`。切换两条路线后，用左右方向键逐步查看生命、格挡、能量和牌堆。选择「行动后」可查看结算结果。「导出 CSV」保存当前路线的逐步状态。
