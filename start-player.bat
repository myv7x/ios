@echo off
setlocal
cd /d "%~dp0"

if "%HOST%"=="" set "HOST=127.0.0.1"
if "%PORT%"=="" set "PORT=3000"
if "%OPEN_BROWSER%"=="" set "OPEN_BROWSER=1"

set "NODE_EXE="
where node >nul 2>nul && set "NODE_EXE=node"
if not defined NODE_EXE if exist "%LOCALAPPDATA%\pi-node\current\node.exe" set "NODE_EXE=%LOCALAPPDATA%\pi-node\current\node.exe"
if not defined NODE_EXE if exist "C:\Program Files\nodejs\node.exe" set "NODE_EXE=C:\Program Files\nodejs\node.exe"

if not defined NODE_EXE (
  echo [ERROR] Node.js was not found in PATH or standard install locations.
  echo Please install Node.js 20+ and try again.
  pause
  exit /b 1
)

if "%PORT%"=="0" goto :start_server

"%NODE_EXE%" -e "fetch('http://' + process.env.HOST + ':' + process.env.PORT + '/api/health', {signal: AbortSignal.timeout(1000)}).then(async r => { if (!r.ok) process.exit(1); const d = await r.json(); process.exit(d && d.name === 'iptv-smart-player-web' ? (Array.isArray(d.features) && d.features.includes('xtream-progressive-cache') ? 0 : 2) : 1); }).catch(() => process.exit(1))" >nul 2>nul
if errorlevel 2 goto :restart_stale
if errorlevel 1 goto :start_server

echo IPTV Smart Player Web is already running at http://%HOST%:%PORT%
if "%OPEN_BROWSER%"=="1" start "" "http://%HOST%:%PORT%"
exit /b 0

:restart_stale
echo Restarting outdated IPTV Smart Player server on port %PORT%...
powershell -NoProfile -Command "$conns = Get-NetTCPConnection -LocalPort ([int]$env:PORT) -State Listen -ErrorAction SilentlyContinue; foreach ($c in $conns) { $proc = Get-Process -Id $c.OwningProcess -ErrorAction SilentlyContinue; if ($proc -and $proc.ProcessName -eq 'node') { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue } }" >nul 2>nul
ping -n 2 127.0.0.1 >nul

:start_server
echo Starting IPTV Smart Player Web at http://%HOST%:%PORT% ...
echo Press Ctrl+C or close this window to stop the server.
"%NODE_EXE%" "%~dp0server.js"
if errorlevel 1 (
  echo.
  echo Server exited with an error.
  pause
  exit /b 1
)
