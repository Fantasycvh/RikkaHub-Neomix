"""Pins scripts/backfill_release_registry.py.

The script runs after the Release is already published, so a bug there shows up only at
release time; these cases stand in for that moment.
"""
import tempfile
import unittest
from pathlib import Path

import backfill_release_registry as reg

HEADER = (
    "| 版本 | 日期 | 资产 |\n"
    "|---|---|---|\n"
)


def row(version, date, asset):
    return f"| [`{version}.md`]({version}.md) | {date} | {asset} |\n"


class UpdateRegistryTest(unittest.TestCase):
    def test_placeholder_replaced_and_other_rows_untouched(self):
        old = row("1.0.28-beta.27", "2026-12-04", "✅ arm64-v8a APK（67,254,678 B，随附 `mapping.txt.gz`）")
        text = HEADER + row("1.0.28-beta.28", "2026-12-06", reg.PLACEHOLDER) + old
        updated, status = reg.update_registry(text, "1.0.28-beta.28", 67_636_210)
        self.assertEqual(status, "updated")
        self.assertIn("67,636,210 B", updated)
        self.assertNotIn(reg.PLACEHOLDER, updated)
        self.assertIn(old, updated)

    def test_idempotent_when_already_backfilled(self):
        text = HEADER + row("1.0.28-beta.28", "2026-12-06", reg.ASSET_TEMPLATE.format(size=67_636_210))
        updated, status = reg.update_registry(text, "1.0.28-beta.28", 67_636_210)
        self.assertEqual(status, "unchanged")
        self.assertEqual(updated, text)

    def test_stale_size_is_corrected(self):
        text = HEADER + row("1.0.28-beta.28", "2026-12-06", reg.ASSET_TEMPLATE.format(size=1))
        updated, status = reg.update_registry(text, "1.0.28-beta.28", 67_636_210)
        self.assertEqual(status, "updated")
        self.assertIn("67,636,210 B", updated)
        self.assertNotIn("1 B", updated)

    def test_missing_row_raises(self):
        with self.assertRaises(reg.RegistryError):
            reg.update_registry(HEADER, "1.0.28-beta.29", 1)

    def test_duplicate_rows_raise(self):
        text = HEADER + row("1.0.28-beta.28", "2026-12-06", reg.PLACEHOLDER) * 2
        with self.assertRaises(reg.RegistryError):
            reg.update_registry(text, "1.0.28-beta.28", 1)

    def test_version_prefix_does_not_match_another_row(self):
        # 1.0.28-beta.2 不得改到 1.0.28-beta.20 那一行（前缀版本号是这里的坑）
        text = HEADER + row("1.0.28-beta.20", "2026-11-11", reg.PLACEHOLDER)
        with self.assertRaises(reg.RegistryError):
            reg.update_registry(text, "1.0.28-beta.2", 1)
        updated, _ = reg.update_registry(text, "1.0.28-beta.20", 2)
        self.assertIn("2 B", updated)

    def test_malformed_row_raises(self):
        text = HEADER + f"| [`1.0.28-beta.28.md`](1.0.28-beta.28.md) | 2026-12-06 |\n"
        with self.assertRaises(reg.RegistryError):
            reg.update_registry(text, "1.0.28-beta.28", 1)

    def test_handwritten_asset_cell_is_not_overwritten(self):
        handwritten = "✅ arm64-v8a APK（61,423,158 B；另有 exp 分支说明）"
        text = HEADER + row("1.0.28-beta.9", "2026-10-24", handwritten)
        with self.assertRaises(reg.RegistryError):
            reg.update_registry(text, "1.0.28-beta.9", 61_423_158)

    def test_non_positive_size_raises(self):
        text = HEADER + row("1.0.28-beta.28", "2026-12-06", reg.PLACEHOLDER)
        with self.assertRaises(reg.RegistryError):
            reg.update_registry(text, "1.0.28-beta.28", 0)


class CliTest(unittest.TestCase):
    def test_writes_file_and_reports(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "README.md"
            path.write_text(HEADER + row("1.0.28-beta.28", "2026-12-06", reg.PLACEHOLDER), encoding="utf-8")
            self.assertEqual(reg.main(["--version", "1.0.28-beta.28", "--size", "67636210", "--readme", str(path)]), 0)
            self.assertIn("67,636,210 B", path.read_text(encoding="utf-8"))

    def test_missing_row_returns_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "README.md"
            path.write_text(HEADER, encoding="utf-8")
            self.assertEqual(reg.main(["--version", "1.0.28-beta.29", "--size", "1", "--readme", str(path)]), 1)

    def test_missing_file_returns_error(self):
        self.assertEqual(reg.main(["--version", "1.0.28-beta.28", "--size", "1", "--readme", "/nonexistent/README.md"]), 1)


if __name__ == "__main__":
    unittest.main()
