"""只读比较旧版发布参考目录和新版已完成的 extended 目录，不比较跨进程耗时。"""
import argparse
import csv
import json
from pathlib import Path
import re
import sys

if __package__:
    from . import audit, qualification as q
else:
    import audit, qualification as q


def measurements(path, digest):
    with path.open(encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f, strict=True)
        if not reader.fieldnames or len(set(reader.fieldnames)) != len(reader.fieldnames):
            raise ValueError(f"{path.name} 缺少表头或含重复列")
        rows = {}
        for row in reader:
            if (None in row or None in row.values() or any(re.search(r"\s", s) for s in row.values())
                    or row["solverSha256"] != digest or row["variant"] != "opt"
                    or row["verified"] != "1" or row["clean"] != "1" or row["errors"] != "0"
                    or row["win"] not in ("0", "1") or not re.fullmatch(r"[A-Za-z0-9_-]{43}", row["rootKey"])):
                raise ValueError(f"{path.name} 第 {reader.line_num} 行构建、原生复核或字段无效")
            key = row["case"], int(row["rep"])
            if key in rows:
                raise ValueError(f"{path.name} 重复记录 {key}")
            rows[key] = row
    return rows


def compare_one(pair, row):
    # The caller has already joined on the actual group, case and repetition.
    # audit.compare parses a standalone sequence starting at rep 0. Keep all
    # other protocol fields intact, especially seed, rootKey and deckKey.
    one = dict(passed=True, overall={"pairs": 1}, records=[dict(pair, rep=0)])
    return audit.compare(one, [dict(row, rep=0)])


def compare(reference, extended):
    old_sha, offset, old = q.references(reference, extended=True)
    digest = q.build_digest(extended)
    summary = json.loads((extended / "coverage.json").read_text(encoding="utf-8-sig"))
    if (summary.get("passed") is not True or summary.get("solverSha256") != digest
            or not re.fullmatch("[0-9A-F]{64}", summary.get("referenceSha256", ""))):
        raise ValueError("新版回归尚未通过或与被测 JAR 不符")
    runs = summary["runs"]
    names = q.COVERAGE + q.EXTENSIONS
    if not isinstance(runs, dict) or set(runs).difference(names):
        raise ValueError("新版回归包含未知组别")
    invalid, changes = [], []
    if summary.get("extended") is not True:
        invalid.append("新版必须使用完整的 extended 回归")
    for label, batch in q.FIXED_RUNS.items():
        if set(batch).intersection(runs) and not set(batch).issubset(runs):
            invalid.append(f"{label} 样本组不完整")

    expected = sum(len(r["records"]) for r in old.values())
    compared = improved = added = before = after = 0
    for name in names:
        path = extended / (name + ".csv")
        if name not in runs or not path.is_file():
            if name in old or name in runs or path.is_file():
                invalid.append(f"{name} 缺少 CSV 或汇总记录")
            continue
        rows = measurements(path, digest)
        record = runs[name]
        if (record.get("passed") is not True or record.get("failures") != []
                or record["pairs"] != len(rows) or record["wins"] != sum(int(r["win"]) for r in rows.values())):
            invalid.append(f"{name} CSV 与新版回归汇总不一致")
        if name == "catalog":
            q.catalog_coverage(rows.values())
        if name not in old:
            # New fixed batches have no old score. Check completeness and
            # the actual grid before reporting their size separately.
            grid = q.expected_grid(name, q.RUN_OFFSETS.get(name, offset))
            if len(rows) != len(grid) or any(
                    (case, rep) not in rows or rows[case, rep]["seed"] != str(seed)
                    or rows[case, rep]["opening"] != opening or rows[case, rep]["suite"] != q.PROTOCOLS[name][0]
                    for case, rep, seed, opening in grid):
                invalid.append(f"{name} 新增批次的场景、种子或开局不完整")
            else:
                added += len(rows)
            continue
        for pair in old[name]["records"]:
            case, rep = pair["case"], pair["rep"]
            prior = pair["opt"]
            key = f"{name}/{case} rep={rep} seed={prior['seed']}"
            row = rows.pop((case, rep), None)
            if row is None:
                invalid.append(f"{key} 缺少新版记录")
                continue
            try:
                result = compare_one(pair, row)
            except (KeyError, ValueError) as exc:
                invalid.append(f"{key} 不可比，{exc}")
                continue
            compared += 1
            before += prior["win"]
            after += result["wins"]
            improved += result["improved"]
            if not result["passed"]:
                issues = "、".join(result["failures"][0]["issues"])
                fields = ("win", "hp", "potions", "turn")
                diffs = " ".join(f"{f}={prior[f]}→{row[f]}" for f in fields if str(prior[f]) != row[f])
                changes.append(f"{key} {issues} {diffs}")
        if rows:
            invalid.append(f"{name} 有 {len(rows)} 条额外记录")
    for field in ("pairs", "wins", "improved"):
        if summary[field] != sum(r[field] for r in runs.values()):
            invalid.append(f"新版回归汇总 {field} 与各组不一致")
    return dict(old=old_sha, new=digest, expected=expected, compared=compared, missing=expected-compared,
                added=added, oldWins=before, newWins=after, improved=improved, regressions=changes, invalid=invalid)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path, help="旧版的 dist 或已通过复核的 reference 目录")
    parser.add_argument("extended", type=Path, help="新版的 extended 目录，含 solver.jar、coverage.json 及 CSV")
    args = parser.parse_args(argv)
    try:
        data = compare(args.reference, args.extended)
    except (OSError, KeyError, ValueError, TypeError, AttributeError, csv.Error) as exc:
        print(f"无法核验输入，{exc}", file=sys.stderr)
        return 2
    print(f"旧版 {data['old']}\n新版 {data['new']}")
    if data["old"] == data["new"]:
        print("两批使用同一构建，仅能检查复现性。")
    print(f"旧版 {data['expected']} 场，可比 {data['compared']} 场，未覆盖或不可比 {data['missing']} 场，"
          f"仅新版 {data['added']} 场（无旧成绩，不参与比较）。")
    print(f"可比胜场 {data['oldWins']} → {data['newWins']}，改善 {data['improved']} 场，"
          f"回退 {len(data['regressions'])} 场。双方均未赢时不比较成绩。")
    for group in ("invalid", "regressions"):
        for issue in data[group][:12]:
            print(issue, file=sys.stderr)
        if len(data[group]) > 12:
            print(f"另有 {len(data[group])-12} 条。", file=sys.stderr)
    if data["invalid"] or data["missing"] or not data["compared"]:
        return 2
    return int(bool(data["regressions"]))


if __name__ == "__main__":
    sys.exit(main())
