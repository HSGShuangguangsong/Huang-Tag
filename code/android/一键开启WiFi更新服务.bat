@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"
set "PYTHONUTF8=1"
set "HTSERVER=%~dp0..\firmware\ch592f_tag\tools\serve.py"
where python.exe >nul 2>&1
if errorlevel 1 (
  py -3 -B "%HTSERVER%"
) else (
  python -B "%HTSERVER%"
)
if errorlevel 1 pause
endlocal
