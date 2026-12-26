"""Install only the isolated debug host and run full-ChatPage chart acceptance tests."""
import argparse
import json
from pathlib import Path
import subprocess


PACKAGE = "app.androidrik.rikkahub.nativeverification.debug"
CLS = "app.androidrik.rikkahub.ui.pages.chat.ChartFullChatPageDeviceTest"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--methods", nargs="+", default=None)
    parser.add_argument("--timeout", type=int, default=600)
    args = parser.parse_args()

    root = Path(__file__).resolve().parents[3]
    output = root / "build/chart-full-chatpage/device"
    output.mkdir(parents=True, exist_ok=True)
    metadata_path = root / "app/build/outputs/apk/debug/output-metadata.json"
    metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
    assert metadata["applicationId"] == PACKAGE, f"Refusing non-isolated APK: {metadata.get('applicationId')}"
    directory = metadata_path.parent
    abi = subprocess.run(["adb", "-s", args.serial, "shell", "getprop", "ro.product.cpu.abi"],
                         capture_output=True, text=True, check=True).stdout.strip()
    apks = [e["outputFile"] for e in metadata["elements"] if any(f["value"] == abi for f in e["filters"])]
    assert len(apks) == 1, f"Expected one ABI apk for {abi}, got {apks}"
    apk = directory / apks[0]
    assert apk.resolve().parent == directory.resolve() and apk.is_file(), f"Unexpected APK: {apk}"

    adb = ["adb", "-s", args.serial]
    subprocess.run(adb + ["install", "-r", str(apk)], check=True)
    subprocess.run(adb + ["shell", "input", "keyevent", "KEYCODE_HOME"], check=False)

    targets = [CLS] if not args.methods else [f"{CLS}#{m}" for m in args.methods]
    all_logs = []
    failed = False
    for target in targets:
        cmd = adb + ["shell", "am", "instrument", "-w", "-r", "-e", "class", target,
                     f"{PACKAGE}/androidx.test.runner.AndroidJUnitRunner"]
        result = subprocess.run(cmd, capture_output=True, timeout=args.timeout)
        log = result.stdout.decode("utf-8", errors="replace") + result.stderr.decode("utf-8", errors="replace")
        all_logs.append(f"=== {target} ===\n{log}")
        print(log, flush=True)
        ok = result.returncode == 0 and "FAILURES!!!" not in log and "OK (" in log
        if not ok:
            failed = True
    (output / "ChartFullChatPageDeviceTest.log").write_text("\n".join(all_logs), encoding="utf-8")
    if failed:
        raise SystemExit(f"Full ChatPage verification failed; see {output}")


if __name__ == "__main__":
    main()
