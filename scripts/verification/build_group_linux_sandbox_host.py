"""Verify an out-of-process V8/WASM candidate without changing production dependencies."""
from pathlib import Path
import hashlib
import json
import shutil
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    prototype = root / "scripts/verification/group_linux_probe"
    assets = root / "build/group-linux-probe/assets"
    lock = json.loads((prototype / "sources.lock.json").read_text(encoding="utf-8"))
    for name, record in lock["outputs"].items():
        data = (assets / "linux-probe" / name).read_bytes()
        if len(data) != record["bytes"] or hashlib.sha256(data).hexdigest() != record["sha256"]:
            raise RuntimeError("Regenerate locked prototype assets before probing: " + name)
    adapter_assets = root / "build/group-linux-sandbox/adapter-assets"
    adapter_assets.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(prototype / "sandbox-adapter.js", adapter_assets / "sandbox-adapter.js")
    build_host("group-linux-sandbox", ("ui/pages/chat/GroupLinuxSandboxDeviceTest.kt",),
               extra_dependencies=("androidx.javascriptengine:javascriptengine:1.1.1",),
               extra_assets=(assets, adapter_assets), offline=False)
