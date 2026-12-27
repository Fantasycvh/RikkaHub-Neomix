"""Run CardParityActivity after installing the isolated release via run_host.py."""
import argparse
import math
import re
import statistics
import subprocess
import time

from run_host import PACKAGE, ROOT


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    args = parser.parse_args()

    def adb(*cmd):
        return subprocess.run(["adb", "-s", args.serial, *cmd], check=True, timeout=40,
                              capture_output=True, text=True, errors="replace").stdout.strip()

    package = adb("shell", "dumpsys", "package", PACKAGE)
    if PACKAGE not in package or "DEBUGGABLE" in package or "android.permission.INTERNET" in package:
        raise RuntimeError("Expected network-free isolated Release")
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/app.androidrik.rikkahub.CardParityActivity")
    pid = adb("shell", "pidof", PACKAGE)
    if not pid.isdigit():
        raise RuntimeError("No isolated host")
    deadline = time.monotonic() + 200
    log = ""
    while time.monotonic() < deadline:
        log = adb("logcat", "-d", "--pid", pid, "-v", "raw", "CardParity:I", "*:S")
        if "done" in log:
            break
        time.sleep(1)
    full_log = adb("logcat", "-d", "--pid", pid, "-v", "brief")
    print(log)
    (ROOT / "parity.log").write_text(log + "\n", encoding="utf8")
    (ROOT / "parity-full.log").write_text(full_log + "\n", encoding="utf8")
    rows = re.findall(r"case=(\d+) dark=(true|false) dom=(true|false) ink=(\d+) ms=(\d+)", log)
    if "done" not in log or [(int(i), dark) for i, dark, *_ in rows] != [
            (i, dark) for i in range(16) for dark in ("false", "true")]:
        raise RuntimeError("Incomplete card matrix")
    for i, dark, dom, ink, ms in rows:
        if dom != "true" or int(ink) < 15 or int(ms) > 3000:
            raise RuntimeError(f"Check case {i}, dark={dark}")
    if "lifecycle sameMode=true remount=true" not in log:
        raise RuntimeError("Missing or failed lifecycle same-mode/remount check")
    js_errors = [
        line for line in full_log.splitlines()
        if "aw_browser_terminator.cc" not in line
        and ("chromium" in line.lower() or "console" in line.lower())
        and any(tok in line for tok in ("Uncaught", "CONSOLE", "ERR_", "Failed to load", "SyntaxError", "TypeError", "ReferenceError"))
    ]
    if js_errors:
        raise RuntimeError(f"Unexpected WebView errors: {js_errors}")
    timings = sorted(int(ms) for *_, ms in rows)
    p95 = timings[math.ceil(len(timings) * 0.95) - 1]
    print(f"PASS 16 examples x 2 snapshot palettes (median={statistics.median(timings)}ms p95={p95}ms min={timings[0]}ms max={timings[-1]}ms)")


if __name__ == "__main__":
    main()
