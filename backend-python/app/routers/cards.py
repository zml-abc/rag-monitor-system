# -*- coding: utf-8 -*-
"""解析 / 预览 / 生成 / 上传 路由（原 web.py 的 do_POST 表单分支）。"""
import os
import re
import uuid

from fastapi import APIRouter, HTTPException, Request
from starlette.concurrency import run_in_threadpool

from app import core
from app.http import field, file_params_from, out_dir_guard, params_from, read_form
from rk_system import config, notify, workbench
from rk_system.archive import parse_any
from rk_system.fill import fill_card
from rk_system.pipeline import prepare_groups, resolve_file_name
from rk_system.validate import validate_card

router = APIRouter(tags=["cards"])

_IMAGE_EXTS = (".png", ".jpg", ".jpeg", ".bmp", ".webp", ".tif", ".tiff")


def _stage(progress, percent: int, text: str) -> None:
    if progress is not None:
        progress.set(percent, text)


def _estimate_parse_seconds(path: str) -> float:
    """估算 parse_any 耗时：PDF 按每页约 7 秒（视觉模型），其余按经验值。"""
    ext = os.path.splitext(path)[1].lower()
    if ext == ".pdf":
        try:
            import pymupdf
            doc = pymupdf.open(path)
            pages = doc.page_count
            doc.close()
            return max(6.0, pages * 7.0)
        except Exception:
            return 20.0
    if ext in _IMAGE_EXTS:
        return 9.0
    if ext == ".docx":
        return 15.0
    if ext in (".txt", ".md", ".markdown"):
        return 10.0
    if ext in (".zip", ".rar"):
        return 15.0
    return 4.0


@router.post("/api/upload")
async def upload(request: Request):
    """multipart 上传，字段名 file；返回 path/name/size。"""
    from starlette.datastructures import UploadFile

    form = await request.form()
    item = form.get("file")
    if not isinstance(item, UploadFile):
        raise HTTPException(status_code=400, detail="请上传文件（字段名 file）")
    data = await item.read()
    if not data:
        raise HTTPException(status_code=400, detail="上传文件为空")
    path = core.save_upload(data, item.filename)
    meta = core.upload_meta(path)
    return {"path": path, "name": meta.get("name") or os.path.basename(item.filename or "输入"),
            "size": meta.get("size", len(data))}


def _resolve_input(fields, task: dict | None) -> tuple[str, str]:
    """定位本次解析使用的文件：优先 multipart file，其次已上传的 path。"""
    if fields.get("file"):
        filename, data = fields["file"]
        path = core.save_upload(data, filename)
        return path, os.path.basename(filename or "输入")
    path = out_dir_guard(field(fields, "path"))
    filename = (field(fields, "filename")
                or core.upload_meta(path).get("name")
                or os.path.basename(path))
    return path, filename


@router.post("/api/parse")
async def parse(request: Request):
    fields = await read_form(request)
    return await run_in_threadpool(_parse_sync, fields)


def _parse_sync(fields, progress=None) -> dict:
    sheet = field(fields, "sheet") or None
    params = params_from(fields)
    task_id = field(fields, "task_id")
    task = workbench.get_task(task_id) if task_id else None
    path, filename = _resolve_input(fields, task)
    same_file = bool(task and task.get("upload_path") == path)
    item_overrides = (task.get("item_overrides") or {}) if same_file else {}
    field_overrides = (task.get("field_overrides") or {}) if same_file else {}
    incoming_file_params = (file_params_from(fields) if "file_params" in fields
                            else ((task.get("file_params") or {}) if same_file else {}))

    _stage(progress, 3, "读取文件")
    if progress is not None:
        progress.estimate(5, 58, _estimate_parse_seconds(path), "解析资料")
    parsed = parse_any(path, sheet=sheet)
    if progress is not None:
        progress.stop()
    _stage(progress, 60, "判定分类与模板")
    if progress is not None:
        progress.estimate(60, 85, max(3.0, len(parsed.get("rows") or []) * 0.45), "判定分类与模板")
    prep = prepare_groups(
        parsed, project_code=params["project_code"] or None,
        date=params["date"] or None, dept=params["dept"] or None,
        use_dept=params["use_dept"] or None, manager=params["manager"] or None,
        user=params["user"] or None, location=params["location"] or None,
        unit_name=params["unit_kw"] or None,
        item_overrides=item_overrides, field_overrides=field_overrides,
        book_name=params["book_name"] or None, file_params=incoming_file_params)
    if progress is not None:
        progress.stop()
    _stage(progress, 88, "保存任务")
    project = {k: (v.isoformat() if hasattr(v, "isoformat") else v)
               for k, v in (parsed.get("project") or {}).items()}
    stem = os.path.basename(filename or "输入")
    task_fields = {
        "upload_path": path, "upload_name": os.path.splitext(stem)[0],
        "sheet": sheet, "raw_count": len(parsed["rows"]),
        "item_count": prep["total_items"], "missing_count": len(prep["missing"]),
        "missing": prep["missing"], "params": {k: v for k, v in params.items() if v},
        "project": project, "status": "parsed",
        "generated_id": None, "generated_name": None, "generated_path": None,
        "generated_at": None, "generated_rows": None, "generated_files": [],
        "item_overrides": item_overrides, "field_overrides": field_overrides,
        "generated_params": None,
        "file_params": prep.get("file_params") or {},
        "file_missing": prep.get("file_missing") or [],
    }
    if task:
        if not task.get("upload_path"):
            task_fields["name"] = stem
        task = workbench.update_task(task["id"], **task_fields)
    else:
        task = workbench.create_task(name=stem, **task_fields)
    _stage(progress, 97, "整理结果")
    return core.serialize_parsed(parsed, prep, path, params, task, display_name=stem)


@router.post("/api/preview")
async def preview(request: Request):
    fields = await read_form(request)
    return await run_in_threadpool(_preview_sync, fields)


def _preview_sync(fields, progress=None) -> dict:
    path = out_dir_guard(field(fields, "path"))
    sheet = field(fields, "sheet") or None
    params = params_from(fields)
    task_id = field(fields, "task_id")
    task = workbench.get_task(task_id) if task_id else None
    incoming_file_params = (file_params_from(fields) if "file_params" in fields
                            else ((task or {}).get("file_params") or {}))
    _stage(progress, 3, "读取文件")
    if progress is not None:
        progress.estimate(5, 56, _estimate_parse_seconds(path), "解析资料")
    parsed = parse_any(path, sheet=sheet)
    if progress is not None:
        progress.stop()
    if not parsed.get("rows"):
        raise HTTPException(status_code=400, detail="未识别到可入库的物品，无法预览")
    _stage(progress, 58, "判定分类与模板")
    if progress is not None:
        progress.estimate(58, 84, max(3.0, len(parsed.get("rows") or []) * 0.45), "判定分类与模板")
    prep = prepare_groups(
        parsed, project_code=params["project_code"] or None,
        date=params["date"] or None, dept=params["dept"] or None,
        use_dept=params["use_dept"] or None, manager=params["manager"] or None,
        user=params["user"] or None, location=params["location"] or None,
        unit_name=params["unit_kw"] or None,
        item_overrides=(task or {}).get("item_overrides") or {},
        field_overrides=(task or {}).get("field_overrides") or {},
        book_name=params["book_name"] or None, file_params=incoming_file_params)
    if progress is not None:
        progress.stop()
    _stage(progress, 86, "组装预览")
    groups_payload = []
    for group in prep["groups"]:
        columns = group.get("columns") or []
        rows_out = []
        for row in group.get("rows") or []:
            values = []
            for column in columns:
                value = row.get(column)
                if hasattr(value, "strftime"):
                    value = value.strftime("%Y-%m-%d")
                values.append(value)
            rows_out.append(values)
        groups_payload.append({
            "template_id": group.get("template_id"),
            "template_name": group.get("template_name"),
            "template_path": group.get("template_path"),
            "template_sheet": group.get("template_sheet"),
            "available": group.get("available"), "error": group.get("error"),
            "columns": columns, "required": group.get("required") or [],
            "rows": rows_out, "row_count": len(rows_out),
            "item_count": group.get("item_count"), "preview": group.get("preview") or [],
            "missing": group.get("missing") or [],
            "missing_text": group.get("missing_text") or "",
            "ai_fields": group.get("ai_fields") or {},
            "sources": group.get("sources") or [],
            "file_labels": group.get("file_labels") or [],
            "row_ai_fields": [(row.get("_ai_fields") or [])
                              for row in (group.get("rows") or [])],
            "row_keys": [(row.get("_item_key") or "")
                         for row in (group.get("rows") or [])],
        })
    out = {
        "groups": groups_payload, "items": prep["items"],
        "total_items": prep["total_items"],
        "missing": prep["missing"], "missing_text": prep["missing_text"],
        "warnings": prep.get("warnings", []), "excluded": prep.get("excluded", []),
        "fee_rows": prep.get("fee_rows", []),
        "bundles": prep.get("bundles", []),
        "params": {k: v for k, v in params.items() if v},
        "file_params": prep.get("file_params") or {},
        "file_values": prep.get("file_values") or {},
        "file_missing": prep.get("file_missing") or [],
        "files": prep.get("files") or [],
        "param_issues": prep.get("param_issues") or [],
        "param_candidates": prep.get("param_candidates") or {},
    }
    # 兼容旧接口（单模板/设备模板）
    device = next((g for g in groups_payload if g.get("template_id") == "device"), None)
    device = device or (groups_payload[0] if groups_payload else None)
    if device:
        out.update({"columns": device["columns"], "required": sorted(device["required"]),
                    "rows": device["rows"], "row_count": device["row_count"]})
    _stage(progress, 96, "校验缺项")
    return out


@router.post("/api/generate")
async def generate(request: Request):
    fields = await read_form(request)
    return await run_in_threadpool(_generate_sync, fields)


def _generate_sync(fields, progress=None) -> dict:
    path = out_dir_guard(field(fields, "path"))
    sheet = field(fields, "sheet") or None
    params = params_from(fields)
    unit_kw = params["unit_kw"]
    task_id = field(fields, "task_id")
    task = workbench.get_task(task_id) if task_id else None
    if task is None:
        task = workbench.find_by_path(path)
    incoming_file_params = (file_params_from(fields) if "file_params" in fields
                            else ((task or {}).get("file_params") or {}))
    _stage(progress, 3, "读取文件")
    if progress is not None:
        progress.estimate(5, 56, _estimate_parse_seconds(path), "解析资料")
    parsed = parse_any(path, sheet=sheet)
    if progress is not None:
        progress.stop()
    if not parsed.get("rows"):
        raise HTTPException(status_code=400,
                            detail="未识别到可入库的物品，请检查上传资料（可在解析预览的“文件解析情况”查看原因）")
    _stage(progress, 58, "判定分类与模板")
    if progress is not None:
        progress.estimate(58, 82, max(3.0, len(parsed.get("rows") or []) * 0.45), "判定分类与模板")
    prep = prepare_groups(
        parsed, project_code=params["project_code"] or None,
        date=params["date"] or None, dept=params["dept"] or None,
        use_dept=params["use_dept"] or None, manager=params["manager"] or None,
        user=params["user"] or None, location=params["location"] or None,
        unit_name=unit_kw or None,
        item_overrides=(task or {}).get("item_overrides") or {},
        field_overrides=(task or {}).get("field_overrides") or {},
        book_name=params["book_name"] or None, file_params=incoming_file_params)
    if progress is not None:
        progress.stop()
    usable = [g for g in prep["groups"]
              if g.get("template_id") and g.get("available") and g.get("rows")]
    target_raw = (field(fields, "file") or field(fields, "file_name")
                  or field(fields, "file_index") or field(fields, "file_label"))
    target_source = resolve_file_name(parsed, target_raw) if target_raw else None
    if target_raw and not target_source:
        raise HTTPException(status_code=400, detail="指定的文件不存在")
    if target_source:
        usable = [g for g in usable if target_source in (g.get("sources") or [])]
        if not usable:
            raise HTTPException(status_code=400, detail="该文件没有可生成的信息卡")
    if not usable:
        message = "没有可生成的信息卡：请检查资产分类是否已判定，或模板文件是否可读"
        broken = [g for g in prep["groups"] if g.get("error")]
        if broken:
            message += "；" + "；".join(f"{g.get('template_name')}: {g['error']}" for g in broken[:3])
        raise HTTPException(status_code=400, detail=message)
    stem = (core.UPLOAD_NAMES.get(path)
            or (task.get("upload_name") if task else None)
            or os.path.splitext(os.path.basename(path))[0]
            or "输入")
    stem = re.sub(r'[\\/:*?"<>|]', "_", str(stem)).strip() or "输入"
    generated, stored_files = [], []
    for index, group in enumerate(usable):
        _stage(progress, 82 + int(15 * index / max(1, len(usable))),
               f"生成 {group.get('template_name') or '信息卡'}")
        name = f"{stem}_{group['template_name']}.xlsx"
        job_id = uuid.uuid4().hex[:10]
        final = os.path.join(config.OUT_DIR, f"{job_id}_{name}")
        row_count = fill_card(final, group.get("write_rows") or group["rows"],
                              template_path=group["template_path"],
                              sheet_name=group["template_sheet"])
        validation = validate_card(final, group["template_sheet"], group["template_path"])
        summary: dict[str, list] = {}
        for _, kind, message in validation["issues"]:
            summary.setdefault(kind, []).append(message)
        summary.pop("必填为空", None)
        job = {"id": job_id, "name": name, "template_id": group["template_id"],
               "template_name": group["template_name"], "rows": row_count,
               "missing": group["missing"], "missing_text": group["missing_text"],
               "validation": summary, "ai_fields": group.get("ai_fields") or {},
               "source": target_source or ((group.get("sources") or [None])[0]
                                          if len(group.get("sources") or []) == 1 else None),
               "file_label": (group.get("file_labels") or [""])[0]}
        core.JOBS[job_id] = {"out_path": final, "name": name,
                             "template_id": group["template_id"]}
        generated.append(job)
        stored_files.append({**job, "path": final})
    result = {"generated": generated, "missing": prep["missing"],
              "missing_text": prep["missing_text"],
              "file_params": prep.get("file_params") or {},
              "file_missing": prep.get("file_missing") or [],
              "file_values": prep.get("file_values") or {},
              "param_issues": prep.get("param_issues") or []}
    if len(generated) == 1:
        result.update(generated[0])
    if task:
        if target_source:
            existing_files = [f for f in (task.get("generated_files") or [])
                              if f.get("source") != target_source]
            merged_files = existing_files + stored_files
        else:
            merged_files = stored_files
        task = workbench.update_task(
            task["id"], status="generated",
            generated_id=generated[0]["id"], generated_name=generated[0]["name"],
            generated_path=stored_files[0]["path"],
            generated_rows=generated[0]["rows"], generated_files=merged_files,
            missing=prep["missing"], missing_count=len(prep["missing"]),
            params={k: v for k, v in params.items() if v},
            generated_params={k: v for k, v in params.items() if v},
            file_params=prep.get("file_params") or {},
            file_missing=prep.get("file_missing") or [])
        result["task_id"] = task["id"]
    if prep["missing"]:
        result["notify_text"] = notify.missing_text(
            unit_kw, prep["missing"], sum(job["rows"] for job in generated),
            "、".join(job["name"] for job in generated))
        result["notify"] = notify.send_markdown(result["notify_text"])
    _stage(progress, 97, "校验并保存")
    return result
