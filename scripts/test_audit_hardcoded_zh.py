"""audit_hardcoded_zh.py 的回归用例（临时目录造 fixture，以 subprocess 调真实脚本）。"""
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT_PATH = Path(__file__).resolve().parent / "audit_hardcoded_zh.py"
UI_PREFIX = "app/src/main/java/app/androidrik/rikkahub/ui"


def rel_ui(*parts):
    return "/".join((UI_PREFIX,) + parts)


class HardcodedZhAuditTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.scripts = self.root / "scripts"
        self.scripts.mkdir(parents=True)

    def kt(self, rel, content):
        target = self.root / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        return rel

    def write_baseline(self, mapping):
        (self.scripts / "hardcoded_zh_baseline.json").write_text(
            json.dumps(mapping, ensure_ascii=False), encoding="utf-8"
        )

    def write_exceptions(self, paths):
        (self.scripts / "hardcoded_zh_exceptions.json").write_text(
            json.dumps({"gate_exempt": paths}, ensure_ascii=False), encoding="utf-8"
        )

    def run_script(self, *extra):
        env = dict(os.environ, PYTHONIOENCODING="utf-8")
        return subprocess.run(
            [sys.executable, str(SCRIPT_PATH), str(self.root), *extra],
            capture_output=True, text=True, encoding="utf-8", env=env,
        )

    def run_json(self, *extra):
        result = self.run_script("--format", "json", *extra)
        return result, json.loads(result.stdout)

    def regression_paths(self, payload):
        return [item["path"].replace("\\", "/") for item in payload["gated_regressions"]]

    def test_setting_file_over_baseline_fails_strict(self):
        path = self.kt(
            rel_ui("pages", "setting", "Foo.kt"),
            'val label = "设置"\n',
        )
        self.write_baseline({path: 0})
        result, payload = self.run_json("--strict")
        self.assertEqual(result.returncode, 1)
        self.assertEqual(self.regression_paths(payload), [path])
        self.assertEqual(payload["gated_regressions"][0]["baseline"], 0)
        self.assertEqual(payload["gated_regressions"][0]["now"], 1)
        self.assertEqual(set(payload.keys()), {"scanned", "total", "files", "gated_regressions"})

    def test_assistant_detail_new_file_with_chinese_fails_strict(self):
        path = self.kt(
            rel_ui("pages", "assistant", "detail", "NewSection.kt"),
            'val label = "导入 JSON"\n',
        )
        self.write_baseline({})
        result, payload = self.run_json("--strict")
        self.assertEqual(result.returncode, 1)
        self.assertEqual(self.regression_paths(payload), [path])

    def test_components_ui_file_over_one_fails_strict(self):
        path = self.kt(
            rel_ui("components", "ui", "Widget.kt"),
            'val label = "中文"\n',
        )
        self.write_baseline({path: 0})
        result, payload = self.run_json("--strict")
        self.assertEqual(result.returncode, 1)
        self.assertEqual(self.regression_paths(payload), [path])

    def test_exempt_file_is_allowed_through_gate(self):
        path = self.kt(
            rel_ui("pages", "assistant", "detail", "KeywordData.kt"),
            'val label = "关键词"\n',
        )
        self.write_baseline({})
        self.write_exceptions([path])
        result, payload = self.run_json("--strict")
        self.assertEqual(result.returncode, 0)
        self.assertEqual(payload["gated_regressions"], [])

    def test_non_gated_directory_is_reported_but_not_blocked(self):
        path = self.kt(
            rel_ui("service", "Foo.kt"),
            'val label = "中文"\n',
        )
        self.write_baseline({path: 0})
        result, payload = self.run_json("--strict")
        self.assertEqual(result.returncode, 0)
        self.assertEqual(payload["gated_regressions"], [])
        counts = {k.replace("\\", "/"): v for k, v in payload["files"].items()}
        self.assertEqual(counts[path], 1)

    def test_without_strict_regression_is_listed_but_exit_zero(self):
        path = self.kt(
            rel_ui("components", "ui", "Widget.kt"),
            'val label = "中文"\n',
        )
        self.write_baseline({path: 0})
        result, payload = self.run_json()
        self.assertEqual(result.returncode, 0)
        self.assertEqual(self.regression_paths(payload), [path])

    def test_no_cjk_strings_or_only_comments_count_zero(self):
        self.kt(
            rel_ui("pages", "setting", "Clean.kt"),
            'val label = "Hello"\n// 中文注释\n/* 中文块注释 */\n',
        )
        self.write_baseline({})
        result, payload = self.run_json("--strict")
        self.assertEqual(result.returncode, 0)
        self.assertEqual(payload["total"], 0)
        self.assertEqual(payload["files"], {})
        self.assertEqual(payload["gated_regressions"], [])

    def test_strict_check_cannot_rewrite_its_own_baseline(self):
        self.kt(rel_ui("components", "ui", "Widget.kt"), 'val label = "新标签"\n')
        self.write_baseline({})
        baseline = self.scripts / "hardcoded_zh_baseline.json"
        before = baseline.read_bytes()
        self.assertEqual(self.run_script("--strict", "--write-baseline").returncode, 2)
        self.assertEqual(baseline.read_bytes(), before)

    def test_inline_composable_and_preview_in_a_comment_are_not_exempt(self):
        path = self.kt(
            rel_ui("components", "ui", "Widget.kt"),
            '@Composable fun Label() { Text("中文") }\n'
            'val action = "打开" // @Preview\n'
            'val another = "取消"\n',
        )
        result, payload = self.run_json("--strict")
        self.assertEqual(result.returncode, 1)
        self.assertEqual(self.regression_paths(payload), [path])
        self.assertEqual(payload["gated_regressions"][0]["now"], 3)

    def test_expression_preview_does_not_hide_the_next_function(self):
        self.kt(
            rel_ui("pages", "assistant", "detail", "Demo.kt"),
            '@Preview\n@Composable fun PreviewLabel() = Text("预览")\n'
            'fun label() = "中文"\n',
        )
        result, payload = self.run_json("--strict")
        self.assertEqual(result.returncode, 1)
        self.assertEqual(payload["total"], 1)

if __name__ == "__main__":
    unittest.main()
