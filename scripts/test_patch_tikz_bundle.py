"""Regression tests for bundle output safety, collision checks, shims, and offline checks."""
import contextlib
import io
import os
import tarfile
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import patch_tikz_bundle as patcher


class PatchTikzBundleTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.bundle = self.root / "bundle.tikzbundle"

    def write_bundle(self, files):
        with tarfile.open(self.bundle, "w:gz") as tar:
            for name, content in files.items():
                member = tarfile.TarInfo(name)
                member.size = len(content)
                member.mode = 0o640
                member.mtime = 123
                tar.addfile(member, io.BytesIO(content))

    def required_names(self):
        return patcher.expected_names()

    def test_same_path_is_rejected_without_changing_the_bundle(self):
        self.write_bundle({"original.tfm": os.urandom(2 * 1024 * 1024)})
        original = self.bundle.read_bytes()
        with self.assertRaisesRegex(ValueError, "different files"):
            patcher.patch(self.bundle, self.bundle, {"new.tfm": b"new"})
        self.assertEqual(original, self.bundle.read_bytes())

    def test_normalized_alias_is_rejected_without_changing_the_bundle(self):
        self.write_bundle({"original.tfm": b"original"})
        original = self.bundle.read_bytes()
        subdirectory = self.root / "subdir"
        subdirectory.mkdir()
        alias = subdirectory / ".." / self.bundle.name
        with self.assertRaisesRegex(ValueError, "different files"):
            patcher.patch(self.bundle, alias, {"new.tfm": b"new"})
        self.assertEqual(original, self.bundle.read_bytes())

    def test_hard_link_is_rejected_without_changing_the_bundle(self):
        self.write_bundle({"original.tfm": b"original"})
        original = self.bundle.read_bytes()
        alias = self.root / "alias.tikzbundle"
        try:
            os.link(self.bundle, alias)
        except OSError as error:
            self.skipTest(f"Hard links unavailable: {error}")
        with self.assertRaisesRegex(ValueError, "different files"):
            patcher.patch(self.bundle, alias, {"new.tfm": b"new"})
        self.assertEqual(original, self.bundle.read_bytes())

    def test_separate_output_preserves_original_entries_and_adds_only_missing_files(self):
        self.write_bundle({"original.tfm": b"original"})
        original = self.bundle.read_bytes()
        output = self.root / "patched.tikzbundle"
        patcher.patch(self.bundle, output, {"original.tfm": b"replacement", "new.tfm": b"new"})
        self.assertEqual(original, self.bundle.read_bytes())
        with tarfile.open(output, "r:gz") as tar:
            self.assertEqual(["original.tfm", "new.tfm"], tar.getnames())
            self.assertEqual(b"original", tar.extractfile("original.tfm").read())
            self.assertEqual(b"new", tar.extractfile("new.tfm").read())
            self.assertEqual(0o640, tar.getmember("original.tfm").mode)
            self.assertEqual(123, tar.getmember("original.tfm").mtime)

    def test_cli_rejects_same_output_before_collecting_or_creating_cache(self):
        self.write_bundle({"original.tfm": b"original"})
        original = self.bundle.read_bytes()
        cache = self.root / "empty-cache"
        with mock.patch("sys.argv", [
            "patch_tikz_bundle.py", "--bundle", str(self.bundle), "--output", str(self.bundle)
        ]), mock.patch.object(patcher, "CACHE", cache), mock.patch.object(patcher, "collect_grouped") as collect, \
                contextlib.redirect_stderr(io.StringIO()) as stderr, self.assertRaises(SystemExit) as exit_result:
            patcher.main()
        self.assertEqual(2, exit_result.exception.code)
        self.assertIn("different files", stderr.getvalue())
        collect.assert_not_called()
        self.assertFalse(cache.exists())
        self.assertEqual(original, self.bundle.read_bytes())

    def test_merge_entry_detects_content_collision(self):
        files = {}
        origins = {}
        patcher._merge_entry(files, origins, "foo.sty", b"aaa", "a.tar.xz")
        patcher._merge_entry(files, origins, "foo.sty", b"aaa", "b.tar.xz")
        with self.assertRaisesRegex(ValueError, "Filename collision"):
            patcher._merge_entry(files, origins, "foo.sty", b"bbb", "c.tar.xz")

    def test_runtime_member_filter_excludes_docs_and_keeps_xypic_fonts(self):
        self.assertTrue(patcher._is_runtime_member("circuitikz.tar.xz", "tex/latex/circuitikz/circuitikz.sty"))
        self.assertFalse(patcher._is_runtime_member("circuitikz.tar.xz", "doc/latex/circuitikz/manual.pdf"))
        self.assertFalse(patcher._is_runtime_member("tikz-feynman.tar.xz", "tex/latex/tikz-feynman/tikzfeynman.lua"))
        self.assertTrue(patcher._is_runtime_member("xypic.tar.xz", "fonts/type1/public/xypic/xyatip10.pfb"))
        self.assertTrue(patcher._is_runtime_member("xypic.tar.xz", "fonts/tfm/public/xypic/xyatip10.tfm"))
        self.assertFalse(patcher._is_runtime_member("other.tar.xz", "fonts/type1/public/other/foo.pfb"))

    def test_shims_provide_expected_packages(self):
        for pkg in ("ctex", "xeCJK", "fontspec", "expl3"):
            text = patcher.SHIMS[f"{pkg}.sty"].decode("utf-8")
            self.assertIn(f"\\ProvidesPackage{{{pkg}}}", text)

    def check_offline(self):
        cache = self.root / "empty-cache"
        with mock.patch.object(patcher, "CACHE", cache), mock.patch.object(
            patcher.urllib.request, "urlopen", side_effect=AssertionError("check must be offline")
        ) as download, contextlib.redirect_stdout(io.StringIO()) as stdout:
            result = patcher.check(self.bundle)
        download.assert_not_called()
        self.assertFalse(cache.exists())
        return result, stdout.getvalue()

    def test_complete_bundle_passes_without_network_or_download_cache(self):
        self.write_bundle({name: b"fixture" for name in self.required_names()})
        result, output = self.check_offline()
        self.assertEqual(0, result)
        self.assertEqual("missing: none\n", output)

    def test_missing_names_are_reported_offline_in_sorted_order(self):
        missing = {"cmr9.tfm", "msbm9.pfb", "notosanssc-bold.otf"}
        self.write_bundle({name: b"fixture" for name in self.required_names() - missing})
        result, output = self.check_offline()
        self.assertEqual(3, result)
        self.assertEqual("missing: cmr9.tfm, msbm9.pfb, notosanssc-bold.otf\n", output)

    def test_cli_check_exit_code_matches_missing_files_offline(self):
        for complete in (False, True):
            with self.subTest(complete=complete):
                self.write_bundle({name: b"fixture" for name in self.required_names()} if complete else {})
                with mock.patch("sys.argv", ["patch_tikz_bundle.py", "--bundle", str(self.bundle), "--check"]), \
                        mock.patch.object(patcher.urllib.request, "urlopen", side_effect=AssertionError("offline")), \
                        mock.patch.object(patcher, "CACHE", self.root / "empty-cache"), \
                        contextlib.redirect_stdout(io.StringIO()), self.assertRaises(SystemExit) as exit_result:
                    patcher.main()
                self.assertEqual(0 if complete else 1, exit_result.exception.code)


if __name__ == "__main__":
    unittest.main()
