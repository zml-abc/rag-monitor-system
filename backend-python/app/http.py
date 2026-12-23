# -*- coding: utf-8 -*-
"""HTTP 请求适配：统一读取 JSON / 表单 / multipart，保持原有接口契约。"""
import json

from fastapi import HTTPException, Request
from starlette.datastructures import UploadFile


async def read_form(request: Request) -> dict[str, tuple[str | None, bytes]]:
    """返回 {字段名: (文件名或 None, 原始字节)}。

    - multipart/form-data：文件字段带文件名；
    - application/x-www-form-urlencoded：普通字段；
    - application/json：把顶层对象序列化后按字段返回，便于同一路由兼容 JSON。
    """
    ctype = (request.headers.get("content-type") or "").lower()
    if ctype.startswith("application/json"):
        try:
            payload = await request.json()
        except Exception as exc:
            raise HTTPException(status_code=400, detail="请求体不是合法 JSON") from exc
        if not isinstance(payload, dict):
            raise HTTPException(status_code=400, detail="请求体必须是 JSON 对象")
        out = {}
        for k, v in payload.items():
            if v is None:
                continue
            if isinstance(v, (dict, list)):
                out[str(k)] = (None, json.dumps(v, ensure_ascii=False).encode("utf-8"))
            else:
                out[str(k)] = (None, str(v).encode("utf-8"))
        return out
    form = await request.form()
    fields: dict[str, tuple[str | None, bytes]] = {}
    for key, value in form.multi_items():
        if isinstance(value, UploadFile):
            fields[key] = (value.filename, await value.read())
        else:
            fields[key] = (None, str(value).encode("utf-8"))
    return fields


def field(fields: dict[str, tuple[str | None, bytes]], key: str, default: str = "") -> str:
    if key in fields:
        return fields[key][1].decode("utf-8", "replace").strip()
    return default


def params_from(fields: dict[str, tuple[str | None, bytes]]) -> dict:
    """读取项目参数（缺省为空串）；book_name 为图书汇总行的可选资产名称。"""
    keys = ("unit_kw", "project_code", "date", "dept", "use_dept", "manager", "user", "location",
            "book_name")
    return {key: field(fields, key) for key in keys}


def file_params_from(fields: dict[str, tuple[str | None, bytes]]) -> dict:
    """读取文件级参数覆盖（JSON 对象或 JSON 字符串）；无效值返回空对象。"""
    raw = field(fields, "file_params")
    if not raw:
        return {}
    try:
        value = json.loads(raw)
    except Exception:
        return {}
    return value if isinstance(value, dict) else {}


def out_dir_guard(path: str) -> str:
    """只允许访问 RK_OUT_DIR 下的文件（上传件、生成件）。"""
    import os

    from rk_system import config

    absolute = os.path.abspath(path or "")
    root = os.path.abspath(config.OUT_DIR) + os.sep
    if not absolute.startswith(root) or not os.path.exists(absolute):
        raise HTTPException(status_code=400, detail="文件不存在，请重新上传后再试")
    return absolute
