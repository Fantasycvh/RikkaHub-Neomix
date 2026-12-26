"""Run the network-free, isolated C2 release host. Only uses synthetic fixtures."""
import argparse
import json
import re
import subprocess
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3] / "build/chart-c1"
PACKAGE = "app.androidrik.rikkahub.chartverification"
ACTIVITY = "app.androidrik.rikkahub.ChartHostActivity"
MODES = ("native", "disabled", "chat", "pool", "png", "pause", "crash", "timeout", "script")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--modes", nargs="+", choices=MODES, default=MODES)
    parser.add_argument("--installed", action="store_true")
    args = parser.parse_args()

    def adb(*cmd, check=True):
        return subprocess.run(["adb", "-s", args.serial, *cmd], capture_output=True, text=True,
                              errors="replace", check=check, timeout=90).stdout.strip()

    if not args.installed:
        directory = ROOT / "android/outputs/apk/release"
        metadata = json.loads((directory / "output-metadata.json").read_text(encoding="utf-8"))
        if metadata["applicationId"] != PACKAGE or metadata["variantName"] != "release":
            raise ValueError("Expected isolated release host")
        abi = adb("shell", "getprop", "ro.product.cpu.abi")
        apk, = [directory / entry["outputFile"] for entry in metadata["elements"]
                if any(f["value"] == abi for f in entry["filters"])]
        if apk.resolve().parent != directory.resolve() or not apk.is_file():
            raise ValueError("Unexpected APK path")
        print(adb("install", "-r", str(apk)), flush=True)

    failed = []
    for mode in args.modes:
        adb("shell", "am", "force-stop", PACKAGE)
        adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{ACTIVITY}", "--es", "mode", mode)
        pid = adb("shell", "pidof", PACKAGE, check=False)
        if not pid.isdigit():
            raise RuntimeError(f"{mode}: no host process")
        duration = {"pool": 12, "timeout": 6, "png": 6, "pause": 9, "crash": 5}.get(mode, 3)
        deadline = time.monotonic() + duration
        lines = {}
        while time.monotonic() < deadline:
            log = adb("logcat", "-d", "--pid", pid, "-v", "threadtime", "ChartC2:I", "*:S")
            for line in log.splitlines():
                if "ChartC2" in line:
                    lines[line] = line.split("ChartC2", 1)[1].lstrip(" :")
            time.sleep(.45)
        (ROOT / f"host-{mode}.log").write_text("\n".join(lines) + "\n", encoding="utf-8")
        events = "\n".join(lines.values())
        states = re.findall(r"active=(\d+) ready=(\d+) fallback=(\d+) last=(\w+)", events)
        ok = bool(states) and adb("shell", "pidof", PACKAGE, check=False) == pid
        if ok:
            active, ready, fallback, last = states[-1]
            ok = all(int(row[0]) <= 1 for row in states)
            if mode in ("native", "disabled"):
                ok &= all(row[:3] == ("0", "0", "0") for row in states)
            elif mode in ("timeout", "script"):
                ok &= (active, ready, fallback, last) == ("0", "0", "1", mode.upper())
            elif mode == "crash":
                ok &= "terminated=true" in events and (active, ready, fallback, last) == ("0", "1", "1", "HOST")
            else:
                ok &= active == "1" and int(ready) >= 1 and fallback == "0"
                if mode == "pool":
                    ok &= events.count("html=true") == 3 and int(ready) >= 4
                if mode == "png":
                    ok &= bool(re.search(r"png=[1-9]\d+x[1-9]\d+", events))
        print(mode, "PASS" if ok else "FAIL", list(lines.values())[-3:], flush=True)
        if not ok:
            failed.append(mode)
    if failed:
        raise RuntimeError(f"Failed checks: {failed}")


if __name__ == "__main__":
    main()
