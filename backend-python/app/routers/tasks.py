# -*- coding: utf-8 -*-
"""任务（对话）管理路由：列表、加载、新建、重命名、删除、参数与人工修正。"""
import datetime
import json

from fastapi import APIRouter, Body, HTTPException
from fastapi.responses import Response

from app import core
from rk_system.archive import parse_any
from rk_system.pipeline import normalize_file_params
from rk_system import config, template_registry, workbench

router = APIRouter(tags=["tasks"])


def _summary_or_404(task_id: str) -> dict:
    task = workbench.get_task(task_id) if task_id else None
    if not task:
        raise HTTPException(status_code=404, detail="对话不存在")
    return task


@router.get("/api/tasks")
def list_tasks():
    return {"tasks": workbench.list_tasks()}


@router.get("/api/tasks/export")
def export_tasks():
    payload = json.dumps(workbench._load(), ensure_ascii=False, indent=1).encode("utf-8")
    name = "workbench_tasks_backup_" + datetime.datetime.now().strftime("%Y%m%d_%H%M%S") + ".json"
    return Response(content=payload, media_type="application/json; charset=utf-8",
                    headers={"Content-Disposition": f"attachment; filename*=UTF-8''{name}"})


@router.get("/api/tasks/{task_id}")
def get_task(task_id: str):
    task = workbench.get_task(task_id)
    if not task:
        raise HTTPException(status_code=404, detail="任务不存在")
    upload_path = task.get("upload_path")
    if not upload_path:
        return core.blank_task_payload(task)
    import os

    if not os.path.exists(upload_path):
        raise HTTPException(status_code=404, detail="该任务的上传文件已不存在")
    try:
        parsed, prep = core.task_parsed_prep(task)
    except Exception as exc:
        raise HTTPException(status_code=500, detail=f"任务加载失败：{type(exc).__name__}: {exc}") from exc
    if (task.get("raw_count") != len(parsed["rows"])
            or task.get("item_count") != prep["total_items"]
            or task.get("missing_count") != len(prep["missing"])):
        project = {k: (v.isoformat() if hasattr(v, "isoformat") else v)
                   for k, v in (parsed.get("project") or {}).items()}
        task = workbench.update_task(
            task["id"], raw_count=len(parsed["rows"]),
            item_count=prep["total_items"], missing_count=len(prep["missing"]),
            missing=prep["missing"], project=project) or task
    return core.serialize_parsed(parsed, prep, upload_path, task.get("params") or {},
                                 task, display_name=task.get("name"))


@router.post("/api/tasks/new")
def new_task(payload: dict = Body(default={})):
    task = workbench.create_blank(name=(payload or {}).get("name"))
    return {"id": task["id"], "task": workbench.summary(task), "tasks": workbench.list_tasks()}


@router.post("/api/tasks/rename")
def rename_task(payload: dict = Body(default={})):
    task_id = (payload or {}).get("task_id")
    name = str((payload or {}).get("name") or "").strip()
    if not task_id or not name:
        raise HTTPException(status_code=400, detail="对话名称不能为空")
    task = workbench.update_task(task_id, name=name[:120])
    if not task:
        raise HTTPException(status_code=404, detail="对话不存在")
    return {"ok": True, "task": workbench.summary(task), "tasks": workbench.list_tasks()}


@router.post("/api/tasks/delete")
def delete_task(payload: dict = Body(default={})):
    task_id = (payload or {}).get("task_id")
    task = workbench.delete_task(task_id) if task_id else None
    if not task:
        raise HTTPException(status_code=404, detail="对话不存在")
    core.cleanup_task_files(task)
    return {"ok": True, "task_id": task_id, "tasks": workbench.list_tasks()}


@router.post("/api/tasks/delete_many")
def delete_many(payload: dict = Body(default={})):
    ids = (payload or {}).get("task_ids") or []
    removed = workbench.delete_tasks(ids)
    for task in removed:
        core.cleanup_task_files(task)
    return {"ok": True, "removed": len(removed), "tasks": workbench.list_tasks()}


@router.post("/api/tasks/params")
def save_params(payload: dict = Body(default={})):
    task = _summary_or_404((payload or {}).get("task_id"))
    incoming = (payload or {}).get("params") or {}
    merged = dict(task.get("params") or {})
    for key in core.PARAM_KEYS:
        if key in incoming:
            merged[key] = str(incoming.get(key) or "").strip()
    updates = {"params": merged}
    incoming_files = (payload or {}).get("file_params")
    if isinstance(incoming_files, dict) and task.get("upload_path"):
        parsed = parse_any(task["upload_path"], sheet=task.get("sheet"))
        existing_files = normalize_file_params(parsed, task.get("file_params") or {})
        normalized = normalize_file_params(parsed, incoming_files)
        for source, values in normalized.items():
            entry = dict(existing_files.get(source) or {})
            entry.update(values)
            existing_files[source] = entry
        updates["file_params"] = existing_files
    task = workbench.update_task(task["id"], **updates)
    return {"ok": True, "task": workbench.summary(task)}


@router.post("/api/tasks/item_override")
def item_override(payload: dict = Body(default={})):
    task = workbench.get_task((payload or {}).get("task_id") or "")
    key = str((payload or {}).get("key") or "").strip()
    if not task or not key:
        raise HTTPException(status_code=400, detail="对话或物品标识不存在")
    cls_value = core.normalize_cls_override((payload or {}).get("cls"))
    if cls_value is None:
        raise HTTPException(status_code=400,
                            detail="资产分类须为国标末级分类，格式：编码-名称（如 A05020199-其他厨卫用具）")
    template_id = str((payload or {}).get("template_id") or "").strip()
    if template_id and template_id not in template_registry.TEMPLATES:
        raise HTTPException(status_code=400, detail="模板不存在")
    overrides = dict(task.get("item_overrides") or {})
    entry = dict(overrides.get(key) or {})
    if cls_value:
        entry["cls"] = cls_value
    else:
        entry.pop("cls", None)
    if template_id:
        entry["template_id"] = template_id
    else:
        entry.pop("template_id", None)
    if entry:
        overrides[key] = entry
    else:
        overrides.pop(key, None)
    task = workbench.update_task(task["id"], item_overrides=overrides)
    return {"ok": True, "task": workbench.summary(task)}


@router.post("/api/tasks/field_override")
def field_override(payload: dict = Body(default={})):
    task = workbench.get_task((payload or {}).get("task_id") or "")
    incoming = (payload or {}).get("overrides") or {}
    if not task or not isinstance(incoming, dict):
        raise HTTPException(status_code=400, detail="对话或复核内容不存在")
    merged = dict(task.get("field_overrides") or {})
    for key, values in incoming.items():
        key = str(key or "").strip()
        if not key or not isinstance(values, dict):
            continue
        entry = dict(merged.get(key) or {})
        for name, value in values.items():
            name = str(name or "").strip()
            if not name:
                continue
            entry[name] = "" if value in (None, "") else str(value).strip()
        merged[key] = entry
    task = workbench.update_task(task["id"], field_overrides=merged)
    return {"ok": True, "task": workbench.summary(task)}


@router.get("/api/knowledge")
def knowledge():
    from rk_system.pipeline import name_class_map, section_class_map

    return {"sections": len(section_class_map()), "names": len(name_class_map())}


@router.get("/api/health")
def health():
    """后端自检：数据目录、模板可用数量、模型是否就绪。"""
    import os

    templates = []
    for tid in template_registry.ordered_ids():
        try:
            template_registry.template_info(tid)
            templates.append(tid)
        except Exception:
            continue
    return {"ok": True, "service": "backend-python", "out_dir": config.OUT_DIR,
            "out_dir_exists": os.path.isdir(config.OUT_DIR),
            "templates_available": len(templates), "templates_total": len(template_registry.ordered_ids()),
            "llm": core.llm_status()}
