#!/usr/bin/env python3
"""Check Release R8 DEX method instruction counts against ART huge-method thresholds.

ART's dex2oat skips AOT compilation for methods exceeding `huge-method-max-instructions`
(default 10,000 Dalvik 16-bit code units), and 16,384 code units hits compiler limits.
This script inspects `minifyReleaseWithR8/classes*.dex` (with `mapping.txt`
deobfuscation) and enforces a ratchet baseline:

- Any unbaselined app-owned method >= `--max-insns` (10,000) fails.
- Grandfathered entries in `debt_over_ceiling` may only stay within `insns + tolerance`
  (no growth regressions; `--update-baseline` refuses to add new over-ceiling entries).
- Entries in `tracked_warn` (`--warn-insns` .. `< --max-insns`) may only shrink within
  tolerance and strictly below `--max-insns`.
- Entries that drop below their tier threshold are reported as eligible for removal.
"""

from __future__ import annotations

import argparse
import glob
import json
import os
import re
import struct
import sys
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

APP_PACKAGE_PREFIXES = ("app.androidrik.", "me.rerere.bettertext.")
PRIMARY_APP_DEX_DESCRIPTOR_PREFIX = "Lapp/androidrik/"
DEFAULT_MAX_INSNS = 10_000
DEFAULT_COMPILER_LIMIT_INSNS = 16_384
DEFAULT_WARN_INSNS = 7_000
DEFAULT_TOLERANCE = 250
DEFAULT_DEX_DIR = "app/build/intermediates/dex/release/minifyReleaseWithR8"
DEFAULT_BASELINE = "scripts/dex_method_size_baseline.json"
COMPOSE_HASH_SUFFIX_RE = re.compile(r"-[A-Za-z0-9_]{7}\b")


@dataclass(frozen=True)
class DexMethod:
    insns_size: int
    registers_size: int
    obf_class: str
    obf_method: str
    dex_file: str
    canonical_name: str
    display_name: str
    is_app_owned: bool


@dataclass(frozen=True)
class DexFileSummary:
    dex_file: str
    total_classes: int
    app_classes: int


def read_uleb128(data: bytes, pos: int) -> tuple[int, int]:
    result = 0
    shift = 0
    while True:
        b = data[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if (b & 0x80) == 0:
            break
        shift += 7
    return result, pos


def parse_dex_info(
    path: Path | str,
    min_insns: int,
) -> tuple[int, int, list[tuple[int, int, str, str, str]]]:
    """Return `(total_classes, app_descriptor_classes, raw_methods)` for one DEX file."""
    dex_path = Path(path)
    data = dex_path.read_bytes()
    if data[:4] != b"dex\n":
        return 0, 0, []

    _, string_ids_off = struct.unpack_from("<II", data, 56)
    _, type_ids_off = struct.unpack_from("<II", data, 64)
    _, method_ids_off = struct.unpack_from("<II", data, 88)
    class_defs_size, class_defs_off = struct.unpack_from("<II", data, 96)

    string_cache: dict[int, str] = {}

    def get_string(idx: int) -> str:
        cached = string_cache.get(idx)
        if cached is not None:
            return cached
        off = struct.unpack_from("<I", data, string_ids_off + idx * 4)[0]
        _, p = read_uleb128(data, off)
        end = data.index(0, p)
        value = data[p:end].decode("utf-8", errors="replace")
        string_cache[idx] = value
        return value

    def get_type(idx: int) -> str:
        s_idx = struct.unpack_from("<I", data, type_ids_off + idx * 4)[0]
        return get_string(s_idx)

    raw_methods: list[tuple[int, int, str, str, str]] = []
    app_classes = 0
    dex_name = dex_path.name

    for i in range(class_defs_size):
        base = class_defs_off + i * 32
        c_idx = struct.unpack_from("<I", data, base)[0]
        class_desc = get_type(c_idx)
        if class_desc.startswith(PRIMARY_APP_DEX_DESCRIPTOR_PREFIX):
            app_classes += 1
        class_data_off = struct.unpack_from("<I", data, base + 24)[0]
        if class_data_off == 0:
            continue

        p = class_data_off
        sf, p = read_uleb128(data, p)
        inf, p = read_uleb128(data, p)
        dm, p = read_uleb128(data, p)
        vm, p = read_uleb128(data, p)

        for _ in range(sf + inf):
            _, p = read_uleb128(data, p)
            _, p = read_uleb128(data, p)

        for count in (dm, vm):
            method_idx = 0
            for _ in range(count):
                diff, p = read_uleb128(data, p)
                method_idx += diff
                _, p = read_uleb128(data, p)  # access_flags
                code_off, p = read_uleb128(data, p)
                if code_off == 0:
                    continue
                regs, _, _, _, _, insns_size = struct.unpack_from("<HHHHII", data, code_off)
                if insns_size >= min_insns:
                    mc_idx, _, name_idx = struct.unpack_from(
                        "<HHI", data, method_ids_off + method_idx * 8
                    )
                    cls = get_type(mc_idx)
                    dot_cls = (
                        cls[1:-1].replace("/", ".")
                        if cls.startswith("L") and cls.endswith(";")
                        else cls
                    )
                    raw_methods.append((insns_size, regs, dot_cls, get_string(name_idx), dex_name))

    return class_defs_size, app_classes, raw_methods


def _is_app_symbol(name: str) -> bool:
    return any(name.startswith(prefix) for prefix in APP_PACKAGE_PREFIXES)


def _strip_app_prefix(name: str) -> str:
    if name.startswith("app.androidrik."):
        return name[len("app.androidrik.") :]
    if name.startswith("me.rerere.bettertext."):
        return name[len("me.rerere.") :]
    return name


def deobfuscate_targets(
    mapping_path: Path | str | None,
    targets: set[tuple[str, str]],
) -> tuple[dict[tuple[str, str], Counter[str]], dict[tuple[str, str], Counter[str]], dict[str, str]]:
    """Return `(outermost_frame_counts, app_frame_counts, obf_to_orig_class)`."""
    outermost: dict[tuple[str, str], Counter[str]] = {}
    app_frames: dict[tuple[str, str], Counter[str]] = {}
    cls_map: dict[str, str] = {}

    if mapping_path is None:
        return outermost, app_frames, cls_map
    mp = Path(mapping_path)
    if not mp.is_file() or not targets:
        return outermost, app_frames, cls_map

    target_classes = {c for c, _ in targets}
    cur_orig_cls: str | None = None
    cur_obf_cls: str | None = None
    last_group: tuple[str, str, str, str] | None = None

    def flush_group() -> None:
        nonlocal last_group
        if last_group is not None:
            oc, om, _, entry = last_group
            outermost.setdefault((oc, om), Counter())[entry] += 1
            last_group = None

    with mp.open("r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            stripped_leading = line.lstrip()
            if not stripped_leading or stripped_leading.startswith("#"):
                continue
            if not line.startswith(" "):
                flush_group()
                rhs_line = line.rstrip()
                if " -> " in rhs_line and rhs_line.endswith(":"):
                    orig, obf = rhs_line[:-1].split(" -> ", 1)
                    if obf in target_classes:
                        cur_orig_cls = orig
                        cur_obf_cls = obf
                        cls_map[obf] = orig
                    else:
                        cur_orig_cls = None
                        cur_obf_cls = None
                else:
                    cur_orig_cls = None
                    cur_obf_cls = None
            elif cur_obf_cls and " -> " in line and "(" in line:
                s = line.strip()
                left, obf_m = s.rsplit(" -> ", 1)
                key = (cur_obf_cls, obf_m)
                if key not in targets:
                    flush_group()
                    continue

                m = re.match(r"^(\d+:\d+):(.+)$", left)
                obf_range = m.group(1) if m else ""
                rest = m.group(2) if m else left
                before_paren = rest.split("(", 1)[0]
                orig_method = before_paren.split(" ")[-1]
                if "." not in orig_method and cur_orig_cls:
                    orig_method = f"{cur_orig_cls}.{orig_method}"

                if _is_app_symbol(orig_method):
                    app_frames.setdefault(key, Counter())[orig_method] += 1

                if (
                    last_group is not None
                    and last_group[0] == cur_obf_cls
                    and last_group[1] == obf_m
                    and last_group[2] == obf_range
                ):
                    last_group = (cur_obf_cls, obf_m, obf_range, orig_method)
                else:
                    flush_group()
                    last_group = (cur_obf_cls, obf_m, obf_range, orig_method)
    flush_group()
    return outermost, app_frames, cls_map


def normalize_method_key(
    outermost_name: str,
    app_counter: Counter[str],
) -> tuple[str, str, bool]:
    """Produce a stable canonical key resilient to R8 horizontal class merging."""
    if _is_app_symbol(outermost_name):
        canonical = COMPOSE_HASH_SUFFIX_RE.sub("", _strip_app_prefix(outermost_name))
        return canonical, outermost_name, True

    if app_counter:
        method_part = outermost_name.rsplit(".", 1)[-1]
        for full_name, _ in app_counter.most_common():
            if full_name.rsplit(".", 1)[-1] == method_part:
                canonical = COMPOSE_HASH_SUFFIX_RE.sub("", _strip_app_prefix(full_name))
                return canonical, full_name, True
        top_app_name = app_counter.most_common(1)[0][0]
        canonical = COMPOSE_HASH_SUFFIX_RE.sub("", _strip_app_prefix(top_app_name))
        return canonical, top_app_name, True

    return outermost_name, outermost_name, False


def collect_dex_report(
    dex_dir: Path | str,
    mapping_path: Path | str | None,
    min_insns: int,
) -> tuple[list[DexFileSummary], list[DexMethod]]:
    dex_files = sorted(glob.glob(os.path.join(str(dex_dir), "classes*.dex")))
    if not dex_files:
        raise FileNotFoundError(f"No classes*.dex found in {dex_dir}")

    summaries: list[DexFileSummary] = []
    raw: list[tuple[int, int, str, str, str]] = []
    for p in dex_files:
        total_classes, app_classes, file_methods = parse_dex_info(p, min_insns)
        summaries.append(
            DexFileSummary(
                dex_file=os.path.basename(p),
                total_classes=total_classes,
                app_classes=app_classes,
            )
        )
        raw.extend(file_methods)

    targets = {(r[2], r[3]) for r in raw}
    outermost, app_frames, cls_map = deobfuscate_targets(mapping_path, targets)

    methods: list[DexMethod] = []
    for insns, regs, obf_cls, obf_m, dex_file in raw:
        key = (obf_cls, obf_m)
        outer_counter = outermost.get(key)
        if outer_counter:
            top_outer = outer_counter.most_common(1)[0][0]
        else:
            orig_cls = cls_map.get(obf_cls, obf_cls)
            top_outer = f"{orig_cls}.{obf_m}"

        canonical, display, is_app = normalize_method_key(
            top_outer, app_frames.get(key, Counter())
        )
        methods.append(
            DexMethod(
                insns_size=insns,
                registers_size=regs,
                obf_class=obf_cls,
                obf_method=obf_m,
                dex_file=dex_file,
                canonical_name=canonical,
                display_name=display,
                is_app_owned=is_app,
            )
        )
    methods.sort(key=lambda m: (-m.insns_size, m.canonical_name))
    return summaries, methods


def _parse_debt_limit(entry: object) -> int:
    if isinstance(entry, dict):
        return int(entry["insns"])
    return int(entry)  # type: ignore[arg-type]


def evaluate_baseline(
    app_methods: list[DexMethod],
    baseline_data: dict,
    max_insns: int = DEFAULT_MAX_INSNS,
    warn_insns: int = DEFAULT_WARN_INSNS,
    tolerance: int = DEFAULT_TOLERANCE,
) -> tuple[list[str], list[str], list[str]]:
    """Evaluate app-owned methods against the ratchet baseline.

    Returns `(failures, warnings, removable)`.
    """
    debt_raw = baseline_data.get("debt_over_ceiling", {}) or {}
    warn_raw = baseline_data.get("tracked_warn", {}) or {}

    debt_over_ceiling: dict[str, int] = {
        str(k): _parse_debt_limit(v) for k, v in debt_raw.items()
    }
    tracked_warn: dict[str, int] = {str(k): int(v) for k, v in warn_raw.items()}

    failures: list[str] = []
    warnings: list[str] = []

    for name, limit in sorted(tracked_warn.items(), key=lambda kv: (-kv[1], kv[0])):
        if limit >= max_insns:
            failures.append(
                f"INVALID TRACKED_WARN: {name} limit {limit:,} >= hard ceiling {max_insns:,}"
            )

    seen_canonical: dict[str, int] = {}
    for m in app_methods:
        if m.insns_size > seen_canonical.get(m.canonical_name, 0):
            seen_canonical[m.canonical_name] = m.insns_size

    for name, insns in sorted(seen_canonical.items(), key=lambda kv: (-kv[1], kv[0])):
        if insns >= max_insns:
            if name in debt_over_ceiling:
                debt_limit = debt_over_ceiling[name]
                allowed = debt_limit + tolerance
                if insns > allowed:
                    failures.append(
                        f"DEBT REGRESSION: {name} grew from {debt_limit:,} to {insns:,} insns "
                        f"(allowed <= {allowed:,})"
                    )
            else:
                failures.append(
                    f"HARD CEILING EXCEEDED: {name} has {insns:,} insns "
                    f"(must stay strictly < {max_insns:,} for ART AOT)"
                )
            continue

        if name in tracked_warn:
            limit = tracked_warn[name]
            allowed = min(limit + tolerance, max_insns - 1)
            if insns > allowed:
                failures.append(
                    f"WARN REGRESSION: {name} grew from baseline {limit:,} to {insns:,} insns "
                    f"(allowed <= {allowed:,})"
                )
        elif name not in debt_over_ceiling and insns >= warn_insns:
            warnings.append(
                f"WARNING: {name} has {insns:,} insns (approaching {max_insns:,} ceiling)"
            )

    removable: list[str] = []
    for name, limit in sorted(debt_over_ceiling.items(), key=lambda kv: (-kv[1], kv[0])):
        current = seen_canonical.get(name, 0)
        if current < max_insns:
            removable.append(f"debt_over_ceiling: {name} ({limit:,} -> {current:,})")
    for name, limit in sorted(tracked_warn.items(), key=lambda kv: (-kv[1], kv[0])):
        current = seen_canonical.get(name, 0)
        if current < warn_insns:
            removable.append(f"tracked_warn: {name} ({limit:,} -> {current:,})")

    return failures, warnings, removable


def build_updated_baseline(
    app_methods: list[DexMethod],
    existing_baseline: dict,
    max_insns: int = DEFAULT_MAX_INSNS,
    warn_insns: int = DEFAULT_WARN_INSNS,
) -> tuple[dict, list[DexMethod]]:
    """Build updated baseline payload and return `(payload, new_over_ceiling_methods)`."""
    existing_debt = existing_baseline.get("debt_over_ceiling", {}) or {}
    seen_canonical: dict[str, DexMethod] = {}
    for m in app_methods:
        prev = seen_canonical.get(m.canonical_name)
        if prev is None or m.insns_size > prev.insns_size:
            seen_canonical[m.canonical_name] = m

    new_over_ceiling = [
        m
        for name, m in sorted(seen_canonical.items(), key=lambda kv: (-kv[1].insns_size, kv[0]))
        if m.insns_size >= max_insns and name not in existing_debt
    ]
    if new_over_ceiling:
        return existing_baseline, new_over_ceiling

    updated_debt: dict[str, object] = {}
    for name, raw_entry in sorted(existing_debt.items()):
        cur = seen_canonical.get(name)
        if cur is None or cur.insns_size < max_insns:
            continue
        old_limit = _parse_debt_limit(raw_entry)
        new_limit = min(old_limit, cur.insns_size)
        if isinstance(raw_entry, dict):
            entry_copy = dict(raw_entry)
            entry_copy["insns"] = new_limit
            updated_debt[name] = entry_copy
        else:
            updated_debt[name] = new_limit

    updated_warn: dict[str, int] = {}
    for name, m in sorted(seen_canonical.items(), key=lambda kv: (-kv[1].insns_size, kv[0])):
        if warn_insns <= m.insns_size < max_insns:
            updated_warn[name] = m.insns_size

    payload = {
        "schemaVersion": 1,
        "hardCeilingInsns": max_insns,
        "warnThresholdInsns": warn_insns,
        "debt_over_ceiling": updated_debt,
        "tracked_warn": updated_warn,
    }
    return payload, []


def _format_summary_md(
    summaries: list[DexFileSummary],
    app_methods: list[DexMethod],
    max_insns: int,
    warn_insns: int,
) -> str:
    lines = [
        "### Release DEX Method Size Report",
        "",
        "| DEX | Total Classes | `app/androidrik/` Classes |",
        "| :--- | ---: | ---: |",
    ]
    for s in summaries:
        lines.append(f"| `{s.dex_file}` | {s.total_classes:,} | {s.app_classes:,} |")
    lines.extend(
        [
            "",
            f"- Hard ceiling (ART `huge-method-max-instructions`): **{max_insns:,}** code units",
            f"- Compiler limit: **{DEFAULT_COMPILER_LIMIT_INSNS:,}** code units",
            f"- Warning threshold: **{warn_insns:,}** code units",
            f"- App methods >= {DEFAULT_COMPILER_LIMIT_INSNS:,}: "
            f"**{sum(1 for m in app_methods if m.insns_size >= DEFAULT_COMPILER_LIMIT_INSNS)}**",
            f"- App methods >= {max_insns:,}: "
            f"**{sum(1 for m in app_methods if m.insns_size >= max_insns)}**",
            f"- App methods >= {warn_insns:,}: "
            f"**{sum(1 for m in app_methods if m.insns_size >= warn_insns)}**",
            "",
            "| # | Insns | Regs | Method | DEX |",
            "| ---: | ---: | ---: | :--- | :--- |",
        ]
    )
    for idx, m in enumerate(app_methods[:10], 1):
        lines.append(
            f"| {idx} | {m.insns_size:,} | {m.registers_size} | `{m.canonical_name}` | `{m.dex_file}` |"
        )
    lines.append("")
    return "\n".join(lines) + "\n"


def _resolve_mapping_path(explicit: str | None) -> Path:
    if explicit is not None:
        return Path(explicit)
    candidates = [
        Path("app/build/intermediates/mapping/release/minifyReleaseWithR8/mapping.txt"),
        Path("app/build/outputs/mapping/release/mapping.txt"),
    ]
    existing = [p for p in candidates if p.is_file()]
    if existing:
        return max(existing, key=lambda p: p.stat().st_mtime)
    return candidates[1]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Check Release R8 DEX method instruction counts against ART huge-method thresholds."
    )
    parser.add_argument("--dex-dir", default=DEFAULT_DEX_DIR)
    parser.add_argument("--mapping", default=None)
    parser.add_argument("--baseline", default=DEFAULT_BASELINE)
    parser.add_argument("--max-insns", type=int, default=DEFAULT_MAX_INSNS)
    parser.add_argument("--warn-insns", type=int, default=DEFAULT_WARN_INSNS)
    parser.add_argument("--tolerance", type=int, default=DEFAULT_TOLERANCE)
    parser.add_argument("--update-baseline", action="store_true")
    parser.add_argument("--summary-md", default=None)
    args = parser.parse_args(argv)

    mapping_path = _resolve_mapping_path(args.mapping)
    min_insns = min(4_000, args.warn_insns)
    summaries, methods = collect_dex_report(args.dex_dir, mapping_path, min_insns=min_insns)
    app_methods = [m for m in methods if m.is_app_owned]

    if args.summary_md:
        summary_path = Path(args.summary_md)
        summary_path.parent.mkdir(parents=True, exist_ok=True)
        with summary_path.open("a", encoding="utf-8") as f:
            f.write(_format_summary_md(summaries, app_methods, args.max_insns, args.warn_insns))

    baseline_path = Path(args.baseline)
    existing_baseline: dict = {}
    if baseline_path.is_file():
        existing_baseline = json.loads(baseline_path.read_text(encoding="utf-8"))

    if args.update_baseline:
        payload, new_over_ceiling = build_updated_baseline(
            app_methods,
            existing_baseline,
            max_insns=args.max_insns,
            warn_insns=args.warn_insns,
        )
        if new_over_ceiling:
            print(
                f"Refusing to update baseline: {len(new_over_ceiling)} new app method(s) "
                f">= hard ceiling {args.max_insns:,}:",
                file=sys.stderr,
            )
            for m in new_over_ceiling:
                print(f"  * {m.canonical_name}: {m.insns_size:,} insns", file=sys.stderr)
            return 1
        baseline_path.write_text(
            json.dumps(payload, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )
        print(
            f"Updated {baseline_path} "
            f"(debt_over_ceiling={len(payload['debt_over_ceiling'])}, "
            f"tracked_warn={len(payload['tracked_warn'])})."
        )
        return 0

    failures, warnings, removable = evaluate_baseline(
        app_methods,
        existing_baseline,
        max_insns=args.max_insns,
        warn_insns=args.warn_insns,
        tolerance=args.tolerance,
    )

    print("DEX class placement:")
    for s in summaries:
        print(f"  {s.dex_file}: total_classes={s.total_classes:,}, app/androidrik={s.app_classes:,}")

    print(
        f"DEX method size check: {len(app_methods)} app methods >= {min_insns:,} insns | "
        f">= {DEFAULT_COMPILER_LIMIT_INSNS:,}: "
        f"{sum(1 for m in app_methods if m.insns_size >= DEFAULT_COMPILER_LIMIT_INSNS)} | "
        f">= {args.max_insns:,}: {sum(1 for m in app_methods if m.insns_size >= args.max_insns)} | "
        f">= {args.warn_insns:,}: {sum(1 for m in app_methods if m.insns_size >= args.warn_insns)}"
    )
    print("Top app-owned methods:")
    for idx, m in enumerate(app_methods[:10], 1):
        print(f"  {idx:2d}. {m.insns_size:6,d}  regs={m.registers_size:3d}  {m.dex_file}  {m.canonical_name}")

    for w in warnings:
        print(f"  {w}")
    if removable:
        print("Baseline entries eligible for removal:")
        for item in removable:
            print(f"  - {item}")

    if failures:
        print("DEX method size check FAILED:", file=sys.stderr)
        for fail in failures:
            print(f"  * {fail}", file=sys.stderr)
        return 1

    print("DEX method size check PASSED.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
