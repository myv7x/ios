@echo off
setlocal
cd /d "%~dp0"

if "%HOST%"=="" set "HOST=0.0.0.0"
if "%PORT%"=="" set "PORT=3000"
if "%OPEN_BROWSER%"=="" set "OPEN_BROWSER=0"

set "NODE_EXE="
for /f "delims=" %%I in ('where node 2^>nul') do (
  if not defined NODE_EXE set "NODE_EXE=%%I"
)
if not defined NODE_EXE if exist "%LOCALAPPDATA%\pi-node\current\node.exe" set "NODE_EXE=%LOCALAPPDATA%\pi-node\current\node.exe"
if not defined NODE_EXE if exist "%ProgramFiles%\nodejs\node.exe" set "NODE_EXE=%ProgramFiles%\nodejs\node.exe"
if not defined NODE_EXE if exist "%ProgramFiles(x86)%\nodejs\node.exe" set "NODE_EXE=%ProgramFiles(x86)%\nodejs\node.exe"

if not defined NODE_EXE goto :missing_node

set "LAN_IP="
set "LAN_TMP=%TEMP%\netfilla_lanip_%RANDOM%.txt"
"%NODE_EXE%" -e "const os=require('node:os'); const ifs=os.networkInterfaces(); const list=[]; for (const [n, addrs] of Object.entries(ifs)) { const ln=n.toLowerCase(); const isWifi=['wi-fi','wifi','wlan','wireless'].some(k=>ln.includes(k)); const isVirt=['vethernet','wsl','virtual','vbox','vmware','loopback','tailscale','hyper-v'].some(k=>ln.includes(k)); for (const a of (addrs || [])) { if (a.family==='IPv4' && !a.internal) { const ip=a.address; const isPriv=ip.startsWith('192.168.')||ip.startsWith('10.')||ip.startsWith('172.'); const score=(isWifi?4:0)+(isPriv?2:0)-(isVirt?5:0); list.push({addr:ip,score}); } } } list.sort((a,b)=>b.score-a.score); if (list[0]) console.log(list[0].addr);" > "%LAN_TMP%" 2>nul
if exist "%LAN_TMP%" set /p LAN_IP=<"%LAN_TMP%"
if exist "%LAN_TMP%" del "%LAN_TMP%" >nul 2>nul

if "%PORT%"=="0" goto :print_banner

if defined LAN_IP goto :check_lan_ready
goto :check_loopback

:check_lan_ready
"%NODE_EXE%" -e "fetch('http://' + process.env.LAN_IP + ':' + process.env.PORT + '/api/health', {signal: AbortSignal.timeout(1000)}).then(async r => { if (!r.ok) process.exit(1); const d = await r.json(); process.exit(d ? (d.name === 'iptv-smart-player-web' ? 0 : 1) : 1); }).catch(() => process.exit(1))" >nul 2>nul
if errorlevel 1 goto :check_loopback
echo ============================================================
echo   NetFilla IPTV is ALREADY running for Mobile Wi-Fi!
echo   Open this link in your phone browser (same Wi-Fi):
echo     http://%LAN_IP%:%PORT%
echo ============================================================
pause
exit /b 0

:check_loopback
"%NODE_EXE%" -e "fetch('http://127.0.0.1:' + process.env.PORT + '/api/health', {signal: AbortSignal.timeout(1000)}).then(async r => { if (!r.ok) process.exit(1); const d = await r.json(); process.exit(d ? (d.name === 'iptv-smart-player-web' ? 0 : 1) : 1); }).catch(() => process.exit(1))" >nul 2>nul
if errorlevel 1 goto :print_banner
echo Restarting loopback-only server to enable Mobile Wi-Fi access...
powershell -NoProfile -Command "$conns = Get-NetTCPConnection -LocalPort ([int]$env:PORT) -State Listen -ErrorAction SilentlyContinue; foreach ($c in $conns) { $proc = Get-Process -Id $c.OwningProcess -ErrorAction SilentlyContinue; if ($proc -and $proc.ProcessName -eq 'node') { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue } }" >nul 2>nul
ping -n 2 127.0.0.1 >nul

:print_banner
echo ============================================================
echo   NetFilla IPTV - Mobile Wi-Fi Server (0.0.0.0:%PORT%)
echo ============================================================
if defined LAN_IP echo   Open on your mobile browser (same Wi-Fi):
if defined LAN_IP echo     http://%LAN_IP%:%PORT%
if not defined LAN_IP echo   Could not detect Wi-Fi IPv4 automatically. Run ipconfig to check your IPv4.
echo   Keep this window open while watching on your phone.
echo   If the phone cannot connect, allow Node.js in Windows Firewall.
echo ============================================================
"%NODE_EXE%" "%~dp0server.js"
if errorlevel 1 goto :server_err
exit /b 0

:missing_node
echo [ERROR] Node.js was not found on PATH or standard install folders.
pause
exit /b 1

:server_err
echo.
echo Server exited with an error.
pause
exit /b 1
