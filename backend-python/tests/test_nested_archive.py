# -*- coding: utf-8 -*-
"""嵌套压缩包只提醒，不自动展开解析。"""
import io
import os
import sys
import tempfile
import unittest
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

from rk_system import archive  # noqa: E402


def _zip_bytes(files):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        for name, data in files.items():
            z.writestr(name, data)
    return buf.getvalue()


class NestedArchiveTest(unittest.TestCase):
    def test_nested_zip_is_rejected_with_polite_reminder(self):
        inner = _zip_bytes({"清单包/购书清单.pdf": b"dummy pdf"})
        with tempfile.TemporaryDirectory() as tmp:
            outer = os.path.join(tmp, "资料.zip")
            with zipfile.ZipFile(outer, "w") as z:
                z.writestr("内层/清单包.zip", inner)
                z.writestr("说明.txt", b"note")
            with self.assertRaises(RuntimeError) as caught:
                archive.parse_any(outer)
        message = str(caught.exception)
        self.assertIn("其他压缩包", message)
        self.assertIn("重新打包成一个压缩包", message)
        self.assertIn("谢谢", message)

    def test_flat_zip_still_extracts_inner_files(self):
        with tempfile.TemporaryDirectory() as tmp:
            outer = os.path.join(tmp, "资料.zip")
            with zipfile.ZipFile(outer, "w") as z:
                z.writestr("清单/说明.txt", b"note")
            entries, tmpdir = archive.extract_files(outer)
            try:
                names = [item["name"] for item in entries]
            finally:
                if tmpdir:
                    import shutil
                    shutil.rmtree(tmpdir, ignore_errors=True)
        self.assertEqual(names, ["说明.txt"])

    def test_file_count_over_limit_raises(self):
        with tempfile.TemporaryDirectory() as tmp:
            outer = os.path.join(tmp, "多文件.zip")
            with zipfile.ZipFile(outer, "w") as z:
                for i in range(3):
                    z.writestr(f"f{i}.txt", b"x")
            old = archive.MAX_FILES
            archive.MAX_FILES = 2
            try:
                with self.assertRaises(RuntimeError) as caught:
                    archive.extract_files(outer)
            finally:
                archive.MAX_FILES = old
        message = str(caught.exception)
        self.assertIn("文件过多", message)
        self.assertIn("上限 2", message)

    def test_size_over_limit_raises(self):
        with tempfile.TemporaryDirectory() as tmp:
            outer = os.path.join(tmp, "过大.zip")
            with zipfile.ZipFile(outer, "w") as z:
                z.writestr("大文件.txt", b"0123456789")
            old = archive.MAX_TOTAL_BYTES
            archive.MAX_TOTAL_BYTES = 4
            try:
                with self.assertRaises(RuntimeError) as caught:
                    archive.extract_files(outer)
            finally:
                archive.MAX_TOTAL_BYTES = old
        message = str(caught.exception)
        self.assertIn("过大", message)
        self.assertIn("上限", message)


if __name__ == "__main__":
    unittest.main()
