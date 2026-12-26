"""Compare the same synthetic chat list in both modes after installing with run_host.py."""
import argparse
import json
import re
import subprocess
import time
from run_host import ACTIVITY, PACKAGE, ROOT


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    args = parser.parse_args()

    def adb(*cmd):
        return subprocess.run(["adb", "-s", args.serial, *cmd], text=True, capture_output=True,
                              errors="replace", check=True, timeout=30).stdout

    for mode in ("scroll-native", "scroll-web"):
        adb("shell", "am", "force-stop", PACKAGE)
        adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{ACTIVITY}", "--es", "mode", mode)
        pid = adb("shell", "pidof", PACKAGE).strip()
        if not pid.isdigit():
            raise RuntimeError("Expected isolated host")
        time.sleep(1)
        adb("shell", "dumpsys", "gfxinfo", PACKAGE, "reset")
        end = time.monotonic() + 90
        samples = []
        combined = []
        renderers = []
        state = []
        while time.monotonic() < end:
            mem = adb("shell", "dumpsys", "meminfo", pid)
            pss = re.search(r"TOTAL PSS:\s+(\d+)", mem)
            if not pss:
                raise RuntimeError("Host memory unavailable")
            samples.append(int(pss[1]))
            services = adb("shell", "dumpsys", "activity", "services", PACKAGE)
            children = set(re.findall(r"app=ProcessRecord\{\S+ (\d+):[^\s]*:sandboxed_process", services))
            renderers.append(len(children))
            total_pss = samples[-1]
            for child in children:
                child_mem = adb("shell", "dumpsys", "meminfo", child)
                child_pss = re.search(r"TOTAL PSS:\s+(\d+)", child_mem)
                if child_pss:
                    total_pss += int(child_pss[1])
            combined.append(total_pss)
            log = adb("logcat", "-d", "--pid", pid, "-v", "raw", "ChartC2:I", "*:S")
            state = re.findall(r"active=(\d+) ready=(\d+) fallback=(\d+)", log) or state
            if "scroll-complete" in log:
                break
            time.sleep(1)
        else:
            raise RuntimeError("Scroll fixture incomplete")
        gfx = adb("shell", "dumpsys", "gfxinfo", PACKAGE)
        (ROOT / f"{mode}-gfx.txt").write_text(gfx, encoding="utf-8")
        total = int(re.search(r"Total frames rendered:\s+(\d+)", gfx)[1])
        jank = int(re.search(r"Janky frames:\s+(\d+)", gfx)[1])
        if not state or int(state[-1][2]) or (mode == "scroll-web" and not int(state[-1][1])):
            raise RuntimeError("Unexpected C2 state")
        result = dict(mode=mode, rounds=20, total=total, jank=jank, pct=round(100*jank/total, 2),
                      host_peak_pss_kib=max(samples), combined_peak_pss_kib=max(combined),
                      renderers=max(renderers), samples=len(samples), ready=int(state[-1][1]))
        print(result, flush=True)
        (ROOT / f"{mode}.json").write_text(json.dumps(result, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
