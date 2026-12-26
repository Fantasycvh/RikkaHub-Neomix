"""Compare visible chart pixels across fresh processes in the isolated release host."""
import argparse
import json
import math
import re
import statistics
import subprocess
import time

from run_host import ACTIVITY, PACKAGE, ROOT

RESULT = re.compile(r"mode=(cold-\w+) web=(true|false) ms=(\d+) fallback=(\d+) ready=(\d+)")


def summarize(values):
    return {"n": len(values), "median": statistics.median(values),
            "p95": sorted(values)[math.ceil(len(values) * .95) - 1], "max": max(values)}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--default", required=True, choices=["native", "web"])
    parser.add_argument("--pairs", type=int, default=30)
    args = parser.parse_args()
    if args.pairs < 1:
        parser.error("Expected at least one pair")

    def adb(*cmd, check=True):
        return subprocess.run(["adb", "-s", args.serial, *cmd], capture_output=True, text=True,
                              errors="replace", check=check, timeout=30).stdout.strip()

    if int(adb("shell", "getprop", "ro.build.version.sdk")) < 29:
        raise RuntimeError("This fixture requires Android 10 or newer")
    flags = adb("shell", "dumpsys", "package", PACKAGE)
    if not flags or "DEBUGGABLE" in flags or PACKAGE not in flags:
        raise RuntimeError("Install the isolated release host with run_host.py first")

    # In the Web batch, compare FOLLOW_DEFAULT with forced native. After rollback,
    # compare FOLLOW_DEFAULT with forced Web. Neither path relies on stored app data.
    alternate = "native" if args.default == "web" else "web"
    modes = ("cold-default", "cold-" + alternate)
    out = ROOT / ("cold-" + args.default + ".json")
    results = {"native": [], "web": []}
    for pair in range(args.pairs):
        for mode in (modes if pair % 2 == 0 else modes[::-1]):
            expected = args.default if mode == "cold-default" else alternate
            adb("shell", "am", "force-stop", PACKAGE)
            if adb("shell", "pidof", PACKAGE, check=False):
                raise RuntimeError("Old process still running")
            adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{ACTIVITY}", "--es", "mode", mode)
            pid = adb("shell", "pidof", PACKAGE)
            if not pid.isdigit():
                raise RuntimeError(f"Host unavailable in {mode}")
            deadline = time.monotonic() + 12
            while time.monotonic() < deadline:
                log = adb("logcat", "-d", "--pid", pid, "-v", "raw", "ChartCold:I", "*:S")
                if "no chart" in log:
                    raise RuntimeError(f"No visible chart in {mode}")
                sample = RESULT.findall(log)
                if sample:
                    reported, web, ms, fallback, ready = sample[-1]
                    if (reported != mode or (web == "true") != (expected == "web") or
                            fallback != "0" or int(ready) != int(web == "true")):
                        raise RuntimeError(f"Unexpected backend or fallback: {sample[-1]}")
                    results[expected].append(int(ms))
                    break
                time.sleep(.1)
            else:
                raise RuntimeError(f"Missing result for {mode}")
        out.write_text(json.dumps(results, indent=2), encoding="utf-8")
        print(f"pair={pair + 1} native={results['native'][-1]} web={results['web'][-1]}", flush=True)

    summary = {name: summarize(values) for name, values in results.items()}
    delta = summary["web"]["p95"] - summary["native"]["p95"]
    print(f"{summary} p95_delta_ms={delta}")
    if args.pairs < 30:
        print("Smoke test only. At least 30 pairs are required for the cold-start gate.")
    elif delta > 300:
        raise RuntimeError("Web cold-start p95 increment exceeds 300 ms")


if __name__ == "__main__":
    main()
