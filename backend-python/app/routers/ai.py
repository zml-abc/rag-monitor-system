# -*- coding: utf-8 -*-
"""AI 助手：任务聊天（附带任务上下文）与清空聊天记录。"""
import datetime

from fastapi import APIRouter, Body, HTTPException
from starlette.concurrency import run_in_threadpool

from app import core
from rk_system import llm, workbench

router = APIRouter(tags=["ai"])


@router.post("/api/ai/chat")
async def chat(payload: dict = Body(default={})):
    message = str((payload or {}).get("message") or "").strip()
    if not message:
        raise HTTPException(status_code=400, detail="请输入要问模型的内容")
    task_id = (payload or {}).get("task_id")
    include_context = bool((payload or {}).get("include_context", True))
    return await run_in_threadpool(_chat_sync, task_id, message, include_context)


def _chat_sync(task_id, message: str, include_context: bool) -> dict:
    import os

    task = workbench.get_task(task_id) if task_id else None
    history = list((task or {}).get("chat") or [])
    prior = [m for m in history[-12:] if m.get("role") in ("user", "assistant") and m.get("text")]
    context = ""
    if include_context and task and task.get("upload_path") and os.path.exists(task["upload_path"]):
        try:
            context = core.task_context(task)
        except Exception as exc:
            context = f"（任务上下文读取失败：{exc}）"
    messages = [{"role": "system", "content": core.AI_SYSTEM}]
    if context:
        messages.append({"role": "system", "content": "当前任务资料上下文：\n" + context})
    for item in prior:
        messages.append({"role": item["role"], "content": str(item.get("text") or "")[:2000]})
    messages.append({"role": "user", "content": message[:4000]})
    stamp = datetime.datetime.now().strftime("%H:%M")
    history.append({"role": "user", "text": message, "time": stamp})
    try:
        result = llm.call_chat(messages)
    except Exception as exc:
        history.append({"role": "error", "text": str(exc), "time": stamp})
        if task:
            workbench.update_task(task["id"], chat=history[-100:])
        raise HTTPException(status_code=502, detail=str(exc)) from exc
    reply_text, params = core.parse_ai_reply(result.get("reply") or "")
    history.append({"role": "assistant", "text": reply_text, "time": stamp,
                    "profile": result.get("profile"), "model": result.get("model")})
    if task:
        updates = {"chat": history[-100:]}
        if params:
            merged = dict(task.get("params") or {})
            merged.update(params)
            updates["params"] = merged
        task = workbench.update_task(task["id"], **updates)
    return {**result, "reply": reply_text, "params": params}


@router.post("/api/ai/clear")
def clear_chat(payload: dict = Body(default={})):
    task = workbench.get_task((payload or {}).get("task_id") or "")
    if not task:
        raise HTTPException(status_code=404, detail="当前对话不存在")
    workbench.update_task(task["id"], chat=[])
    return {"ok": True, "task_id": task["id"]}