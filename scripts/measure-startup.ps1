param(
    [int]$Runs = 10,
    [string]$ExePath = "",
    [string]$DataDir = "",
    [int]$WaitSeconds = 25
)

# 冷启动测量：从进程创建到首帧、工作区可交互与后端就绪分别计时。
# 只读取客户端日志里的启动标记，不改动业务行为；每次运行前清空本次测试数据目录的日志。

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$repoRoot = Split-Path -Parent $PSScriptRoot

if ([string]::IsNullOrWhiteSpace($ExePath)) {
    $ExePath = Join-Path $repoRoot "client\build\windows\x64\runner\Release\atsume.exe"
}
if ([string]::IsNullOrWhiteSpace($DataDir)) {
    $DataDir = Join-Path $repoRoot ".cache\startup-measure"
}
if (-not (Test-Path $ExePath)) {
    throw "找不到客户端可执行文件：$ExePath"
}
New-Item -ItemType Directory -Force $DataDir | Out-Null

# 环境变量由被测进程继承，客户端据此把数据、日志、临时文件都放测试目录。
$env:ATSUME_DATA_DIR = $DataDir
Remove-Item Env:\ATSUME_BACKEND_JAR -ErrorAction SilentlyContinue
Remove-Item Env:\ATSUME_SCRIPT_EXTERNAL_DIR -ErrorAction SilentlyContinue

$clientLog = Join-Path $DataDir "logs\client.log"
$backendLog = Join-Path $DataDir "logs\atsume.log"

function Get-MarkTime {
    param([string]$Pattern, [string[]]$Lines)
    foreach ($line in $Lines) {
        if ($line -match $Pattern -and $line -match '^(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3})') {
            return [datetime]::ParseExact($Matches[1], 'yyyy-MM-dd HH:mm:ss.fff', $null)
        }
    }
    return $null
}

# 只读新增内容：每轮启动前把偏移归零，之后按字节偏移增量读取。
# 之前每次全量 Get-Content 整个日志，测量线程和磁盘 IO 会干扰被测启动。
function Reset-LogOffset {
    $script:logOffset = 0
}

function Read-NewLogLines {
    param([string]$Path)
    if (-not (Test-Path $Path)) {
        return @()
    }
    $stream = [System.IO.File]::Open($Path, 'Open', 'Read', 'ReadWrite')
    try {
        if ($stream.Length -lt $script:logOffset) {
            $script:logOffset = 0
        }
        $stream.Seek($script:logOffset, 'Begin') | Out-Null
        $reader = New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::UTF8)
        $text = $reader.ReadToEnd()
        $end = $stream.Position
        if ($text.Length -eq 0) {
            return @()
        }
        $cut = $text.LastIndexOf("`n")
        if ($cut -lt 0) {
            # 写了一半的行：不推进偏移，等下一次读到完整行。
            return @()
        }
        $tail = $text.Substring($cut + 1)
        $script:logOffset = $end - [System.Text.Encoding]::UTF8.GetByteCount($tail)
        $complete = $text.Substring(0, $cut + 1)
        return @($complete -split "`r?`n" | Where-Object { $_ -ne '' })
    }
    finally {
        $stream.Dispose()
    }
}

function Stop-RunProcesses {
    param([int]$ClientPid)
    if ($ClientPid -gt 0) {
        # 先请求正常关窗，让客户端有机会停掉后端子进程。
        & taskkill /PID $ClientPid 2>$null | Out-Null
        for ($i = 0; $i -lt 20; $i++) {
            Start-Sleep -Milliseconds 250
            if (-not (Get-Process -Id $ClientPid -ErrorAction SilentlyContinue)) {
                break
            }
        }
        if (Get-Process -Id $ClientPid -ErrorAction SilentlyContinue) {
            Stop-Process -Id $ClientPid -Force -ErrorAction SilentlyContinue
        }
    }
    Start-Sleep -Milliseconds 600
    # 兜底：只清理命令行指向本次数据目录的 javaw。
    Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe'" -ErrorAction SilentlyContinue |
        Where-Object { $_.CommandLine -like "*$DataDir*" } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    # 强杀会留下单实例运行文件；测量下一轮前必须清掉，否则会被当成“已有实例”而等待。
    Remove-Item (Join-Path $DataDir "runtime.json") -ErrorAction SilentlyContinue
}

$results = @()
for ($run = 1; $run -le $Runs; $run++) {
    Remove-Item $clientLog -ErrorAction SilentlyContinue
    Remove-Item $backendLog -ErrorAction SilentlyContinue
    Reset-LogOffset

    $startedAt = Get-Date
    $process = Start-Process -FilePath $ExePath -PassThru
    $clientPid = $process.Id

    $deadline = $startedAt.AddSeconds($WaitSeconds)
    $firstFrame = $null
    $workspaceFrame = $null
    $backendReady = $null
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Milliseconds 100
        $newLines = Read-NewLogLines $clientLog
        if ($newLines.Count -gt 0) {
            if (-not $firstFrame) {
                $firstFrame = Get-MarkTime '首帧渲染完成' $newLines
                $workspaceFrame = Get-MarkTime '工作区首帧' $newLines
            }
            if (-not $backendReady) {
                $readyLine = $newLines |
                    Where-Object { $_ -match '后端就绪，耗时 (\d+)ms' } |
                    Select-Object -First 1
                if ($readyLine -and $readyLine -match '^(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3})') {
                    $backendReady = [datetime]::ParseExact($Matches[1], 'yyyy-MM-dd HH:mm:ss.fff', $null)
                }
            }
        }
        if ($firstFrame -and $workspaceFrame -and $backendReady) {
            break
        }
    }

    $clientProcess = Get-Process -Id $clientPid -ErrorAction SilentlyContinue
    $processStart = if ($clientProcess) { $clientProcess.StartTime } else { $startedAt }

    $row = [pscustomobject]@{
        Round       = $run
        FirstFrame  = if ($firstFrame) { [int]($firstFrame - $processStart).TotalMilliseconds } else { $null }
        Workspace   = if ($workspaceFrame) { [int]($workspaceFrame - $processStart).TotalMilliseconds } else { $null }
        BackendReady = if ($backendReady) { [int]($backendReady - $processStart).TotalMilliseconds } else { $null }
    }
    $results += $row
    Write-Host ("第 {0} 次：首帧 {1}ms，工作区 {2}ms，后端就绪 {3}ms" -f $row.Round, $row.FirstFrame, $row.Workspace, $row.BackendReady)

    Stop-RunProcesses -ClientPid $clientPid
    Start-Sleep -Milliseconds 400
}

$valid = $results | Where-Object { $_.Workspace -ne $null }
if ($valid.Count -eq 0) {
    throw "没有采集到有效数据，请确认启动标记已写入 client.log"
}

function Show-Percentile {
    param([string]$Name, [int[]]$Values)
    $sorted = $Values | Sort-Object
    $p50 = $sorted[[int][math]::Floor(($sorted.Count - 1) * 0.5)]
    $p95 = $sorted[[int][math]::Ceiling(($sorted.Count - 1) * 0.95)]
    Write-Host ("{0}：P50 {1}ms，P95 {2}ms，最小 {3}ms，最大 {4}ms" -f $Name, $p50, $p95, $sorted[0], $sorted[-1])
}

Write-Host ""
Show-Percentile '首帧' @($valid.FirstFrame)
Show-Percentile '工作区可交互' @($valid.Workspace)
$backendValues = @($valid | Where-Object { $_.BackendReady -ne $null } | ForEach-Object { $_.BackendReady })
if ($backendValues.Count -gt 0) {
    Show-Percentile '后端就绪' $backendValues
}
