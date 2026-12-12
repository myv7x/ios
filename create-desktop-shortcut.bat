@echo off
setlocal
cd /d "%~dp0"

set "TARGET_VBS=%~dp0NetFilla-IPTV.vbs"
if not exist "%TARGET_VBS%" goto :missing_target

set "TEMP_VBS=%TEMP%\netfilla_create_shortcut_%RANDOM%.vbs"
set "ICON_LOC=%SystemRoot%\System32\shell32.dll,22"
if exist "%ProgramFiles(x86)%\Microsoft\Edge\Application\msedge.exe" set "ICON_LOC=%ProgramFiles(x86)%\Microsoft\Edge\Application\msedge.exe,0"
if exist "%ProgramFiles%\Google\Chrome\Application\chrome.exe" set "ICON_LOC=%ProgramFiles%\Google\Chrome\Application\chrome.exe,0"

> "%TEMP_VBS%" echo Set sh = CreateObject("WScript.Shell")
>> "%TEMP_VBS%" echo desktop = sh.SpecialFolders("Desktop")
>> "%TEMP_VBS%" echo Set sc = sh.CreateShortcut(desktop ^& "\NetFilla IPTV.lnk")
>> "%TEMP_VBS%" echo sc.TargetPath = "wscript.exe"
>> "%TEMP_VBS%" echo sc.Arguments = """%~dp0NetFilla-IPTV.vbs"""
>> "%TEMP_VBS%" echo sc.WorkingDirectory = "%~dp0"
>> "%TEMP_VBS%" echo sc.Description = "NetFilla IPTV PC Player"
>> "%TEMP_VBS%" echo sc.IconLocation = "%ICON_LOC%"
>> "%TEMP_VBS%" echo sc.Save

cscript //nologo "%TEMP_VBS%"
set "RC=%ERRORLEVEL%"
del "%TEMP_VBS%" >nul 2>&1

if not "%RC%"=="0" goto :shortcut_failed
echo Created Desktop shortcut: "%USERPROFILE%\Desktop\NetFilla IPTV.lnk"
pause
exit /b 0

:missing_target
echo Could not find NetFilla-IPTV.vbs in "%~dp0".
pause
exit /b 1

:shortcut_failed
echo Failed to create Desktop shortcut.
pause
exit /b 1
