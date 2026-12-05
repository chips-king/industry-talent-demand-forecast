<#
.SYNOPSIS
  隔离环境恢复演练脚本：校验备份清单 SHA-256，恢复 4 个 MySQL 8.0 逻辑库与本地文件存储目录，并执行跨库基线与核心表数量核对。
.DESCRIPTION
  仅供隔离测试或灾备演练实例执行，禁止在未确认的情况下覆盖生产库。
#>
[CmdletBinding()]
param(
  [Parameter(Mandatory = $true)]
  [string]$SnapshotDir,
  [string]$TargetMysqlHost = '127.0.0.1',
  [int]$TargetMysqlPort = 3317,
  [string]$TargetMysqlUser = 'root',
  [string]$TargetMysqlPassword = $env:MYSQL_PASSWORD,
  [string]$TargetStorageDir = ''
)

$ErrorActionPreference = 'Stop'

function Resolve-MysqlExe() {
  $cmd = Get-Command 'mysql' -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  $fallback = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
  if (Test-Path $fallback) { return $fallback }
  throw '未找到 mysql 客户端可执行文件。'
}

$mysqlExe = Resolve-MysqlExe
$manifestPath = Join-Path $SnapshotDir 'manifest.json'
if (-not (Test-Path $manifestPath)) {
  throw "未找到备份清单文件: $manifestPath"
}

$manifest = Get-Content -Path $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
if (-not $TargetStorageDir) {
  $TargetStorageDir = Join-Path $SnapshotDir '_restored_storage'
}

Write-Host "[restore-drill] 1/3 校验备份文件 SHA-256 完整性..." -ForegroundColor Cyan
foreach ($artifact in $manifest.artifacts) {
  $artifactPath = Join-Path $SnapshotDir $artifact.fileName
  if (-not (Test-Path $artifactPath)) {
    throw "缺少备份制品: $artifactPath"
  }
  $actualHash = (Get-FileHash -Path $artifactPath -Algorithm SHA256).Hash.ToLowerInvariant()
  if ($actualHash -ne $artifact.sha256) {
    throw "SHA-256 校验失败: $($artifact.fileName) expected=$($artifact.sha256) actual=$actualHash"
  }
  Write-Host ("  [PASS] 校验通过 {0} ({1}...)" -f $artifact.fileName, $actualHash.Substring(0, 12)) -ForegroundColor Green
}

$prevPwd = $env:MYSQL_PWD
$checkResults = New-Object System.Collections.Generic.List[object]
$failed = $false

function Invoke-ScalarQuery([string]$Schema, [string]$Sql) {
  $args = @(
    '--protocol=TCP',
    "-h$TargetMysqlHost",
    "-P$TargetMysqlPort",
    "-u$TargetMysqlUser",
    '--default-character-set=utf8mb4',
    '-N', '-B'
  )
  if ($Schema) { $args += $Schema }
  $args += @('-e', $Sql)
  $out = & $mysqlExe @args
  if ($LASTEXITCODE -ne 0) {
    throw "SQL 查询失败 ($Schema): $Sql"
  }
  return ($out | Out-String).Trim()
}

function Add-Check([string]$Name, [bool]$Passed, [string]$Detail) {
  $status = if ($Passed) { 'PASS' } else { 'FAIL' }
  if (-not $Passed) { $script:failed = $true }
  $checkResults.Add([pscustomobject]@{ Check = $Name; Status = $status; Detail = $Detail })
}

try {
  if ($TargetMysqlPassword) {
    $env:MYSQL_PWD = $TargetMysqlPassword
  } else {
    Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue
  }

  Write-Host "[restore-drill] 2/3 导入 4 个逻辑库与文件存储目录至隔离目标..." -ForegroundColor Cyan
  foreach ($artifact in $manifest.artifacts | Where-Object { $_.type -eq 'mysql_dump' }) {
    $sqlPath = Join-Path $SnapshotDir $artifact.fileName
    $cmdLine = ('"{0}" --protocol=TCP -h {1} -P {2} -u {3} --default-character-set=utf8mb4 < "{4}"' -f `
        $mysqlExe, $TargetMysqlHost, $TargetMysqlPort, $TargetMysqlUser, $sqlPath)
    cmd /c $cmdLine
    if ($LASTEXITCODE -ne 0) {
      throw "导入失败: $($artifact.fileName) (exitCode=$LASTEXITCODE)"
    }
    Write-Host "  [PASS] 已恢复逻辑库 $($artifact.database)" -ForegroundColor Green
  }

  if ($manifest.storageArchived) {
    $zipPath = Join-Path $SnapshotDir 'storage.zip'
    if (Test-Path $TargetStorageDir) { Remove-Item -Path $TargetStorageDir -Recurse -Force }
    New-Item -ItemType Directory -Path $TargetStorageDir -Force | Out-Null
    Expand-Archive -Path $zipPath -DestinationPath $TargetStorageDir -Force
    $restoredFiles = @(Get-ChildItem -Path $TargetStorageDir -Recurse -File -ErrorAction SilentlyContinue).Count
    Add-Check '本地文件存储恢复' ($restoredFiles -eq [int]$manifest.storageFileCount) "expected=$($manifest.storageFileCount), restored=$restoredFiles"
  } else {
    Add-Check '本地文件存储恢复' $true '本次快照未包含文件（storageArchived=false）'
  }

  Write-Host "[restore-drill] 3/3 核验 4 库表数量（总计 44 张）及基线数据..." -ForegroundColor Cyan
  $userTables = [int](Invoke-ScalarQuery 'user_db' "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='user_db'")
  $aiTables = [int](Invoke-ScalarQuery 'ai_db' "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='ai_db'")
  $dataTables = [int](Invoke-ScalarQuery 'data_db' "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='data_db'")
  $currTables = [int](Invoke-ScalarQuery 'curriculum_db' "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='curriculum_db'")
  $totalTables = $userTables + $aiTables + $dataTables + $currTables

  Add-Check 'user_db 表数量' ($userTables -eq 9) "count=$userTables (expected=9)"
  Add-Check 'ai_db 表数量' ($aiTables -eq 2) "count=$aiTables (expected=2)"
  Add-Check 'data_db 表数量' ($dataTables -eq 19) "count=$dataTables (expected=19)"
  Add-Check 'curriculum_db 表数量' ($currTables -eq 14) "count=$currTables (expected=14)"
  Add-Check '4 库合计表数量' ($totalTables -eq 44) "total=$totalTables (expected=44)"

  $roles = [int](Invoke-ScalarQuery 'user_db' 'SELECT COUNT(*) FROM role')
  $configs = [int](Invoke-ScalarQuery 'user_db' 'SELECT COUNT(*) FROM system_config')
  $provinces = [int](Invoke-ScalarQuery 'data_db' 'SELECT COUNT(*) FROM region WHERE parent_id IS NULL')
  $stages = [int](Invoke-ScalarQuery 'curriculum_db' 'SELECT COUNT(*) FROM engineering_stage')
  $courses = [int](Invoke-ScalarQuery 'curriculum_db' 'SELECT COUNT(*) FROM course')
  $kps = [int](Invoke-ScalarQuery 'curriculum_db' 'SELECT COUNT(*) FROM knowledge_skill_point')

  Add-Check 'user_db 角色与系统参数基线' ($roles -ge 6 -and $configs -ge 7) "roles=$roles, system_config=$configs"
  Add-Check 'data_db 长三角省级区域基线' ($provinces -ge 4) "provinces=$provinces"
  Add-Check 'curriculum_db 5环节/课程体系基线' ($stages -eq 5 -and $courses -ge 3 -and $kps -ge 9) "stages=$stages, courses=$courses, knowledge_points=$kps"
}
finally {
  if ($null -ne $prevPwd) { $env:MYSQL_PWD = $prevPwd }
  else { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue }
}

$checkResults | Format-Table -AutoSize
if ($failed) {
  Write-Host '[restore-drill] 恢复演练存在 FAIL 项。' -ForegroundColor Red
  exit 1
}

Write-Host '[restore-drill] 恢复演练全部通过 (PASS)。' -ForegroundColor Green
exit 0
