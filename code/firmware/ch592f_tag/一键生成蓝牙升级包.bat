@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0" || exit /b 1
set "PYTHONUTF8=1"
set "PYTHONPATH="
set "PY=.build\ota-env\Scripts\python.exe"
echo Huang-Tag   /   生成下一版标签固件
echo 此操作只更新本机 dist\ota，不会上传云端或写入标签。
if not exist ".local\signing-key.dpapi" (
    echo 找不到项目签名密钥。请使用原电脑、原 Windows 账户，或按 README 恢复已备份的密钥。
    goto failed
)
if not exist "%PY%" (
    where python.exe >nul 2>nul
    if errorlevel 1 (
        py -3 -m venv .build\ota-env
    ) else (
        python -m venv .build\ota-env
    )
    if errorlevel 1 goto failed
)
"%PY%" -B -c "import intelhex, elftools, cryptography; assert 43 <= int(cryptography.__version__.split('.')[0]) < 52" >nul 2>nul
if errorlevel 1 (
    "%PY%" -m pip install --only-binary=:all: -r requirements.txt
    if errorlevel 1 goto failed
)
"%PY%" -B tools\build.py --next-ota
if errorlevel 1 goto failed
echo.
echo 签名包已生成。手机与电脑连接同一可信 Wi-Fi，打开 App 中的「标签固件升级」。
echo 选择 Y 将提供最新的签名包、手机安装包和更新清单。关闭窗口即可停止。
choice /C YN /N /M "现在开启局域网更新服务吗？[Y/N] "
if errorlevel 2 exit /b 0
if not errorlevel 1 exit /b 0
"%PY%" -B tools\serve.py
if errorlevel 1 goto failed
exit /b 0
:failed
echo 操作未完成，请查看上方提示。不要将密钥、HEX 或 APK 当作标签升级包。
pause
exit /b 1
