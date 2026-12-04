"""Real production installer/runtime/group tools, with synthetic model and local image test assets."""
from pathlib import Path
import shutil
import subprocess
import sys
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    subprocess.run([sys.executable, "-B", str(root / "scripts/group_linux/build_image.py")], cwd=root, check=True)
    assets = root / "build/group-linux-integration/test-assets/linux-test"
    assets.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(root / "build/group-linux-image/alpine-3.22.8-linux-6.12.120-python-3.12.16-v1.rklinux.zip", assets / "image.rklinux.zip")
    build_host("group-linux-integration", ("ui/pages/chat/GroupLinuxIntegrationDeviceTest.kt", "ui/pages/chat/GroupSkillDeviceTest.kt"),
               extra_assets=(assets.parent,))
