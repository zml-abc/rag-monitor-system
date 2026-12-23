@echo off
chcp 65001 >nul
cd /d "%~dp0"

where npm >nul 2>&1
if errorlevel 1 (
  echo npm was not found in PATH. Install Node.js 22+ and retry.
  pause
  exit /b 1
)
if not exist "node_modules" (
  echo [frontend] installing dependencies...
  call npm install
)
echo [frontend] starting on http://127.0.0.1:5175
call npm run dev -- --host 127.0.0.1 --port 5175
