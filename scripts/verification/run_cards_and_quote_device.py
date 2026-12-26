"""Install only the isolated verification APK and run Package 1 + Package 2 device tests."""
import argparse
import json
from pathlib import Path
import subprocess


PACKAGE = "app.androidrik.rikkahub.nativeverification.debug"
TESTS = (
    ("app.androidrik.rikkahub.ui.components.richtext.CodeBlockPreviewDeviceTest", "OK (3 tests)"),
    ("app.androidrik.rikkahub.ui.components.richtext.SelectionQuoteDeviceTest", "OK (2 tests)"),
    ("app.androidrik.rikkahub.ui.components.cards.ChatCardDeviceTest", "OK (4 tests)"),
)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    output = root / "build/cards-and-quote/device"
    output.mkdir(parents=True, exist_ok=True)
    metadata = json.loads((root / "app/build/outputs/apk/debug/output-metadata.json").read_text(encoding="utf-8"))
    assert metadata["applicationId"] == PACKAGE, f"Refusing non-isolated APK: {metadata.get('applicationId')}"
    apk = root / "app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
    assert apk.is_file(), f"Missing isolated APK: {apk}"
    adb = ["adb", "-s", args.serial]
    subprocess.run(adb + ["install", "-r", str(apk)], check=True)

    all_logs = []
    for cls, expected_ok in TESTS:
        print(f"=== Running {cls} ===")
        result = subprocess.run(
            adb
            + [
                "shell",
                "am",
                "instrument",
                "-w",
                "-r",
                "-e",
                "class",
                cls,
                PACKAGE + "/androidx.test.runner.AndroidJUnitRunner",
            ],
            capture_output=True,
            timeout=240,
        )
        log = result.stdout.decode("utf-8", errors="replace") + result.stderr.decode("utf-8", errors="replace")
        all_logs.append(f"=== {cls} ===\n{log}")
        (output / f"{cls.rsplit('.', 1)[-1]}.log").write_text(log, encoding="utf-8")
        print(log)
        if result.returncode != 0 or expected_ok not in log:
            (output / "instrumentation.log").write_text("\n\n".join(all_logs), encoding="utf-8")
            raise SystemExit(f"Device verification failed for {cls}; see {output / 'instrumentation.log'}")

    (output / "instrumentation.log").write_text("\n\n".join(all_logs), encoding="utf-8")
    print("ALL ISOLATED DEVICE SUITES PASSED")


if __name__ == "__main__":
    main()
