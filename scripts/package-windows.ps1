param(
    [string]$Version = "0.1.0-alpha",
    [switch]$SkipBackend,
    [switch]$SkipClient,
    [switch]$SkipInstaller,
    [switch]$SkipZip
)

$ErrorActionPreference = "Stop"

# 所有构建临时目录都在项目内，避免写到 C 盘。
$root = Split-Path -Parent $PSScriptRoot
$dist = Join-Path $root "dist"
$cache = Join-Path $root ".cache"
$temp = Join-Path $cache "temp"
New-Item -ItemType Directory -Force -Path $dist, $cache, $temp | Out-Null
$env:TEMP = $temp
$env:TMP = $temp

function Write-Step([string]$Message) {
    Write-Host ""
    Write-Host "== $Message ==" -ForegroundColor Cyan
}

function Get-FolderSizeMb([string]$Path) {
    $files = Get-ChildItem $Path -Recurse -File -ErrorAction SilentlyContinue
    if (-not $files) { return 0 }
    return [math]::Round(($files | Measure-Object Length -Sum).Sum / 1MB, 1)
}

# 把后端 jar 内嵌的 sqlite-jdbc 原生库裁到只剩 Windows x86_64 的方案暂时搁置：
# Spring Boot 要求嵌套 jar 以 STORED 方式存放，而 .NET 的 ZipArchive 只能写 Deflate，
# 改写后启动会报 "Cannot load driver class: org.sqlite.JDBC"。
# 等引入能写 STORED 条目的打包工具后再做，本轮保持原包不动。

$clientRelease = Join-Path $root "client\build\windows\x64\runner\Release"
$jar = Join-Path $root "target\nexus-search.jar"
$stage = Join-Path $dist "NexusSearch-$Version"
$zip = Join-Path $dist "NexusSearch-$Version-portable.zip"
$installer = Join-Path $dist "NexusSearch-$Version-setup.exe"
$icon = Join-Path $root "client\windows\runner\resources\app_icon.ico"

if (-not $SkipBackend) {
    Write-Step "构建后端 jar"
    Push-Location $root
    try {
        # 必须 clean：以前发布的静态资源或已删除的配置类会残留在 target/classes 里，
        # 增量打包会把它们重新塞进 jar，既增加体积又让启动配置与源码不一致。
        mvn -q -DskipTests clean package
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

if (-not (Test-Path (Join-Path $clientRelease "nexus_desktop.exe"))) {
    throw "找不到 Flutter 发布产物：$clientRelease"
}

Write-Step "整理发布目录"
if (Test-Path $stage) { Remove-Item $stage -Recurse -Force }
New-Item -ItemType Directory -Force -Path $stage | Out-Null

# nexus-data 是测试时产生的运行数据，不能进入安装包。
Get-ChildItem $clientRelease -Force |
    Where-Object { $_.Name -ne "nexus-data" } |
    Copy-Item -Destination $stage -Recurse -Force

New-Item -ItemType Directory -Force -Path (Join-Path $stage "backend") | Out-Null
Copy-Item $jar (Join-Path $stage "backend\nexus-search.jar") -Force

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
    "jdk.charsets", "jdk.crypto.ec", "jdk.localedata", "jdk.management",
    "jdk.unsupported", "jdk.zipfs"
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
        Write-Warning "找不到 makensis，跳过安装包。请安装 NSIS 到 .cache\tools\nsis 或加入 PATH。"
    }
    else {
        if (Test-Path $installer) { Remove-Item $installer -Force }
        & $makensis /INPUTCHARSET UTF8 `
            "/DSTAGE_DIR=$stage" `
            "/DOUTFILE=$installer" `
            "/DAPP_ICON=$icon" `
            "/DAPP_VERSION=$Version" `
            (Join-Path $root "scripts\installer\nexussearch.nsi")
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
