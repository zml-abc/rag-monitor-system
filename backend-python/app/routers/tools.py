# -*- coding: utf-8 -*-
"""侧边工具：PDF 转图片、PDF 识别、图片识别（结果下载走 /download/{id}）。"""
import os
import re
import shutil
import uuid

from fastapi import APIRouter, HTTPException, Request
from starlette.concurrency import run_in_threadpool

from app import core
from app.http import field, out_dir_guard, read_form
from rk_system import config, llm, pdf_tools

router = APIRouter(tags=["tools"])

IMAGE_EXTS = (".png", ".jpg", ".jpeg", ".bmp", ".webp", ".tif", ".tiff")

_CJK_RE = re.compile(r"[\u4e00-\u9fff]")
_TEXT_MIN_CHARS = 30


def _text_layer_ok(text: str) -> bool:
    """文字层是否可信：够长、乱码少、有中文（或无中文但有足够可读字符）。"""
    s = (text or "").strip()
    if len(s) < _TEXT_MIN_CHARS:
        return False
    if s.count("\ufffd") > max(2, int(len(s) * 0.02)):
        return False
    if len(_CJK_RE.findall(s)) >= 8:
        return True
    return len(re.sub(r"\s", "", s)) >= 60


def _failure_reason(failed) -> str:
    reasons = []
    for _, msg in failed:
        line = (str(msg or "").strip().splitlines() or [""])[0][:160]
        if line and line not in reasons:
            reasons.append(line)
    return "；".join(reasons[:2]) or "未知原因"


def _ocr_failure_text(failed, total: int) -> str:
    return f"PDF 识别失败：{len(failed)}/{total} 页未能识别。{_failure_reason(failed)}"


@router.post("/api/tool/pdf-to-images")
async def pdf_to_images(request: Request):
    fields = await read_form(request)
    return await run_in_threadpool(_pdf_to_images_sync, fields)


def _pdf_to_images_sync(fields) -> dict:
    path = out_dir_guard(field(fields, "path"))
    if not path.lower().endswith(".pdf"):
        raise HTTPException(status_code=400, detail="只能把 PDF 文件转换为图片")
    try:
        dpi = int(float(field(fields, "dpi") or "150"))
    except ValueError:
        dpi = 150
    dpi = max(72, min(300, dpi))
    pages = field(fields, "pages") or None
    job_id = uuid.uuid4().hex[:10]
    raw_name = field(fields, "name") or core.upload_meta(path).get("name") or os.path.basename(path)
    stem = os.path.splitext(os.path.basename(raw_name))[0] or "PDF"
    stem = re.sub(r'[\\/:*?"<>|]', "_", stem).strip() or "PDF"
    workdir = os.path.join(config.OUT_DIR, f"_tool_pdf_{job_id}")
    try:
        conversion = pdf_tools.pdf_to_images_zip(path, workdir, dpi=dpi, prefix=stem, pages=pages)
        name = f"{stem}_PDF转图片.zip"
        final = os.path.join(config.OUT_DIR, f"{job_id}_{name}")
        os.replace(conversion["zip_path"], final)
        core.JOBS[job_id] = {"out_path": final, "name": name}
        core.discard_upload_if_unused(path)
        return {"ok": True, "id": job_id, "name": name,
                "count": conversion["count"],
                "pages": conversion.get("pages") or [],
                "total_pages": conversion.get("total_pages"),
                "download": f"/download/{job_id}"}
    except HTTPException:
        raise
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"PDF 转图片失败：{type(exc).__name__}: {exc}") from exc
    finally:
        shutil.rmtree(workdir, ignore_errors=True)


@router.post("/api/tool/pdf-ocr")
async def pdf_ocr(request: Request):
    fields = await read_form(request)
    return await run_in_threadpool(_pdf_ocr_sync, fields)


def _pdf_ocr_sync(fields, progress=None) -> dict:
    path = out_dir_guard(field(fields, "path"))
    if not path.lower().endswith(".pdf"):
        raise HTTPException(status_code=400, detail="只能识别 PDF 文件")
    try:
        dpi = int(float(field(fields, "dpi") or "150"))
    except ValueError:
        dpi = 150
    dpi = max(72, min(250, dpi))
    pages = field(fields, "pages") or None
    job_id = uuid.uuid4().hex[:10]
    workdir = os.path.join(config.OUT_DIR, f"_tool_pdfocr_{job_id}")
    try:
        info = pdf_tools.pdf_page_texts(path, pages)
        texts = info["texts"]
        selected = info["pages"]
        if progress is not None:
            progress.set(5, "读取文字层")
        # 有文字层的页（数字版 PDF）直接本地返回，不再渲染页图、不调用模型
        needs_model = [p for p in selected if not _text_layer_ok(texts.get(p))]
        sections = {p: texts[p].strip() for p in selected if p not in needs_model}
        failed = []
        if needs_model:
            if progress is not None:
                progress.set(10, "渲染扫描页")
            conversion = pdf_tools.pdf_to_images_zip(path, workdir, dpi=dpi, prefix="PDF", pages=needs_model)
            images = list(zip(conversion.get("pages") or [], conversion.get("images") or []))
            for index, (page_no, image) in enumerate(images, start=1):
                text = ""
                try:
                    text = (llm.extract_text_from_image(image, hint=f"第{page_no}页") or "").strip()
                except Exception as exc:
                    failed.append((page_no, f"{type(exc).__name__}: {exc}"))
                else:
                    if text:
                        sections[page_no] = text
                    else:
                        failed.append((page_no, "模型没有返回文字"))
                finally:
                    if progress is not None:
                        progress.set(10 + int(85 * index / max(1, len(images))), f"识别第 {page_no} 页")
        total = len(selected)
        core.discard_upload_if_unused(path)
        # 全部失败时只回一条汇总，不再把每页报错拼进正文
        if failed and len(failed) >= total:
            raise HTTPException(status_code=502, detail=_ocr_failure_text(failed, total))
        text = "\n\n".join(f"【第 {p} 页】\n{sections[p]}" for p in selected if p in sections)
        if progress is not None:
            progress.set(96, "整理结果")
        return {"ok": True, "text": text, "count": total, "pages": selected,
                "total_pages": info["total_pages"], "recognized": len(sections),
                "failed": len(failed), "failed_pages": [p for p, _ in failed],
                "sources": {"text_layer": total - len(needs_model),
                            "model": len(needs_model) - len(failed)}}
    except HTTPException:
        raise
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"PDF 文字识别失败：{type(exc).__name__}: {exc}") from exc
    finally:
        shutil.rmtree(workdir, ignore_errors=True)


@router.post("/api/tool/image-ocr")
async def image_ocr(request: Request):
    fields = await read_form(request)
    return await run_in_threadpool(_image_ocr_sync, fields)


def _image_ocr_sync(fields) -> dict:
    path = out_dir_guard(field(fields, "path"))
    if os.path.splitext(path)[1].lower() not in IMAGE_EXTS:
        raise HTTPException(status_code=400, detail="请选择图片文件（png/jpg/jpeg/bmp/webp/tif）")
    name = field(fields, "name") or core.upload_meta(path).get("name") or os.path.basename(path)
    try:
        text = llm.extract_text_from_image(path, hint=name)
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"图片文字识别失败：{exc}") from exc
    core.discard_upload_if_unused(path)
    return {"ok": True, "text": text}
