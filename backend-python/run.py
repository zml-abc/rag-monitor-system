# -*- coding: utf-8 -*-
"""开发启动脚本：python run.py（等价于 uvicorn app.main:app）。

端口取环境变量 RK_PORT，默认 8000。
"""
import os
import sys

ROOT = os.path.dirname(os.path.abspath(__file__))
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

if __name__ == "__main__":
    import uvicorn

    port = int(os.environ.get("RK_PORT", "8000"))
    uvicorn.run("app.main:app", host="127.0.0.1", port=port, reload=False, log_level="info")