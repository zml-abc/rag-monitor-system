# -*- coding: utf-8 -*-
"""长任务异步接口：提交作业 → 轮询进度 → 取结果。

前端在解析/预览/生成/PDF 识别时使用，按钮旁显示「已解析 xx%」。
同步接口（/api/parse 等）保留，供脚本和兼容调用。
"""
from fastapi import APIRouter, HTTPException, Request

from app import jobs
from app.http import read_form
from app.routers import cards, tools

router = APIRouter(tags=["jobs"])


@router.post("/api/jobs/parse")
async def start_parse(request: Request):
    fields = await read_form(request)
    job = jobs.submit("parse", lambda progress: cards._parse_sync(fields, progress))
    return {"job_id": job.id}


@router.post("/api/jobs/preview")
async def start_preview(request: Request):
    fields = await read_form(request)
    job = jobs.submit("preview", lambda progress: cards._preview_sync(fields, progress))
    return {"job_id": job.id}


@router.post("/api/jobs/generate")
async def start_generate(request: Request):
    fields = await read_form(request)
    job = jobs.submit("generate", lambda progress: cards._generate_sync(fields, progress))
    return {"job_id": job.id}


@router.post("/api/jobs/pdf-ocr")
async def start_pdf_ocr(request: Request):
    fields = await read_form(request)
    job = jobs.submit("pdf-ocr", lambda progress: tools._pdf_ocr_sync(fields, progress))
    return {"job_id": job.id}


@router.get("/api/jobs/{job_id}")
def job_status(job_id: str):
    job = jobs.get(job_id)
    if job is None:
        raise HTTPException(status_code=404, detail="任务不存在或已过期，请重新发起")
    return job.snapshot()