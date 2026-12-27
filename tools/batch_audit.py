"""Split one headless quality run into the normal per-suite audit CSV files."""
import csv
import json
from pathlib import Path
import re
import sys

if __package__:
    from . import qualification, report
else:
    import qualification, report


def unpack(run, lines):
    digest = run["solverSha256"]
    if not run.get("audit") or not re.fullmatch("[A-F0-9]{64}", digest):
        raise ValueError("需要审计模式和构建指纹")
    groups = [s.split(",") for s in run["groups"].split(";")]
    order = [fields[0] for fields in groups]
    allowed = qualification.COVERAGE + qualification.EXTENSIONS
    if len(set(order)) != len(order) or any(name not in allowed for name in order):
        raise ValueError("未知或重复的回归组")
    for fields in groups:
        if fields[0] in qualification.RUN_OFFSETS:
            mode, _, repeats = qualification.PROTOCOLS[fields[0]]
            if (fields[1:6] != [mode, "", str(repeats), str(qualification.RUN_OFFSETS[fields[0]]), "95047"]
                    or len(fields) != 7 or fields[6].lower() != "false"):
                raise ValueError(f"{fields[0]} 留出集参数不符合协议")
    data = {}
    current = None
    for line in lines:
        _, sep, text = line.partition("AUDIT ")
        if not sep:
            continue
        text = text.strip()
        if text.startswith("GROUP "):
            name = text[6:]
            if current is not None or len(data) >= len(order) or order[len(data)] != name:
                raise ValueError("回归组顺序异常")
            current = name
            data[current] = []
        elif current is None:
            raise ValueError("发现无所属分组的审计记录")
        elif text.startswith("case="):
            row = report.fields(text, report.FIELDS)
            if row["variant"] != "opt" or row["clean"] != 1 or row["verified"] != 1 or row.get("errors") != "0":
                raise ValueError(f"{current} 回放失败")
            data[current].append(dict(row, solverSha256=digest))
        elif text.startswith("DONE "):
            end = report.fields(text[5:], ("pairs", "failures"))
            _, size, reps = qualification.PROTOCOLS[current]
            if end["failures"] or end["pairs"] != size * reps or len(data[current]) != size * reps:
                raise ValueError(f"{current} 回放数量不符")
            if current in qualification.RUN_OFFSETS:
                mode = qualification.PROTOCOLS[current][0]
                for row, (case, rep, seed, opening) in zip(data[current], qualification.expected_grid(current)):
                    if (row["case"], row["rep"], row.get("seed"), row.get("opening"), row.get("suite")) != (
                            case, rep, str(seed), opening, mode):
                        raise ValueError(f"{current} 留出集起点不符合协议")
            current = None
        else:
            raise ValueError("未知审计记录")
    if current is not None or list(data) != order:
        raise ValueError("回归组不完整")
    return data


def main():
    source, log, directory = map(Path, sys.argv[1:])
    run = json.loads(source.read_text(encoding="utf-8-sig"))
    with log.open(encoding="utf-8-sig") as rows:
        groups = unpack(run, rows)
    for name, rows in groups.items():
        # A fallback row may not contain the optional planner counters.
        keys = list(dict.fromkeys(key for row in rows for key in row))
        with (directory / (name + ".csv")).open("w", encoding="utf-8-sig", newline="") as target:
            writer = csv.DictWriter(target, fieldnames=keys)
            writer.writeheader()
            writer.writerows(rows)
        print(name, len(rows), "native replays")
    print("Batched audit", sum(map(len, groups.values())), "runs")


if __name__ == "__main__":
    main()
