#!/usr/bin/env python3
"""Non-intrusive adb gfxinfo/framestats & PSS probe for RikkaHub (adapted from BiliPai 401df43a4)."""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import time
from pathlib import Path

DEFAULT_PACKAGE = "app.androidrik.rikkahub"


def run_adb(device: str, *args: str, check: bool = True) -> str:
    cmd = ["adb", "-s", device, *args]
    res = subprocess.run(cmd, capture_output=True, text=True)
    if check and res.returncode != 0:
        raise RuntimeError(f"adb command failed ({' '.join(cmd)}): {res.stderr.strip()}")
    return res.stdout


def pick_device(explicit: str | None) -> str:
    if explicit:
        return explicit
    out = subprocess.check_output(["adb", "devices"], text=True)
    devices = [
        parts[0]
        for line in out.splitlines()[1:]
        for parts in [line.strip().split()]
        if len(parts) >= 2 and parts[1] == "device"
    ]
    if not devices:
        raise RuntimeError("No online adb device found.")
    for dev in devices:
        if not dev.startswith("emulator-"):
            return dev
    return devices[0]


def get_pss_mb(meminfo_text: str) -> float | None:
    match = re.search(r"TOTAL PSS:\s*([0-9][0-9,]*)", meminfo_text)
    if not match:
        return None
    return round(int(match.group(1).replace(",", "")) / 1024.0, 2)


def percentile(values: list[float], p: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    pos = (len(ordered) - 1) * p / 100.0
    lo = int(pos)
    hi = min(lo + 1, len(ordered) - 1)
    return ordered[lo] + (ordered[hi] - ordered[lo]) * (pos - lo)


def parse_gfx_summary(text: str) -> dict[str, str]:
    patterns = {
        "total_frames": r"Total frames rendered:\s*(\d+)",
        "janky_new": r"Janky frames:\s*([^\r\n]+)",
        "janky_legacy": r"Janky frames \(legacy\):\s*([^\r\n]+)",
        "p50": r"50th percentile:\s*(\d+ms)",
        "p90": r"90th percentile:\s*(\d+ms)",
        "p95": r"95th percentile:\s*(\d+ms)",
        "p99": r"99th percentile:\s*(\d+ms)",
        "slow_ui": r"Number Slow UI thread:\s*(\d+)",
        "slow_draw": r"Number Slow issue draw commands:\s*(\d+)",
        "slow_bitmap": r"Number Slow bitmap uploads:\s*(\d+)",
        "missed_vsync": r"Number Missed Vsync:\s*(\d+)",
        "deadline_missed": r"Number Frame deadline missed:\s*(\d+)",
        "gpu_p50": r"50th gpu percentile:\s*(\d+ms)",
        "gpu_p90": r"90th gpu percentile:\s*(\d+ms)",
        "gpu_p95": r"95th gpu percentile:\s*(\d+ms)",
        "gpu_p99": r"99th gpu percentile:\s*(\d+ms)",
    }
    summary: dict[str, str] = {}
    for key, pattern in patterns.items():
        matches = re.findall(pattern, text)
        if matches:
            summary[key] = matches[-1].strip()
    return summary


def parse_profiledata(text: str) -> dict[str, dict[str, float] | int] | None:
    blocks = text.split("---PROFILEDATA---")
    header: list[str] = []
    rows: list[list[str]] = []
    for block in blocks[1:]:
        lines = [line.strip() for line in block.splitlines() if line.strip()]
        if not lines or not lines[0].startswith("Flags,"):
            continue
        cur_header = [col for col in lines[0].split(",") if col]
        cur_rows = []
        for line in lines[1:]:
            parts = line.split(",")
            if len(parts) >= len(cur_header) and parts[0].isdigit():
                cur_rows.append(parts)
            elif not parts[0].isdigit():
                break
        if cur_rows:
            header = cur_header
            rows = cur_rows

    if not rows:
        return None

    idx = {name: i for i, name in enumerate(header)}
    required = [
        "IntendedVsync",
        "AnimationStart",
        "SyncStart",
        "IssueDrawCommandsStart",
        "SwapBuffers",
        "FrameCompleted",
        "GpuCompleted",
    ]
    if any(col not in idx for col in required):
        return None

    ui_ms: list[float] = []
    rt_ms: list[float] = []
    gpu_ms: list[float] = []
    total_ms: list[float] = []
    for row in rows:
        try:
            intended = int(row[idx["IntendedVsync"]])
            anim_start = int(row[idx["AnimationStart"]])
            sync_start = int(row[idx["SyncStart"]])
            draw_start = int(row[idx["IssueDrawCommandsStart"]])
            swap_buffers = int(row[idx["SwapBuffers"]])
            frame_done = int(row[idx["FrameCompleted"]])
            gpu_done = int(row[idx["GpuCompleted"]])
        except (ValueError, IndexError):
            continue
        if frame_done <= intended or intended <= 0:
            continue
        # Convert nanoseconds to milliseconds; guard against invalid sentinel stamps.
        if sync_start >= anim_start > 0:
            ui_ms.append((sync_start - anim_start) / 1_000_000.0)
        if swap_buffers >= draw_start > 0:
            rt_ms.append((swap_buffers - draw_start) / 1_000_000.0)
        if gpu_done >= draw_start > 0:
            gpu_ms.append((gpu_done - draw_start) / 1_000_000.0)
        total_ms.append((frame_done - intended) / 1_000_000.0)

    if not total_ms:
        return None

    def stats(values: list[float]) -> dict[str, float]:
        return {
            "p50": round(percentile(values, 50), 2),
            "p90": round(percentile(values, 90), 2),
            "p95": round(percentile(values, 95), 2),
            "p99": round(percentile(values, 99), 2),
        }

    return {
        "frames": len(total_ms),
        "ui_ms": stats(ui_ms),
        "rt_ms": stats(rt_ms),
        "gpu_ms": stats(gpu_ms),
        "total_ms": stats(total_ms),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", default=None)
    parser.add_argument("--pkg", default=DEFAULT_PACKAGE)
    parser.add_argument("--duration", type=float, default=None, help="Timed capture seconds (non-interactive).")
    parser.add_argument("--no-reset", action="store_true", help="Do not reset gfxinfo before sampling.")
    parser.add_argument("--save-raw", default=None, help="Optional path to save raw gfxinfo output.")
    args = parser.parse_args(argv)

    serial = pick_device(args.serial)
    if not args.no_reset:
        run_adb(serial, "shell", "dumpsys", "gfxinfo", args.pkg, "reset", check=False)

    if args.duration is not None:
        time.sleep(max(0.0, args.duration))
    else:
        input("Interact with the app now, then press Enter to collect gfxinfo/PSS...")

    gfx_text = run_adb(serial, "shell", "dumpsys", "gfxinfo", args.pkg, "framestats")
    if args.save_raw:
        Path(args.save_raw).write_text(gfx_text, encoding="utf-8")

    pid = run_adb(serial, "shell", "pidof", args.pkg, check=False).strip().split()
    pss_mb = None
    if pid:
        meminfo = run_adb(serial, "shell", "dumpsys", "meminfo", "--local", pid[0], check=False)
        pss_mb = get_pss_mb(meminfo)

    result = {
        "serial": serial,
        "package": args.pkg,
        "pss_mib": pss_mb,
        "gfx_summary": parse_gfx_summary(gfx_text),
        "profiledata": parse_profiledata(gfx_text),
    }
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
