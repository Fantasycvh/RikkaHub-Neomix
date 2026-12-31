#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""硬编码中文体检（只读）。

统计 `app/src/main/java` 下 Kotlin 源码里**用户可见的中文字面量**，用于 Batch D2 的分批清偿与防回归。

判定口径（刻意保守，宁少报不误报）：
  - 只看 `"…"` 双引号字符串字面量中出现的 CJK 字符；
  - 跳过整行注释（`//`、`*`）与行尾 `//` 注释后的部分；
  - 跳过 `@Preview` 标注的 composable 内部（预览文案不进产品）；
  - 跳过 `debug/` 目录与 `Perf*.kt`（性能探针不走 i18n）。

门禁（`--strict`）：以下三个目录（`GATED_PREFIXES`）下任何文件命中数超过基线即 exit 1；
其余目录只统计不拦。基线存在 `scripts/hardcoded_zh_baseline.json`，用 `--write-baseline` 重写。

  - `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/`
  - `app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/`
  - `app/src/main/java/app/androidrik/rikkahub/ui/components/ui/`

用法：
  python scripts/audit_hardcoded_zh.py [repo-root] [--format text|json] [--strict | --write-baseline]
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys

SRC_ROOT = os.path.join("app", "src", "main", "java")
BASELINE_PATH = os.path.join("scripts", "hardcoded_zh_baseline.json")
EXCEPTIONS_PATH = os.path.join("scripts", "hardcoded_zh_exceptions.json")
_PKG_UI = os.path.join("app", "src", "main", "java", "app", "androidrik", "rikkahub", "ui")
GATED_PREFIXES = (
    os.path.join(_PKG_UI, "pages", "setting") + os.sep,
    os.path.join(_PKG_UI, "pages", "assistant", "detail") + os.sep,
    os.path.join(_PKG_UI, "components", "ui") + os.sep,
)
GATED_DISPLAY = ", ".join(
    prefix.replace("\\", "/").split("rikkahub/", 1)[-1].rstrip("/") for prefix in GATED_PREFIXES
)

CJK_RE = re.compile(r"[\u4e00-\u9fff]")
STRING_RE = re.compile(r'"((?:[^"\\\n]|\\.)*)"')
PREVIEW_RE = re.compile(r"^\s*(?:@Composable\s+)?@Preview\b")


def strip_line_comment(line: str) -> str:
    """去掉行尾 `//` 注释（字符串内的 // 不算）。"""
    out = []
    in_str = False
    escaped = False
    i = 0
    while i < len(line):
        ch = line[i]
        if in_str:
            out.append(ch)
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == '"':
                in_str = False
        else:
            if ch == '"':
                in_str = True
                out.append(ch)
            elif ch == "/" and i + 1 < len(line) and line[i + 1] == "/":
                break
            else:
                out.append(ch)
        i += 1
    return "".join(out)


def count_file(path: str) -> int:
    hits = 0
    in_preview = False
    preview_depth = 0
    depth = 0
    try:
        with open(path, encoding="utf-8") as handle:
            lines = handle.readlines()
    except OSError:
        return 0
    for raw in lines:
        line = raw.rstrip("\n")
        stripped = line.strip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("/*"):
            continue
        code = strip_line_comment(line)
        structure = STRING_RE.sub('""', code)
        if PREVIEW_RE.search(structure):
            in_preview = True
            preview_depth = depth
        depth += structure.count("{") - structure.count("}")
        if in_preview:
            # An expression-bodied preview may have no closing brace at all.
            if depth <= preview_depth and ("}" in structure or re.search(r"\bfun\b.*\)\s*=", structure)):
                in_preview = False
            continue
        if stripped.startswith("import "):
            continue
        for literal in STRING_RE.findall(code):
            if CJK_RE.search(literal):
                hits += 1
    return hits


def load_exceptions(root: str) -> set[str]:
    """门禁豁免清单：这些文件的中文是**数据**而非界面文案（如搜索关键词表）。"""
    path = os.path.join(root, EXCEPTIONS_PATH)
    if not os.path.exists(path):
        return set()
    try:
        with open(path, encoding="utf-8") as handle:
            data = json.load(handle)
    except (OSError, ValueError):
        return set()
    return {item.replace("/", os.sep) for item in data.get("gate_exempt", [])}


def iter_sources(root: str):
    src = os.path.join(root, SRC_ROOT)
    for dirpath, _dirnames, filenames in os.walk(src):
        rel_dir = os.path.relpath(dirpath, root)
        if f"{os.sep}debug{os.sep}" in rel_dir + os.sep:
            continue
        for name in filenames:
            if not name.endswith(".kt"):
                continue
            if name.startswith("Perf"):
                continue
            yield os.path.join(dirpath, name)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("root", nargs="?", default=os.getcwd())
    parser.add_argument("--format", choices=("text", "json"), default="text")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--strict", action="store_true")
    mode.add_argument("--write-baseline", action="store_true")
    args = parser.parse_args(argv[1:])
    root = args.root
    if not os.path.isdir(os.path.join(root, SRC_ROOT)):
        parser.error(f"Missing Kotlin source directory under {root}")
    fmt, strict, write_baseline = args.format, args.strict, args.write_baseline
    scanned = 0

    counts: dict[str, int] = {}
    for path in iter_sources(root):
        scanned += 1
        rel = os.path.relpath(path, root).replace("/", os.sep)
        n = count_file(path)
        if n:
            counts[rel] = n

    if not scanned:
        parser.error("No Kotlin sources found")
    total = sum(counts.values())
    baseline: dict[str, int] = {}
    baseline_file = os.path.join(root, BASELINE_PATH)
    if os.path.exists(baseline_file):
        try:
            with open(baseline_file, encoding="utf-8") as handle:
                baseline = {k.replace("\\", os.sep).replace("/", os.sep): v for k, v in json.load(handle).items()}
        except (OSError, ValueError):
            baseline = {}

    exempt = load_exceptions(root)
    gated = {
        k: v for k, v in counts.items()
        if any(k.startswith(p) for p in GATED_PREFIXES) and k not in exempt
    }
    regressions = []
    for path, n in sorted(gated.items()):
        allowed = baseline.get(path, 0)
        if n > allowed:
            regressions.append((path, allowed, n))

    if write_baseline:
        os.makedirs(os.path.dirname(baseline_file), exist_ok=True)
        with open(baseline_file, "w", encoding="utf-8", newline="\n") as handle:
            json.dump(dict(sorted(counts.items())), handle, ensure_ascii=False, indent=2)
            handle.write("\n")
        print(f"baseline written: {BASELINE_PATH} ({len(counts)} files, {total} hits)")

    if fmt == "json":
        print(json.dumps(
            {
                "scanned": scanned,
                "total": total,
                "files": dict(sorted(counts.items(), key=lambda kv: -kv[1])),
                "gated_regressions": [
                    {"path": p, "baseline": b, "now": n} for p, b, n in regressions
                ],
            },
            ensure_ascii=False,
            indent=2,
        ))
    else:
        print("硬编码中文（生产 Kotlin 字面量）Top 文件：")
        for path, n in sorted(counts.items(), key=lambda kv: -kv[1])[:30]:
            print(f"  {n:4d}  {path}")
        print(f"\n合计 {total} 处 / {len(counts)} 文件；门禁目录（{GATED_DISPLAY}）{sum(gated.values())} 处"
              f"（豁免 {len(exempt)} 个数据型文件）")
        if regressions:
            print("\n[门禁] 新增硬编码（超过基线）：")
            for path, allowed, n in regressions:
                print(f"  {path}: {allowed} → {n}")
        else:
            print(f"[门禁] {GATED_DISPLAY} 无新增")

    if strict and regressions:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
