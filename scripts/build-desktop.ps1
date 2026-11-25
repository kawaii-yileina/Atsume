param(
    [switch]$SkipFrontend,
    [switch]$SkipBackend,
    [switch]$SkipRuntime,
    [switch]$NoBundle
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$desktop = Join-Path $root "desktop"
$tauri = Join-Path $desktop "src-tauri"
$resources = Join-Path $tauri "resources"
$staticDir = Join-Path $root "src\main\resources\static"
$cacheRoot = Join-Path $root ".cache"
$mavenRepo = Join-Path $cacheRoot "m2"
$npmCache = Join-Path $cacheRoot "npm"
$tempDir = Join-Path $cacheRoot "temp"

New-Item -ItemType Directory -Force -Path $cacheRoot, $mavenRepo, $npmCache, $tempDir | Out-Null
$env:TEMP = $tempDir
$env:TMP = $tempDir
$env:LOCALAPPDATA = Join-Path $cacheRoot "localappdata"
$env:NPM_CONFIG_CACHE = $npmCache
New-Item -ItemType Directory -Force -Path $env:LOCALAPPDATA | Out-Null

if (-not $env:CARGO_HOME -and (Test-Path "D:\java_develop\cargo")) {
    $env:CARGO_HOME = "D:\java_develop\cargo"
}
if (-not $env:RUSTUP_HOME -and (Test-Path "D:\java_develop\rustup")) {
    $env:RUSTUP_HOME = "D:\java_develop\rustup"
}
if (-not $env:CARGO_HOME -or $env:CARGO_HOME -match '^[Cc]:') {
    throw "CARGO_HOME 不能位于 C 盘，请先设置到非 C 盘目录"
}
if (-not $env:RUSTUP_HOME -or $env:RUSTUP_HOME -match '^[Cc]:') {
    throw "RUSTUP_HOME 不能位于 C 盘，请先设置到非 C 盘目录"
}
$env:PATH = "$env:CARGO_HOME\bin;$env:PATH"
$mingwBin = "D:\java_develop\winlibs\mingw64\bin"
if (Test-Path $mingwBin) {
    $env:PATH = "$mingwBin;$env:PATH"
}

function Require-Command([string]$Name) {
    $command = Get-Command $Name -ErrorAction SilentlyContinue
    if (-not $command) {
        throw "Missing required command: $Name"
    }
    return $command
}

if (-not $SkipFrontend) {
    Require-Command "npm" | Out-Null
    Push-Location (Join-Path $root "frontend")
    try {
        if (-not (Test-Path "node_modules")) {
            npm ci --cache $npmCache
            if ($LASTEXITCODE -ne 0) { npm install --cache $npmCache }
        }
        $env:NEXUS_DESKTOP = "1"
        npm run build
        if ($LASTEXITCODE -ne 0) { throw "frontend build failed" }
    }
    finally {
        Remove-Item Env:\NEXUS_DESKTOP -ErrorAction SilentlyContinue
        Pop-Location
    }
}

if (-not $SkipBackend) {
    Require-Command "mvn" | Out-Null
    $dist = Join-Path $root "frontend\dist"
    if (Test-Path $dist) {
        New-Item -ItemType Directory -Force -Path $staticDir | Out-Null
        Get-ChildItem $staticDir -Force | Remove-Item -Recurse -Force
        Copy-Item (Join-Path $dist "*") $staticDir -Recurse -Force
    }
    Push-Location $root
    try {
        mvn -q -DskipTests "-Dmaven.repo.local=$mavenRepo" package
        if ($LASTEXITCODE -ne 0) { throw "backend build failed" }
    }
    finally {
        Pop-Location
    }
    $jar = Join-Path $root "target\nexus-search.jar"
    if (-not (Test-Path $jar)) { throw "backend jar not found: $jar" }
    New-Item -ItemType Directory -Force -Path (Join-Path $resources "backend") | Out-Null
    Copy-Item $jar (Join-Path $resources "backend\nexus-search.jar") -Force
}

if (-not $SkipRuntime) {
    $javaHome = $env:JAVA_HOME
    if (-not $javaHome) {
        $java = Require-Command "java"
        $javaHome = Split-Path -Parent (Split-Path -Parent $java.Source)
    }
    $jlink = Join-Path $javaHome "bin\jlink.exe"
    if (-not (Test-Path $jlink)) { throw "jlink not found: $jlink" }
    $runtime = Join-Path $resources "runtime"
    if (Test-Path $runtime) {
        Remove-Item $runtime -Recurse -Force
    }
    $modules = @(
        "java.base", "java.compiler", "java.desktop", "java.instrument",
        "java.management", "java.naming", "java.net.http", "java.prefs",
        "java.rmi", "java.scripting", "java.security.jgss", "java.security.sasl",
        "java.sql", "java.transaction.xa", "java.xml", "java.xml.crypto",
        "jdk.charsets", "jdk.crypto.ec", "jdk.localedata", "jdk.management",
        "jdk.unsupported", "jdk.zipfs"
    ) -join ","
    & $jlink --add-modules $modules --output $runtime --strip-debug --no-header-files --no-man-pages --compress=2
    if ($LASTEXITCODE -ne 0) { throw "jlink failed" }
}

Push-Location $desktop
try {
    if (-not (Test-Path "node_modules")) {
        npm install --cache $npmCache
        if ($LASTEXITCODE -ne 0) { throw "desktop npm install failed" }
    }
    $icon = Join-Path $root "frontend\public\logo.svg"
    if ((Test-Path $icon) -and -not (Test-Path (Join-Path $tauri "icons\icon.ico"))) {
        npm exec tauri icon $icon
    }
    if ($NoBundle) {
        npm exec tauri build -- --no-bundle
    } else {
        npm run tauri build
    }
    if ($LASTEXITCODE -ne 0) { throw "tauri build failed" }
}
finally {
    Pop-Location
}
