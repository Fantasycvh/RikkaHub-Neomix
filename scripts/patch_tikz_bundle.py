"""补齐 TikZ TeX bundle 缺失的 Computer Modern / AMS 字体度量。

背景：`app/src/main/assets/tex/tectonic-bundle-v3.tikzbundle` 打包时只保留了
部分字号（cmr5-8/10、cmmi5-8/10、cmsy5-8/10、cmex7/8/10、msam/msbm5/7/10），
但 PFB 字体文件和 `\\small`（9pt）等字号已经存在。缺 TFM 时 Tectonic 报
`Font OT1/cmr/m/n/9=cmr9 at 9.0pt not loadable`，整块 TikZ 退化为源码。

本脚本从 TeX Live 官方包（`cm`、`amsfonts`）补齐这些 TFM/PFB，并保持原
bundle 的其余条目不变。仅使用标准库；下载结果缓存在 `build/texbundle-source/`。

用法：
    python scripts/patch_tikz_bundle.py            # 就地补包
    python scripts/patch_tikz_bundle.py --check    # 本地检查缺失项，不下载源包
    python scripts/patch_tikz_bundle.py --output build/tectonic-bundle.tikzbundle

显式 --output 必须与输入文件不同；就地补包请省略 --output。
"""
from __future__ import annotations

import argparse
import hashlib
import io
import shutil
import tarfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BUNDLE = ROOT / "app/src/main/assets/tex/tectonic-bundle-v3.tikzbundle"
CACHE = ROOT / "build/texbundle-source"
MIRROR = "https://mirrors.ctan.org/systems/texlive/tlnet/archive"

# CM 只有 5-10、12、17 这些固定字号；11/14 不存在。
ADDED = {
    "cm.tar.xz": [
        "fonts/tfm/public/cm/cmr9.tfm",
        "fonts/tfm/public/cm/cmr12.tfm",
        "fonts/tfm/public/cm/cmr17.tfm",
        "fonts/tfm/public/cm/cmmi9.tfm",
        "fonts/tfm/public/cm/cmmi12.tfm",
        "fonts/tfm/public/cm/cmsy9.tfm",
    ],
    "amsfonts.tar.xz": [
        "fonts/tfm/public/amsfonts/cmextra/cmex9.tfm",
        "fonts/type1/public/amsfonts/cmextra/cmex9.pfb",
        "fonts/tfm/public/amsfonts/symbols/msbm8.tfm",
        "fonts/tfm/public/amsfonts/symbols/msbm9.tfm",
        "fonts/type1/public/amsfonts/symbols/msbm8.pfb",
        "fonts/type1/public/amsfonts/symbols/msbm9.pfb",
        "fonts/tfm/public/amsfonts/symbols/msam8.tfm",
        "fonts/tfm/public/amsfonts/symbols/msam9.tfm",
        "fonts/type1/public/amsfonts/symbols/msam8.pfb",
        "fonts/type1/public/amsfonts/symbols/msam9.pfb",
    ],
}


def fetch(archive: str) -> Path:
    CACHE.mkdir(parents=True, exist_ok=True)
    target = CACHE / archive
    if not target.exists():
        url = f"{MIRROR}/{archive}"
        print(f"download {url}")
        with urllib.request.urlopen(url, timeout=120) as response:
            target.write_bytes(response.read())
    return target


def collect() -> dict[str, bytes]:
    files: dict[str, bytes] = {}
    for archive, members in ADDED.items():
        with tarfile.open(fetch(archive)) as tar:
            for member in members:
                files[Path(member).name] = tar.extractfile(member).read()
    return files


def _validate_output_path(bundle: Path, output: Path) -> None:
    # Resolve aliases and check hard links before opening anything for writing.
    if bundle.resolve() == output.resolve() or (output.exists() and bundle.samefile(output)):
        raise ValueError("Input and output must be different files; omit --output for in-place patching.")


def patch(bundle: Path, output: Path, files: dict[str, bytes]) -> None:
    _validate_output_path(bundle, output)
    with tarfile.open(bundle, "r:gz") as source:
        names = {m.name for m in source.getmembers()}
        with tarfile.open(output, "w:gz", compresslevel=9) as target:
            for member in source.getmembers():
                target.addfile(member, source.extractfile(member) if member.isfile() else None)
            for name, data in sorted(files.items()):
                if name in names:
                    print(f"keep existing {name}")
                    continue
                info = tarfile.TarInfo(name)
                info.size = len(data)
                info.mtime = 0
                target.addfile(info, io.BytesIO(data))
                print(f"add {name} ({len(data)} bytes)")
    print(f"bundle {bundle.stat().st_size} -> {output.stat().st_size} bytes")


def check(bundle: Path) -> int:
    with tarfile.open(bundle, "r:gz") as tar:
        present = {m.name for m in tar.getmembers()}
    expected = {Path(member).name for members in ADDED.values() for member in members}
    missing = sorted(expected - present)
    print("missing:", ", ".join(missing) if missing else "none")
    return len(missing)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bundle", type=Path, default=BUNDLE)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    if args.check:
        raise SystemExit(1 if check(args.bundle) else 0)
    output = args.output or CACHE / "tectonic-bundle-v3.patched.tikzbundle"
    try:
        _validate_output_path(args.bundle, output)
    except ValueError as error:
        parser.error(str(error))
    CACHE.mkdir(parents=True, exist_ok=True)
    patch(args.bundle, output, collect())
    if args.output is None:
        backup = CACHE / "tectonic-bundle-v3.original.tikzbundle"
        if not backup.exists():
            shutil.copyfile(args.bundle, backup)
            print(f"backup {backup}")
        digest = hashlib.sha256(output.read_bytes()).hexdigest()[:16]
        shutil.copyfile(output, args.bundle)
        print(f"installed {args.bundle} sha256:{digest}")


if __name__ == "__main__":
    main()
