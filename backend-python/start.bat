@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

set "PY=python"
if exist "%~dp0..\.runtime\python\python.exe" set "PY=%~dp0..\.runtime\python\python.exe"

set "PYTHONIOENCODING=utf-8"
if "%RK_PORT%"=="" set "RK_PORT=8000"

echo [backend-python] python: %PY%
echo [backend-python] FastAPI: http://127.0.0.1:%RK_PORT/  docs: /docs
"%PY%" -m uvicorn app.main:app --host 127.0.0.1 --port %RK_PORT%
endlocal
