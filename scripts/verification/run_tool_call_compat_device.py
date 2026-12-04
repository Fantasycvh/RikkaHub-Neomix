from pathlib import Path
import argparse
import hashlib
import io
import json
import subprocess
import tarfile

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = 'app.androidrik.rikkahub.toolcompatverification.debug'


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--serial', required=True)
    args = parser.parse_args()
    out = ROOT / 'build/tool-call-compat/device'
    out.mkdir(parents=True, exist_ok=True)
    metadata = json.loads((ROOT / 'app/build/outputs/apk/debug/output-metadata.json').read_text(encoding='utf-8'))
    assert metadata['applicationId'] == PACKAGE, 'Refusing a non-isolated APK'
    apk = ROOT / 'app/build/outputs/apk/debug/app-arm64-v8a-debug.apk'
    adb = ['adb', '-s', args.serial]
    before = subprocess.check_output(adb + ['shell', 'pm', 'list', 'packages', 'app.androidrik.rikkahub']).decode()
    subprocess.run(adb + ['install', '-r', str(apk)], check=True)
    local_hash = hashlib.sha256(apk.read_bytes()).hexdigest()
    installed_path = subprocess.check_output(adb + ['shell', 'pm', 'path', PACKAGE]).decode().splitlines()[0].removeprefix('package:').strip()
    installed_hash = subprocess.check_output(adb + ['shell', 'sha256sum', installed_path]).decode().split()[0]
    assert installed_hash == local_hash, 'Installed APK differs from build output'
    result = subprocess.run(adb + ['shell', 'am', 'instrument', '-w', '-r', '-e', 'class',
        'app.androidrik.rikkahub.data.ai.ToolCallCompatDeviceTest', PACKAGE + '/androidx.test.runner.AndroidJUnitRunner'],
        capture_output=True, timeout=300)
    log = (result.stdout + result.stderr).decode('utf-8', errors='replace')
    (out / 'instrumentation.log').write_text(log, encoding='utf-8')
    print(log[-8000:])
    archive = subprocess.run(adb + ['exec-out', 'run-as', PACKAGE, 'tar', '-C', 'files', '-cf', '-',
        'tool-call-compat-acceptance'], capture_output=True)
    if archive.returncode == 0:
        with tarfile.open(fileobj=io.BytesIO(archive.stdout)) as tar:
            tar.extractall(out, filter='data')
    passed = result.returncode == 0 and 'OK (4 tests)' in log
    summary = {'serial': args.serial, 'package': PACKAGE, 'passed': passed,
        'apkSha256': local_hash, 'installedSha256': installed_hash,
        'existingPackagesBefore': before.strip().splitlines(),
        'model': subprocess.check_output(adb+['shell','getprop','ro.product.model']).decode().strip(),
        'android': subprocess.check_output(adb+['shell','getprop','ro.build.version.release']).decode().strip(),
        'sdk': subprocess.check_output(adb+['shell','getprop','ro.build.version.sdk']).decode().strip(),
        'scope': 'Production GenerationHandler and ChatMessage/SubagentApprovalDialog; deterministic provider/tools; app-private real file I/O; no external LLM or MCP calls'}
    (out / 'summary.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding='utf-8')
    if not passed:
        raise SystemExit('Device acceptance failed; see '+str(out / 'instrumentation.log'))


if __name__ == '__main__':
    main()
