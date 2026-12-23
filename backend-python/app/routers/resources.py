# -*- coding: utf-8 -*-
"""模板、模型、设置与单位候选路由。"""
import os

from fastapi import APIRouter, Body, HTTPException
from fastapi.responses import FileResponse

from app import core
from app.http import out_dir_guard
from rk_system import config, llm, template_registry
from rk_system.pipeline import dept_candidates, unit_candidates

router = APIRouter(tags=["resources"])


@router.get("/api/templates")
def list_templates():
    out = []
    for tid in template_registry.ordered_ids():
        meta = template_registry.template_meta(tid)
        try:
            info = template_registry.template_info(tid)
            available, error = True, ""
        except Exception as exc:
            info, available, error = None, False, f"{type(exc).__name__}: {exc}"
        out.append({
            "id": tid, "display": meta["display"], "file": meta["file"],
            "sheet": meta["sheet"], "order": meta["order"],
            "available": available, "columns": len(info["columns"]) if info else 0,
            "required": len(info["required"]) if info else 0, "error": error,
            "route": template_registry.route_hint(tid),
        })
    return {"templates": out}


@router.post("/api/templates/upload")
def upload_template(payload: dict = Body(default={})):
    tid = str((payload or {}).get("template_id") or "").strip()
    source = os.path.abspath(str((payload or {}).get("path") or ""))
    if not tid or tid not in template_registry.TEMPLATES:
        raise HTTPException(status_code=400, detail="请选择要替换的模板")
    out_root = os.path.abspath(config.OUT_DIR) + os.sep
    if not source.startswith(out_root) or not os.path.exists(source) or not source.lower().endswith(".xlsx"):
        raise HTTPException(status_code=400, detail="请先上传 xlsx 模板文件")
    try:
        info = template_registry.install_template(tid, source)
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"模板校验失败：{exc}") from exc
    core.discard_upload_if_unused(source)
    return {"ok": True, "template": info}


@router.get("/api/models")
def get_models():
    return llm.public_config()


@router.post("/api/models/save")
def save_model(payload: dict = Body(default={})):
    return llm.save_profile(payload or {})


@router.post("/api/models/add")
def add_model(payload: dict = Body(default={})):
    return llm.add_profile((payload or {}).get("name"))


@router.post("/api/models/activate")
def activate_model(payload: dict = Body(default={})):
    return llm.activate_profile((payload or {}).get("id"))


@router.post("/api/models/test")
def test_model(payload: dict = Body(default={})):
    return llm.test_connection((payload or {}).get("id"))


@router.get("/api/settings")
def get_settings():
    return {"settings": core.load_app_settings()}


@router.post("/api/settings")
def save_settings(payload: dict = Body(default={})):
    current = core.load_app_settings() or dict(core.DEFAULT_APP_SETTINGS)
    incoming = (payload or {}).get("settings")
    if isinstance(incoming, dict):
        current.update(incoming)
    return {"ok": True, "settings": core.save_app_settings(current)}


@router.get("/api/units")
def units(kw: str = ""):
    return {"units": unit_candidates(kw), "depts": dept_candidates(kw)}


@router.get("/files/classification.xlsx")
def classification_file():
    path = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(
        os.path.abspath(__file__)))), "rk_system", "docs", "资产分类清单.xlsx")
    if not os.path.exists(path):
        raise HTTPException(status_code=404, detail="资产分类清单未随仓库提供")
    return FileResponse(path, media_type="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        filename="资产分类清单.xlsx")