param(
    [string]$Version = "",
    [switch]$SkipBackend,
    [switch]$SkipClient,
    [switch]$SkipInstaller,
    [switch]$SkipZip
)

$ErrorActionPreference = "Stop"

# 所有构建临时目录都在项目内，避免写到 C 盘。
$root = Split-Path -Parent $PSScriptRoot

# 版本号唯一来源是 client/pubspec.yaml；-Version 只用于临时覆盖。
# 之前脚本默认值、pubspec 和 NSIS 三处各写一个版本，发版时必然对不上。
if ([string]::IsNullOrWhiteSpace($Version)) {
    $pubspec = Join-Path $root "client\pubspec.yaml"
    if (-not (Test-Path $pubspec)) {
        throw "找不到 client\pubspec.yaml，无法确定版本号"
    }
    $versionLine = Select-String -Path $pubspec -Pattern '^version:\s*(\S+)' | Select-Object -First 1
    if (-not $versionLine) {
        throw "client\pubspec.yaml 缺少 version 字段"
    }
    # 去掉 pubspec 的构建号（+1），安装包名只用语义化版本。
    $Version = $versionLine.Matches[0].Groups[1].Value -replace '\+.*$', ''
}

# NSIS 的 VIProductVersion 必须是四段纯数字，预发布后缀只保留在显示名里。
$numericParts = ($Version -split '-')[0].Split('.')
while ($numericParts.Count -lt 4) { $numericParts += '0' }
$fileVersion = ($numericParts[0..3] -join '.')
$dist = Join-Path $root "dist"
$cache = Join-Path $root ".cache"
$temp = Join-Path $cache "temp"
New-Item -ItemType Directory -Force -Path $dist, $cache, $temp | Out-Null
$env:TEMP = $temp
$env:TMP = $temp
# NuGet 的 HTTP 缓存默认在 C:\Users\<用户>\AppData\Local\NuGet\v3-cache，
# 部分机器上该目录不可写，会导致 webview_windows 的依赖下载直接失败；
# 统一重定向到项目缓存，保证打包可重复。
$env:NUGET_HTTP_CACHE_PATH = Join-Path $cache "nuget-http"
New-Item -ItemType Directory -Force -Path $env:NUGET_HTTP_CACHE_PATH | Out-Null

# Maven / Pub / NuGet 默认把仓库和下载缓存放在 C:\Users\<用户> 下，和“不写 C 盘”的约束冲突。
# 统一指到项目缓存；首次打包会重新下载依赖，之后复用。
$mavenRepo = Join-Path $cache "m2"
$pubCache = Join-Path $cache "pub"
$gradleHome = Join-Path $cache "gradle"
$nugetPackages = Join-Path $cache "nuget-packages"
New-Item -ItemType Directory -Force -Path $mavenRepo, $pubCache, $gradleHome, $nugetPackages | Out-Null
$env:PUB_CACHE = $pubCache
$env:GRADLE_USER_HOME = $gradleHome
$env:NUGET_PACKAGES = $nugetPackages

function Write-Step([string]$Message) {
    Write-Host ""
    Write-Host "== $Message ==" -ForegroundColor Cyan
}

function Get-FolderSizeMb([string]$Path) {
    $files = Get-ChildItem $Path -Recurse -File -ErrorAction SilentlyContinue
    if (-not $files) { return 0 }
    return [math]::Round(($files | Measure-Object Length -Sum).Sum / 1MB, 1)
}

# 仓库不跟踪 vendor/，缺少 libmpv 时先从 Releases 下载并校验，避免构建到一半才报错。
$libmpvDll = Join-Path $root "vendor\mpv\windows-x64\libmpv-2.dll"
if (-not (Test-Path $libmpvDll)) {
    Write-Step "准备 libmpv"
    & (Join-Path $PSScriptRoot "fetch-libmpv.ps1")
}

# 把后端 jar 内嵌的 sqlite-jdbc 原生库裁到只剩 Windows x86_64 的方案暂时搁置：
# Spring Boot 要求嵌套 jar 以 STORED 方式存放，而 .NET 的 ZipArchive 只能写 Deflate，
# 改写后启动会报 "Cannot load driver class: org.sqlite.JDBC"。
# 等引入能写 STORED 条目的打包工具后再做，本轮保持原包不动。

$clientRelease = Join-Path $root "client\build\windows\x64\runner\Release"
$jar = Join-Path $root "target\atsume.jar"
$stage = Join-Path $dist "Atsume-$Version"
$zip = Join-Path $dist "Atsume-$Version-portable.zip"
$installer = Join-Path $dist "Atsume-$Version-setup.exe"
$icon = Join-Path $root "client\windows\runner\resources\app_icon.ico"

if (-not $SkipBackend) {
    Write-Step "构建后端 jar"
    Push-Location $root
    try {
        # 必须 clean：已移除的静态资源或配置类会残留在 target/classes 里，
        # 增量打包会把它们重新塞进 jar，既增加体积又让启动配置与源码不一致。
        mvn -q -DskipTests "-Dmaven.repo.local=$mavenRepo" clean package
        if ($LASTEXITCODE -ne 0) { throw "后端构建失败，退出码 $LASTEXITCODE" }
    }
    finally {
        Pop-Location
    }
}

if (-not (Test-Path $jar)) {
    throw "找不到后端 jar：$jar。请先运行 mvn -DskipTests package。"
}

# 桌面版只跑 Windows x86_64，理论上可以裁掉 sqlite-jdbc 里其它平台的原生库（约 12MB）。
# 但 Spring Boot 要求嵌套 jar 以 STORED 方式存放，而 .NET 的 ZipArchive 只能写 Deflate，
# 强行改写会让 Spring Boot 找不到 org/sqlite/JDBC.class。这里保持原包不动，
# 等有能写 STORED 条目的打包工具再单独处理。

if (-not $SkipClient) {
    Write-Step "构建 Flutter Windows 客户端"
    $flutter = "D:\java_develop\flutter\bin"
    # 本机开发环境的兜底路径；机器上没有这个目录时直接用 PATH 里的 flutter。
    if (Test-Path $flutter) { $env:Path = "$flutter;$env:Path" }
    Push-Location (Join-Path $root "client")
    try {
        flutter build windows --release
        if ($LASTEXITCODE -ne 0) { throw "Flutter 构建失败，退出码 $LASTEXITCODE" }
    }
    finally {
        Pop-Location
    }
}

if (-not (Test-Path (Join-Path $clientRelease "atsume.exe"))) {
    throw "找不到 Flutter 发布产物：$clientRelease"
}

Write-Step "整理发布目录"
if (Test-Path $stage) {
    Remove-Item $stage -Recurse -Force
}
New-Item -ItemType Directory -Force -Path $stage | Out-Null

# 运行数据目录（测试时可能落在发布目录里）不能进入安装包。
Get-ChildItem $clientRelease -Force |
    Where-Object { $_.Name -ne "atsume-data" } |
    Copy-Item -Destination $stage -Recurse -Force

New-Item -ItemType Directory -Force -Path (Join-Path $stage "backend") | Out-Null
Copy-Item $jar (Join-Path $stage "backend\atsume.jar") -Force

# 许可证和说明文件随安装包一起分发；LICENSE 未确定前不强行生成。
foreach ($doc in @("README.md", "THIRD_PARTY_NOTICES.md", "LICENSE", "CONTRIBUTING.md", "SECURITY.md")) {
    $source = Join-Path $root $doc
    if (Test-Path $source) {
        Copy-Item $source (Join-Path $stage $doc) -Force
    }
}

Write-Step "生成精简 JRE"
# 优先使用项目内解压的 Temurin（GPLv2+CE），避免把 Oracle JDK 运行时打进安装包。
$temurinJlink = Get-ChildItem (Join-Path $cache "tools\temurin17") -Recurse -Filter "jlink.exe" -ErrorAction SilentlyContinue |
    Select-Object -First 1
$jlink = $null
if ($temurinJlink) {
    $jlink = $temurinJlink.FullName
}
else {
    $javaHome = $env:JAVA_HOME
    if (-not $javaHome) { $javaHome = "D:\java_develop\jdk-17" }
    $jlink = Join-Path $javaHome "bin\jlink.exe"
}
if (-not (Test-Path $jlink)) { throw "找不到 jlink：$jlink。请设置 JAVA_HOME 或准备 .cache\tools\temurin17。" }
$modules = @(
    "java.base", "java.compiler", "java.desktop", "java.instrument",
    "java.management", "java.naming", "java.net.http", "java.prefs",
    "java.rmi", "java.scripting", "java.security.jgss", "java.security.sasl",
    "java.sql", "java.transaction.xa", "java.xml", "java.xml.crypto",
    "jdk.charsets", "jdk.crypto.ec", "jdk.crypto.mscapi", "jdk.localedata",
    "jdk.management", "jdk.unsupported", "jdk.zipfs"
) -join ","
& $jlink --add-modules $modules --output (Join-Path $stage "runtime") `
    --strip-debug --no-header-files --no-man-pages --compress=2
if ($LASTEXITCODE -ne 0) { throw "jlink 失败，退出码 $LASTEXITCODE" }

$stageMb = Get-FolderSizeMb $stage
Write-Host "发布目录：$stage（$stageMb MB）"

if (-not $SkipZip) {
    Write-Step "生成免安装压缩包"
    if (Test-Path $zip) { Remove-Item $zip -Force }
    $items = Get-ChildItem $stage -Force
    Push-Location $stage
    try {
        & tar.exe -a -c -f $zip @($items.Name)
        if ($LASTEXITCODE -ne 0) { throw "压缩失败，退出码 $LASTEXITCODE" }
    }
    finally {
        Pop-Location
    }
    $zipMb = [math]::Round((Get-Item $zip).Length / 1MB, 1)
    Write-Host "免安装包：$zip（$zipMb MB）"
}

if (-not $SkipInstaller) {
    Write-Step "生成 NSIS 安装包"
    $makensis = Join-Path $cache "tools\nsis\Bin\makensis.exe"
    if (-not (Test-Path $makensis)) {
        $command = Get-Command makensis -ErrorAction SilentlyContinue
        if ($command) { $makensis = $command.Source }
    }
    if (-not (Test-Path $makensis)) {
        throw "找不到 makensis，无法生成安装包。请安装 NSIS 到 .cache\tools\nsis 或加入 PATH；确定只出免安装包时显式加 -SkipInstaller。"
    }
    else {
        if (Test-Path $installer) { Remove-Item $installer -Force }
        & $makensis /INPUTCHARSET UTF8 `
            "/DSTAGE_DIR=$stage" `
            "/DOUTFILE=$installer" `
            "/DAPP_ICON=$icon" `
            "/DAPP_VERSION=$Version" `
            "/DAPP_FILE_VERSION=$fileVersion" `
            (Join-Path $root "scripts\installer\atsume.nsi")
        if ($LASTEXITCODE -ne 0) { throw "NSIS 编译失败，退出码 $LASTEXITCODE" }
        $installerMb = [math]::Round((Get-Item $installer).Length / 1MB, 1)
        Write-Host "安装包：$installer（$installerMb MB）"

        $hash = Get-FileHash $installer -Algorithm SHA256
        Write-Host "SHA-256：$($hash.Hash)"
    }
}

Write-Step "完成"
Write-Host "发布目录：$stage（$stageMb MB）"
if (Test-Path $zip) { Write-Host "免安装包：$zip" }
if (Test-Path $installer) { Write-Host "安装包：$installer" }
