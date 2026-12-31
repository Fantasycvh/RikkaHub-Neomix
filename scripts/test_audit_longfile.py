"""audit_longfile.py 的回归用例（不依赖真实仓库内容，全部在临时目录里造 fixture）。"""
import json
import tempfile
import unittest
from pathlib import Path

import audit_longfile as audit


class LongFileAuditTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)

    def source_file(self, lines, path="app/src/main/java/Fixture.kt", trailing_newline=True):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        body = "\n".join(f"// line {index}" for index in range(1, lines + 1))
        if trailing_newline:
            body += "\n"
        target.write_text(body, encoding="utf-8")
        return target

    def write_decisions(self, exclude=None, verdicts=None):
        (self.root / "scripts").mkdir(parents=True, exist_ok=True)
        (self.root / "scripts" / "longfile_decisions.json").write_text(
            json.dumps(
                {"version": 1, "exclude": exclude or [], "verdicts": verdicts or {}},
                ensure_ascii=False,
            ),
            encoding="utf-8",
        )

    def scan(self, **kwargs):
        hits, _ = audit.scan(str(self.root), **kwargs)
        return hits

    # ---- 阈值 ----
    def test_threshold_is_inclusive(self):
        self.source_file(80, "app/src/main/java/AtLimit.kt")
        self.source_file(79, "app/src/main/java/BelowLimit.kt")
        hits = self.scan(threshold=80)
        self.assertEqual([hit.path for hit in hits], ["app/src/main/java/AtLimit.kt"])

    def test_line_count_matches_wc_for_missing_trailing_newline(self):
        path = self.source_file(3, "app/src/main/java/NoNewline.kt", trailing_newline=False)
        self.assertEqual(audit.count_lines(str(path)), 3)

    def test_extension_filter_skips_docs_and_binaries(self):
        self.source_file(100, "app/src/main/java/Ok.kt")
        self.source_file(100, "docs/huge.md")
        hits = self.scan(threshold=50)
        self.assertEqual(len(hits), 1)

    # ---- 排除 ----
    def test_build_and_cache_dirs_never_scanned(self):
        self.source_file(200, "build/generated/Big.kt")
        self.source_file(200, "node_modules/pkg/index.js")
        self.assertEqual(self.scan(threshold=50), [])

    def test_test_sources_excluded_by_default(self):
        self.source_file(200, "app/src/test/java/BigTest.kt")
        self.assertEqual(self.scan(threshold=50), [])
        hits = self.scan(threshold=50, include_tests=True)
        self.assertEqual([hit.path for hit in hits], ["app/src/test/java/BigTest.kt"])

    def test_exclude_dir_prefix_and_glob(self):
        self.source_file(200, "material3/material-color-utilities/Spec.kt")
        self.source_file(200, "app/src/main/assets/third.min.js")
        self.write_decisions(
            exclude=["material3/material-color-utilities/", "app/src/main/assets/*.js"]
        )
        self.assertEqual(self.scan(threshold=50), [])

    def test_exclusion_does_not_swallow_sibling_path(self):
        """前缀排除只认完整目录段，`foo/` 不该把 `foobar/` 一起吞掉。"""
        self.source_file(200, "vendor-lib/Keep.kt")
        self.write_decisions(exclude=["vendor/"])
        hits = self.scan(threshold=50)
        self.assertEqual([hit.path for hit in hits], ["vendor-lib/Keep.kt"])

    # ---- 裁决台账 ----
    def test_verdict_applied_and_pending_otherwise(self):
        self.source_file(200, "app/src/main/java/Kept.kt")
        self.source_file(200, "app/src/main/java/Pending.kt")
        self.write_decisions(
            verdicts={
                "app/src/main/java/Kept.kt": {
                    "verdict": "keep",
                    "reason": "契约注释承载在文件里",
                    "decided": "2026-12-05",
                }
            }
        )
        hits = self.scan(threshold=50)
        by_path = {hit.path: hit for hit in hits}
        self.assertEqual(by_path["app/src/main/java/Kept.kt"].verdict, "keep")
        self.assertFalse(by_path["app/src/main/java/Kept.kt"].pending)
        self.assertTrue(by_path["app/src/main/java/Pending.kt"].pending)

    def test_missing_decisions_file_is_not_an_error(self):
        self.source_file(200, "app/src/main/java/Pending.kt")
        hits = self.scan(threshold=50)
        self.assertTrue(hits and hits[0].pending)

    # ---- 渲染 ----
    def test_markdown_lists_pending_and_verdict(self):
        self.source_file(200, "app/src/main/java/Kept.kt")
        self.source_file(300, "app/src/main/java/Pending.kt")
        self.write_decisions(
            verdicts={"app/src/main/java/Kept.kt": {"verdict": "keep", "reason": "理由"}}
        )
        text = audit.render_markdown(self.scan(threshold=50), 50, str(self.root))
        self.assertIn("| 300 | P3 | `app/src/main/java/Pending.kt` | 待裁决 | — |", text)
        self.assertIn("`app/src/main/java/Kept.kt` | keep | 理由", text)

    def test_tiers(self):
        self.assertEqual(audit.tier_of(3200), "P1")
        self.assertEqual(audit.tier_of(1500), "P2")
        self.assertEqual(audit.tier_of(800), "P3")

    # ---- 退出码 ----
    def test_fail_on_new_returns_one_when_pending(self):
        self.source_file(200, "app/src/main/java/Pending.kt")
        code = audit.main(["audit_longfile.py", str(self.root), "--threshold", "50",
                           "--fail-on-new"])
        self.assertEqual(code, 1)

    def test_fail_on_new_returns_zero_when_all_decided(self):
        self.source_file(200, "app/src/main/java/Kept.kt")
        self.write_decisions(
            verdicts={"app/src/main/java/Kept.kt": {"verdict": "keep", "reason": "理由"}}
        )
        code = audit.main(["audit_longfile.py", str(self.root), "--threshold", "50",
                           "--fail-on-new"])
        self.assertEqual(code, 0)

    # ---- 基线棘轮（--baseline / --write-baseline） ----
    def write_baseline(self, pending, version=1, threshold=50, name="baseline.json"):
        path = self.root / name
        path.write_text(
            json.dumps({"version": version, "threshold": threshold, "pending": pending},
                       ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )
        return path

    def run_main(self, argv):
        import contextlib
        import io
        with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            return audit.main(["audit_longfile.py", str(self.root)] + argv)

    def test_baseline_passes_when_pending_is_subset_of_baseline(self):
        self.source_file(200, "app/src/main/java/Pending.kt")
        baseline = self.write_baseline(["app/src/main/java/Pending.kt", "app/src/main/java/Gone.kt"])
        self.assertEqual(self.run_main(["--threshold", "50", "--fail-on-new", "--baseline", str(baseline)]), 0)

    def test_baseline_fails_when_a_new_pending_appears(self):
        self.source_file(200, "app/src/main/java/Pending.kt")
        self.source_file(200, "app/src/main/java/NewPending.kt")
        baseline = self.write_baseline(["app/src/main/java/Pending.kt"])
        self.assertEqual(self.run_main(["--threshold", "50", "--fail-on-new", "--baseline", str(baseline)]), 1)

    def test_fail_on_new_without_baseline_still_requires_zero_pending(self):
        self.source_file(200, "app/src/main/java/Pending.kt")
        self.assertEqual(self.run_main(["--threshold", "50", "--fail-on-new"]), 1)

    def test_baseline_fails_closed_when_missing_or_invalid(self):
        self.source_file(200, "app/src/main/java/Pending.kt")
        missing = self.root / "missing-baseline.json"
        self.assertEqual(self.run_main(["--threshold", "50", "--fail-on-new", "--baseline", str(missing)]), 1)

        bad_version = self.write_baseline(["app/src/main/java/Pending.kt"], version=2, name="v2.json")
        self.assertEqual(self.run_main(["--threshold", "50", "--fail-on-new", "--baseline", str(bad_version)]), 1)

        bad_threshold = self.write_baseline(["app/src/main/java/Pending.kt"], threshold=999, name="t.json")
        self.assertEqual(self.run_main(["--threshold", "50", "--fail-on-new", "--baseline", str(bad_threshold)]), 1)

        not_json = self.root / "broken.json"
        not_json.write_text("{not json", encoding="utf-8")
        self.assertEqual(self.run_main(["--threshold", "50", "--fail-on-new", "--baseline", str(not_json)]), 1)

        wrong_shape = self.root / "shape.json"
        wrong_shape.write_text(json.dumps({"version": 1, "threshold": 50, "pending": "x"}), encoding="utf-8")
        self.assertEqual(self.run_main(["--threshold", "50", "--fail-on-new", "--baseline", str(wrong_shape)]), 1)

    def test_write_baseline_succeeds_with_pending_and_keeps_decisions_untouched(self):
        self.source_file(200, "app/src/main/java/PendingB.kt")
        self.source_file(200, "app/src/main/java/PendingA.kt")
        self.source_file(200, "app/src/main/java/Kept.kt")
        self.write_decisions(
            verdicts={"app/src/main/java/Kept.kt": {"verdict": "keep", "reason": "理由"}}
        )
        decisions_path = self.root / "scripts" / "longfile_decisions.json"
        decisions_before = decisions_path.read_bytes()
        out = self.root / "scripts" / "baseline.json"

        code = self.run_main(["--threshold", "50", "--write-baseline", str(out)])
        self.assertEqual(code, 0)
        data = json.loads(out.read_text(encoding="utf-8"))
        self.assertEqual(data["version"], 1)
        self.assertEqual(data["threshold"], 50)
        self.assertEqual(
            data["pending"],
            ["app/src/main/java/PendingA.kt", "app/src/main/java/PendingB.kt"],
        )
        self.assertTrue(out.read_text(encoding="utf-8").endswith("\n"))
        self.assertEqual(decisions_path.read_bytes(), decisions_before)
        # 写出的基线可直接用于棘轮并放行
        self.assertEqual(
            self.run_main(["--threshold", "50", "--fail-on-new", "--baseline", str(out)]),
            0,
        )

    def test_invalid_option_combinations_return_exit_two(self):
        self.source_file(200, "app/src/main/java/Pending.kt")
        baseline = self.write_baseline(["app/src/main/java/Pending.kt"])
        out = self.root / "out.json"
        self.assertEqual(
            self.run_main(["--threshold", "50", "--write-baseline", str(out), "--fail-on-new"]),
            2,
        )
        self.assertEqual(
            self.run_main(["--threshold", "50", "--write-baseline", str(out), "--baseline", str(baseline)]),
            2,
        )
        self.assertEqual(
            self.run_main(["--threshold", "50", "--baseline", str(baseline)]),
            2,
        )
        self.assertFalse(out.exists())

    def test_missing_root_cannot_pass_or_overwrite_baseline(self):
        baseline = self.write_baseline(["keep.kt"])
        before = baseline.read_bytes()
        for flags in (["--fail-on-new", "--baseline"], ["--write-baseline"]):
            rc = audit.main(["audit_longfile.py", str(self.root / "missing"), "--threshold", "50",
                             *flags, str(baseline)])
            self.assertNotEqual(rc, 0)
            self.assertEqual(baseline.read_bytes(), before)

    def test_missing_option_values_and_typos_cannot_disable_the_gate(self):
        for flags in (["--format", "--fail-on-new"], ["--baseline", "--fail-on-new"],
                      ["--threshold", "bad"], ["--fail-on-new", "--basline=missing"]):
            self.assertEqual(self.run_main(flags), 2, flags)

    def test_baseline_cannot_overwrite_decisions(self):
        self.write_decisions(verdicts={})
        path = self.root / "scripts" / "longfile_decisions.json"
        before = path.read_bytes()
        self.assertNotEqual(self.run_main(["--write-baseline", str(path)]), 0)
        self.assertEqual(path.read_bytes(), before)

if __name__ == "__main__":
    unittest.main()
