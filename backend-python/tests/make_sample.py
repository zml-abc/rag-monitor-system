# -*- coding: utf-8 -*-
"""生成一张用于接口自测的采购清单。

用法：python tests/make_sample.py
输出：tests/fixtures/厨房设备采购清单.xlsx
"""
import os

from openpyxl import Workbook

HERE = os.path.dirname(os.path.abspath(__file__))
FIXTURES = os.path.join(HERE, "fixtures")
OUT = os.path.join(FIXTURES, "厨房设备采购清单.xlsx")

ROWS = [
    (1, "不锈钢双层工作台", "1800*800*800mm", "台", 2, 1280, 2560, "A05020199-其他厨卫用具"),
    (2, "四门高身雪柜", "1200*700*1900mm", "台", 1, 6800, 6800, "A02040100-厨房设备"),
    (3, "双门热风消毒柜", "常规", "台", 2, 3600, 7200, "A02040100-厨房设备"),
    (4, "安装调试费", "", "项", 1, 800, 800, ""),
    (5, "智能云秤", "TCS-300", "台", 1, 2400, 2400, "A02040100-厨房设备"),
    (6, "智能云秤系统", "V2.0", "套", 1, 1800, 1800, ""),
]


def main():
    os.makedirs(FIXTURES, exist_ok=True)
    workbook = Workbook()
    sheet = workbook.active
    sheet.title = "采购清单"
    sheet.append(["序号", "资产名称", "规格型号", "计量单位", "数量", "单价（元）", "金额（元）", "资产分类"])
    for row in ROWS:
        sheet.append(list(row))
    workbook.save(OUT)
    print(OUT, os.path.getsize(OUT))


if __name__ == "__main__":
    main()