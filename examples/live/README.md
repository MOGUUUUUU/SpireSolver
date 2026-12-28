# 旧版实战日志汇总

[summary.py](summary.py) 读取单个主进程的 v2 日志。旧版 `quick planner` 记录在 `path` 后紧跟 `retained`。现在的 [QuickSession](../../src/main/java/sts1solver/search/QuickSession.java) 在两者之间增加了 `numericStatus`，脚本无法据此统计当前版本的规划器分流。

在仓库根目录运行，替换为保留的旧日志路径。加 `--json` 可输出 JSON。

```powershell
python -X utf8 -B examples/live/summary.py '旧日志目录\solver.log'
```

「新搜索」须配齐启动、结果和分片计时三条记录。续算单列，缓存命中不计。日志轮转或中途停止可能使记录不完整。一次战斗可以搜索多次，返回的建议无法用来计算玩家实际胜率。
