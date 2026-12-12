@echo off
setlocal
cd /d "%~dp0"

set "NODE_EXE="
for /f "delims=" %%I in ('where node 2^>nul') do (
  if not defined NODE_EXE set "NODE_EXE=%%I"
)

if not defined NODE_EXE if exist "%LOCALAPPDATA%\pi-node\current\node.exe" set "NODE_EXE=%LOCALAPPDATA%\pi-node\current\node.exe"
if not defined NODE_EXE if exist "%ProgramFiles%\nodejs\node.exe" set "NODE_EXE=%ProgramFiles%\nodejs\node.exe"
if not defined NODE_EXE if exist "%ProgramFiles(x86)%\nodejs\node.exe" set "NODE_EXE=%ProgramFiles(x86)%\nodejs\node.exe"

if not defined NODE_EXE goto :missing_node

echo Launching NetFilla IPTV PC App...
"%NODE_EXE%" "%~dp0desktop-app.mjs"
if errorlevel 1 goto :launch_failed
exit /b 0

:missing_node
echo Node.js was not found on PATH or standard install folders.
echo Please install Node.js 20+ and try again.
pause
exit /b 1

:launch_failed
echo NetFilla IPTV failed to start.
pause
exit /b 1
