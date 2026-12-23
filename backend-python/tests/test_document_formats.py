# -*- coding: utf-8 -*-
"""DOCX / TXT 文档格式回归测试。

用法（在 backend-python 目录下）：
    ..\\.runtime\\python\\python.exe -m unittest tests.test_document_formats -v
"""
import os
import sys
import tempfile
import unittest
import zipfile
from xml.sax.saxutils import escape

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

from rk_system import archive, llm  # noqa: E402


SAMPLE_ROW = {
    "section": None, "name": "电磁蒸柜", "spec": "24盘", "brand": "",
    "unit": "台", "qty": 1, "price": 22500, "total": 22500,
    "cls": "", "user": "", "dept": "", "manager": "", "mgmt_dept": "",
    "location": "", "date": None, "note": "",
}


def _cell(text, span=1, vmerge=None):
    props = ""
    if span > 1:
        props += f'<w:gridSpan w:val="{span}"/>'
    if vmerge == "restart":
        props += '<w:vMerge w:val="restart"/>'
    elif vmerge == "continue":
        props += "<w:vMerge/>"
    prop_xml = f"<w:tcPr>{props}</w:tcPr>" if props else ""
    return f"<w:tc>{prop_xml}<w:p><w:r><w:t>{escape(text)}</w:t></w:r></w:p></w:tc>"


def _docx_document_xml():
    rows = [
        "<w:tr>" + _cell("采购设备明细", 2) + "</w:tr>",
        "<w:tr>" + _cell("名称") + _cell("数量") + "</w:tr>",
        "<w:tr>" + _cell("电磁蒸柜") + _cell("1") + "</w:tr>",
    ]
    return (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
        "<w:body>"
        "<w:p><w:r><w:t>采购清单</w:t></w:r></w:p>"
        "<w:tbl>" + "".join(rows) + "</w:tbl>"
        "<w:p><w:r><w:t>合计：22500元</w:t></w:r></w:p>"
        "</w:body></w:document>"
    )


def _make_docx(path):
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("word/document.xml", _docx_document_xml())


class DocumentFormatsTest(unittest.TestCase):
    def setUp(self):
        self._original_extract = llm.extract_items_multimodal

    def tearDown(self):
        llm.extract_items_multimodal = self._original_extract

    def _patch_llm(self, rows=None):
        self._original_extract = llm.extract_items_multimodal
        calls = []
        captured = rows if rows is not None else [dict(SAMPLE_ROW)]

        def fake(parts, hint=""):
            calls.append({"parts": parts, "hint": hint})
            return [dict(row) for row in captured]

        llm.extract_items_multimodal = fake
        return calls

    def test_extract_docx_puts_tables_before_body_text(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "采购设备.docx")
            _make_docx(path)
            parts = archive._extract_docx_parts(path)
        self.assertGreaterEqual(len(parts), 2)
        table = parts[0]
        self.assertEqual(table["kind"], "text")
        self.assertIn("表格 1", table["label"])
        self.assertIn("名称 | 数量", table["text"])
        self.assertIn("电磁蒸柜 | 1", table["text"])
        self.assertIn("采购清单", parts[-1]["text"])
        self.assertEqual(parts[-1]["label"], "正文")

    def test_parse_docx_uses_extracted_text_and_returns_rows(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "采购设备.docx")
            _make_docx(path)
            calls = self._patch_llm()
            info = archive._parse_docx(path, "采购设备.docx", "采购设备.docx")
        self.assertEqual(info["status"], "ok")
        self.assertEqual(info["kind"], "docx")
        self.assertEqual(len(info["rows"]), 1)
        self.assertEqual(info["rows"][0]["name"], "电磁蒸柜")
        self.assertEqual(calls[0]["hint"], "采购设备.docx")
        self.assertTrue(calls[0]["parts"][0]["text"].startswith("[表格 1"))

    def test_parse_docx_invalid_zip_returns_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "bad.docx")
            with open(path, "wb") as f:
                f.write(b"not a zip file")
            info = archive._parse_docx(path, "bad.docx", "bad.docx")
        self.assertEqual(info["status"], "error")
        self.assertIn("DOCX 打不开", info["reason"])

    def test_parse_txt_handles_utf8_bom_gb18030_and_utf16(self):
        for encoding in ("utf-8-sig", "gb18030", "utf-16"):
            with self.subTest(encoding=encoding), tempfile.TemporaryDirectory() as tmp:
                path = os.path.join(tmp, "清单.txt")
                content = "设备清单\n电磁蒸柜 数量 1 单价 22500 总价 22500\n"
                with open(path, "wb") as f:
                    f.write(content.encode(encoding))
                calls = self._patch_llm()
                info = archive._parse_txt(path, "清单.txt", "清单.txt")
                self.assertEqual(info["status"], "ok")
                self.assertEqual(info["kind"], "txt")
                self.assertEqual(len(info["rows"]), 1)
                self.assertIn("电磁蒸柜", calls[0]["parts"][0]["text"])

    def test_parse_markdown_uses_text_model(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "采购清单.md")
            with open(path, "w", encoding="utf-8") as f:
                f.write("# 食堂设备清单\n\n| 名称 | 数量 | 单价 | 总价 |\n| --- | --- | --- | --- |\n| 电磁蒸柜 | 1 | 22500 | 22500 |\n")
            calls = self._patch_llm()
            info = archive._parse_txt(path, "采购清单.md", "采购清单.md", kind="md")
        self.assertEqual(info["status"], "ok")
        self.assertEqual(info["kind"], "md")
        self.assertEqual(calls[0]["parts"][0]["label"], "Markdown 内容")
        self.assertIn("电磁蒸柜", calls[0]["parts"][0]["text"])

    def test_all_supported_files_are_scanned_even_with_contract_names(self):
        with tempfile.TemporaryDirectory() as tmp:
            zip_path = os.path.join(tmp, "测试.zip")
            with zipfile.ZipFile(zip_path, "w") as z:
                z.writestr("测试/购书清单.pdf", b"dummy pdf")
                z.writestr("测试/采购合同.pdf", b"dummy contract pdf")
                z.writestr("测试/采购食堂设施设备合同.docx", b"dummy docx")

            original_parse_file = archive._parse_file

            def fake_parse_file(entry):
                if entry["name"].endswith("购书清单.pdf"):
                    row = {"name": "图书A", "spec": "", "unit": "本", "qty": 2,
                           "price": 20, "total": 40, "cls": "A04010101-书籍"}
                elif entry["ext"] == ".pdf":
                    row = {"name": "合同设备", "spec": "", "unit": "台", "qty": 1,
                           "price": 1500, "total": 1500, "cls": "A02061899-其他生活用电器"}
                else:
                    row = {"name": "电磁蒸柜", "spec": "", "unit": "台", "qty": 1,
                           "price": 22500, "total": 22500, "cls": "A02061899-其他生活用电器"}
                return {"name": entry["rel"], "kind": entry["ext"].lstrip("."),
                        "status": "ok", "rows": [row], "warnings": [],
                        "mapping": {}, "header_row": None}

            archive._parse_file = fake_parse_file
            try:
                parsed = archive._parse_archive_raw(zip_path)
            finally:
                archive._parse_file = original_parse_file

        names = [row["name"] for row in parsed["rows"]]
        self.assertEqual(names, ["图书A", "合同设备", "电磁蒸柜"])
        statuses = {f["name"]: f["status"] for f in parsed["files"]}
        self.assertEqual(statuses["测试\\采购合同.pdf"], "ok")
        self.assertEqual(statuses["测试\\采购食堂设施设备合同.docx"], "ok")

    def test_empty_txt_is_no_items_without_model_call(self):
        def fail(*args, **kwargs):
            raise AssertionError("空 TXT 不应调用模型")

        self._original_extract = llm.extract_items_multimodal
        llm.extract_items_multimodal = fail
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "empty.txt")
            with open(path, "wb") as f:
                f.write(b"   \r\n")
            info = archive._parse_txt(path, "empty.txt", "empty.txt")
        self.assertEqual(info["status"], "no_items")
        self.assertIn("空", info["reason"])


if __name__ == "__main__":
    unittest.main()
