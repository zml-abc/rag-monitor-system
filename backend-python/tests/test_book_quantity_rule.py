# -*- coding: utf-8 -*-
"""图书数量汇总 / 非图书按数量拆行 回归测试。

规则：
- 图书（资产分类 A04*）同一模板分组内合并为一行，数量取全部图书总数量、原值取总金额；
- 非图书的计数类资产（模板列含“数量”）：生成时按数量拆成 N 行、每行数量 1，
  金额按分拆开、合计不变；预览仍显示折叠后的一行（数量 N）；
- 面积类模板（数量/面积、数量/建筑面积）不拆。

用法（在 backend-python 目录下）：
    python -m unittest tests.test_book_quantity_rule -v
"""
import datetime
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

from rk_system import template_registry  # noqa: E402
from rk_system.pipeline import (  # noqa: E402
    _expand_rows_for_write, _item_key, prepare_card, prepare_groups)


def _book(name, qty, total, unit="本", cls="A04010101-书籍、课本", price=20.0):
    return {
        "name": name, "spec": "", "brand": "接力出版社", "unit": unit,
        "qty": qty, "price": price, "total": total, "cls": cls,
        "cls_group": "", "user": "", "dept": "", "manager": "", "mgmt_dept": "",
        "location": "", "date": None, "note": "",
    }


def _device(name, qty, total, unit="台", cls="A05020199-其他厨卫用具"):
    return {
        "name": name, "spec": "", "brand": "无", "unit": unit,
        "qty": qty, "price": total / qty, "total": total, "cls": cls,
        "cls_group": "", "user": "", "dept": "", "manager": "", "mgmt_dept": "",
        "location": "", "date": None, "note": "",
    }


BOOKS = [
    _book("中华先锋人物故事汇·第二辑：邓稼先", 20, 320.0),
    _book("中华先锋人物故事汇·第二辑：袁隆平", 100, 1600.0),
    _book("中华先锋人物故事汇·第二辑：屠呦呦", 100, 1600.0),
]


def _params(**extra):
    values = {
        "project_code": "4403", "date": datetime.date(2026, 1, 9),
        "dept": "教学处", "manager": "图书管理员", "user": "图书管理员",
        "location": "图书室",
    }
    values.update(extra)
    return values


class BookQuantityRuleTest(unittest.TestCase):
    def test_books_merge_to_one_row_with_total_qty_and_value(self):
        parsed = {"rows": [dict(r) for r in BOOKS], "project": {}}
        prep = prepare_card(parsed, template_id="other_fixed", auto_classify=False,
                            book_name="科学家传记图书", **_params())

        self.assertEqual(len(prep["rows"]), 1)
        row = prep["rows"][0]
        self.assertEqual(row["资产名称"], "科学家传记图书")
        self.assertEqual(row["资产分类"], "A04010101-书籍、课本")
        self.assertEqual(row["数量"], 220)                 # 20 + 100 + 100
        self.assertEqual(row["资产原值（元）"], 3520.0)      # 320 + 1600 + 1600
        self.assertEqual(row["财政拨款（元）"], 3520.0)
        self.assertEqual(row["数量计量单位"], "本")
        self.assertEqual(row["项目代码"], "4403")
        self.assertIsNone(row["备注"])                     # 汇总行不再写单价备注
        self.assertEqual(len(prep["preview"]), 1)
        self.assertEqual(prep["preview"][0]["qty"], 220)
        self.assertEqual(prep["preview"][0]["value"], 3520.0)

    def test_default_summary_name_is_tushu(self):
        parsed = {"rows": [dict(r) for r in BOOKS], "project": {}}
        prep = prepare_card(parsed, template_id="other_fixed", auto_classify=False, **_params())
        self.assertEqual(prep["rows"][0]["资产名称"], "图书")
        self.assertEqual(prep["rows"][0]["数量"], 220)

    def test_group_rule_only_affects_books(self):
        rows = [dict(r) for r in BOOKS]
        rows.append(_device("不锈钢双层工作台", 2, 2000.0))
        parsed = {"rows": rows, "project": {}}
        prep = prepare_groups(parsed, book_name="科学家传记图书", **_params())

        groups = {g["template_id"]: g for g in prep["groups"]}
        self.assertIn("other_fixed", groups)
        self.assertIn("device", groups)
        book_group = groups["other_fixed"]
        self.assertEqual(len(book_group["rows"]), 1)
        self.assertEqual(book_group["rows"][0]["数量"], 220)
        self.assertEqual(book_group["rows"][0]["资产原值（元）"], 3520.0)
        self.assertEqual(book_group["rows"][0]["资产名称"], "科学家传记图书")
        self.assertEqual(len(book_group["write_rows"]), 1)
        self.assertEqual(book_group["write_rows"][0]["数量"], 220)

        # 其它物品：预览折叠为 1 行数量 2；写入时拆成 2 行、每行数量 1，金额合计不变
        device_group = groups["device"]
        self.assertEqual(len(device_group["rows"]), 1)
        self.assertEqual(device_group["rows"][0]["资产名称"], "不锈钢双层工作台")
        self.assertEqual(device_group["rows"][0]["数量"], 2)
        self.assertEqual(device_group["rows"][0]["资产原值（元）"], 2000.0)
        self.assertEqual(len(device_group["preview"]), 1)
        self.assertEqual(device_group["preview"][0]["qty"], 2)
        self.assertEqual(device_group["preview"][0]["value"], 2000.0)
        self.assertEqual(len(device_group["write_rows"]), 2)
        self.assertEqual([r["数量"] for r in device_group["write_rows"]], [1, 1])
        self.assertEqual([r["资产名称"] for r in device_group["write_rows"]],
                         ["不锈钢双层工作台", "不锈钢双层工作台"])
        self.assertAlmostEqual(sum(r["资产原值（元）"] for r in device_group["write_rows"]), 2000.0)
        self.assertAlmostEqual(sum(r["财政拨款（元）"] for r in device_group["write_rows"]), 2000.0)

    def test_preview_folded_but_write_rows_split_with_rounding(self):
        parsed = {"rows": [_device("高清摄像头", 6, 3728.37)], "project": {}}
        prep = prepare_groups(parsed, **_params())
        group = next(g for g in prep["groups"] if g["template_id"] == "device")

        # 预览折叠：一行、数量 6、原值 3728.37
        self.assertEqual(len(group["rows"]), 1)
        self.assertEqual(group["rows"][0]["数量"], 6)
        self.assertEqual(group["rows"][0]["资产原值（元）"], 3728.37)
        self.assertEqual(group["preview"][0]["qty"], 6)
        self.assertEqual(group["preview"][0]["value"], 3728.37)

        # 写入：6 行、每行数量 1，金额按分拆分，合计仍为 3728.37
        write_rows = group["write_rows"]
        self.assertEqual(len(write_rows), 6)
        self.assertEqual([r["数量"] for r in write_rows], [1, 1, 1, 1, 1, 1])
        values = [r["资产原值（元）"] for r in write_rows]
        self.assertEqual(sorted(values), [621.39, 621.39, 621.39, 621.40, 621.40, 621.40])
        self.assertEqual(round(sum(values), 2), 3728.37)
        self.assertEqual(round(sum(r["财政拨款（元）"] for r in write_rows), 2), 3728.37)

    def test_single_book_title_is_not_split(self):
        parsed = {"rows": [_book("单本图书", 20, 320.0)], "project": {}}
        prep = prepare_groups(parsed, **_params())
        group = next(g for g in prep["groups"] if g["template_id"] == "other_fixed")
        self.assertEqual(len(group["rows"]), 1)
        self.assertEqual(len(group["write_rows"]), 1)
        self.assertEqual(group["write_rows"][0]["数量"], 20)

    def test_area_template_is_not_split(self):
        cols = template_registry.template_info("building")["columns"]
        row = {
            "资产名称": "教学楼", "数量/建筑面积": 100, "数量计量单位": "平方米",
            "资产原值（元）": 1000000.0, "财政拨款（元）": 1000000.0,
            "账面价值（元）": 1000000.0, "资产分类": "A01010100-房屋",
        }
        out = _expand_rows_for_write([row], cols)
        self.assertEqual(len(out), 1)
        self.assertEqual(out[0]["数量/建筑面积"], 100)
        self.assertEqual(out[0]["资产原值（元）"], 1000000.0)

    def test_mixed_book_classes_prefer_other_general_books(self):
        rows = [dict(r) for r in BOOKS]
        rows.append(_book("词典示例", 10, 500.0, cls="A04010102-词典"))
        parsed = {"rows": rows, "project": {}}
        prep = prepare_card(parsed, template_id="other_fixed", auto_classify=False, **_params())
        self.assertEqual(len(prep["rows"]), 1)
        self.assertEqual(prep["rows"][0]["数量"], 230)
        self.assertEqual(prep["rows"][0]["资产原值（元）"], 4020.0)

    def test_summary_row_item_override_class(self):
        parsed = {"rows": [dict(r) for r in BOOKS], "project": {}}
        summary_key = _item_key("科学家传记图书", "", "本")
        prep = prepare_groups(
            parsed, book_name="科学家传记图书",
            item_overrides={summary_key: {"cls": "A04010199-其他普通图书"}},
            **_params())
        group = next(g for g in prep["groups"] if g["template_id"] == "other_fixed")
        self.assertEqual(group["rows"][0]["资产分类"], "A04010199-其他普通图书")
        self.assertEqual(group["preview"][0]["cls"], "A04010199-其他普通图书")
        self.assertEqual(group["rows"][0]["数量"], 220)


if __name__ == "__main__":
    unittest.main(verbosity=2)
