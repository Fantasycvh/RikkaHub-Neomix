#!/usr/bin/env python3
"""Unit tests for scripts/background_pss.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import background_pss as bp  # noqa: E402


class BackgroundPssTest(unittest.TestCase):
    def test_find_processes_matches_exact_and_subprocesses_only(self) -> None:
        ps = "\n".join(
            [
                "PID NAME",
                "101 app.androidrik.rikkahub",
                "102 app.androidrik.rikkahub:sandbox",
                "103 app.androidrik.rikkahub.debug",
                "104 com.other.app",
            ]
        )
        self.assertEqual(
            {"101": "app.androidrik.rikkahub", "102": "app.androidrik.rikkahub:sandbox"},
            bp.find_processes(ps, "app.androidrik.rikkahub"),
        )

    def test_parse_total_pss_kib_validates_strictly(self) -> None:
        self.assertEqual(123456, bp.parse_total_pss_kib("   TOTAL PSS:   123,456   TOTAL RSS: 200,000"))
        with self.assertRaises(ValueError):
            bp.parse_total_pss_kib("no pss line")
        with self.assertRaises(ValueError):
            bp.parse_total_pss_kib("TOTAL PSS: 100\nTOTAL PSS: 200")
        with self.assertRaises(ValueError):
            bp.parse_total_pss_kib("TOTAL PSS: 0")

    def test_take_snapshot_sums_multiple_processes(self) -> None:
        ps = "PID NAME\n10 app.androidrik.rikkahub\n20 app.androidrik.rikkahub:tex\n"
        mem = {
            "10": "MEMINFO in pid 10 [app.androidrik.rikkahub]\n TOTAL PSS: 102,400\n",
            "20": "MEMINFO in pid 20 [app.androidrik.rikkahub:tex]\n TOTAL PSS: 20,480\n",
        }

        def shell(*cmd: str) -> str:
            if cmd[0] == "ps":
                return ps
            return mem[cmd[3]]

        snap = bp.take_snapshot(shell, "app.androidrik.rikkahub")
        self.assertEqual(122880, snap["total_pss_kib"])
        self.assertEqual(120.0, snap["total_pss_mib"])
        self.assertEqual(2, len(snap["processes"]))

    def test_take_snapshot_rejects_identity_mismatch_and_drift(self) -> None:
        def mismatch_shell(*cmd: str) -> str:
            if cmd[0] == "ps":
                return "10 app.androidrik.rikkahub\n"
            return "MEMINFO in pid 10 [wrong.process]\n TOTAL PSS: 10,000\n"

        with self.assertRaisesRegex(ValueError, "Unexpected process identity"):
            bp.take_snapshot(mismatch_shell, "app.androidrik.rikkahub")

        calls = 0

        def drift_shell(*cmd: str) -> str:
            nonlocal calls
            if cmd[0] == "ps":
                calls += 1
                return "10 app.androidrik.rikkahub\n" if calls == 1 else "10 app.androidrik.rikkahub\n20 app.androidrik.rikkahub:x\n"
            return "MEMINFO in pid 10 [app.androidrik.rikkahub]\n TOTAL PSS: 10,000\n"

        with self.assertRaisesRegex(ValueError, "Process set changed"):
            bp.take_snapshot(drift_shell, "app.androidrik.rikkahub")


if __name__ == "__main__":
    unittest.main()
