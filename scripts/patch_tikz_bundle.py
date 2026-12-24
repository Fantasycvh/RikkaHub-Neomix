"""扩展与补齐 TikZ TeX bundle（宏包、字体度量/轮廓、颜色表、兼容 shim 与 Noto Sans SC Bold）。

背景：`app/src/main/assets/tex/tectonic-bundle-v3.tikzbundle` 原始包缺少部分
Computer Modern / AMS 字体度量与 PFB、`standalone.cls`、`xcolor` 命名颜色表
（dvips/svg/x11）、常用学科绘图宏包以及真粗体中文字体。

本脚本从 TeX Live 官方包镜像与 Noto CJK 官方仓库拉取运行时文件（排除
`doc/`、`source/`、`*.pdf` 与多余测试/Lua 产物），扁平写入 tar 根路径（Tectonic
`MemBundle` 仅按根文件名解析），且**绝不覆盖原 bundle 中已有条目**。
仅使用 Python 标准库；下载结果缓存在 `build/texbundle-source/`。

用法：
    python scripts/patch_tikz_bundle.py            # 就地补包（首次自动备份原包）
    python scripts/patch_tikz_bundle.py --check    # 纯离线检查必需项，不访问网络或缓存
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

MIRRORS = [
    "https://mirrors.tuna.tsinghua.edu.cn/CTAN/systems/texlive/tlnet/archive",
    "https://mirrors.aliyun.com/CTAN/systems/texlive/tlnet/archive",
    "https://mirror.math.princeton.edu/pub/CTAN/systems/texlive/tlnet/archive",
]

MAX_DELTA_BYTES = 15 * 1024 * 1024  # 15 MiB gzip 增量预算上限

# 保留历史显式文件表（兼容既有测试与 --check）：CM / AMS 缺失 TFM/PFB + 基础补全文件
ADDED: dict[str, list[str]] = {
    "cm.tar.xz": [
        "fonts/tfm/public/cm/cmr9.tfm",
        "fonts/tfm/public/cm/cmr12.tfm",
        "fonts/tfm/public/cm/cmr17.tfm",
        "fonts/tfm/public/cm/cmmi9.tfm",
        "fonts/tfm/public/cm/cmmi12.tfm",
        "fonts/tfm/public/cm/cmsy9.tfm",
        # \bm / \mathbf / \mathit / \mathtt 常用字重度量
        "fonts/tfm/public/cm/cmbx5.tfm",
        "fonts/tfm/public/cm/cmbx6.tfm",
        "fonts/tfm/public/cm/cmbx7.tfm",
        "fonts/tfm/public/cm/cmbx8.tfm",
        "fonts/tfm/public/cm/cmbx9.tfm",
        "fonts/tfm/public/cm/cmbx10.tfm",
        "fonts/tfm/public/cm/cmbx12.tfm",
        "fonts/tfm/public/cm/cmti7.tfm",
        "fonts/tfm/public/cm/cmti8.tfm",
        "fonts/tfm/public/cm/cmti9.tfm",
        "fonts/tfm/public/cm/cmti10.tfm",
        "fonts/tfm/public/cm/cmti12.tfm",
        "fonts/tfm/public/cm/cmtt8.tfm",
        "fonts/tfm/public/cm/cmtt9.tfm",
        "fonts/tfm/public/cm/cmtt10.tfm",
        "fonts/tfm/public/cm/cmtt12.tfm",
        "fonts/tfm/public/cm/cmmib10.tfm",
        "fonts/tfm/public/cm/cmbsy10.tfm",
    ],
    "amsfonts.tar.xz": [
        "fonts/tfm/public/amsfonts/cmextra/cmex7.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmex8.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmex9.tfm",
        "fonts/type1/public/amsfonts/cmextra/cmex7.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmex8.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmex9.pfb",
        "fonts/tfm/public/amsfonts/cmextra/cmmib5.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmmib6.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmmib7.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmmib8.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmmib9.tfm",
        "fonts/type1/public/amsfonts/cmextra/cmmib5.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmmib6.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmmib7.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmmib8.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmmib9.pfb",
        "fonts/type1/public/amsfonts/cm/cmmib10.pfb",
        "fonts/tfm/public/amsfonts/cmextra/cmbsy5.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmbsy6.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmbsy7.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmbsy8.tfm",
        "fonts/tfm/public/amsfonts/cmextra/cmbsy9.tfm",
        "fonts/type1/public/amsfonts/cmextra/cmbsy5.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmbsy6.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmbsy7.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmbsy8.pfb",
        "fonts/type1/public/amsfonts/cmextra/cmbsy9.pfb",
        "fonts/type1/public/amsfonts/cm/cmbsy10.pfb",
        "fonts/type1/public/amsfonts/cm/cmbx5.pfb",
        "fonts/type1/public/amsfonts/cm/cmbx6.pfb",
        "fonts/type1/public/amsfonts/cm/cmbx7.pfb",
        "fonts/type1/public/amsfonts/cm/cmbx8.pfb",
        "fonts/type1/public/amsfonts/cm/cmbx9.pfb",
        "fonts/type1/public/amsfonts/cm/cmbx10.pfb",
        "fonts/type1/public/amsfonts/cm/cmbx12.pfb",
        "fonts/type1/public/amsfonts/cm/cmti7.pfb",
        "fonts/type1/public/amsfonts/cm/cmti8.pfb",
        "fonts/type1/public/amsfonts/cm/cmti9.pfb",
        "fonts/type1/public/amsfonts/cm/cmti10.pfb",
        "fonts/type1/public/amsfonts/cm/cmti12.pfb",
        "fonts/type1/public/amsfonts/cm/cmtt8.pfb",
        "fonts/type1/public/amsfonts/cm/cmtt9.pfb",
        "fonts/type1/public/amsfonts/cm/cmtt10.pfb",
        "fonts/type1/public/amsfonts/cm/cmtt12.pfb",
        "fonts/tfm/public/amsfonts/symbols/msbm5.tfm",
        "fonts/tfm/public/amsfonts/symbols/msbm7.tfm",
        "fonts/tfm/public/amsfonts/symbols/msbm8.tfm",
        "fonts/tfm/public/amsfonts/symbols/msbm9.tfm",
        "fonts/type1/public/amsfonts/symbols/msbm5.pfb",
        "fonts/type1/public/amsfonts/symbols/msbm7.pfb",
        "fonts/type1/public/amsfonts/symbols/msbm8.pfb",
        "fonts/type1/public/amsfonts/symbols/msbm9.pfb",
        "fonts/tfm/public/amsfonts/symbols/msam5.tfm",
        "fonts/tfm/public/amsfonts/symbols/msam7.tfm",
        "fonts/tfm/public/amsfonts/symbols/msam8.tfm",
        "fonts/tfm/public/amsfonts/symbols/msam9.tfm",
        "fonts/type1/public/amsfonts/symbols/msam5.pfb",
        "fonts/type1/public/amsfonts/symbols/msam7.pfb",
        "fonts/type1/public/amsfonts/symbols/msam8.pfb",
        "fonts/type1/public/amsfonts/symbols/msam9.pfb",
        # lasy 符号字体轮廓（soul/latexsym/amsmath 依赖）
        "fonts/type1/public/amsfonts/latxfont/lasy5.pfb",
        "fonts/type1/public/amsfonts/latxfont/lasy6.pfb",
        "fonts/type1/public/amsfonts/latxfont/lasy7.pfb",
        "fonts/type1/public/amsfonts/latxfont/lasy8.pfb",
        "fonts/type1/public/amsfonts/latxfont/lasy9.pfb",
        "fonts/type1/public/amsfonts/latxfont/lasy10.pfb",
        "fonts/type1/public/amsfonts/latxfont/lasyb10.pfb",
        # cancel.sty \line/\vector 及 LaTeX picture 圆/斜线依赖（缺 line10.pfb 会导致 xdvipdfmx SIGABRT）
        "fonts/type1/public/amsfonts/latxfont/line10.pfb",
        "fonts/type1/public/amsfonts/latxfont/linew10.pfb",
        "fonts/type1/public/amsfonts/latxfont/lcircle1.pfb",
        "fonts/type1/public/amsfonts/latxfont/lcirclew.pfb",
    ],
    "latex-fonts.tar.xz": [
        "fonts/tfm/public/latex-fonts/lasy5.tfm",
        "fonts/tfm/public/latex-fonts/lasy6.tfm",
        "fonts/tfm/public/latex-fonts/lasy7.tfm",
        "fonts/tfm/public/latex-fonts/lasy8.tfm",
        "fonts/tfm/public/latex-fonts/lasy9.tfm",
        "fonts/tfm/public/latex-fonts/lasy10.tfm",
        "fonts/tfm/public/latex-fonts/lasyb10.tfm",
    ],
    "carlisle.tar.xz": [
        "tex/latex/carlisle/scalefnt.sty",
    ],
    "ec.tar.xz": [
        # soul-ori.sty 内部用 ectt1000 作为等宽测量字体（仅读 TFM，不嵌入 PDF）
        "fonts/tfm/jknappen/ec/ectt1000.tfm",
    ],
    "lm.tar.xz": [
        # 补齐原 bundle 中有 TFM 缺 PFB 的 Latin Modern 数学字体（缺 lmmib10.pfb 导致 \bm 触发 xdvipdfmx SIGABRT）
        "fonts/type1/public/lm/lmbsy5.pfb",
        "fonts/type1/public/lm/lmbsy7.pfb",
        "fonts/type1/public/lm/lmbsy10.pfb",
        "fonts/type1/public/lm/lmmi7.pfb",
        "fonts/type1/public/lm/lmmib10.pfb",
        "fonts/type1/public/lm/lmsy10.pfb",
        "fonts/enc/dvips/lm/lm-mathex.enc",
    ],
    "etexcmds.tar.xz": [
        "tex/generic/etexcmds/etexcmds.sty",
    ],
    "inlinedef.tar.xz": [
        "tex/latex/inlinedef/inlinedef.sty",
    ],
    "xpatch.tar.xz": [
        "tex/latex/xpatch/xpatch.sty",
    ],
    "graphics.tar.xz": [
        "tex/latex/graphics/dvipsnam.def",
    ],
    "xcolor.tar.xz": [
        "tex/latex/xcolor/svgnam.def",
        "tex/latex/xcolor/x11nam.def",
    ],
    "tools.tar.xz": [
        "tex/latex/tools/bm.sty",
    ],
    "amsmath.tar.xz": [
        "tex/latex/amsmath/amscd.sty",
    ],
    "cancel.tar.xz": [
        "tex/latex/cancel/cancel.sty",
    ],
    "physics.tar.xz": [
        "tex/latex/physics/physics.sty",
    ],
    "braket.tar.xz": [
        "tex/latex/braket/braket.sty",
    ],
    "ulem.tar.xz": [
        "tex/generic/ulem/ulem.sty",
    ],
    "soul.tar.xz": [
        "tex/generic/soul/soul.sty",
        "tex/generic/soul/soul-ori.sty",
        "tex/generic/soul/soulutf8.sty",
    ],
}

# 按分组提取运行时目录（仅保留 tex/latex、tex/generic 及 xypic 所需 fonts/tfm、fonts/type1）
RUNTIME_PREFIXES = (
    "tex/latex/",
    "tex/generic/",
)
ALLOWED_RUNTIME_EXTS = {
    ".sty",
    ".cls",
    ".cfg",
    ".def",
    ".tex",
    ".fd",
    ".enc",
}
XYPIC_FONT_PREFIXES = (
    "fonts/tfm/public/xypic/",
    "fonts/type1/public/xypic/",
)
ALLOWED_FONT_EXTS = {".tfm", ".pfb"}

# 明确排除路径关键字（不打包文档、源码、PDF、测试及 Lua-only 文件）
EXCLUDED_PARTS = ("/doc/", "/source/", "/tests/", "/test/", "/examples/", "/context/")
EXCLUDED_EXTS = {".pdf", ".dvi", ".md", ".txt", ".lua", ".ltx", ".dtx", ".ins"}

GROUP_ARCHIVES: dict[str, list[str]] = {
    "base": [
        "standalone.tar.xz",
        "l3packages.tar.xz",
        "etoolbox.tar.xz",
        "iftex.tar.xz",
        "xkeyval.tar.xz",
    ],
    "electronics": [
        "circuitikz.tar.xz",
        "tikz-timing.tar.xz",
        "svn-prov.tar.xz",
        "karnaugh-map.tar.xz",
        "xstring.tar.xz",
    ],
    "chemistry": [
        "chemfig.tar.xz",
        "simplekv.tar.xz",
        "mhchem.tar.xz",
        "chemgreek.tar.xz",
    ],
    "cs_infographics": [
        "forest.tar.xz",
        "elocalloc.tar.xz",
        "pgfopts.tar.xz",
        "tcolorbox.tar.xz",
        "environ.tar.xz",
        "trimspaces.tar.xz",
        "tikzfill.tar.xz",
        "pdfcol.tar.xz",
        "listings.tar.xz",
        "pgf-pie.tar.xz",
        "smartdiagram.tar.xz",
        "bchart.tar.xz",
        "pgf-umlsd.tar.xz",
    ],
    "math_geometry_3d": [
        "tkz-euclide.tar.xz",
        "tkz-base.tar.xz",
        "numprint.tar.xz",
        "fp.tar.xz",
        "tikz-3dplot.tar.xz",
        "nicematrix.tar.xz",
        "xypic.tar.xz",
    ],
    "quantum_physics": [
        "quantikz.tar.xz",
        "xargs.tar.xz",
        "collcell.tar.xz",
        "xifthen.tar.xz",
        "ifmtarg.tar.xz",
        "blochsphere.tar.xz",
        "tikz-feynman.tar.xz",
        "luatex85.tar.xz",
    ],
}

# 轻量兼容 shim（防止用户或传递依赖 \RequirePackage{ctex/xeCJK/fontspec} 直接报错）
SHIMS: dict[str, bytes] = {
    "ctex.sty": (
        "% Neomix lightweight compatibility shim for Tectonic MemBundle (no fontconfig)\n"
        "\\NeedsTeXFormat{LaTeX2e}\n"
        "\\ProvidesPackage{ctex}[2026/01/01 Neomix ctex shim]\n"
        "\\DeclareOption*{}\n"
        "\\ProcessOptions\\relax\n"
        "\\providecommand{\\ctexset}[1]{}\n"
        "\\providecommand{\\zihao}[1]{}\n"
        "\\providecommand{\\kaishu}{}\n"
        "\\providecommand{\\heiti}{\\bfseries}\n"
        "\\providecommand{\\songti}{}\n"
        "\\providecommand{\\fangsong}{}\n"
        "\\providecommand{\\CJKfamily}[1]{}\n"
        "\\providecommand{\\setCJKmainfont}[2][]{}\n"
        "\\providecommand{\\setCJKsansfont}[2][]{}\n"
        "\\providecommand{\\setCJKmonofont}[2][]{}\n"
        "\\providecommand{\\setCJKfamilyfont}[3][]{}\n"
        "\\providecommand{\\newCJKfontfamily}[3][]{}\n"
    ).encode("utf-8"),
    "xeCJK.sty": (
        "% Neomix lightweight compatibility shim for Tectonic MemBundle (no fontconfig)\n"
        "\\NeedsTeXFormat{LaTeX2e}\n"
        "\\ProvidesPackage{xeCJK}[2026/01/01 Neomix xeCJK shim]\n"
        "\\DeclareOption*{}\n"
        "\\ProcessOptions\\relax\n"
        "\\providecommand{\\xeCJKsetup}[1]{}\n"
        "\\providecommand{\\setCJKmainfont}[2][]{}\n"
        "\\providecommand{\\setCJKsansfont}[2][]{}\n"
        "\\providecommand{\\setCJKmonofont}[2][]{}\n"
        "\\providecommand{\\setCJKfamilyfont}[3][]{}\n"
        "\\providecommand{\\newCJKfontfamily}[3][]{}\n"
        "\\providecommand{\\CJKfontspec}[2][]{}\n"
        "\\providecommand{\\CJKfamily}[1]{}\n"
        "\\providecommand{\\punctstyle}[1]{}\n"
    ).encode("utf-8"),
    "fontspec.sty": (
        "% Neomix lightweight compatibility shim for Tectonic MemBundle (no fontconfig)\n"
        "\\NeedsTeXFormat{LaTeX2e}\n"
        "\\ProvidesPackage{fontspec}[2026/01/01 Neomix fontspec shim]\n"
        "\\DeclareOption*{}\n"
        "\\ProcessOptions\\relax\n"
        "\\providecommand{\\setmainfont}[2][]{}\n"
        "\\providecommand{\\setsansfont}[2][]{}\n"
        "\\providecommand{\\setmonofont}[2][]{}\n"
        "\\providecommand{\\newfontfamily}[3][]{}\n"
        "\\providecommand{\\fontspec}[2][]{}\n"
        "\\providecommand{\\defaultfontfeatures}[2][]{}\n"
        "\\providecommand{\\addfontfeature}[1]{}\n"
        "\\providecommand{\\addfontfeatures}[1]{}\n"
    ).encode("utf-8"),
    # bundle 的 expl3.ltx / expl3-code.tex 版本为 2026-06-18（已预编入 latex.fmt）。
    # 若直接放入更晚的 TeX Live expl3.sty（如 2026-12-08），内核版本校验会调 kpsewhich 管道并报错。
    "expl3.sty": (
        "% Neomix loader shim matching bundled expl3.ltx / expl3-code.tex (2026-06-18)\n"
        "\\NeedsTeXFormat{LaTeX2e}\n"
        "\\def\\ExplFileDate{2026-06-18}%\n"
        "\\let\\ExplLoaderFileDate\\ExplFileDate\n"
        "\\ProvidesPackage{expl3}[2026-06-18 L3 programming layer (preloaded in format)]\n"
        "\\DeclareOption*{}\n"
        "\\ProcessOptions\\relax\n"
        "\\endinput\n"
    ).encode("utf-8"),
}

# 与现有 assets/tex/droidsans.ttf（实为 Noto Sans SC Regular v2.004, 8,331,336 B）同源配对的真粗体
EXTRA_FONTS: dict[str, dict[str, str]] = {
    "notosanssc-bold.otf": {
        "cache_name": "NotoSansSC-Bold.otf",
        "url": "https://raw.githubusercontent.com/notofonts/noto-cjk/main/Sans/SubsetOTF/SC/NotoSansSC-Bold.otf",
        "sha256": "c6cb5a93abaa9edc8ee7463b7ebb7f42d618d40e6ed2f7a5371c97b0b64767c0",
    },
}

# --check 纯离线校验哨兵文件（覆盖全部 6 组宏包、兼容 shim 与真粗体字体）
GROUP_SENTINELS: list[str] = [
    "standalone.cls",
    "dvipsnam.def",
    "svgnam.def",
    "x11nam.def",
    "bm.sty",
    "amscd.sty",
    "cancel.sty",
    "physics.sty",
    "braket.sty",
    "ulem.sty",
    "soul.sty",
    "ctex.sty",
    "xeCJK.sty",
    "fontspec.sty",
    "circuitikz.sty",
    "tikz-timing.sty",
    "karnaugh-map.sty",
    "xstring.sty",
    "chemfig.sty",
    "mhchem.sty",
    "chemgreek.sty",
    "forest.sty",
    "tcolorbox.sty",
    "environ.sty",
    "trimspaces.sty",
    "pgf-pie.sty",
    "smartdiagram.sty",
    "bchart.sty",
    "pgf-umlsd.sty",
    "tkz-euclide.sty",
    "tkz-base.sty",
    "numprint.sty",
    "fp.sty",
    "tikz-3dplot.sty",
    "nicematrix.sty",
    "xy.sty",
    "quantikz.sty",
    "blochsphere.sty",
    "tikz-feynman.sty",
    "luatex85.sty",
    "notosanssc-bold.otf",
]


def fetch(archive: str) -> Path:
    CACHE.mkdir(parents=True, exist_ok=True)
    target = CACHE / archive
    if target.exists():
        return target
    last_error: Exception | None = None
    for mirror in MIRRORS:
        url = f"{mirror}/{archive}"
        print(f"download {url}")
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "Neomix-BundlePatcher/1.0"})
            with urllib.request.urlopen(req, timeout=120) as response:
                data = response.read()
            tmp = target.with_suffix(target.suffix + ".part")
            tmp.write_bytes(data)
            tmp.replace(target)
            return target
        except Exception as exc:  # noqa: BLE001
            print(f"  mirror failed: {exc}")
            last_error = exc
    raise RuntimeError(f"Failed to download {archive} from all mirrors: {last_error}")


def fetch_font(bundle_name: str, spec: dict[str, str]) -> bytes:
    CACHE.mkdir(parents=True, exist_ok=True)
    target = CACHE / spec["cache_name"]
    if not target.exists():
        print(f"download {spec['url']}")
        req = urllib.request.Request(spec["url"], headers={"User-Agent": "Neomix-BundlePatcher/1.0"})
        with urllib.request.urlopen(req, timeout=180) as response:
            data = response.read()
        tmp = target.with_suffix(target.suffix + ".part")
        tmp.write_bytes(data)
        tmp.replace(target)
    data = target.read_bytes()
    digest = hashlib.sha256(data).hexdigest()
    expected = spec["sha256"]
    if digest != expected:
        raise ValueError(f"SHA-256 mismatch for {bundle_name}: got {digest}, expected {expected}")
    return data


def _is_runtime_member(archive: str, member_name: str) -> bool:
    norm = member_name.replace("\\", "/").lstrip("./")
    lower = norm.lower()
    if any(part in f"/{lower}" for part in EXCLUDED_PARTS):
        return False
    ext = Path(norm).suffix.lower()
    if ext in EXCLUDED_EXTS:
        return False
    if archive == "xypic.tar.xz" and any(norm.startswith(p) for p in XYPIC_FONT_PREFIXES):
        return ext in ALLOWED_FONT_EXTS
    if any(norm.startswith(p) for p in RUNTIME_PREFIXES):
        return ext in ALLOWED_RUNTIME_EXTS
    return False


def _merge_entry(
    files: dict[str, bytes],
    origins: dict[str, str],
    name: str,
    data: bytes,
    source: str,
) -> None:
    if name in files:
        if files[name] != data:
            raise ValueError(f"Filename collision for {name!r}: {origins[name]} vs {source}")
        return
    files[name] = data
    origins[name] = source


def collect_grouped() -> tuple[dict[str, bytes], dict[str, int]]:
    """拉取全部声明文件，返回 (flat_name -> bytes, group_name -> raw_bytes)。"""
    files: dict[str, bytes] = {}
    origins: dict[str, str] = {}
    group_raw_sizes: dict[str, int] = {}

    def record(group: str, name: str, data: bytes, source: str) -> None:
        is_new = name not in files
        _merge_entry(files, origins, name, data, source)
        if is_new:
            group_raw_sizes[group] = group_raw_sizes.get(group, 0) + len(data)

    # 1. 显式文件列表（CM/AMS/xcolor 色表/基础数学工具包）
    for archive, members in ADDED.items():
        with tarfile.open(fetch(archive)) as tar:
            for member in members:
                extracted = tar.extractfile(member)
                if extracted is None:
                    raise FileNotFoundError(f"Missing {member} in {archive}")
                record("explicit_base_fonts", Path(member).name, extracted.read(), archive)

    # 2. 按分组展开的运行时宏包与 xypic 字体
    for group, archives in GROUP_ARCHIVES.items():
        for archive in archives:
            with tarfile.open(fetch(archive)) as tar:
                count = 0
                for member in tar.getmembers():
                    if not member.isfile():
                        continue
                    if not _is_runtime_member(archive, member.name):
                        continue
                    extracted = tar.extractfile(member)
                    if extracted is None:
                        continue
                    record(group, Path(member.name).name, extracted.read(), f"{archive}:{member.name}")
                    count += 1
                print(f"  [{group}] {archive}: {count} runtime files")

    # 3. 轻量兼容 shim
    for name, data in SHIMS.items():
        record("shims", name, data, "inline-shim")

    # 4. 配对真粗体中文字体
    for name, spec in EXTRA_FONTS.items():
        record("cjk_bold_font", name, fetch_font(name, spec), spec["cache_name"])

    return files, group_raw_sizes


def collect() -> dict[str, bytes]:
    files, _ = collect_grouped()
    return files


def _validate_output_path(bundle: Path, output: Path) -> None:
    # Resolve aliases and check hard links before opening anything for writing.
    if bundle.resolve() == output.resolve() or (output.exists() and bundle.samefile(output)):
        raise ValueError("Input and output must be different files; omit --output for in-place patching.")


def _find_unpaired_tfms(added_names: set[str], existing_names: set[str]) -> list[str]:
    all_names = added_names | existing_names
    stems_with_outline = {
        Path(n).stem for n in all_names if n.lower().endswith((".pfb", ".otf", ".ttf"))
    }
    return sorted(
        n for n in added_names if n.lower().endswith(".tfm") and Path(n).stem not in stems_with_outline
    )


def patch(bundle: Path, output: Path, files: dict[str, bytes]) -> None:
    _validate_output_path(bundle, output)
    added_names: set[str] = set()
    with tarfile.open(bundle, "r:gz") as source:
        members = source.getmembers()
        names = {m.name for m in members}
        with tarfile.open(output, "w:gz", compresslevel=9) as target:
            for member in members:
                target.addfile(member, source.extractfile(member) if member.isfile() else None)
            for name, data in sorted(files.items()):
                if name in names:
                    print(f"keep existing {name}")
                    continue
                info = tarfile.TarInfo(name)
                info.size = len(data)
                info.mtime = 0
                info.mode = 0o644
                target.addfile(info, io.BytesIO(data))
                added_names.add(name)
    old_size = bundle.stat().st_size
    new_size = output.stat().st_size
    delta = new_size - old_size
    print(f"added {len(added_names)} new files (kept {len(files) - len(added_names)} existing)")
    print(f"bundle {old_size:,} -> {new_size:,} bytes (delta {delta:+,} bytes / {delta / 1024 / 1024:+.2f} MiB)")
    unpaired = _find_unpaired_tfms(added_names, names)
    if unpaired:
        print(f"WARN newly added tfm without matching pfb/otf/ttf ({len(unpaired)}): {', '.join(unpaired[:30])}")


def expected_names() -> set[str]:
    names = {Path(member).name for members in ADDED.values() for member in members}
    names.update(GROUP_SENTINELS)
    names.update(SHIMS.keys())
    names.update(EXTRA_FONTS.keys())
    return names


def check(bundle: Path) -> int:
    with tarfile.open(bundle, "r:gz") as tar:
        present = {m.name for m in tar.getmembers()}
    missing = sorted(expected_names() - present)
    print("missing:", ", ".join(missing) if missing else "none")
    return len(missing)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bundle", type=Path, default=BUNDLE)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--allow-over-budget", action="store_true")
    args = parser.parse_args()
    if args.check:
        raise SystemExit(1 if check(args.bundle) else 0)
    output = args.output or CACHE / "tectonic-bundle-v3.patched.tikzbundle"
    try:
        _validate_output_path(args.bundle, output)
    except ValueError as error:
        parser.error(str(error))
    CACHE.mkdir(parents=True, exist_ok=True)
    files, group_raw_sizes = collect_grouped()
    print("raw size by group:")
    for group, size in group_raw_sizes.items():
        print(f"  {group}: {size:,} B ({size / 1024 / 1024:.2f} MiB)")
    # 计算增量时若存在原始备份，则以原始备份作基线
    backup = CACHE / "tectonic-bundle-v3.original.tikzbundle"
    base_bundle = backup if (args.output is None and backup.exists()) else args.bundle
    patch(args.bundle, output, files)
    delta_from_orig = output.stat().st_size - base_bundle.stat().st_size
    if delta_from_orig > MAX_DELTA_BYTES and not args.allow_over_budget:
        raise SystemExit(
            f"Bundle delta {delta_from_orig / 1024 / 1024:.2f} MiB exceeds budget "
            f"{MAX_DELTA_BYTES / 1024 / 1024:.2f} MiB",
        )
    if args.output is None:
        if not backup.exists():
            shutil.copyfile(args.bundle, backup)
            print(f"backup {backup}")
        digest = hashlib.sha256(output.read_bytes()).hexdigest()[:16]
        shutil.copyfile(output, args.bundle)
        print(f"installed {args.bundle} sha256:{digest}")


if __name__ == "__main__":
    main()
