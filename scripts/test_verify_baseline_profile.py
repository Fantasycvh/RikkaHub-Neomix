#!/usr/bin/env python3
"""Unit tests for scripts/verify_baseline_profile.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import verify_baseline_profile as vbp  # noqa: E402


class VerifyBaselineProfileTest(unittest.TestCase):
    def test_valid_purified_profiles_pass(self) -> None:
        startup = [
            "# comment",
            "Lapp/androidrik/rikkahub/RikkaHubApp;",
            "SPLapp/androidrik/rikkahub/RouteActivity;->onCreate(Landroid/os/Bundle;)V",
            "Lme/rerere/bettertext/text/TextLayout;",
            "Lme/rerere/hugeicons/HugeIcons;",
        ]
        baseline = startup + [
            "Lapp/androidrik/rikkahub/ui/pages/chat/ChatListKt;",
            "SPLapp/androidrik/rikkahub/data/ai/GenerationHandler;->generateText()V",
        ]
        stats, errors = vbp.verify_profiles(baseline, startup)
        self.assertEqual([], errors)
        self.assertEqual(2, stats.startup.app_rules)
        self.assertEqual(4, stats.baseline.app_rules)
        self.assertEqual(1, stats.startup.bettertext_rules)
        self.assertEqual(1, stats.startup.hugeicons_rules)
        self.assertEqual(0, stats.baseline.dead_legacy_total)
        self.assertEqual(0, stats.startup.startup_noise_total)

    def test_legacy_dead_prefixes_fail(self) -> None:
        startup = [
            "Lapp/androidrik/rikkahub/RikkaHubApp;",
            "Lme/rerere/rikkahub/MainActivity;",
        ]
        baseline = startup + [
            "Lme/rerere/ai/Provider;",
            "Lme/rerere/highlight/Highlighter;",
            "Lapp/androidrik/rikkahub/ui/pages/chat/ChatPageKt;",
        ]
        stats, errors = vbp.verify_profiles(baseline, startup)
        self.assertEqual(1, stats.startup.dead_legacy_total)
        self.assertEqual(3, stats.baseline.dead_legacy_total)
        self.assertTrue(any("baseline-prof.txt contains 3 dead legacy" in e for e in errors))
        self.assertTrue(any("startup-prof.txt contains 1 dead legacy" in e for e in errors))

    def test_zero_app_rules_fail(self) -> None:
        startup = ["Landroidx/activity/ComponentActivity;"]
        baseline = startup + ["Landroidx/compose/runtime/Composer;"]
        _, errors = vbp.verify_profiles(baseline, startup)
        self.assertTrue(any("baseline-prof.txt has 0 `Lapp/androidrik/`" in e for e in errors))
        self.assertTrue(any("startup-prof.txt has 0 `Lapp/androidrik/`" in e for e in errors))

    def test_startup_not_smaller_than_baseline_fails(self) -> None:
        rules = [
            "Lapp/androidrik/rikkahub/RikkaHubApp;",
            "Lapp/androidrik/rikkahub/RouteActivity;",
        ]
        _, errors = vbp.verify_profiles(rules, rules)
        self.assertTrue(any("strictly smaller" in e for e in errors))

    def test_startup_noise_prefixes_fail(self) -> None:
        startup = [
            "Lapp/androidrik/rikkahub/RikkaHubApp;",
            "Landroidx/profileinstaller/ProfileInstallerInitializer;",
            "Landroidx/tracing/Trace;",
        ]
        baseline = startup + [
            "Lapp/androidrik/rikkahub/ui/pages/chat/ChatListKt;",
            "Lapp/androidrik/rikkahub/ui/pages/chat/ChatInputKt;",
        ]
        stats, errors = vbp.verify_profiles(baseline, startup)
        self.assertEqual(2, stats.startup.startup_noise_total)
        self.assertTrue(any("non-hot noise" in e for e in errors))


if __name__ == "__main__":
    unittest.main()
