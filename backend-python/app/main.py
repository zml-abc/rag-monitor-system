# -*- coding: utf-8 -*-
"""FastAPI 应用入口。

启动（在 backend-python 目录）：
    python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
或者：
    python run.py
"""
import logging
import os
import sys

from contextlib import asynccontextmanager
from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

# 允许 `python app/main.py` 与 uvicorn 两种启动方式都能找到 rk_system 包
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

from app import __version__
from app.routers import ai, cards, files, jobs, resources, tasks, tools  # noqa: E402
from rk_system import config  # noqa: E402

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
logger = logging.getLogger("backend-python")


def create_app() -> FastAPI:
    @asynccontextmanager
    async def lifespan(_: FastAPI):
        logger.info("数据目录：%s", config.OUT_DIR)
        logger.info("接口文档：http://127.0.0.1:%s/docs", os.environ.get("RK_PORT", "8000"))
        yield

    application = FastAPI(
        title="入库信息卡自动回填 · 后端服务",
        description="为前端工作台提供上传解析、模板分组、预览生成、任务与模型配置等 HTTP API。",
        version=__version__,
        docs_url="/docs",
        redoc_url="/redoc",
        openapi_url="/openapi.json",
        lifespan=lifespan,
    )

    application.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_credentials=False,
        allow_methods=["*"],
        allow_headers=["*"],
    )

    for module in (cards, tasks, resources, ai, tools, files, jobs):
        application.include_router(module.router)

    @application.exception_handler(HTTPException)
    async def http_error(_: Request, exc: HTTPException):
        # 前端统一读取 {"error": "..."}
        return JSONResponse(status_code=exc.status_code, content={"error": str(exc.detail)})

    @application.exception_handler(RequestValidationError)
    async def validation_error(_: Request, exc: RequestValidationError):
        first = exc.errors()[0] if exc.errors() else {}
        location = ".".join(str(part) for part in first.get("loc", []))
        message = first.get("msg", "参数校验失败")
        return JSONResponse(status_code=400,
                            content={"error": f"参数校验失败：{location or 'body'} {message}"})

    @application.exception_handler(ValueError)
    async def value_error(_: Request, exc: ValueError):
        return JSONResponse(status_code=400, content={"error": str(exc)})

    @application.exception_handler(Exception)
    async def unhandled(_: Request, exc: Exception):
        logger.exception("未处理的异常")
        return JSONResponse(status_code=500,
                            content={"error": f"{type(exc).__name__}: {exc}"})

    @application.get("/", tags=["meta"])
    def index():
        return {"service": "backend-python", "version": __version__,
                "description": "入库信息卡自动回填后端（FastAPI）",
                "docs": "/docs", "health": "/api/health",
                "api_base": "/api"}

    return application


app = create_app()
