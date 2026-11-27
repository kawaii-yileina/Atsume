# 本脚本已废弃（2026-11-27）。
#
# 本脚本指向的 frontend/ 和 desktop/src-tauri 目录已从仓库移除，
# 当前构建流程是 Flutter + 本地 Spring Boot，继续执行只会失败。
# 这里显式失败，避免有人误以为它还能用。
#
# 正确入口：
#   powershell -ExecutionPolicy Bypass -File scripts\package-windows.ps1

$ErrorActionPreference = "Stop"

Write-Host "build-desktop.ps1 已废弃。" -ForegroundColor Yellow
Write-Host "请改用 scripts\package-windows.ps1 构建和打包 Windows 版本。" -ForegroundColor Yellow

throw "build-desktop.ps1 已废弃，请使用 scripts\package-windows.ps1"
