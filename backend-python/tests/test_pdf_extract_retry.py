# -*- coding: utf-8 -*-
"""扫描 PDF 识别：输出被截断时重试，并优先使用图片原始方向。"""
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

from rk_system import llm  # noqa: E402


class PdfExtractRetryTest(unittest.TestCase):
    def test_retries_when_model_reply_is_empty(self):
        calls = []

        def fake_call(messages, max_tokens=None, temperature=0.2, timeout=90, profile_id=None):
            calls.append(max_tokens)
            if len(calls) == 1:
                return {"reply": "", "finish_reason": "length"}
            return {"reply": '{"items":[{"name":"图书A","qty":2,"price":20,"total":40}]}',
                    "finish_reason": "stop"}

        original = llm.call_chat
        llm.call_chat = fake_call
        try:
            rows = llm.extract_items_multimodal(
                [{"kind": "text", "label": "第1页文字", "text": "购书清单"}],
                hint="购书清单.pdf")
        finally:
            llm.call_chat = original

        self.assertEqual(len(calls), 2)
        self.assertGreater(calls[1], calls[0])
        self.assertEqual(rows[0]["name"], "图书A")

    def test_retries_when_json_is_truncated(self):
        calls = []

        def fake_call(messages, max_tokens=None, temperature=0.2, timeout=90, profile_id=None):
            calls.append(max_tokens)
            if len(calls) == 1:
                return {"reply": '{"items":[{"name":"图书A"', "finish_reason": "length"}
            return {"reply": '{"items":[{"name":"图书B","qty":1,"price":10,"total":10}]}',
                    "finish_reason": "stop"}

        original = llm.call_chat
        llm.call_chat = fake_call
        try:
            rows = llm.extract_items_multimodal(
                [{"kind": "text", "label": "第1页文字", "text": "购书清单"}],
                hint="购书清单.pdf")
        finally:
            llm.call_chat = original

        self.assertEqual(len(calls), 2)
        self.assertEqual(rows[0]["name"], "图书B")


if __name__ == "__main__":
    unittest.main()
