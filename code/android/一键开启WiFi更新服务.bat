@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo ============================================================
echo   Huang-tag 局域网一键更新服务 (手机与电脑连同一个 Wi-Fi)
echo ============================================================
echo.
echo 请在手机 Huang-tag 右上角点击「季节图标」- 滑到底部「云端在线更新」
echo 输入下面任意一个局域网地址并点击「检查云端更新」：
echo.
powershell -NoProfile -Command "Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.PrefixOrigin -ne 'WellKnown' } | ForEach-Object { Write-Host ('  -> http://' + $_.IPAddress + ':8080/update_manifest.json   (' + $_.InterfaceAlias + ')') }"
echo.
echo 提示：保持此窗口打开直到手机下载安装完成，按 Ctrl+C 可关闭服务。
echo ============================================================
echo.
python -m http.server 8080 --bind 0.0.0.0
pause
