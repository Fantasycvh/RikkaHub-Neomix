"""Install only the isolated preview-test APK and run its production-renderer regressions."""
import argparse
import json
from pathlib import Path
import subprocess


PACKAGE = "app.androidrik.rikkahub.nativeverification.debug"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    output = root / "build/code-preview/device"
    output.mkdir(parents=True, exist_ok=True)
    metadata = json.loads((root / "app/build/outputs/apk/debug/output-metadata.json").read_text(encoding="utf-8"))
    assert metadata["applicationId"] == PACKAGE, "Refusing non-isolated APK"
    adb = ["adb", "-s", args.serial]
    subprocess.run(adb + ["install", "-r", str(root / "app/build/outputs/apk/debug/app-arm64-v8a-debug.apk")], check=True)
    result = subprocess.run(adb + [
        "shell", "am", "instrument", "-w", "-r", "-e", "class",
        "app.androidrik.rikkahub.ui.components.richtext.CodeBlockPreviewDeviceTest",
        PACKAGE + "/androidx.test.runner.AndroidJUnitRunner",
    ], capture_output=True, timeout=180)
    log = result.stdout.decode("utf-8", errors="replace") + result.stderr.decode("utf-8", errors="replace")
    (output / "instrumentation.log").write_text(log, encoding="utf-8")
    print(log)
    if result.returncode != 0 or "OK (3 tests)" not in log:
        raise SystemExit("Device acceptance failed; see " + str(output / "instrumentation.log"))


if __name__ == "__main__":
    main()
