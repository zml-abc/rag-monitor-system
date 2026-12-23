# -*- coding: utf-8 -*-
"""本次食堂设备合同的分类 / 规格清洗 / 入固筛选回归测试。"""
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

from rk_system import archive, llm, pipeline  # noqa: E402


def _row(name, spec, unit, qty, price, total, cls, source=None):
    return {
        "section": None, "name": name, "spec": spec, "brand": "",
        "unit": unit, "qty": qty, "price": price, "total": total,
        "cls": cls, "user": "", "dept": "", "manager": "", "mgmt_dept": "",
        "location": "", "date": None, "note": "",
        **({"_source": source} if source else {}),
    }


class PipelineRegressionTest(unittest.TestCase):
    def test_electric_steamer_and_boiler_classification(self):
        self.assertEqual(pipeline._rule_class_code("30KW电磁双门蒸柜（24盘）"), "A02061899")
        self.assertEqual(pipeline._rule_class_code("25KW电磁单头大锅炉（900∅）"), "A02061899")
        self.assertEqual(pipeline._rule_class_code("雨水U型收集槽"), "A01020200")
        self.assertIsNone(pipeline._rule_class_code("炉工作台"))

    def test_model_spec_cleaning(self):
        self.assertEqual(
            llm._clean_model_spec("品牌厂制品外型尺寸:1200*850*1850mm±5%，配24个蒸饭盆。"),
            "外型尺寸:1200*850*1850mm±5%，配24个蒸饭盆",
        )
        self.assertEqual(llm._clean_model_spec("外型尺寸：300*1250*800+400mm±5%。"), "外型尺寸：300*1250*800+400mm±5%")
        self.assertEqual(llm._clean_model_brand("厂制品"), "")
        self.assertEqual(llm._clean_model_brand("鸿发"), "鸿发")

    def test_low_value_u_groove_is_excluded_from_fixed_asset_cards(self):
        rows = [
            _row("30KW电磁双门蒸柜（24盘）", "外型尺寸:1200*850*1850mm", "台", 1, 22500, 22500, "A02061899-其他生活用电器"),
            _row("25KW电磁单头大锅炉（900∅）", "外型尺寸:1100*1200*1200mm", "台", 1, 13320, 13320, "A02061899-其他生活用电器"),
            _row("炉工作台", "外型尺寸：300*1250*800+400mm", "台", 1, 1387, 1387, "A05020101-厨房操作台"),
            _row("雨水U型收集槽", "外型尺寸:8600*450*150mm", "米", 8.6, 980, 8428, "A01020200-槽"),
        ]
        parsed = {"rows": rows, "project": {}, "files": []}
        original = pipeline._ai_extract_template_fields
        pipeline._ai_extract_template_fields = lambda *args, **kwargs: None
        try:
            prep = pipeline.prepare_groups(
                parsed, project_code="4403", date="2025-08-19", dept="总务处",
                use_dept="总务处", manager="张三", user="张三", location="食堂",
            )
        finally:
            pipeline._ai_extract_template_fields = original

        self.assertEqual([g["template_id"] for g in prep["groups"]], ["device"])
        self.assertEqual(prep["total_items"], 3)
        self.assertEqual([x["name"] for x in prep["items"]], [
            "30KW电磁双门蒸柜（24盘）", "25KW电磁单头大锅炉（900∅）", "炉工作台",
        ])
        self.assertEqual(len(prep["excluded"]), 1)
        self.assertEqual(prep["excluded"][0]["name"], "雨水U型收集槽")
        self.assertIn("未达到入固标准", prep["excluded"][0]["reason"])
        self.assertIn("未生成信息卡", prep["warnings"][0])

    def test_file_level_params_override_and_missing(self):
        rows = [
            _row("图书A", "", "本", 2, 20, 40, "A04010101-书籍", source="测试\\购书清单.pdf"),
            _row("图书B", "", "本", 1, 30, 30, "A04010101-书籍", source="测试\\购书清单.pdf"),
            _row("电磁蒸柜", "", "台", 1, 22500, 22500,
                 "A02061899-其他生活用电器", source="测试\\采购合同.docx"),
        ]
        parsed = {
            "rows": rows, "project": {},
            "files": [
                {"name": "测试\\购书清单.pdf", "kind": "pdf", "status": "ok", "rows_count": 2},
                {"name": "测试\\采购合同.docx", "kind": "docx", "status": "ok", "rows_count": 1},
            ],
        }
        original = pipeline._ai_extract_template_fields
        pipeline._ai_extract_template_fields = lambda *args, **kwargs: None
        try:
            prep = pipeline.prepare_groups(
                parsed, project_code="4403", date="", dept="总务处", manager="张三",
                location="食堂",
                file_params={"文件1": {"date": "2025-08-19"},
                             "file2": {"location": "厨房"}},
            )
        finally:
            pipeline._ai_extract_template_fields = original

        missing = {item["label"]: item["missing"] for item in prep["file_missing"]}
        self.assertEqual(missing["文件1"], [])
        self.assertEqual(missing["文件2"], ["取得/验收日期"])
        values = prep["file_values"]
        self.assertEqual(values["测试\\购书清单.pdf"]["date"], "2025-08-19")
        self.assertEqual(values["测试\\采购合同.docx"]["location"], "厨房")
        group_by_tid = {g["template_id"]: g for g in prep["groups"]}
        self.assertEqual(group_by_tid["other_fixed"]["sources"], ["测试\\购书清单.pdf"])
        self.assertEqual(group_by_tid["other_fixed"]["file_labels"], ["文件1"])
        self.assertEqual(group_by_tid["device"]["sources"], ["测试\\采购合同.docx"])

    def test_file_param_aliases_validation_and_candidates(self):
        parsed = {
            "rows": [
                _row("图书A", "", "本", 1, 20, 20, "A04010101-书籍", source="a.pdf"),
                _row("电磁蒸柜", "", "台", 1, 22500, 22500,
                     "A02061899-其他生活用电器", source="b.docx"),
            ],
            "project": {},
            "files": [
                {"name": "a.pdf", "kind": "pdf", "status": "ok", "rows_count": 1},
                {"name": "b.docx", "kind": "docx", "status": "ok", "rows_count": 1,
                 "param_candidates": {"project_code": "4403", "date": "2025-08-19"}},
            ],
        }
        norm = pipeline.normalize_file_params(
            parsed, {"文件1": {"date": "2025-08-19"}, "file2": {"project_code": "3"}})
        self.assertEqual(norm["a.pdf"], {"date": "2025-08-19"})
        self.assertEqual(norm["b.docx"], {"project_code": "3"})
        issues = pipeline.validate_project_params(
            parsed,
            {"project_code": "4403", "date": "2025-08-19", "dept": "总务处",
             "manager": "张三", "location": "食堂"},
            norm,
        )
        self.assertEqual(len(issues), 1)
        self.assertEqual(issues[0]["file_label"], "文件2")
        self.assertIn("项目代码位数异常", issues[0]["message"])
        candidates = pipeline.param_candidates(parsed, {}, {})
        self.assertEqual(candidates["b.docx"]["project_code"], "4403")
        self.assertEqual(candidates["b.docx"]["date"], "2025-08-19")
        self.assertEqual(pipeline.resolve_file_name(parsed, "文件2"), "b.docx")

    def test_candidate_project_params_from_contract_text(self):
        text = "项目代码：4403\n取得日期：2025年8月19日\n管理部门：总务处\n管理人：张三\n存放地点：食堂"
        candidates = archive._candidate_project_params(text)
        self.assertEqual(candidates["project_code"], "4403")
        self.assertEqual(candidates["date"], "2025-08-19")
        self.assertEqual(candidates["dept"], "总务处")
        self.assertEqual(candidates["manager"], "张三")
        self.assertEqual(candidates["location"], "食堂")


if __name__ == "__main__":
    unittest.main()
