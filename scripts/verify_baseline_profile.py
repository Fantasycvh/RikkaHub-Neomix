#!/usr/bin/env python3
"""Static sanity guard for generated Baseline Profile and Startup Profile files."""

from __future__ import annotations

import argparse
import sys
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

REQUIRED_APP_PREFIX = "Lapp/androidrik/"
BETTERTEXT_PREFIX = "Lme/rerere/bettertext/"
HUGEICONS_PREFIX = "Lme/rerere/hugeicons/"

# Legacy prefixes retired during the package migration; intentionally excludes
# still-active `Lme/rerere/bettertext/` and `Lme/rerere/hugeicons/`.
LEGACY_DEAD_PREFIXES = (
    "Lme/rerere/rikkahub/",
    "Lme/rerere/ai/",
    "Lme/rerere/common/",
    "Lme/rerere/document/",
    "Lme/rerere/search/",
    "Lme/rerere/tts/",
    "Lme/rerere/asr/",
    "Lme/rerere/workspace/",
    "Lme/rerere/highlight/",
    "Lme/rerere/mediagen/",
    "Lme/rerere/oauth/",
    "Lme/rerere/plugin/",
)

STARTUP_NOISE_PREFIXES = (
    "Landroidx/compose/runtime/tracing/",
    "Landroidx/tracing/",
    "Landroidx/profileinstaller/ProfileInstallerInitializer;",
)

DEFAULT_BASELINE_PATH = "app/src/release/generated/baselineProfiles/baseline-prof.txt"
DEFAULT_STARTUP_PATH = "app/src/release/generated/baselineProfiles/startup-prof.txt"


@dataclass(frozen=True)
class FileProfileStats:
    total_rules: int
    app_rules: int
    bettertext_rules: int
    hugeicons_rules: int
    dead_legacy_counts: dict[str, int]
    startup_noise_counts: dict[str, int]

    @property
    def dead_legacy_total(self) -> int:
        return sum(self.dead_legacy_counts.values())

    @property
    def startup_noise_total(self) -> int:
        return sum(self.startup_noise_counts.values())


@dataclass(frozen=True)
class ProfileStats:
    baseline: FileProfileStats
    startup: FileProfileStats


def _extract_descriptor(line: str) -> str:
    """Extract the leading Dalvik class descriptor from an HRF rule line."""
    # HRF lines may carry H/S/P flags before the descriptor (e.g. `HSPLapp/...;->m()V`).
    idx = line.find("L")
    if idx < 0:
        return line
    return line[idx:]


def _analyze_lines(lines: list[str], check_startup_noise: bool) -> FileProfileStats:
    total = 0
    app_rules = 0
    bettertext_rules = 0
    hugeicons_rules = 0
    dead_counts: Counter[str] = Counter()
    noise_counts: Counter[str] = Counter()

    for raw in lines:
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        total += 1
        desc = _extract_descriptor(line)
        if desc.startswith(REQUIRED_APP_PREFIX):
            app_rules += 1
        elif desc.startswith(BETTERTEXT_PREFIX):
            bettertext_rules += 1
        elif desc.startswith(HUGEICONS_PREFIX):
            hugeicons_rules += 1
        else:
            for prefix in LEGACY_DEAD_PREFIXES:
                if desc.startswith(prefix):
                    dead_counts[prefix] += 1
                    break
        if check_startup_noise:
            for prefix in STARTUP_NOISE_PREFIXES:
                if desc.startswith(prefix):
                    noise_counts[prefix] += 1
                    break

    return FileProfileStats(
        total_rules=total,
        app_rules=app_rules,
        bettertext_rules=bettertext_rules,
        hugeicons_rules=hugeicons_rules,
        dead_legacy_counts=dict(dead_counts.most_common()),
        startup_noise_counts=dict(noise_counts.most_common()),
    )


def verify_profiles(
    baseline_lines: list[str],
    startup_lines: list[str],
) -> tuple[ProfileStats, list[str]]:
    baseline_stats = _analyze_lines(baseline_lines, check_startup_noise=False)
    startup_stats = _analyze_lines(startup_lines, check_startup_noise=True)
    errors: list[str] = []

    if baseline_stats.total_rules == 0:
        errors.append("baseline-prof.txt has 0 rules.")
    if startup_stats.total_rules == 0:
        errors.append("startup-prof.txt has 0 rules.")

    if baseline_stats.app_rules == 0:
        errors.append(f"baseline-prof.txt has 0 `{REQUIRED_APP_PREFIX}` rules.")
    if startup_stats.app_rules == 0:
        errors.append(f"startup-prof.txt has 0 `{REQUIRED_APP_PREFIX}` rules.")

    if baseline_stats.dead_legacy_total > 0:
        top = ", ".join(
            f"{prefix}={count}"
            for prefix, count in list(baseline_stats.dead_legacy_counts.items())[:5]
        )
        errors.append(
            f"baseline-prof.txt contains {baseline_stats.dead_legacy_total} dead legacy rule(s): {top}"
        )
    if startup_stats.dead_legacy_total > 0:
        top = ", ".join(
            f"{prefix}={count}"
            for prefix, count in list(startup_stats.dead_legacy_counts.items())[:5]
        )
        errors.append(
            f"startup-prof.txt contains {startup_stats.dead_legacy_total} dead legacy rule(s): {top}"
        )

    if startup_stats.startup_noise_total > 0:
        top = ", ".join(
            f"{prefix}={count}"
            for prefix, count in startup_stats.startup_noise_counts.items()
        )
        errors.append(
            f"startup-prof.txt contains {startup_stats.startup_noise_total} non-hot noise rule(s): {top}"
        )

    if (
        baseline_stats.total_rules > 0
        and startup_stats.total_rules >= baseline_stats.total_rules
    ):
        errors.append(
            f"startup-prof.txt ({startup_stats.total_rules:,} rules) must be strictly smaller "
            f"than baseline-prof.txt ({baseline_stats.total_rules:,} rules)."
        )

    return ProfileStats(baseline=baseline_stats, startup=startup_stats), errors


def _print_stats(label: str, s: FileProfileStats) -> None:
    print(
        f"  {label}: total={s.total_rules:,}, app/androidrik={s.app_rules:,}, "
        f"bettertext={s.bettertext_rules:,}, hugeicons={s.hugeicons_rules:,}, "
        f"dead_legacy={s.dead_legacy_total:,}, startup_noise={s.startup_noise_total:,}"
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Verify Baseline Profile and Startup Profile freshness and hygiene."
    )
    parser.add_argument("--baseline", default=DEFAULT_BASELINE_PATH)
    parser.add_argument("--startup", default=DEFAULT_STARTUP_PATH)
    args = parser.parse_args(argv)

    baseline_path = Path(args.baseline)
    startup_path = Path(args.startup)
    if not baseline_path.is_file():
        print(f"Missing baseline profile: {baseline_path}", file=sys.stderr)
        return 1
    if not startup_path.is_file():
        print(f"Missing startup profile: {startup_path}", file=sys.stderr)
        return 1

    baseline_lines = baseline_path.read_text(encoding="utf-8", errors="ignore").splitlines()
    startup_lines = startup_path.read_text(encoding="utf-8", errors="ignore").splitlines()
    stats, errors = verify_profiles(baseline_lines, startup_lines)

    print("Baseline / Startup Profile check:")
    _print_stats("baseline-prof.txt", stats.baseline)
    _print_stats("startup-prof.txt ", stats.startup)

    if errors:
        print("Profile verification FAILED:", file=sys.stderr)
        for err in errors:
            print(f"  * {err}", file=sys.stderr)
        return 1

    print("Profile verification PASSED.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
