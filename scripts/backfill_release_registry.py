#!/usr/bin/env python3
"""Fill one version's asset cell in the docs/releases/README.md registry.

The release workflow publishes the APK and the archive note first, then backfills the
note. The registry table is a second place that carries the same fact; without a step
here it keeps the "待 CI 构建后回填" placeholder until somebody notices (1.0.28-beta.28
needed a manual commit). This script makes that backfill mechanical and idempotent:
running it twice with the same size writes nothing.

The registry keeps only the APK size (the note carries size plus SHA-256):

    | [`<version>.md`](<version>.md) | <date> | ✅ arm64-v8a APK（67,636,210 B，随附 `mapping.txt.gz`） |

Exit codes: 0 = written or already correct, 1 = registry row missing/ambiguous/malformed.
"""
from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

PLACEHOLDER = "待 CI 构建后回填"

# The asset cell every released row converges to; only the size varies.
ASSET_TEMPLATE = "✅ arm64-v8a APK（{size:,} B，随附 `mapping.txt.gz`）"
# 有人会手写资产说明（如「…；另有 exp 分支说明」）。只有占位符和上面这个规范形态允许
# 自动改写，手写内容一律不覆盖——宁可报错让人看，也不悄悄抹掉一句说明。
CANONICAL_RE = re.compile(r"^✅ arm64-v8a APK（[0-9,]+ B，随附 `mapping\.txt\.gz`）$")


class RegistryError(ValueError):
    """The registry cannot be updated unambiguously."""


def row_pattern(version: str) -> re.Pattern[str]:
    """Match the registry row for one version, capturing its three cells.

    The version is interpolated with re.escape so dots in "1.0.28" stay literal, and the
    link text/target are tied together by a backreference: a row whose link label and
    target disagree is not this version's row.
    """
    v = re.escape(version)
    return re.compile(rf"^\| \[\x60(?P<label>{v})\.md\x60\]\((?P=label)\.md\) \|(?P<date>[^|]*)\|(?P<asset>[^|]*)\|$")


def update_registry(text: str, version: str, size: int) -> tuple[str, str]:
    """Return (new_text, status); status is "updated" or "unchanged".

    Raises RegistryError when the row is absent, duplicated, or its cells are malformed.
    A row that already carries a different size is overwritten: a re-run after a fixed
    build must not leave a stale number behind.
    """
    if size <= 0:
        raise RegistryError(f"资产大小必须是正数，拿到 {size}")
    pattern = row_pattern(version)
    asset = ASSET_TEMPLATE.format(size=size)
    lines = text.splitlines(keepends=True)
    hits = [i for i, line in enumerate(lines) if f"[`{version}.md`]" in line]
    if not hits:
        raise RegistryError(f"登记表里找不到 {version} 的行（发布说明存档已建，登记表漏登记？）")
    # Without this a version that is a prefix of another (1.0.28-beta.2 vs .20) would match twice.
    if len(hits) > 1:
        raise RegistryError(f"{version} 匹配到 {len(hits)} 行，登记表里版本重复")
    idx = hits[0]
    match = pattern.match(lines[idx].rstrip("\r\n"))
    if match is None:
        raise RegistryError(f"{version} 那一行不是预期的三列表格行：{lines[idx].rstrip()}")
    current = match.group("asset").strip()
    if current == asset:
        return text, "unchanged"
    if PLACEHOLDER not in current and CANONICAL_RE.match(current) is None:
        raise RegistryError(
            f"{version} 的资产列是手写描述（{current}），不自动覆盖；请人工回填或改成规范形态"
        )
    lines[idx] = f"| [`{version}.md`]({version}.md) |{match.group('date')}| {asset} |\n"
    return "".join(lines), "updated"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="回填 docs/releases/README.md 里某一版的资产大小")
    parser.add_argument("--version", required=True, help="版本名，如 1.0.28-beta.28")
    parser.add_argument("--size", required=True, type=int, help="APK 字节数")
    parser.add_argument("--readme", default="docs/releases/README.md", help="登记表路径")
    args = parser.parse_args(argv)

    path = Path(args.readme)
    try:
        original = path.read_text(encoding="utf-8")
        updated, status = update_registry(original, args.version, args.size)
    except OSError as exc:
        print(f"::error::读不到登记表 {path}：{exc}")
        return 1
    except RegistryError as exc:
        print(f"::error::{exc}")
        return 1

    if status == "updated":
        path.write_text(updated, encoding="utf-8", newline="")
        # 只打大小，不重复输出资产模板（含 ✅，Windows 控制台 GBK 编不了）
        print(f"登记表已回填：{args.version} → {args.size:,} B")
    else:
        print(f"登记表已是目标值（{args.size:,} B），无需改写")
    return 0


if __name__ == "__main__":
    sys.exit(main())
