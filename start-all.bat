@echo off
setlocal
chcp 65001 >nul
set "ROOT=%~dp0"

where docker >nul 2>&1
if errorlevel 1 (
  echo Docker is not installed or not in PATH. Install Docker Desktop and retry.
  pause
  exit /b 1
)

set "DOCKER_DESKTOP="
if exist "%ProgramFiles%\Docker\Docker\Docker Desktop.exe" set "DOCKER_DESKTOP=%ProgramFiles%\Docker\Docker\Docker Desktop.exe"
if not defined DOCKER_DESKTOP if exist "%LOCALAPPDATA%\Docker\Docker Desktop.exe" set "DOCKER_DESKTOP=%LOCALAPPDATA%\Docker\Docker Desktop.exe"
if not defined DOCKER_DESKTOP for /f "delims=" %%I in ('where docker 2^>nul') do if not defined DOCKER_DESKTOP if exist "%%~dpI..\..\Docker Desktop.exe" set "DOCKER_DESKTOP=%%~dpI..\..\Docker Desktop.exe"

docker info >nul 2>&1
if errorlevel 1 (
  echo [0/4] starting Docker Desktop...
  if defined DOCKER_DESKTOP (
    start "" "%DOCKER_DESKTOP%"
  ) else (
    echo Docker Desktop is not running. Start Docker manually and run this script again.
    pause
    exit /b 1
  )
  for /l %%i in (1,1,60) do (
    timeout /t 2 >nul
    docker info >nul 2>&1 && goto docker_ready
  )
  echo Docker engine did not start within 120 seconds. Start Docker Desktop manually and retry.
  pause
  exit /b 1
)

:docker_ready
echo [1/4] starting MySQL container...
docker start rag-monitor-mysql >nul 2>&1
if errorlevel 1 (
  echo MySQL container "rag-monitor-mysql" was not found. Create it first, see 环境安装说明.md.
  pause
  exit /b 1
)
timeout /t 4 >nul

echo [2/4] starting form backend (FastAPI :8000)...
start "Form Backend (FastAPI)" cmd /k ""%ROOT%backend-python\start.bat""
timeout /t 4 >nul

echo [3/4] starting monitor backend (Spring Boot :8080)...
start "RAG Backend" cmd /k ""%ROOT%backend\start.bat""
timeout /t 6 >nul

echo [4/4] starting frontend...
start "RAG Frontend" cmd /k ""%ROOT%frontend\start.bat""
timeout /t 8 >nul

start "" "http://127.0.0.1:5175/"
echo.
echo Frontend:        http://127.0.0.1:5175/
echo Form backend:    http://127.0.0.1:8000/api/health   (docs: /docs)
echo Monitor backend: http://127.0.0.1:8080/api/health
echo Login:           not required
endlocal
