#!/usr/bin/env python3
"""Unit tests for scripts/verify_dex_method_size.py."""

from __future__ import annotations

import hashlib
import struct
import sys
import tempfile
import unittest
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import verify_dex_method_size as vdms  # noqa: E402


def _uleb128(value: int) -> bytes:
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def _mutf8_item(text: str) -> bytes:
    encoded = text.encode("utf-8")
    return _uleb128(len(text)) + encoded + b"\x00"


def _build_synthetic_dex(class_desc: str, method_name: str, insns_size: int, regs: int = 8) -> bytes:
    """Build a minimal valid DEX binary containing one class with one direct method."""
    strings = sorted([class_desc, "V", method_name])
    s_idx = {s: i for i, s in enumerate(strings)}

    header_size = 0x70
    string_ids_off = header_size
    type_ids_off = string_ids_off + len(strings) * 4
    proto_ids_off = type_ids_off + 2 * 4  # [class_desc, "V"]
    method_ids_off = proto_ids_off + 12
    class_defs_off = method_ids_off + 8
    data_off = class_defs_off + 32

    data_buf = bytearray()

    def align4() -> None:
        while (data_off + len(data_buf)) % 4 != 0:
            data_buf.append(0)

    string_offs: list[int] = []
    for s in strings:
        string_offs.append(data_off + len(data_buf))
        data_buf.extend(_mutf8_item(s))

    align4()
    code_off = data_off + len(data_buf)
    insns_bytes = b"\x00\x00" * insns_size
    data_buf.extend(struct.pack("<HHHHII", regs, 0, 0, 0, 0, insns_size))
    data_buf.extend(insns_bytes)

    class_data_off = data_off + len(data_buf)
    data_buf.extend(_uleb128(0))  # static_fields
    data_buf.extend(_uleb128(0))  # instance_fields
    data_buf.extend(_uleb128(1))  # direct_methods
    data_buf.extend(_uleb128(0))  # virtual_methods
    data_buf.extend(_uleb128(0))  # method_idx_diff
    data_buf.extend(_uleb128(0x0001))  # access_flags (public)
    data_buf.extend(_uleb128(code_off))

    class_type_idx = 0 if class_desc < "V" else 1
    void_type_idx = 1 - class_type_idx

    body = bytearray()
    body.extend(struct.pack("<" + "I" * len(strings), *string_offs))
    type_list = sorted([class_desc, "V"])
    body.extend(struct.pack("<II", s_idx[type_list[0]], s_idx[type_list[1]]))
    body.extend(struct.pack("<III", s_idx["V"], void_type_idx, 0))
    body.extend(struct.pack("<HHI", class_type_idx, 0, s_idx[method_name]))
    body.extend(
        struct.pack(
            "<IIIIIIII",
            class_type_idx,
            0x0001,
            0xFFFFFFFF,
            0,
            0,
            0,
            class_data_off,
            0,
        )
    )
    body.extend(data_buf)

    file_size = header_size + len(body)
    header = bytearray(header_size)
    header[0:8] = b"dex\n035\x00"
    struct.pack_into("<I", header, 32, file_size)
    struct.pack_into("<I", header, 36, header_size)
    struct.pack_into("<I", header, 40, 0x12345678)
    struct.pack_into("<II", header, 56, len(strings), string_ids_off)
    struct.pack_into("<II", header, 64, 2, type_ids_off)
    struct.pack_into("<II", header, 72, 1, proto_ids_off)
    struct.pack_into("<II", header, 88, 1, method_ids_off)
    struct.pack_into("<II", header, 96, 1, class_defs_off)
    struct.pack_into("<II", header, 104, len(body), data_off)

    raw = bytearray(header + body)
    raw[12:32] = hashlib.sha1(bytes(raw[32:])).digest()
    struct.pack_into("<I", raw, 8, zlib.adler32(bytes(raw[12:])) & 0xFFFFFFFF)
    return bytes(raw)


def _method(name: str, insns: int, is_app: bool = True, dex: str = "classes2.dex") -> vdms.DexMethod:
    return vdms.DexMethod(
        insns_size=insns,
        registers_size=32,
        obf_class="a",
        obf_method="b",
        dex_file=dex,
        canonical_name=name,
        display_name=name,
        is_app_owned=is_app,
    )


class VerifyDexMethodSizeTest(unittest.TestCase):
    def test_parse_dex_info_reads_insns_and_app_class_count(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            app_dex = Path(tmp) / "classes.dex"
            app_dex.write_bytes(_build_synthetic_dex("Lapp/androidrik/rikkahub/Sample;", "run", 1234, regs=12))
            total, app_count, methods = vdms.parse_dex_info(app_dex, min_insns=1000)
            self.assertEqual(1, total)
            self.assertEqual(1, app_count)
            self.assertEqual([(1234, 12, "app.androidrik.rikkahub.Sample", "run", "classes.dex")], methods)

            tp_dex = Path(tmp) / "classes2.dex"
            tp_dex.write_bytes(_build_synthetic_dex("Lorg/example/Lib;", "init", 12000))
            total2, app_count2, methods2 = vdms.parse_dex_info(tp_dex, min_insns=10000)
            self.assertEqual(1, total2)
            self.assertEqual(0, app_count2)
            self.assertEqual(1, len(methods2))
            self.assertEqual(12000, methods2[0][0])

    def test_deobfuscate_targets_skips_comments_picks_outermost_and_handles_merge(self) -> None:
        mapping = "\n".join(
            [
                "# compiler: R8",
                "app.androidrik.rikkahub.data.ai.Gen -> rx5:",
                "    # {\"id\":\"com.android.tools.r8.synthesized\"}",
                "    1:1:void kotlin.Helper.inlined():10:10 -> w",
                "    1:1:java.lang.Object app.androidrik.rikkahub.data.ai.Gen.runLoop():42:42 -> w",
                "io.thirdparty.Merged -> dl7:",
                "    1:1:void app.androidrik.rikkahub.ui.PillKt.Pill-Ab12_c9():12:12 -> k",
                "    1:1:void io.thirdparty.Merged.helper():99:99 -> k",
            ]
        )
        with tempfile.TemporaryDirectory() as tmp:
            mp = Path(tmp) / "mapping.txt"
            mp.write_text(mapping, encoding="utf-8")
            outermost, app_frames, cls_map = vdms.deobfuscate_targets(
                mp, {("rx5", "w"), ("dl7", "k")}
            )
            self.assertEqual("app.androidrik.rikkahub.data.ai.Gen", cls_map["rx5"])
            self.assertEqual(
                "app.androidrik.rikkahub.data.ai.Gen.runLoop",
                outermost[("rx5", "w")].most_common(1)[0][0],
            )
            canonical, _, is_app = vdms.normalize_method_key(
                outermost[("dl7", "k")].most_common(1)[0][0],
                app_frames[("dl7", "k")],
            )
            self.assertTrue(is_app)
            self.assertEqual("rikkahub.ui.PillKt.Pill", canonical)

    def test_evaluate_baseline_passes_with_grandfathered_debt_and_warn(self) -> None:
        baseline = {
            "debt_over_ceiling": {"rikkahub.Gen.runLoop": {"insns": 35800}},
            "tracked_warn": {"rikkahub.Db.onValidateSchema": 8707},
        }
        methods = [
            _method("rikkahub.Gen.runLoop", 35800),
            _method("rikkahub.Db.onValidateSchema", 8707),
        ]
        failures, warnings, removable = vdms.evaluate_baseline(methods, baseline)
        self.assertEqual([], failures)
        self.assertEqual([], warnings)
        self.assertEqual([], removable)

    def test_evaluate_baseline_catches_new_huge_and_regressions(self) -> None:
        baseline = {
            "debt_over_ceiling": {"rikkahub.Gen.runLoop": {"insns": 35800}},
            "tracked_warn": {"rikkahub.Db.onValidateSchema": 8707},
        }
        methods = [
            _method("rikkahub.Gen.runLoop", 36100),  # +300 > tolerance 250
            _method("rikkahub.Db.onValidateSchema", 9000),  # +293 > tolerance 250
            _method("rikkahub.NewHuge.boom", 10000),
            _method("rikkahub.NewWarn.big", 7500),
        ]
        failures, warnings, _ = vdms.evaluate_baseline(methods, baseline)
        self.assertTrue(any("DEBT REGRESSION" in f and "runLoop" in f for f in failures))
        self.assertTrue(any("WARN REGRESSION" in f and "onValidateSchema" in f for f in failures))
        self.assertTrue(any("HARD CEILING EXCEEDED" in f and "NewHuge.boom" in f for f in failures))
        self.assertTrue(any("NewWarn.big" in w for w in warnings))

    def test_evaluate_baseline_ignores_third_party_huge_methods_and_reports_removable(self) -> None:
        baseline = {
            "debt_over_ceiling": {"rikkahub.Gen.runLoop": {"insns": 35800}},
            "tracked_warn": {"rikkahub.Db.onValidateSchema": 8707},
        }
        methods = [
            _method("rikkahub.Gen.runLoop", 9500),  # shrunk below 10,000
            _method("rikkahub.Db.onValidateSchema", 6500),  # shrunk below 7,000
        ]
        failures, warnings, removable = vdms.evaluate_baseline(methods, baseline)
        self.assertEqual([], failures)
        self.assertEqual([], warnings)
        self.assertEqual(2, len(removable))

        # Third-party methods are filtered before evaluate_baseline by is_app_owned.
        canonical, _, is_app = vdms.normalize_method_key("org.unbescape.Html5.init", vdms.Counter())
        self.assertEqual("org.unbescape.Html5.init", canonical)
        self.assertFalse(is_app)


if __name__ == "__main__":
    unittest.main()
