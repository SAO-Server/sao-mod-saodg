"""Boundaries that prevent partial or invalid observations becoming performance evidence."""

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from tools.verification.export_metrics import DISPOSAL_HEADER, DISPOSAL_LABELS, HEADER, LABELS, extract_snapshot, make_report


def snapshot(count=46, p95="53.689"):
    rows = ["[07:43:19] [Server thread/INFO]: " + HEADER + "说明"]
    rows += [label + (f" | 样本 {count} | 均值 31.573 | P50 19.686 | P95 {p95} | P99 331.087 | 最大 331.087"
                      if key == "server_tick" else "：尚无样本。") for label, key in LABELS.items()]
    return "\n".join(rows)


class ExportMetricsTest(unittest.TestCase):
    def test_report_keeps_unknown_metrics_distinct_from_zero_and_preserves_scope(self):
        payload = snapshot().encode("utf-8")
        report = make_report(payload, "startup probe", context={"installed_version": "older-than-checkout"})
        self.assertEqual(46, report["metrics"]["server_tick"]["samples"])
        self.assertEqual(53.689, report["metrics"]["server_tick"]["p95_ms"])
        self.assertIsNone(report["metrics"]["placement_job"]["p95_ms"])
        self.assertEqual("older-than-checkout", report["operator_context"]["installed_version"])
        self.assertEqual("not_assessed", report["assessment"])
        self.assertFalse(report["scope"]["phase_windows_share_time_range"])
        self.assertFalse(report["scope"]["phase_values_are_additive"])
        self.assertEqual(report, json.loads(json.dumps(report)))

    def test_partial_latest_snapshot_never_borrows_rows_or_silently_uses_an_older_one(self):
        log = snapshot() + "\n" + HEADER + "第二次命令\n全服 tick：尚无样本。"
        with self.assertRaisesRegex(ValueError, "incomplete"):
            extract_snapshot(log)
        self.assertEqual(1, extract_snapshot(log, 1)["snapshot_number"])
        self.assertEqual(2, extract_snapshot(log, 1)["snapshots_in_log"])

    def test_current_disposal_rows_are_required_while_older_snapshots_remain_readable(self):
        previous = snapshot()
        self.assertNotIn("cleanup_disk", extract_snapshot(previous)["metrics"])
        current = previous.replace(HEADER, HEADER + DISPOSAL_HEADER)
        with self.assertRaisesRegex(ValueError, "cleanup_disk"):
            extract_snapshot(current)
        rows = [label + " | 样本 2 | 均值 31.0 | P50 19.0 | P95 43.0 | P99 43.0 | 最大 43.0"
                for label in DISPOSAL_LABELS]
        complete = extract_snapshot(current + "\n" + "\n".join(rows))["metrics"]
        self.assertEqual(2, complete["cleanup_world_close"]["samples"])
        self.assertEqual(43, complete["cleanup_disk"]["p95_ms"])

    def test_duplicate_bad_values_and_percentile_order_are_rejected(self):
        cases = [snapshot() + "\n全服 tick：尚无样本。", snapshot(count=0), snapshot(count=101),
                 snapshot(p95="nan"), snapshot(p95="1"), snapshot().replace("均值 31.573", "均值 999"),
                 snapshot().replace("P95 53.689", "P95 1e999")]
        for text in cases:
            with self.subTest(text=text), self.assertRaises(ValueError):
                extract_snapshot(text)

    def test_cli_never_overwrites_an_existing_report_or_log(self):
        with tempfile.TemporaryDirectory() as folder:
            log = Path(folder) / "server.log"; output = Path(folder) / "report.json"
            payload = snapshot().encode("utf-8"); log.write_bytes(payload); output.write_text("preserve", encoding="utf-8")
            tool = Path(__file__).with_name("export_metrics.py")
            for target in (output, log):
                result = subprocess.run([sys.executable, str(tool), str(log), "--scenario", "probe", "--output", str(target)], capture_output=True)
                self.assertNotEqual(0, result.returncode)
            self.assertEqual("preserve", output.read_text(encoding="utf-8"))
            self.assertEqual(payload, log.read_bytes())


if __name__ == "__main__":
    unittest.main()
