"""Install and run the dedicated language-pack acceptance APK without touching normal profiles."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "app.androidrik.rikkahub.languageverification.debug"
OUTPUT = ROOT / "build/language-pack-acceptance"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--skip-install", action="store_true")
    parser.add_argument("--reset-profile", action="store_true", help="Clear only the dedicated synthetic acceptance profile")
    args = parser.parse_args()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    required_evidence = {"results.json", "cold-start.json", "cold-seed.json", "completed"}
    for name in required_evidence:
        (OUTPUT / name).unlink(missing_ok=True)

    def adb(*parts, **kwargs):
        return subprocess.run(["adb", "-s", args.serial, *parts], check=True, **kwargs)

    def package_path(package):
        return adb("shell", "pm", "path", package, capture_output=True).stdout.decode().strip()

    before = {p: package_path(p) for p in ["app.androidrik.rikkahub", "app.androidrik.rikkahub.debug"]}
    metadata = json.loads((ROOT / "app/build/outputs/apk/debug/output-metadata.json").read_text())
    if not args.skip_install:
        assert metadata["applicationId"] == PACKAGE, "Refusing to install a non-isolated APK"
        element = next(e for e in metadata["elements"] if any(f.get("identifier", f.get("value")) == "arm64-v8a" for f in e["filters"]))
        apk = ROOT / "app/build/outputs/apk/debug" / element["outputFile"]
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        adb("install", "-r", str(apk))
        installed_path = package_path(PACKAGE).removeprefix("package:")
        installed_digest = adb("shell", "sha256sum", installed_path, capture_output=True).stdout.decode().split()[0]
        assert installed_digest == digest, "Installed APK differs from the built acceptance APK"
        (OUTPUT / "installation.json").write_text(json.dumps({"serial": args.serial, "package": PACKAGE,
            "apk": str(apk), "sha256": digest, "installedSha256": installed_digest, "normalPackagePathsBefore": before}, indent=2))
    if args.reset_profile:
        adb("shell", "pm", "clear", PACKAGE)
    adb("shell", "run-as", PACKAGE, "rm", "-f", "files/language-pack-acceptance/results.json",
        "files/language-pack-acceptance/cold-start.json", "files/language-pack-acceptance/cold-seed.json",
        "files/language-pack-acceptance/completed")
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "appops", "set", PACKAGE, "SYSTEM_ALERT_WINDOW", "allow")
    with (OUTPUT / "instrumentation.log").open("wb") as log:
        adb("shell", "am", "instrument", "-w", "-r", "-e", "class",
            "app.androidrik.rikkahub.data.i18n.LanguagePackDeviceAcceptanceTest#realDeviceMatrix", "-e", "disableAnalytics", "true",
            PACKAGE + "/androidx.test.runner.AndroidJUnitRunner", stdout=log, stderr=subprocess.STDOUT, timeout=420)
    for method in ["seedColdStart", "verifyColdStart"]:
        adb("shell", "am", "force-stop", PACKAGE)
        with (OUTPUT / (method + ".log")).open("wb") as log:
            adb("shell", "am", "instrument", "-w", "-r", "-e", "class",
                "app.androidrik.rikkahub.data.i18n.LanguagePackDeviceAcceptanceTest#" + method, "-e", "disableAnalytics", "true",
                PACKAGE + "/androidx.test.runner.AndroidJUnitRunner", stdout=log, stderr=subprocess.STDOUT, timeout=100)
    listing = adb("shell", "run-as", PACKAGE, "ls", "files/language-pack-acceptance", capture_output=True).stdout.decode().splitlines()
    for name in listing:
        if "/" in name or "\\" in name:
            continue
        data = adb("exec-out", "run-as", PACKAGE, "cat", "files/language-pack-acceptance/" + name, capture_output=True).stdout
        (OUTPUT / name).write_bytes(data)
    after = {p: package_path(p) for p in before}
    (OUTPUT / "normal-profiles.json").write_text(json.dumps({"before": before, "after": after, "unchanged": before == after}, indent=2))
    assert required_evidence.issubset(listing), "This run did not produce all evidence; inspect instrumentation logs"
    print((OUTPUT / "instrumentation.log").read_text(encoding="utf-8", errors="replace")[-9000:])
    if (OUTPUT / "results.json").exists():
        results = json.loads((OUTPUT / "results.json").read_text(encoding="utf-8"))
        print(json.dumps(results, ensure_ascii=False, indent=2))
        cold = json.loads((OUTPUT / "cold-start.json").read_text(encoding="utf-8"))
        print("Cold start:", json.dumps(cold, ensure_ascii=False))
    assert before == after, "Normal installed package changed during acceptance"
    assert all(result["pass"] for result in results) and cold["pass"], "Acceptance failed; inspect saved evidence"


if __name__ == "__main__":
    main()
