"""Run the extra lifecycle/pool/IME/multi-page-PNG scenarios on the installed isolated release host.

Only uses synthetic fixtures in app.androidrik.rikkahub.chartverification; never touches user data
or the system gallery.
"""
import argparse
import re
import subprocess
import threading
import time

from run_host import ACTIVITY, PACKAGE, ROOT

SCENARIO_ACTIVITY = "app.androidrik.rikkahub.ChartScenarioActivity"
SCENARIOS = ("history", "ime", "rotate", "replay-kill", "pngmulti")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--scenarios", nargs="+", choices=SCENARIOS, default=SCENARIOS)
    args = parser.parse_args()

    def adb(*cmd, check=True, timeout=30):
        return subprocess.run(["adb", "-s", args.serial, *cmd], capture_output=True, text=True,
                              encoding="utf-8", errors="replace", check=check, timeout=timeout).stdout.strip()

    flags = adb("shell", "dumpsys", "package", PACKAGE)
    if not flags or "DEBUGGABLE" in flags or PACKAGE not in flags:
        raise RuntimeError("Install the isolated release host with run_host.py first")

    results = {}
    for scenario in args.scenarios:
        if scenario == "replay-kill":
            results[scenario] = run_replay_kill(adb)
            continue

        adb("shell", "am", "force-stop", PACKAGE)
        if adb("shell", "pidof", PACKAGE, check=False):
            raise RuntimeError(f"{scenario}: old process still running")
        adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{SCENARIO_ACTIVITY}",
            "--es", "scenario", scenario)
        pid = adb("shell", "pidof", PACKAGE)
        if not pid.isdigit():
            raise RuntimeError(f"{scenario}: no host process")

        stop_poll = threading.Event()
        system_ime = {"seen": False}

        def poll_ime():
            while not stop_poll.is_set():
                dump = adb("shell", "dumpsys", "input_method", check=False, timeout=15)
                if re.search(r"mInputShown=true", dump) or re.search(r"mIsInputViewShown=true", dump):
                    system_ime["seen"] = True
                time.sleep(0.2)

        poller = threading.Thread(target=poll_ime, daemon=True) if scenario == "ime" else None
        if poller:
            poller.start()

        deadline = time.monotonic() + 100
        collected = {}
        result = None
        while time.monotonic() < deadline:
            log = adb("logcat", "-d", "--pid", pid, "-v", "threadtime", "ChartC2:I", "*:S")
            for line in log.splitlines():
                if "ChartC2" in line:
                    collected[line] = line.split("ChartC2", 1)[1].lstrip(" :")
            for line in collected.values():
                if f"SCENARIO_RESULT scenario={scenario} " in line:
                    result = line
            if result:
                break
            if adb("shell", "pidof", PACKAGE, check=False) != pid:
                raise RuntimeError(f"{scenario}: host process died unexpectedly")
            time.sleep(0.5)

        stop_poll.set()
        if poller:
            poller.join(timeout=5)
        text = "\n".join(collected[k] for k in sorted(collected))
        (ROOT / f"scenario-{scenario}.log").write_text(text + "\n", encoding="utf-8")
        if not result:
            print(f"{scenario} FAIL timed out without SCENARIO_RESULT", flush=True)
            results[scenario] = {"pass": False, "result": "timeout", "extra": ""}
            continue

        ok = "pass=true" in result
        extra = ""
        if scenario == "ime":
            extra = f" systemImeShown={system_ime['seen']}"
            ok &= system_ime["seen"]
        if scenario == "rotate":
            stages = [s for s in ("rotate-stage=0", "rotate-stage=1", "rotate-stage=2") if s in text]
            recreations = text.count("recreating configChange=true")
            extra = f" stages={len(stages)} recreations={recreations}"
            ok &= len(stages) == 3 and recreations >= 2
        print(f"{scenario} {'PASS' if ok else 'FAIL'} {result}{extra}", flush=True)
        results[scenario] = {"pass": ok, "result": result, "extra": extra}

    if any(not item["pass"] for item in results.values()):
        raise RuntimeError(f"Failed scenarios: {[k for k, v in results.items() if not v['pass']]}")


def run_replay_kill(adb):
    package = PACKAGE
    activity = f"{package}/{SCENARIO_ACTIVITY}"

    def launch_and_wait(label):
        adb("shell", "am", "force-stop", package)
        if adb("shell", "pidof", package, check=False):
            raise RuntimeError(f"{label}: process did not exit after force-stop")
        adb("shell", "am", "start", "-W", "-n", activity, "--es", "scenario", "replay")
        pid = adb("shell", "pidof", package)
        if not pid.isdigit():
            raise RuntimeError(f"{label}: no process")
        deadline = time.monotonic() + 25
        lines = set()
        while time.monotonic() < deadline:
            log = adb("logcat", "-d", "--pid", pid, "-v", "raw", "ChartC2:I", "*:S")
            lines.update(log.splitlines())
            ready = [l for l in lines if "REPLAY_READY" in l]
            if ready:
                return pid, ready[-1], "\n".join(sorted(lines))
            time.sleep(0.3)
        raise RuntimeError(f"{label}: REPLAY_READY not observed")

    pid1, ready1, log1 = launch_and_wait("replay-before-kill")
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    time.sleep(1.0)
    adb("shell", "am", "kill", package, check=False)
    time.sleep(1.5)
    kill_method = "am_kill"
    if adb("shell", "pidof", package, check=False) == pid1:
        kill_method = "force_stop_fallback"
        adb("shell", "am", "force-stop", package)
        time.sleep(1.0)
    if adb("shell", "pidof", package, check=False):
        raise RuntimeError("Process survived background kill")

    # Relaunch explicitly and verify chart is derived again from Tool.input in a new pid.
    adb("shell", "am", "start", "-W", "-n", activity, "--es", "scenario", "replay")
    pid2 = adb("shell", "pidof", package)
    if not pid2.isdigit() or pid2 == pid1:
        raise RuntimeError("Expected a new process after kill")
    deadline = time.monotonic() + 25
    lines2 = set()
    ready2 = []
    while time.monotonic() < deadline:
        log = adb("logcat", "-d", "--pid", pid2, "-v", "raw", "ChartC2:I", "*:S")
        lines2.update(log.splitlines())
        ready2 = [l for l in lines2 if "REPLAY_READY" in l]
        if ready2:
            break
        time.sleep(0.3)
    log2 = "\n".join(sorted(lines2))
    (ROOT / "scenario-replay.log").write_text(f"[before {pid1}]\n{log1}\n[after {pid2}]\n{log2}\n", encoding="utf-8")
    ok = bool(ready2) and "fallback=0" in ready2[-1] and "cardStatesEmpty=true" in ready2[-1]
    detail = f"kill={kill_method} pid1={pid1} pid2={pid2} after='{ready2[-1] if ready2 else 'missing'}'"
    print(f"replay-kill {'PASS' if ok else 'FAIL'} {detail}", flush=True)
    return {"pass": ok, "result": detail, "extra": ""}


if __name__ == "__main__":
    main()
