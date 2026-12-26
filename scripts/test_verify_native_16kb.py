import struct
import tempfile
import unittest
from pathlib import Path
from unittest import mock
import zipfile

import verify_native_16kb as gate


def elf(*, machine=183, align=16384, needed=(), exports=(), defined=True):
    """Small loadable-layout fixture with PT_DYNAMIC and a real SHT_DYNSYM."""
    b = bytearray(4096)
    b[:16] = b'\x7fELF\x02\x01\x01' + bytes(9)
    struct.pack_into('<HHIQQQIHHHHHH', b, 16, 3, machine, 1, 0, 64, 1024, 0, 64, 56, 2, 64, 3, 0)
    struct.pack_into('<IIQQQQQQ', b, 64, 1, 5, 0, 0, 0, len(b), len(b), align)
    strings = bytearray(b'\0')
    offsets = {}
    for name in (*needed, *exports):
        offsets[name] = len(strings)
        strings.extend(name.encode() + b'\0')
    b[512:512+len(strings)] = strings
    tags = [(1, offsets[n]) for n in needed] + [(5, 512), (10, len(strings)), (0, 0)]
    struct.pack_into('<IIQQQQQQ', b, 120, 2, 6, 256, 256, 0, len(tags)*16, len(tags)*16, 8)
    for i, (tag, val) in enumerate(tags):
        struct.pack_into('<qQ', b, 256+i*16, tag, val)
    for i, name in enumerate(exports, 1):
        struct.pack_into('<IBBHQQ', b, 768+i*24, offsets[name], 0x12, 0, 1 if defined else 0, 2048, 4)
    struct.pack_into('<IIQQQQIIQQ', b, 1088, 0, 11, 2, 768, 768, (len(exports)+1)*24, 2, 0, 8, 24)
    struct.pack_into('<IIQQQQIIQQ', b, 1152, 0, 3, 2, 512, 512, len(strings), 0, 0, 1, 0)
    return bytes(b)


def base_package(abi='arm64-v8a', machine=183):
    return {
        (abi, 'libmupdf_java.so'): elf(machine=machine, needed=('libc.so',)),
        (abi, 'libworkspace.so'): elf(machine=machine, needed=('libm.so', 'libc.so')),
    }


class ElfTest(unittest.TestCase):
    def test_valid_dynamic_and_defined_symbols(self):
        info = gate.parse_elf(elf(needed=('libc.so',), exports=('jni',)))
        self.assertEqual(info.needed, {'libc.so'})
        self.assertIn('jni', info.exports)

    def test_alignment(self):
        with self.assertRaisesRegex(gate.InvalidElf, 'aligned'):
            gate.parse_elf(elf(align=4096))
        b = bytearray(elf())
        struct.pack_into('<Q', b, 80, 4096)  # PT_LOAD p_vaddr
        with self.assertRaisesRegex(gate.InvalidElf, 'aligned'):
            gate.parse_elf(b)
        with self.assertRaises(gate.InvalidElf):
            gate.parse_elf(elf(align=24576))

    def test_needed_path_rejected(self):
        for name in ('../libfoo.so', '/tmp/libfoo.so', ''):
            with self.subTest(name=name), self.assertRaises(gate.InvalidElf):
                gate.parse_elf(elf(needed=(name,)))

    def test_jni_must_be_defined_export(self):
        custom = {'libjni_probe.so': {'jni_probe'}}
        with mock.patch.dict(gate.JNI, custom, clear=True):
            for b in (elf(), elf(exports=('jni_probe',), defined=False)):
                with self.assertRaisesRegex(gate.InvalidElf, 'JNI'):
                    gate.check_library('arm64-v8a', 'libjni_probe.so', b)
            gate.check_library('arm64-v8a', 'libjni_probe.so', elf(exports=('jni_probe',)))

    def test_hidden_or_data_symbol_is_not_a_jni_function(self):
        for field, value in ((772 + 24, 0x11), (773 + 24, 2)):
            b = bytearray(elf(exports=('jni',)))
            b[field] = value
            self.assertNotIn('jni', gate.parse_elf(b).exports)

    def test_machine(self):
        with self.assertRaisesRegex(gate.InvalidElf, 'machine'):
            gate.check_library('x86_64', 'libfoo.so', elf())

    def test_truncated_headers_and_tables(self):
        b = elf()
        for size in (0, 4, 63, 100, 500, 800, 1100, 4095):
            with self.subTest(size=size), self.assertRaises(gate.InvalidElf):
                gate.parse_elf(b[:size])

    def test_no_load_segment(self):
        b = bytearray(elf())
        struct.pack_into('<I', b, 64, 4)
        with self.assertRaisesRegex(gate.InvalidElf, 'no PT_LOAD'):
            gate.parse_elf(b)

    def test_invalid_dynamic_string_pointer(self):
        b = bytearray(elf(needed=('libc.so',)))
        struct.pack_into('<Q', b, 280, 100000)  # DT_STRTAB
        with self.assertRaises(gate.InvalidElf):
            gate.parse_elf(b)


class PackageTest(unittest.TestCase):
    def verify(self, files):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp, 'test.apk')
            with zipfile.ZipFile(path, 'w') as z:
                for (abi, name), b in files.items():
                    z.writestr(f'lib/{abi}/{name}', b)
            return gate.verify_apk(path)[1]

    def test_complete_arm64_without_retired_tikz(self):
        self.assertEqual(self.verify(base_package()), [])

    def test_x86_64_only_package_is_valid(self):
        self.assertEqual(self.verify(base_package('x86_64', machine=62)), [])

    def test_universal_dependencies_are_per_abi(self):
        files = base_package()
        files['x86_64', 'libfoo.so'] = elf(machine=62, needed=('libmupdf_java.so',))
        self.assertTrue(any('x86_64/libfoo.so: missing' in e for e in self.verify(files)))

    def test_missing_versioned_and_private_system_dependencies(self):
        for needed in ('libfoo.so.78', 'libart.so', 'libc++_shared.so'):
            errors = self.verify({('x86_64', 'libfoo.so'): elf(machine=62, needed=(needed,))})
            self.assertTrue(any('missing same-ABI' in e for e in errors))

    def test_retired_tikz_libraries_rejected_on_any_abi(self):
        for name in sorted(gate.RETIRED_NATIVE_LIBS):
            for abi, machine in (('arm64-v8a', 183), ('x86_64', 62)):
                with self.subTest(lib=name, abi=abi):
                    files = base_package(abi, machine)
                    files[abi, name] = elf(machine=machine)
                    self.assertTrue(any('retired native TikZ library' in e for e in self.verify(files)))

    def test_retired_tikz_dependency_is_rejected_by_closure(self):
        files = base_package()
        files['arm64-v8a', 'libfoo.so'] = elf(needed=('libicudata78.so',))
        self.assertTrue(any('missing same-ABI dependency libicudata78.so' in e for e in self.verify(files)))

    def test_empty_and_corrupt_native_package(self):
        self.assertTrue(self.verify({}))
        self.assertTrue(self.verify({('x86_64', 'libfoo.so'): b'not ELF'}))

    def test_duplicate_native_entry(self):
        import warnings
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp, 'test.apk')
            with zipfile.ZipFile(path, 'w') as z, warnings.catch_warnings():
                warnings.simplefilter('ignore', UserWarning)
                for _ in range(2):
                    z.writestr('lib/x86_64/libfoo.so', elf(machine=62))
            self.assertTrue(any('duplicate' in e for e in gate.verify_apk(path)[1]))


if __name__ == '__main__':
    unittest.main()
