"""Run CardParityActivity after installing the isolated release via run_host.py."""
import argparse
import re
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
    deadline = time.monotonic() + 140
    while time.monotonic() < deadline:
        log = adb("logcat", "-d", "--pid", pid, "-v", "raw", "CardParity:I", "*:S")
        if "done" in log:
            break
        time.sleep(1)
    print(log)
    (ROOT / "parity.log").write_text(log, encoding="utf8")
    rows = re.findall(r"case=(\d+) dark=(true|false) dom=(true|false) ink=(\d+) ms=(\d+)", log)
    if "done" not in log or [(int(i), dark) for i, dark, *_ in rows] != [
            (i, dark) for i in range(10) for dark in ("false", "true")]:
        raise RuntimeError("Incomplete card matrix")
    for i, dark, dom, ink, ms in rows:
        if dom != "true" or int(ink) < 15 or int(ms) > 3000:
            raise RuntimeError(f"Check case {i}, dark={dark}")
    print("PASS 10 examples x 2 snapshot palettes")


if __name__ == "__main__":
    main()
