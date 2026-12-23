# -*- coding: utf-8 -*-
"""文件下载：生成的信息卡、工具产物。"""
import os

from fastapi import APIRouter, HTTPException
from fastapi.responses import FileResponse

from app import core
from rk_system import workbench

router = APIRouter(tags=["files"])


@router.get("/download/{job_id}")
def download(job_id: str):
    job = core.JOBS.get(job_id)
    if job and os.path.exists(job["out_path"]):
        return FileResponse(job["out_path"], filename=job["name"])
    task = workbench.find_by_job(job_id)
    if task:
        for item in task.get("generated_files") or []:
            if item.get("id") == job_id and os.path.exists(item.get("path") or ""):
                return FileResponse(item["path"], filename=item.get("name") or "信息卡.xlsx")
        if task.get("generated_path") and os.path.exists(task["generated_path"]):
            return FileResponse(task["generated_path"],
                                filename=task.get("generated_name") or "信息卡.xlsx")
    raise HTTPException(status_code=404, detail="文件不存在或已过期，请重新生成")