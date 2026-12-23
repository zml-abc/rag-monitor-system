@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

set "PY=python"
if exist "%~dp0..\.runtime\python\python.exe" set "PY=%~dp0..\.runtime\python\python.exe"

set "PYTHONIOENCODING=utf-8"

echo [backend-python] python: %PY%
echo [backend-python] starting FastAPI (RK_PORT from root .env; default 8000)
"%PY%" run.py
endlocal
