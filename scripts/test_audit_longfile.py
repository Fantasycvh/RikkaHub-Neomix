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


if __name__ == "__main__":
    unittest.main()
