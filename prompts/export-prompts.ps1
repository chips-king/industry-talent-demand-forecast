[CmdletBinding()]
param(
    [string[]]$ConversationIds = @(
        'f8f0cef5-3725-4dd3-bcc1-89a4b31ad223',
        '621383ba-98fc-4fe6-8b17-bc174f5519b8'
    ),
    [string]$BrainRoot = '',
    [string]$OutDir = '',
    [switch]$IncludeCompact
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($BrainRoot)) {
    $BrainRoot = Join-Path $env:USERPROFILE '.gemini\antigravity\brain'
}
if ([string]::IsNullOrWhiteSpace($OutDir)) {
    $OutDir = $PSScriptRoot
}

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$tzOffset = [TimeSpan]::FromHours(8)
$conversationsDir = Join-Path $OutDir 'conversations'
if (-not (Test-Path -LiteralPath $conversationsDir)) {
    New-Item -ItemType Directory -Force -Path $conversationsDir | Out-Null
}

$wechatPathRegex = '[A-Za-z]:[\\/][^"''\s\r\n<>]*xwechat_files[\\/][^"''\s\r\n<>]*'
$wxidRegex = 'wxid_[A-Za-z0-9_]+'

foreach ($id in $ConversationIds) {
    $logsDir = Join-Path (Join-Path $BrainRoot $id) '.system_generated\logs'
    $fullPath = Join-Path $logsDir 'transcript_full.jsonl'
    $compactPath = Join-Path $logsDir 'transcript.jsonl'

    $sourcePath = $null
    if (Test-Path -LiteralPath $fullPath) {
        $sourcePath = $fullPath
    } elseif (Test-Path -LiteralPath $compactPath) {
        $sourcePath = $compactPath
    } else {
        throw "Transcript log not found for conversation '$id' under '$logsDir'."
    }

    $rawCount = 0
    $dedupMap = [ordered]@{}

    foreach ($line in [System.IO.File]::ReadLines($sourcePath, [System.Text.Encoding]::UTF8)) {
        if ([string]::IsNullOrWhiteSpace($line)) {
            continue
        }
        $obj = $line | ConvertFrom-Json
        if ($obj.source -eq 'USER_EXPLICIT' -and $obj.type -eq 'USER_INPUT') {
            $rawCount++
            $key = [string]$obj.step_index
            $dedupMap[$key] = $obj
        }
    }

    $dedupCount = $dedupMap.Count
    $compactSkipped = 0
    $redactedTurns = 0
    $entries = New-Object System.Collections.Generic.List[object]

    foreach ($key in $dedupMap.Keys) {
        $row = $dedupMap[$key]
        $rawContent = [string]$row.content
        if ($rawContent -match '(?s)<USER_REQUEST>\s*(.*?)\s*</USER_REQUEST>') {
            $body = $Matches[1].Trim()
        } else {
            $body = $rawContent.Trim()
        }

        if (-not $IncludeCompact -and ($body -match '^/compact$')) {
            $compactSkipped++
            continue
        }

        $redacted = $body -replace $wechatPathRegex, '<REDACTED_LOCAL_WECHAT_FILE>'
        $redacted = $redacted -replace $wxidRegex, '<REDACTED_WXID>'
        if ($redacted -cne $body) {
            $redactedTurns++
        }

        $localTime = [DateTimeOffset]::Parse([string]$row.created_at).ToOffset($tzOffset).ToString('yyyy-MM-dd HH:mm:ss +08:00')
        $entries.Add([pscustomobject]@{
            StepIndex = [string]$row.step_index
            LocalTime = $localTime
            Body      = $redacted
        })
    }

    $exportedCount = $entries.Count
    $timeRange = if ($exportedCount -gt 0) {
        "$($entries[0].LocalTime) ~ $($entries[$exportedCount - 1].LocalTime)"
    } else {
        'N/A'
    }

    $sb = New-Object System.Text.StringBuilder
    [void]$sb.AppendLine("# 对话提示词导出：$id")
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine('| 项目 | 值 |')
    [void]$sb.AppendLine('|---|---|')
    [void]$sb.AppendLine("| 会话 ID | ``$id`` |")
    [void]$sb.AppendLine("| 时间范围 | $timeRange |")
    [void]$sb.AppendLine("| 原始用户输入条数 | $rawCount |")
    [void]$sb.AppendLine("| 按 Step 去重后条数 | $dedupCount |")
    [void]$sb.AppendLine("| 跳过 ``/compact`` 条数 | $compactSkipped |")
    [void]$sb.AppendLine("| 实际导出条数 | $exportedCount |")
    [void]$sb.AppendLine("| 已脱敏条数 | $redactedTurns |")
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine('---')

    for ($i = 0; $i -lt $exportedCount; $i++) {
        $seq = ($i + 1).ToString('D2')
        $item = $entries[$i]
        [void]$sb.AppendLine('')
        [void]$sb.AppendLine("## #$seq · Step $($item.StepIndex) · $($item.LocalTime)")
        [void]$sb.AppendLine('')
        [void]$sb.AppendLine($item.Body)
        [void]$sb.AppendLine('')
        [void]$sb.AppendLine('---')
    }

    $md = ($sb.ToString() -replace "`r`n", "`n") -replace "`r", "`n"
    $outPath = Join-Path $conversationsDir "$id.md"
    [System.IO.File]::WriteAllText($outPath, $md, $utf8NoBom)

    Write-Output "conversation=$id raw=$rawCount dedup=$dedupCount compactSkipped=$compactSkipped exported=$exportedCount redacted=$redactedTurns range=[$timeRange] out=$outPath"
}
