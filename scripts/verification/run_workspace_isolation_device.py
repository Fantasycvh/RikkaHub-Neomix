"""Run isolated workspace acceptance on an explicitly selected Android device.

Build first with build_workspace_isolation_host.py. This installs ONLY the dedicated
nativeverification APK, including its same-package runner. Logs/screenshots go to build/.
"""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import time
import re

PACKAGE = "app.androidrik.rikkahub.nativeverification.debug"
TEST_PREFIX = "app.androidrik.rikkahub.ui.pages.extensions.workspace."


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--phase", choices=("core", "ui", "seed", "recover", "all"), default="all")
    parser.add_argument("--output", default="build/workspace-isolation-device")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    output = root / args.output
    output.mkdir(parents=True, exist_ok=True)

    def adb(*arguments, **kwargs):
        return subprocess.run(["adb", "-s", args.serial, *arguments], check=True, **kwargs)

    metadata = json.loads((root / "app/build/outputs/apk/debug/output-metadata.json").read_text())
    assert metadata["applicationId"] == PACKAGE, "Refusing to install a non-isolated APK"
    apk = root / "app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
    adb("install", "-r", str(apk))
    runner = PACKAGE + "/androidx.test.runner.AndroidJUnitRunner"
    installed = adb("shell", "pm", "list", "instrumentation", stdout=subprocess.PIPE).stdout.decode()
    assert runner in installed, "Build the same-package workspace isolation test host first"
    report = {"package": PACKAGE, "serial": args.serial,
              "apk_sha256": hashlib.sha256(apk.read_bytes()).hexdigest(), "phases": {}}
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    phases = {
        "core": "WorkspaceIsolationDeviceTest",
        "ui": "WorkspaceIsolationCardDeviceTest",
        "seed": "WorkspaceIsolationRestartDeviceTest#seedInterruptedMergeAndLiveBackgroundProcess",
        "recover": "WorkspaceIsolationRestartDeviceTest#verifyRecoveryAfterApplicationForceStop",
    }
    for phase in (phases if args.phase == "all" else [args.phase]):
        if phase == "recover":
            adb("shell", "am", "force-stop", PACKAGE)
        print(f"Running {phase}", flush=True)
        if phase == "seed":
            adb("shell", "run-as", PACKAGE, "rm", "-f", "files/isolation-restart-tasks")
            with (output / "seed.log").open("wb") as log:
                command = ["adb", "-s", args.serial, "shell", "am", "instrument", "-w", "-r", "-e", "class",
                           TEST_PREFIX + phases[phase], runner]
                process = subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT)
                try:
                    deadline = time.monotonic() + 90
                    while time.monotonic() < deadline:
                        ready = subprocess.run(["adb", "-s", args.serial, "shell", "run-as", PACKAGE,
                                                "cat", "files/isolation-restart-tasks"], capture_output=True)
                        if ready.returncode == 0 and len(ready.stdout.decode().splitlines()) == 2:
                            break
                        assert process.poll() is None, "Seed instrumentation exited before force-stop"
                        time.sleep(0.2)
                    else:
                        raise TimeoutError("Seed fixture was not ready")
                    pid = adb("shell", "pidof", PACKAGE, stdout=subprocess.PIPE).stdout.strip()
                    assert pid, "Target process must be alive when force-stop is issued"
                    print(f"Force-stopping live verification process {pid.decode()}", flush=True)
                    adb("shell", "am", "force-stop", PACKAGE)
                    process.wait(timeout=15)
                finally:
                    if process.poll() is None:
                        adb("shell", "am", "force-stop", PACKAGE)
                        process.wait(timeout=15)
            assert "Process crashed" in (output / "seed.log").read_text(), "Expected forced instrumentation termination"
            report["phases"][phase] = {"live_process_force_stopped": True, "pid": pid.decode()}
            continue
        with (output / f"{phase}.log").open("wb") as log:
            adb("shell", "am", "instrument", "-w", "-r", "-e", "class",
                TEST_PREFIX + phases[phase], runner, stdout=log, stderr=subprocess.STDOUT, timeout=300)
        result = (output / f"{phase}.log").read_text(encoding="utf-8", errors="replace")
        assert "OK (" in result and "FAILURES" not in result and "INSTRUMENTATION_STATUS_CODE: -3" not in result, result
        report["phases"][phase] = {"passed": int(re.search(r"OK \((\d+) tests?\)", result).group(1)), "skipped": 0}
        print(result[result.rfind("Time:"):], flush=True)
    for name in ("isolation-acceptance.log", "isolation-diff.png", "isolation-merge-confirmation.png", "isolation-merged.png"):
        exists = subprocess.run(["adb", "-s", args.serial, "shell", "run-as", PACKAGE,
                                 "test", "-f", "files/" + name], capture_output=True)
        if exists.returncode:
            continue
        copied = adb("exec-out", "run-as", PACKAGE, "cat", "files/" + name, stdout=subprocess.PIPE)
        (output / name).write_bytes(copied.stdout)
    (output / "acceptance-summary.json").write_text(json.dumps(report, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
