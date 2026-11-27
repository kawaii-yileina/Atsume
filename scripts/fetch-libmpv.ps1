# 从 GitHub Releases 下载随包使用的 libmpv，并校验 SHA-256。
#
# 仓库不跟踪 vendor/，但构建和运行都需要
# vendor\mpv\windows-x64\libmpv-2.dll。默认从 Atsume 的 Release 资产下载，
# 也可以用 -Url 或环境变量 ATSUME_LIBMPV_URL 指向别的镜像。

param(
    [string]$Url = "",
    [string]$Destination = "",
    [switch]$Force
)

$ErrorActionPreference = "Stop"

# 下载近 100MB 时进度条本身很拖速度，这里只保留最后的结果输出。
$ProgressPreference = "SilentlyContinue"

# Windows PowerShell 5.1 默认可能不启用 TLS 1.2，GitHub 会直接拒绝连接。
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$version = "v0.42.0-102-g9c3a0f903"
$expectedSha256 = "D5C647C28A814557241B07592B99BA19990CCF82339095DF129ACD60B641B757"

$root = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($Destination)) {
    $Destination = Join-Path $root "vendor\mpv\windows-x64\libmpv-2.dll"
}
if ([string]::IsNullOrWhiteSpace($Url)) {
    $Url = $env:ATSUME_LIBMPV_URL
}
if ([string]::IsNullOrWhiteSpace($Url)) {
    $Url = "https://github.com/kawaii-yileina/atsume/releases/download/libmpv-0.42.0/libmpv-2.dll"
}

# 已存在且校验通过时直接复用，避免重复下载近 100MB。
if (-not $Force -and (Test-Path $Destination)) {
    $existing = (Get-FileHash $Destination -Algorithm SHA256).Hash
    if ($existing -eq $expectedSha256) {
        Write-Host "libmpv 已存在，SHA-256 校验通过：$Destination"
        exit 0
    }
    Write-Host "现有 libmpv 的 SHA-256 与预期不符，重新下载。" -ForegroundColor Yellow
}

$tempDir = Join-Path $root ".cache\temp"
New-Item -ItemType Directory -Force -Path $tempDir | Out-Null
$download = Join-Path $tempDir "libmpv-2.dll.download"

Write-Host "下载 libmpv $version"
Write-Host "来源：$Url"
try {
    Invoke-WebRequest -Uri $Url -OutFile $download -UseBasicParsing
}
catch {
    throw ("下载失败：$($_.Exception.Message)`n" +
        "可以手动下载 libmpv-2.dll 放到 $Destination，" +
        "或设置 ATSUME_LIBMPV_URL 指向可用的下载地址。")
}

$actualSha256 = (Get-FileHash $download -Algorithm SHA256).Hash
if ($actualSha256 -ne $expectedSha256) {
    Remove-Item $download -Force -ErrorAction SilentlyContinue
    throw "SHA-256 校验失败：期望 $expectedSha256，实际 $actualSha256。文件可能不完整或版本不对。"
}

$parent = Split-Path -Parent $Destination
New-Item -ItemType Directory -Force -Path $parent | Out-Null
Move-Item $download $Destination -Force
Write-Host "已放置到 $Destination"
