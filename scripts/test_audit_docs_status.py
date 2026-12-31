"""audit_docs_status.py 的回归用例（不依赖真实仓库内容，全部在临时目录里造 fixture）。"""
import json
import tempfile
import unittest
from pathlib import Path

import audit_docs_status as audit


class DocsStatusAuditTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        (self.root / "docs").mkdir()

    def doc(self, text, path="docs/page.md"):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf-8")
        return target

    def code(self, lines, path="app/src/main/java/Fixture.kt"):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text("\n".join(f"// {i}" for i in range(lines)) + "\n", encoding="utf-8")

    def write_ignore(self, data):
        (self.root / "scripts").mkdir(parents=True, exist_ok=True)
        (self.root / "scripts" / "docs_status_ignore.json").write_text(
            json.dumps(data), encoding="utf-8"
        )

    def kinds(self):
        return [(f.kind, f.ref) for f in audit.scan(str(self.root))]

    # ---- L：相对链接 ----
    def test_dead_relative_link_reported(self):
        self.doc("[x](missing.md)")
        self.assertEqual(self.kinds(), [("L", "missing.md")])

    def test_live_relative_link_not_reported(self):
        self.doc("[x](other.md)")
        self.doc("hello", "docs/other.md")
        self.assertEqual(self.kinds(), [])

    def test_live_media_anchor_and_external_links_ignored(self):
        self.doc("![img](pic.png) [a](#anchor) [b](https://example.com/x.md)")
        (self.root / "docs" / "pic.png").write_bytes(b"png")
        self.assertEqual(self.kinds(), [])

    def test_dead_image_reported(self):
        self.doc("![img](missing.png)")
        self.assertEqual([k for k, _ in self.kinds()], ["L"])

    def test_file_uri_link_reported(self):
        self.doc("[x](file:///d:/some/where/Foo.kt#L1)")
        self.assertEqual([k for k, _ in self.kinds()], ["L"])

    def test_link_inside_code_fence_ignored(self):
        self.doc("```\n[x](missing.md)\n```\n")
        self.assertEqual(self.kinds(), [])

    def test_link_inside_inline_code_ignored(self):
        self.doc("协议里写 `[citation](id)` 这种形式")
        self.assertEqual(self.kinds(), [])

    # ---- P：路径引用 ----
    def test_root_guide_tracks_module_moves(self):
        guide = self.root / "AGENTS.md"
        guide.write_text("See \x60app/src/main/java/Gone.kt\x60", encoding="utf-8")
        self.assertEqual(self.kinds(), [("P", "app/src/main/java/Gone.kt")])
        self.code(5)
        guide.write_text("See \x60app/src/main/java/Fixture.kt\x60", encoding="utf-8")
        self.assertEqual(self.kinds(), [])

    def test_dead_full_repo_path_reported(self):
        self.doc("见 `app/src/main/java/Gone.kt`。")
        self.assertEqual(self.kinds(), [("P", "app/src/main/java/Gone.kt")])

    def test_live_full_repo_path_not_reported(self):
        self.code(5)
        self.doc("见 `app/src/main/java/Fixture.kt`。")
        self.assertEqual(self.kinds(), [])

    def test_module_shorthand_path_skipped(self):
        self.doc("见 `ai/core/Usage.kt` 与 `app/.../Foo.kt`。")
        self.assertEqual(self.kinds(), [])

    def test_sql_style_planned_file_skipped(self):
        self.doc("| 7 | `speech/src/test/java/NewTest.kt`（新） | 照模板 |")
        self.assertEqual(self.kinds(), [])

    def test_removed_reference_with_marker_skipped(self):
        self.doc("`app/src/main/java/Removed.kt`（已于 `abc1234` 移除）")
        self.assertEqual(self.kinds(), [])

    # ---- N：行号 ----
    def test_line_overflow_reported(self):
        self.code(10)
        self.doc("见 `app/src/main/java/Fixture.kt:318`。")
        self.assertEqual([k for k, _ in self.kinds()], ["N"])

    def test_line_within_range_not_reported(self):
        self.code(10)
        self.doc("见 `app/src/main/java/Fixture.kt:5`。")
        self.assertEqual(self.kinds(), [])

    # ---- 忽略配置 ----
    def test_ignored_prefix_not_reported(self):
        self.write_ignore({"version": 1, "prefixes": [".tmp/", "changelog/"], "patterns": []})
        self.doc("见 `.tmp/notes/design-review.md` 与 [日志](../changelog/x.md)")
        self.assertEqual(self.kinds(), [])

    def test_doc_level_ignore_skips_paths_but_keeps_links(self):
        self.write_ignore({
            "version": 1, "prefixes": [], "patterns": [],
            "path_check_doc_ignore": ["docs/references/other-projects/*"],
        })
        self.doc("见 `docs/guide/README.md`，另见 [死链](missing.md)",
                 "docs/references/other-projects/peer.md")
        self.assertEqual([k for k, _ in self.kinds()], ["L"])

    # ---- 退出码 ----
    def test_strict_returns_one_on_dead_link(self):
        self.doc("[x](missing.md)")
        self.assertEqual(audit.main(["audit_docs_status.py", str(self.root), "--strict"]), 1)

    def test_default_exit_is_zero(self):
        self.doc("[x](missing.md)")
        self.assertEqual(audit.main(["audit_docs_status.py", str(self.root)]), 0)

    def run_main(self, argv):
        import contextlib
        import io
        with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            return audit.main(["audit_docs_status.py", str(self.root)] + argv)

    def test_strict_returns_one_on_line_overflow_only(self):
        self.code(10)
        self.doc("见 `app/src/main/java/Fixture.kt:9999`。")
        self.assertEqual(self.kinds(), [("N", "app/src/main/java/Fixture.kt:9999")])
        self.assertEqual(self.run_main(["--strict"]), 1)
        self.assertEqual(self.run_main([]), 0)

    def test_strict_ignores_dead_path_only(self):
        self.doc("见 `app/src/main/java/Missing.kt`。")
        self.assertEqual([k for k, _ in self.kinds()], ["P"])
        self.assertEqual(self.run_main(["--strict"]), 0)

    def test_strict_returns_zero_when_clean(self):
        self.code(10)
        self.doc("见 `app/src/main/java/Fixture.kt:5` 与 [ok](other.md)。")
        self.doc("ok", "docs/other.md")
        self.assertEqual(self.kinds(), [])
        self.assertEqual(self.run_main(["--strict"]), 0)

    def test_range_end_is_checked_and_unterminated_last_line_counts(self):
        self.doc("one\ntwo", "app/src/main/java/Fixture.kt")
        self.doc("`app/src/main/java/Fixture.kt:2` and `app/src/main/java/Fixture.kt:1-3`")
        self.assertEqual(self.kinds(), [("N", "app/src/main/java/Fixture.kt:1-3")])
        self.assertEqual(self.run_main(["--strict"]), 1)

    def test_public_entrypoints_and_unclosed_local_links_after_a_move(self):
        self.doc("[old](docs/moved.md)", "CONTRIBUTING.md")
        self.doc("[guide](../missing.md)", ".github/pull_request_template.md")
        self.doc("[old](drafts/old.md · [ok](page.md)\n[bad](other.md")
        self.assertCountEqual(self.kinds(), [
            ("L", "docs/moved.md"), ("L", "../missing.md"),
            ("L", "drafts/old.md"), ("L", "other.md"),
        ])

    def test_unclosed_link_before_chinese_punctuation_reported(self):
        self.doc("[a](missing1.md。 [b](missing2.md，\n[c](missing3.md：\n")
        self.assertEqual(sorted(r for k, r in self.kinds() if k == "L"),
                         ["missing1.md", "missing2.md", "missing3.md"])

    def test_valid_title_link_and_closed_anchor_not_flagged(self):
        self.doc('见 [ok](other.md "标题")。另见 [锚点](other.md#L1-L2)。')
        self.doc("one\ntwo\nthree\n", "docs/other.md")
        self.assertEqual(self.kinds(), [])

    def test_markdown_link_line_anchor_overflow_reported(self):
        self.code(10)
        self.doc("[x](../app/src/main/java/Fixture.kt#L9-L12) 与 [ok](../app/src/main/java/Fixture.kt#L2-L5)")
        self.assertEqual(self.kinds(), [("N", "../app/src/main/java/Fixture.kt#L9-L12")])
        self.assertEqual(self.run_main(["--strict"]), 1)

    def test_scan_covers_module_readmes_and_skips_skill_assets(self):
        self.doc("见 `app/src/main/java/Gone.kt` 与 [dead](../docs/missing.md)", "ai/README.md")
        self.doc("[dead](missing.md)", "app/src/main/assets/builtin_skills/x/README.md")
        self.doc("[dead](missing.md)", ".agents/skills/foo/README.md")
        self.assertCountEqual(self.kinds(), [
            ("L", "../docs/missing.md"), ("P", "app/src/main/java/Gone.kt"),
        ])

    def test_non_git_fallback_skips_local_scratch_and_build_dirs(self):
        self.doc("[dead](missing.md)", ".workbuddy/memory/note.md")
        self.doc("[dead](missing.md)", ".trae/documents/note.md")
        self.doc("[dead](missing.md)", "build/generated/README.md")
        self.assertEqual(self.kinds(), [])

    def test_format_without_a_value_cannot_eat_strict(self):
        self.doc("[dead](gone.md)")
        self.assertEqual(self.run_main(["--format", "--strict"]), 2)

if __name__ == "__main__":
    unittest.main()
