"""Run extended boundary device-acceptance suites on the dedicated isolated acceptance APK."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import time

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "app.androidrik.rikkahub.languageverification.debug"
OUTPUT = ROOT / "build/language-pack-acceptance"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--skip-install", action="store_true")
    parser.add_argument("--reset-profile", action="store_true")
    parser.add_argument("--only", choices=["all", "safemode", "xml", "matrix", "backup-oauth", "review-fixes"], default="all")
    args = parser.parse_args()
    OUTPUT.mkdir(parents=True, exist_ok=True)

    def adb(*parts, **kwargs):
        return subprocess.run(["adb", "-s", args.serial, *parts], check=True, **kwargs)

    def package_path(pkg):
        return adb("shell", "pm", "path", pkg, capture_output=True).stdout.decode().strip()

    before = {p: package_path(p) for p in ["app.androidrik.rikkahub", "app.androidrik.rikkahub.debug"]}
    metadata = json.loads((ROOT / "app/build/outputs/apk/debug/output-metadata.json").read_text(encoding="utf-8"))
    if not args.skip_install:
        assert metadata["applicationId"] == PACKAGE, "Refusing to install a non-isolated APK"
        element = next(
            e for e in metadata["elements"]
            if any(f.get("identifier", f.get("value")) == "arm64-v8a" for f in e["filters"])
        )
        apk = ROOT / "app/build/outputs/apk/debug" / element["outputFile"]
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        adb("install", "-r", str(apk))
        installed_path = package_path(PACKAGE).removeprefix("package:")
        installed_digest = adb("shell", "sha256sum", installed_path, capture_output=True).stdout.decode().split()[0]
        assert installed_digest == digest, "Installed APK differs from the built acceptance APK"
        (OUTPUT / "extended-installation.json").write_text(
            json.dumps({
                "serial": args.serial,
                "package": PACKAGE,
                "apk": str(apk),
                "sha256": digest,
                "installedSha256": installed_digest,
                "normalPackagePathsBefore": before,
            }, indent=2),
            encoding="utf-8",
        )

    if args.reset_profile:
        adb("shell", "pm", "clear", PACKAGE)

    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "appops", "set", PACKAGE, "SYSTEM_ALERT_WINDOW", "allow")

    def run_test(class_and_method: str, log_name: str, timeout: int = 240):
        adb("shell", "am", "force-stop", PACKAGE)
        time.sleep(0.8)
        log_path = OUTPUT / f"{log_name}.log"
        print(f"==> Running {class_and_method} ...", flush=True)
        with log_path.open("wb") as log:
            adb(
                "shell", "am", "instrument", "-w", "-r",
                "-e", "class", class_and_method,
                "-e", "disableAnalytics", "true",
                f"{PACKAGE}/androidx.test.runner.AndroidJUnitRunner",
                stdout=log, stderr=subprocess.STDOUT, timeout=timeout,
            )
        text = log_path.read_text(encoding="utf-8", errors="replace")
        print(text[-2500:], flush=True)
        if "FAILURES!!!" in text or "Process crashed" in text or "OK (1 test)" not in text:
            raise AssertionError(f"Instrumentation failed for {class_and_method}; see {log_path}")

    base_ext = "app.androidrik.rikkahub.data.i18n.LanguagePackExtendedAcceptanceTest"
    base_safe = "app.androidrik.rikkahub.data.i18n.LanguagePackSafeModeAcceptanceTest"

    if args.only in ("all", "safemode"):
        run_test(f"{base_safe}#seedSafeModeBadPack", "ext-safemode-seed", 120)
        run_test(f"{base_safe}#verifySafeModeEscape", "ext-safemode-escape", 150)
        run_test(f"{base_safe}#verifyPostSafeModeColdStart", "ext-safemode-cold", 120)

    if args.only in ("all", "xml"):
        run_test(f"{base_ext}#xmlAndExportUiFlow", "ext-xml-export", 240)

    if args.only in ("all", "matrix"):
        run_test(f"{base_ext}#configMatrix", "ext-config-matrix", 240)

    if args.only in ("all", "review-fixes"):
        run_test(f"{base_ext}#reviewFixesRegression", "review-fixes", 150)

    if args.only in ("all", "backup-oauth"):
        run_test(f"{base_ext}#backupRestoreAndOAuthFlow", "ext-backup-oauth", 240)
        run_test(f"{base_ext}#verifyBackupColdStart", "ext-backup-cold", 150)

    # Pull all generated JSON & PNG evidence
    listing = adb("shell", "run-as", PACKAGE, "ls", "files/language-pack-acceptance", capture_output=True).stdout.decode().splitlines()
    for name in listing:
        if not name or "/" in name or "\\" in name:
            continue
        data = adb("exec-out", "run-as", PACKAGE, "cat", f"files/language-pack-acceptance/{name}", capture_output=True).stdout
        (OUTPUT / name).write_bytes(data)

    after = {p: package_path(p) for p in before}
    assert before == after, "Normal installed package changed during acceptance"
    adb("shell", "am", "force-stop", PACKAGE)
    print("ALL EXTENDED DEVICE SUITES PASSED!")


if __name__ == "__main__":
    main()
