"""Build a pinned, flat offline image package. No binaries are committed or published."""
from pathlib import Path, PurePosixPath
import argparse
import gzip
import hashlib
import io
import json
import shutil
import stat
import tarfile
import urllib.request
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
BASE = ROOT / "build/group-linux-image"
LOCK = json.loads((HERE / "sources.lock.json").read_text(encoding="utf-8"))


def own_source(path):
    # Git may check Python files out as CRLF on Windows. Image identity uses canonical UTF-8/LF.
    return path.read_text(encoding="utf-8").replace("\r\n", "\n").encode("utf-8")


def fetch(name):
    record = LOCK["downloads"][name]
    cache = BASE / "downloads" / name
    old = ROOT / "build/group-linux-probe/downloads" / name
    kernel_cache = BASE / name
    cache.parent.mkdir(parents=True, exist_ok=True)
    if not cache.exists():
        existing = old if old.exists() else kernel_cache
        if existing.exists():
            shutil.copyfile(existing, cache)
        else:
            print("Downloading", name, flush=True)
            with urllib.request.urlopen(record["url"], timeout=60) as response:
                cache.write_bytes(response.read(record["bytes"] + 1))
    data = cache.read_bytes()
    if len(data) != record["bytes"] or hashlib.sha256(data).hexdigest() != record["sha256"]:
        raise RuntimeError("Pinned input mismatch: " + name)
    return data


def members(data):
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz", ignore_zeros=True) as archive:
        for item in archive:
            yield item, archive.extractfile(item).read() if item.isfile() or item.islnk() else b""


def build(update_catalog=False):
    BASE.mkdir(parents=True, exist_ok=True)
    assets = {}
    for item, data in members(fetch("v86-" + LOCK["v86"] + ".tgz")):
        name = PurePosixPath(item.name).name
        if name in ("libv86.js", "v86.wasm", "LICENSE"):
            assets[name if name != "LICENSE" else "v86-LICENSE.txt"] = data
    for name in ("seabios.bin", "vgabios.bin"):
        assets[name] = fetch(name)
    for item, data in members(fetch("linux-virt-6.12.120-r0.apk")):
        if item.name == "boot/vmlinuz-virt":
            assets["bzimage.bin"] = data
        if item.name.startswith("boot/config-"):
            assets["kernel.config"] = data
    assets["kernel-APKBUILD.txt"] = fetch("kernel-APKBUILD")
    files = {}
    packages = []

    def overlay(data):
        for item, value in members(data):
            if item.name == ".PKGINFO":
                fields = dict(line.split(" = ", 1) for line in value.decode().splitlines() if " = " in line)
                packages.append({key: fields.get(key) for key in ("pkgname", "pkgver", "origin", "commit", "license", "url")})
            name = item.name.removeprefix("./").rstrip("/")
            if not name or name.startswith((".", "/")) or ".." in PurePosixPath(name).parts:
                continue
            if item.isfile() or item.islnk():
                files[name] = (stat.S_IFREG | item.mode, value, 0, 0)
            elif item.issym():
                files[name] = (stat.S_IFLNK | 0o777, item.linkname.encode(), 0, 0)
            elif item.isdir():
                files[name] = (stat.S_IFDIR | 0o755, b"", 0, 0)

    overlay(fetch(next(name for name in LOCK["downloads"] if name.startswith("alpine-minirootfs-"))))
    for package in LOCK["packages"]:
        overlay(fetch(package["P"] + "-" + package["V"] + ".apk"))
    agent = own_source(HERE / "guest-agent.py")
    certificates = [value for name, (mode, value, _, _) in files.items()
                    if name.startswith("usr/share/ca-certificates/") and name.endswith(".crt")]
    if len(certificates) < 100:
        raise RuntimeError("Incomplete CA package")
    for name in ("etc/ssl/cert.pem", "etc/ssl/certs/ca-certificates.crt"):
        files[name] = (stat.S_IFREG | 0o644, b"\n".join(certificates), 0, 0)
    files["guest-agent.py"] = (stat.S_IFREG | 0o644, agent, 0, 0)
    init = b'''#!/bin/sh
export PATH=/usr/sbin:/usr/bin:/sbin:/bin
mount -t proc proc /proc
mount -t sysfs sys /sys
mount -t devtmpfs dev /dev
mkdir -p /dev/pts /tmp /workspace
mount -t devpts devpts /dev/pts
stty -F /dev/ttyS0 raw -echo
exec /usr/bin/python3 -u /guest-agent.py </dev/ttyS0 >/dev/ttyS0 2>&1
'''
    files["init"] = (stat.S_IFREG | 0o755, init, 0, 0)
    for name, major, minor in (("dev/console", 5, 1), ("dev/ttyS0", 4, 64), ("dev/null", 1, 3)):
        files[name] = (stat.S_IFCHR | 0o600, b"", major, minor)
    for name in list(files):
        for parent in PurePosixPath(name).parents:
            if str(parent) != ".":
                files.setdefault(str(parent), (stat.S_IFDIR | 0o755, b"", 0, 0))
    out = bytearray()

    def entry(name, mode, data, major=0, minor=0):
        encoded = name.encode() + b"\0"
        values = [len(out) // 4 + 1, mode, 0, 0, 1, 0, len(data), 0, 0, major, minor, len(encoded), 0]
        out.extend(b"070701" + "".join(f"{value:08x}" for value in values).encode() + encoded)
        out.extend(b"\0" * (-len(out) % 4)); out.extend(data); out.extend(b"\0" * (-len(out) % 4))

    for name, (mode, data, major, minor) in sorted(files.items()):
        entry(name, mode, data, major, minor)
    entry("TRAILER!!!", 0, b"")
    assets["initrd.bin"] = gzip.compress(bytes(out), compresslevel=6, mtime=0)
    notice = ["RikkaHub optional local Linux image. i686 / 256 MiB. No host files mounted.",
              "Pinned source URLs and checksums: sources.json. Kernel recipe/config: kernel-APKBUILD.txt / kernel.config.",
              "Runtime sources: https://github.com/copy/v86 ; BIOS sources: the pinned v86 bios commit in sources.json.",
              "Alpine package sources: https://gitlab.alpinelinux.org/alpine/aports at each recorded commit/origin.",
              "Public-Domain component declarations and per-file copyright notices remain in the corresponding sources.",
              assets["v86-LICENSE.txt"].decode()]
    for name in sorted(LOCK["downloads"]):
        if name.startswith("license-"):
            notice += ["\n=== " + name + " ===\n", fetch(name).decode()]
    assets["NOTICE.txt"] = "\n".join(notice).encode()
    assets["sources.json"] = json.dumps({"inputs": LOCK, "packages": packages,
        "kernelSourceRecipeCommit": LOCK["kernelSourceCommit"],
        "buildScriptSha256": hashlib.sha256(own_source(Path(__file__))).hexdigest(),
        "guestAgentSha256": hashlib.sha256(agent).hexdigest()}, sort_keys=True, indent=2).encode()
    manifest = {"format": 1, "id": "alpine-3.22.8-linux-6.12.120-python-3.12.16-v1",
                "displayName": "Alpine 3.22.8 · Linux 6.12.120 · Python 3.12.16",
                "kernel": LOCK["kernel"], "python": "3.12.16", "engine": "v86-0.5.494", "memoryMiB": 256,
                "files": [{"name": name, "bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()} for name, data in sorted(assets.items())]}
    raw = json.dumps(manifest, ensure_ascii=False, separators=(",", ":"), sort_keys=True).encode()
    fingerprint = hashlib.sha256(raw).hexdigest()
    catalog = [{"fingerprint": fingerprint, "manifest": manifest}]
    catalog_path = ROOT / "app/src/main/assets/group-linux/catalog.json"
    if update_catalog:
        catalog_path.parent.mkdir(parents=True, exist_ok=True)
        catalog_path.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    elif json.loads(catalog_path.read_text(encoding="utf-8")) != catalog:
        raise RuntimeError("Outputs differ from the app catalog; inspect build inputs/environment before updating it")
    package = BASE / (manifest["id"] + ".rklinux.zip")
    with zipfile.ZipFile(package, "w", compression=zipfile.ZIP_STORED) as archive:
        for name, data in [("manifest.json", raw)] + sorted(assets.items()):
            info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = (stat.S_IFREG | 0o644) << 16
            archive.writestr(info, data)
    print("Built", package, "fingerprint", fingerprint, "bytes", package.stat().st_size, flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--update-catalog", action="store_true", help="Explicitly regenerate reviewed app metadata after changing source inputs")
    build(parser.parse_args().update_catalog)
