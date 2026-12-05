<#
.SYNOPSIS
  定时/按需全量备份脚本：导出 4 个 MySQL 8.0 逻辑库并打包本地文件存储目录（app.storage.local-root），生成带 SHA-256 校验和的 manifest.json。
.DESCRIPTION
  遵循 plan.md §4 非功能运维约束，绝不在日志或清单中输出数据库口令；通过 MYSQL_PWD 环境变量瞬态传递并在 finally 中清除。
#>
[CmdletBinding()]
param(
  [string]$MysqlHost = '127.0.0.1',
  [int]$MysqlPort = $(if ($env:MYSQL_PORT) { [int]$env:MYSQL_PORT } else { 3306 }),
  [string]$MysqlUser = $(if ($env:MYSQL_USER) { $env:MYSQL_USER } else { 'root' }),
  [string]$MysqlPassword = $env:MYSQL_PASSWORD,
  [string[]]$Databases = @('user_db', 'ai_db', 'data_db', 'curriculum_db'),
  [string]$StorageRoot = $(if ($env:APP_STORAGE_LOCAL_ROOT) { $env:APP_STORAGE_LOCAL_ROOT } else { 'e:\2\backend\storage' }),
  [string]$OutputDir = 'e:\2\ops\backup\snapshots'
)

$ErrorActionPreference = 'Stop'

function Resolve-MysqlTool([string]$ToolName) {
  $cmd = Get-Command $ToolName -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  $fallback = Join-Path 'C:\Program Files\MySQL\MySQL Server 8.0\bin' "$ToolName.exe"
  if (Test-Path $fallback) { return $fallback }
  throw "未找到 $ToolName 可执行文件，请安装 MySQL 8.0 客户端或将其加入 PATH。"
}

$mysqldumpExe = Resolve-MysqlTool 'mysqldump'
$timestamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$isoTime = (Get-Date).ToString('yyyy-MM-ddTHH:mm:ssK')
$snapshotDir = Join-Path $OutputDir $timestamp

New-Item -ItemType Directory -Path $snapshotDir -Force | Out-Null
Write-Host "[backup-all] 开始执行全量备份 -> $snapshotDir" -ForegroundColor Cyan

$artifacts = New-Object System.Collections.Generic.List[object]
$prevPwd = $env:MYSQL_PWD

try {
  if ($MysqlPassword) {
    $env:MYSQL_PWD = $MysqlPassword
  } else {
    Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue
  }

  foreach ($db in $Databases) {
    $sqlFileName = "$db.sql"
    $sqlPath = Join-Path $snapshotDir $sqlFileName
    $args = @(
      '--protocol=TCP',
      "-h$MysqlHost",
      "-P$MysqlPort",
      "-u$MysqlUser",
      '--default-character-set=utf8mb4',
      '--single-transaction',
      '--routines',
      '--triggers',
      '--events',
      '--set-gtid-purged=OFF',
      '--databases', $db,
      "--result-file=$sqlPath"
    )

    & $mysqldumpExe @args
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $sqlPath)) {
      throw "逻辑库 $db 导出失败（exitCode=$LASTEXITCODE）。"
    }
    $item = Get-Item $sqlPath
    $hash = (Get-FileHash -Path $sqlPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $artifacts.Add([ordered]@{
      type = 'mysql_dump'
      database = $db
      fileName = $sqlFileName
      sizeBytes = $item.Length
      sha256 = $hash
    })
    Write-Host ("  [PASS] 导出 {0} ({1} bytes, sha256={2}...)" -f $db, $item.Length, $hash.Substring(0, 12)) -ForegroundColor Green
  }
}
finally {
  if ($null -ne $prevPwd) { $env:MYSQL_PWD = $prevPwd }
  else { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue }
}

$storageArchived = $false
$storageFileCount = 0
if (Test-Path $StorageRoot) {
  $storageFiles = Get-ChildItem -Path $StorageRoot -Recurse -File -ErrorAction SilentlyContinue
  $storageFileCount = @($storageFiles).Count
  if ($storageFileCount -gt 0) {
    $zipName = 'storage.zip'
    $zipPath = Join-Path $snapshotDir $zipName
    Compress-Archive -Path (Join-Path $StorageRoot '*') -DestinationPath $zipPath -CompressionLevel Optimal -Force
    $zipItem = Get-Item $zipPath
    $zipHash = (Get-FileHash -Path $zipPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $storageArchived = $true
    $artifacts.Add([ordered]@{
      type = 'storage_archive'
      fileName = $zipName
      fileCount = $storageFileCount
      sizeBytes = $zipItem.Length
      sha256 = $zipHash
    })
    Write-Host ("  [PASS] 打包文件目录 {0} ({1} 个文件, {2} bytes, sha256={3}...)" -f $StorageRoot, $storageFileCount, $zipItem.Length, $zipHash.Substring(0, 12)) -ForegroundColor Green
  } else {
    Write-Host "  [INFO] 文件存储目录存在但为空，跳过打包: $StorageRoot" -ForegroundColor Yellow
  }
} else {
  Write-Host "  [INFO] 文件存储目录尚未初始化，跳过打包: $StorageRoot" -ForegroundColor Yellow
}

$manifest = [ordered]@{
  backupTimestamp = $isoTime
  snapshotDir = $snapshotDir
  mysqlHost = $MysqlHost
  mysqlPort = $MysqlPort
  databases = $Databases
  storageRoot = $StorageRoot
  storageArchived = $storageArchived
  storageFileCount = $storageFileCount
  artifacts = $artifacts
}

$manifestPath = Join-Path $snapshotDir 'manifest.json'
$manifestJson = $manifest | ConvertTo-Json -Depth 6
[System.IO.File]::WriteAllText($manifestPath, $manifestJson, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "[backup-all] 备份完成，清单已写入: $manifestPath" -ForegroundColor Green
exit 0
