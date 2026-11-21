"""Export one complete /saodg admin metrics log snapshot without changing the server."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import math
from pathlib import Path
import re

LABELS = {
    "全服 tick": "server_tick",
    "SAODG 空闲调度": "idle",
    "SAODG 活动调度": "active",
    "SAODG 生成阶段调度": "generating",
    "SAODG 清理阶段调度": "cleaning",
    "实际结构放置作业": "placement_job",
    "实际清理作业": "cleanup_job",
    "槽位释放前区块保存": "chunk_save",
    "关键检查点（序列化与保存）": "checkpoint",
}
DISPOSAL_LABELS = {
    "回收维度保存与卸载": "cleanup_world_close",
    "回收维度后台磁盘处理": "cleanup_disk",
}
HEADER = "只读耗时快照："
DISPOSAL_HEADER = "维度磁盘回收在后台执行"
FIELDS = ("mean_ms", "p50_ms", "p95_ms", "p99_ms", "max_ms")
NUMBER = r"([0-9]+(?:\.[0-9]+)?)"
ROW = re.compile(r" \| 样本 ([0-9]+) \| 均值 " + NUMBER + r" \| P50 " + NUMBER
                 + r" \| P95 " + NUMBER + r" \| P99 " + NUMBER + r" \| 最大 " + NUMBER + r"\s*$")


def extract_snapshot(text: str, number: int | None = None) -> dict:
    """Select a single header-delimited block; never fill missing rows from another command."""
    lines = text.splitlines()
    starts = [index for index, line in enumerate(lines) if HEADER in line]
    if not starts:
        raise ValueError("No metrics command snapshot was found")
    selected = len(starts) if number is None else number
    if selected < 1 or selected > len(starts):
        raise ValueError(f"Snapshot must be between 1 and {len(starts)}")
    start = starts[selected - 1]
    end = starts[selected] if selected < len(starts) else len(lines)
    metrics = {}
    last_line = start
    for index in range(start + 1, end):
        line = lines[index]
        # Console output includes a logger prefix; inspect only a recognized row suffix.
        matches = [(label, key, line.find(label)) for label, key in (LABELS | DISPOSAL_LABELS).items() if label in line]
        if not matches:
            continue
        if len(matches) != 1:
            raise ValueError(f"Ambiguous metrics row at line {index + 1}")
        label, key, offset = matches[0]
        if key in metrics:
            raise ValueError(f"Duplicate {key} row in snapshot {selected}")
        suffix = line[offset + len(label):]
        if suffix.strip() == "：尚无样本。":
            metrics[key] = {"samples": 0, **dict.fromkeys(FIELDS)}
        else:
            match = ROW.fullmatch(suffix)
            if not match:
                raise ValueError(f"Malformed {key} row at line {index + 1}")
            samples = int(match[1]); values = [float(match[group]) for group in range(2, 7)]
            maximum_samples = 100 if key == "server_tick" else 1200
            if not 1 <= samples <= maximum_samples or any(not math.isfinite(value) or value < 0 for value in values):
                raise ValueError(f"Invalid sample count/value for {key}")
            mean, p50, p95, p99, maximum = values
            if not p50 <= p95 <= p99 <= maximum or mean > maximum:
                raise ValueError(f"Inconsistent percentile values for {key}")
            metrics[key] = {"samples": samples, **dict(zip(FIELDS, values))}
        last_line = index
    required = set(LABELS.values())
    disposal_keys = set(DISPOSAL_LABELS.values())
    if DISPOSAL_HEADER in lines[start] or disposal_keys & metrics.keys():
        required.update(disposal_keys)
    missing = required - metrics.keys()
    if missing:
        raise ValueError(f"Snapshot {selected} is incomplete: missing {', '.join(sorted(missing))}")
    return {"snapshot_number": selected, "snapshots_in_log": len(starts), "first_line": start + 1,
            "last_line": last_line + 1, "header": lines[start], "metrics": metrics}


def make_report(payload: bytes, scenario: str, number: int | None = None, context: dict | None = None) -> dict:
    if not scenario.strip() or len(scenario) > 80:
        raise ValueError("A scenario label of 1–80 characters is required")
    if context is not None and not isinstance(context, dict):
        raise ValueError("Operator context must be a JSON object")
    snapshot = extract_snapshot(payload.decode("utf-8-sig", errors="strict"), number)
    return {"schema": 1, "exported_at_utc": datetime.now(timezone.utc).isoformat(), "scenario": scenario,
            "source_sha256": hashlib.sha256(payload).hexdigest(), "operator_context": context or {},
            "assessment": "not_assessed", "units": "milliseconds", "percentile_method": "nearest_rank",
            "scope": {"server_tick": "recent_vanilla_window_up_to_100_nonzero_samples",
                      "saodg": "separate_recent_windows_up_to_1200_samples_per_phase",
                      "phase_windows_share_time_range": False, "phase_values_are_additive": False,
                      "tps_memory_and_external_mod_costs_measured": False}, **snapshot}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    parser.add_argument("--scenario", required=True, help="Describe the actual observed load; a label does not certify it")
    parser.add_argument("--snapshot", type=int, help="1-based command snapshot; defaults to the latest, which must be complete")
    parser.add_argument("--context", type=Path, help="Optional operator-supplied JSON metadata; never inferred from the current checkout")
    parser.add_argument("--output", type=Path, required=True, help="Create a new JSON file; never overwrite an existing report or log")
    args = parser.parse_args()
    try:
        context = json.loads(args.context.read_text(encoding="utf-8-sig")) if args.context else None
        report = make_report(args.log.read_bytes(), args.scenario, args.snapshot, context)
        rendered = json.dumps(report, ensure_ascii=False, indent=2, allow_nan=False) + "\n"
        with args.output.open("x", encoding="utf-8", newline="\n") as output:
            output.write(rendered)
    except (OSError, ValueError) as error:
        parser.exit(1, f"Metrics export rejected: {error}\n")
    print(f"Exported snapshot {report['snapshot_number']} with {len(report['metrics'])} metrics: {args.output.resolve()}")
    print("Descriptive rolling windows only; no performance acceptance result was inferred.")


if __name__ == "__main__":
    main()
