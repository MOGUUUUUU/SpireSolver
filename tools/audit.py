"""Replay-only quality gate against a previously verified paired benchmark.

The two logs need identical opening fingerprints. Never form a speed ratio
from separate processes or from a saved result.
"""

import argparse
import csv
import json
from pathlib import Path
import sys

if __package__:
    from . import report
else:
    import report


def _line(case, rep, variant, data):
    fields = " ".join(f"{key}={value}" for key, value in data.items() if value != "")
    return f"BENCH case={case} rep={rep} variant={variant} {fields}"


def _reference_records(reference):
    if reference.get("passed") is not True or reference.get("runnerFailures", 0):
        raise ValueError("参考报告未通过质量检查")
    expected = reference["records"]
    if not expected or len(expected) != reference["overall"]["pairs"]:
        raise ValueError("参考报告记录不完整")
    # Validate both saved variants before selecting a case. Replacing the old
    # optimized row with the new measurement would hide mismatched budgets.
    lines = []
    for old in expected:
        if old.get("issues"):
            raise ValueError("参考报告中存在质量问题")
        for variant in ("base", "opt"):
            lines.append(_line(old["case"], old["rep"], variant, old[variant]))
    lines.append(f"BENCH DONE pairs={len(expected)} failures=0")
    records, _ = report.parse(lines)
    for pair in records:
        base = pair["base"]
        if not base.get("rootKey") or not base.get("nodeLimit") or "seed" not in base:
            raise ValueError("跨进程质量对照需要配对开局指纹、固定节点预算和种子")
        if list(report.problems(pair)):
            raise ValueError(f"参考报告中存在质量问题 {pair['case']} rep={pair['rep']}")
    return records


def compare(reference, rows, *, only=""):
    expected = _reference_records(reference)
    if only:
        expected = [pair for pair in expected if pair["case"] == only]
        if not expected:
            raise ValueError(f"参考报告没有指定场景 {only}")
    current = {}
    for row in rows:
        item = dict(row)
        if item.pop("variant") != "opt":
            raise ValueError("审计文件只能包含新版的复核结果")
        key = item.pop("case"), int(item.pop("rep"))
        if key in current:
            raise ValueError(f"审计记录重复 {key}")
        current[key] = item
    lines = []
    for old in expected:
        case, rep = old["case"], old["rep"]
        key = case, rep
        if key not in current:
            raise ValueError(f"缺少审计记录 {key}")
        new = current.pop(key)
        lines.extend([_line(case, rep, "base", old["base"]), _line(case, rep, "opt", new)])
    if current:
        raise ValueError("审计文件有多余的场景或轮次")
    lines.append(f"BENCH DONE pairs={len(expected)} failures=0")
    # Reuse all of the paired protocol checks. The previous optimized result
    # is also a quality floor, so losing a newly found win is a regression.
    records, _ = report.parse(lines)
    failures = []
    wins = improved = 0
    for old, current_pair in zip(expected, records):
        new = current_pair["opt"]
        wins += new["win"]
        pair = dict(current_pair, base=old["opt"])
        issues = sorted(set(report.problems(current_pair)) | set(report.problems(pair)))
        if issues:
            failures.append(dict(case=pair["case"], seed=new["seed"], issues=issues))
        elif new["win"] and (not old["opt"]["win"] or _quality(new) > _quality(old["opt"])):
            improved += 1
    return dict(passed=not failures, pairs=len(records), wins=wins, improved=improved, failures=failures)


def _quality(row):
    return row["hp"], -row["potions"], -row["turn"]


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path, nargs="?")
    parser.add_argument("measurements", type=Path)
    parser.add_argument("--only", default="", help="仅比较该场景的全部轮次")
    parser.add_argument("--belt", type=Path, help="核对药水审计目录的原始日志、JAR 和 CSV")
    args = parser.parse_args(argv)
    if not args.reference and not args.belt:
        parser.error("需要参考报告或 --belt 审计目录")
    try:
        reference = json.loads(args.reference.read_text(encoding="utf-8-sig")) if args.reference else None
        with args.measurements.open(encoding="utf-8-sig", newline="") as source:
            reader = csv.DictReader(source)
            if not reader.fieldnames or len(set(reader.fieldnames)) != len(reader.fieldnames):
                raise ValueError("审计文件缺少表头或含重复列")
            rows = list(reader)
        if args.belt:
            if __package__:
                from . import belt
            else:
                import belt
            belt.check_audit(args.belt, rows, reference, args.only)
            if not args.reference:
                return 0
        result = compare(reference, rows, only=args.only)
        args.measurements.with_suffix(".quality.json").write_text(
            json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        for failure in result["failures"][:12]:
            print(failure, file=sys.stderr)
        print(f"Quality only | {result['pairs']} pairs | {result['wins']} wins | "
              f"{result['improved']} improved | {len(result['failures'])} regressions")
        return 0 if result["passed"] else 1
    except (ValueError, KeyError, TypeError, OSError, csv.Error) as exc:
        print(f"Invalid input: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
