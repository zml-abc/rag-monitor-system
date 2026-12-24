@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

set "PY=%~dp0.venv\Scripts\python.exe"
if not exist "%PY%" set "PY=python"

set "PYTHONIOENCODING=utf-8"

echo [backend-python] python: %PY%
echo [backend-python] starting FastAPI (RK_PORT from root .env; default 8000)
"%PY%" run.py
endlocal
