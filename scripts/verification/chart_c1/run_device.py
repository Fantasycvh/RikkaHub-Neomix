"""Install only the isolated C1 release fixture. Compare consecutive native and Web chart mounts."""
import argparse
import json
import math
import re
import statistics
import subprocess
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3] / "build/chart-c1"
PACKAGE = "app.androidrik.rikkahub.chartverification"
ACTIVITY = "app.androidrik.rikkahub.ChartComparisonActivity"
SAMPLE = re.compile(r"sample=(\d+) web=(true|false) type=(\w+) width=(\d+) dark=(true|false) ms=(\d+) ok=(true|false)")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--runs", type=int, default=2)
    args = parser.parse_args()

    def adb(*cmd, check=True):
        return subprocess.run(["adb", "-s", args.serial, *cmd], capture_output=True,
                              text=True, errors="replace", check=check, timeout=90).stdout.strip()

    directory = ROOT / "android/outputs/apk/release"
    metadata = json.loads((directory / "output-metadata.json").read_text(encoding="utf-8"))
    if metadata["applicationId"] != PACKAGE or metadata["variantName"] != "release":
        raise ValueError("Expected isolated release host")
    abi = adb("shell", "getprop", "ro.product.cpu.abi")
    apk, = [directory / item["outputFile"] for item in metadata["elements"]
            if any(f["value"] == abi for f in item["filters"])]
    if apk.resolve().parent != directory.resolve() or not apk.is_file():
        raise ValueError("Unexpected APK path")
    print(adb("install", "-r", str(apk)), flush=True)
    rows = []
    for run in range(args.runs):
        adb("shell", "am", "force-stop", PACKAGE)
        adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{ACTIVITY}",
            "--ez", "webFirst", str(bool(run % 2)).lower())
        pid = adb("shell", "pidof", PACKAGE, check=False)
        if not pid.isdigit():
            raise RuntimeError("Host process unavailable")
        deadline = time.monotonic() + 90
        # The device log buffer may rotate before the last frame. Merge overlapping dumps by index.
        captured = {}
        while time.monotonic() < deadline:
            log = adb("logcat", "-d", "--pid", pid, "-v", "raw", "ChartC1:I", "*:S")
            for match in SAMPLE.finditer(log):
                captured[int(match[1])] = match[0]
            ordered = "\n".join(captured[i] for i in sorted(captured))
            (ROOT / f"mount-{run}.log").write_text(ordered + "\n", encoding="utf-8")
            if "completed" in log:
                break
            if not adb("shell", "pidof", PACKAGE, check=False):
                raise RuntimeError("Host stopped before completion")
            time.sleep(1)
        samples = SAMPLE.findall(ordered)
        if [int(s[0]) for s in samples] != list(range(48)) or "completed" not in log:
            raise RuntimeError(f"Incomplete run {run}, see mount-{run}.log")
        rows.extend(samples)
        print(f"run={run} samples={len(samples)}", flush=True)

    for web in ("false", "true"):
        selected = [s for s in rows if s[1] == web]
        warm = sorted(int(s[5]) for s in selected if int(s[0]) >= 2 and s[6] == "true")
        first = [int(s[5]) for s in selected if int(s[0]) < 2]
        print(f"web={web} first={first} warm={len(warm)}", end=" ")
        if warm:
            print(f"median={statistics.median(warm)}ms p95={warm[math.ceil(.95*len(warm))-1]}ms")
        else:
            print("no successful warm samples")
    if not rows or any(s[6] != "true" for s in rows):
        raise RuntimeError("At least one mount failed, see mount logs")


if __name__ == "__main__":
    main()
