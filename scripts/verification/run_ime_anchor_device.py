"""Install the guarded host and collect real-IME frames/screenshots from the device."""
import argparse
import csv
import json
from pathlib import Path
import subprocess


PACKAGE = "app.androidrik.rikkahub.nativeverification.debug"
TEST_ROOT = "app.androidrik.rikkahub.ui.pages.chat."


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    output = root / "build/ime-anchor-device"
    output.mkdir(parents=True, exist_ok=True)
    metadata = json.loads((root / "app/build/outputs/apk/debug/output-metadata.json").read_text(encoding="utf-8"))
    assert metadata["applicationId"] == PACKAGE, "Refusing non-isolated APK"
    adb = ["adb", "-s", args.serial]
    subprocess.run(adb + ["install", "-r", str(root / "app/build/outputs/apk/debug/app-arm64-v8a-debug.apk")], check=True)
    classes = ",".join(TEST_ROOT + name for name in (
        "AnchorReplyStartEffectTest", "ImeReplyAnchorTest", "ImeChatPageDeviceAcceptanceTest",
    ))
    result = subprocess.run(adb + ["shell", "am", "instrument", "-w", "-r", "-e", "class", classes,
                                   PACKAGE + "/androidx.test.runner.AndroidJUnitRunner"],
                            capture_output=True, timeout=360)
    log = result.stdout.decode("utf-8", errors="replace")
    (output / "instrumentation.log").write_text(log, encoding="utf-8")
    names = subprocess.run(adb + ["shell", "run-as", PACKAGE, "ls", "files/ime-chat-acceptance"],
                           check=True, capture_output=True, text=True).stdout.splitlines()
    summary = {}
    for name in names:
        assert Path(name).name == name and "/" not in name and "\\" not in name
        data = subprocess.run(adb + ["exec-out", "run-as", PACKAGE, "cat", "files/ime-chat-acceptance/" + name],
                              check=True, capture_output=True).stdout
        path = output / name
        path.write_bytes(data)
        if path.suffix == ".csv":
            frames = list(csv.DictReader(data.decode("utf-8").splitlines()))
            heights = [int(frame["ime_px"]) for frame in frames]
            tops = [float(frame["reply_top"]) for frame in frames[-20:] if frame["reply_top"]]
            summary[name] = {
                "frames": len(frames), "ime_max_px": max(heights, default=0),
                "ime_height_steps": sorted(set(heights)),
                "final_reply_top_range_px": max(tops) - min(tops) if tops else None,
            }
    (output / "frame-summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    print(log[-9000:])
    print(json.dumps(summary, indent=2))
    if result.returncode != 0 or "OK (13 tests)" not in log:
        raise SystemExit("Device acceptance failed; see " + str(output / "instrumentation.log"))


if __name__ == "__main__":
    main()
