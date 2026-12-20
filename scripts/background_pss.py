#!/usr/bin/env python3
"""Read RikkaHub process PSS over adb without launching, driving UI, or forcing GC."""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import time

DEFAULT_PACKAGE = "app.androidrik.rikkahub"


def find_processes(ps_output: str, package: str) -> dict[str, str]:
    result: dict[str, str] = {}
    prefix = package + ":"
    for line in ps_output.splitlines():
        fields = line.split()
        if len(fields) != 2 or not fields[0].isdigit():
            continue
        pid, name = fields
        if name == package or name.startswith(prefix):
            result[pid] = name
    return result


def parse_total_pss_kib(meminfo_output: str) -> int:
    matches = re.findall(r"TOTAL PSS:\s*([0-9][0-9,]*)\b", meminfo_output)
    if len(matches) != 1:
        raise ValueError("Missing or ambiguous TOTAL PSS")
    value = int(matches[0].replace(",", ""))
    if value <= 0:
        raise ValueError("Invalid TOTAL PSS")
    return value


def take_snapshot(shell, package: str) -> dict:
    def current() -> dict[str, str]:
        return find_processes(shell("ps", "-A", "-o", "PID,NAME"), package)

    before = current()
    if not before:
        raise ValueError(f"No matching processes for {package}")

    rows: list[dict] = []
    for pid, name in before.items():
        info = shell("dumpsys", "meminfo", "--local", pid)
        header_re = r"MEMINFO in pid " + re.escape(pid) + r" \[" + re.escape(name) + r"\]"
        if not re.search(header_re, info):
            raise ValueError(f"Unexpected process identity for PID {pid}")
        pss_kib = parse_total_pss_kib(info)
        rows.append({"pid": pid, "name": name, "pss_kib": pss_kib})

    if before != current():
        raise ValueError("Process set changed during sample")

    total_kib = sum(row["pss_kib"] for row in rows)
    return {
        "processes": rows,
        "total_pss_kib": total_kib,
        "total_pss_mib": round(total_kib / 1024.0, 2),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", default=None)
    parser.add_argument("--package", default=DEFAULT_PACKAGE)
    parser.add_argument("--scenario", required=True)
    parser.add_argument("--at", nargs="+", type=int, default=[0, 3, 10, 30, 130])
    args = parser.parse_args(argv)

    if args.at != sorted(set(args.at)) or args.at[0] < 0:
        parser.error("--at requires strictly increasing non-negative seconds")

    adb = ["adb"] + (["-s", args.serial] if args.serial else [])

    def shell(*cmd: str) -> str:
        return subprocess.check_output(adb + ["shell", *cmd], text=True, timeout=8)

    start = time.monotonic()
    incomplete = False
    for offset in args.at:
        time.sleep(max(0.0, start + offset - time.monotonic()))
        started_s = round(time.monotonic() - start, 3)
        row: dict = {
            "scenario": args.scenario,
            "target_s": offset,
            "started_s": started_s,
        }
        try:
            row.update(take_snapshot(shell, args.package))
        except (OSError, ValueError, subprocess.SubprocessError) as exc:
            incomplete = True
            row["error"] = str(exc)
        row["ended_s"] = round(time.monotonic() - start, 3)
        print(json.dumps(row, ensure_ascii=False), flush=True)
    return int(incomplete)


if __name__ == "__main__":
    raise SystemExit(main())
