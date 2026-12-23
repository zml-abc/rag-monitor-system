@echo off
chcp 65001 >nul
cd /d "%~dp0"

where mvn >nul 2>&1
if errorlevel 1 (
  echo Maven was not found in PATH. Install Maven 3.9+ and Java 21, then retry.
  pause
  exit /b 1
)
where java >nul 2>&1
if errorlevel 1 (
  echo Java was not found in PATH. Install JDK 21, then retry.
  pause
  exit /b 1
)

echo [backend] building jar...
call mvn -q -DskipTests package
if errorlevel 1 (
  echo [backend] build failed
  exit /b 1
)
rem Keep the running backend on a stable copy: rebuilding target may replace the jar in use.
if not exist "runtime" mkdir "runtime"
copy /Y "target\rag-monitor-backend-0.0.1-SNAPSHOT.jar" "runtime\rag-monitor-backend.jar" >nul
if errorlevel 1 (
  echo [backend] copy jar to runtime failed
  exit /b 1
)
echo [backend] starting on http://127.0.0.1:8080
java -jar "runtime\rag-monitor-backend.jar"
