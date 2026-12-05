<#
.SYNOPSIS
  T-M0-01 只读环境自检：工具链 + 容器中间件连通性。
.DESCRIPTION
  不创建/修改/删除任何库表、容器或文件。必需项失败时退出码为 1（Fail-Fast）。
  端口可用环境变量覆盖：MYSQL_PORT / REDIS_PORT / NACOS_PORT / NACOS_GRPC_PORT / ROCKETMQ_NAMESRV_PORT / ROCKETMQ_BROKER_PORT。
#>
param(
  [string]$HostName = '127.0.0.1',
  [int]$MysqlPort = $(if ($env:MYSQL_PORT) { [int]$env:MYSQL_PORT } else { 3306 }),
  [int]$RedisPort = $(if ($env:REDIS_PORT) { [int]$env:REDIS_PORT } else { 6379 }),
  [int]$NacosPort = $(if ($env:NACOS_PORT) { [int]$env:NACOS_PORT } else { 8848 }),
  [int]$NacosGrpcPort = $(if ($env:NACOS_GRPC_PORT) { [int]$env:NACOS_GRPC_PORT } else { 9848 }),
  [int]$RocketNameSrvPort = $(if ($env:ROCKETMQ_NAMESRV_PORT) { [int]$env:ROCKETMQ_NAMESRV_PORT } else { 9876 }),
  [int]$RocketBrokerPort = $(if ($env:ROCKETMQ_BROKER_PORT) { [int]$env:ROCKETMQ_BROKER_PORT } else { 10911 }),
  [string]$JdkHome17 = 'C:\Program Files\Java\jdk-17'
)

$results = New-Object System.Collections.Generic.List[object]
function Add-Result([string]$Name, [string]$Status, [string]$Detail) {
  $results.Add([pscustomobject]@{ Check = $Name; Status = $Status; Detail = $Detail })
}

function Get-FirstLine([scriptblock]$Cmd) {
  # 以文本流取输出并剔除 PowerShell 包装的 stderr 噪声（如 "x.exe : " 前缀、npmrc/docker config 警告）
  try {
    $lines = (& $Cmd 2>&1 | ForEach-Object { $_.ToString() }) -split "`r?`n"
    $lines = $lines | ForEach-Object { ($_ -replace '^\S+\.exe\s*:\s*', '').Trim() } |
      Where-Object { $_ -and $_ -notmatch '^(WARN|WARNING)\b' -and $_ -notmatch '^\s*(At line|\+|CategoryInfo|FullyQualifiedErrorId)' }
    return ($lines | Select-Object -First 1)
  } catch { return $null }
}

function Test-Tcp([string]$Addr, [int]$Port, [int]$TimeoutMs = 2000) {
  $c = New-Object System.Net.Sockets.TcpClient
  try {
    $iar = $c.BeginConnect($Addr, $Port, $null, $null)
    if ($iar.AsyncWaitHandle.WaitOne($TimeoutMs) -and $c.Connected) { $c.EndConnect($iar); return $true }
    return $false
  } catch { return $false } finally { $c.Close() }
}

# 1. OS / Shell
Add-Result 'OS/Shell' 'PASS' ("{0} | PowerShell {1}" -f [Environment]::OSVersion.VersionString, $PSVersionTable.PSVersion)

# 2. JDK 17（项目要求 Java 17）
$jdk17Java = Join-Path $JdkHome17 'bin\java.exe'
if (Test-Path $jdk17Java) {
  $v = Get-FirstLine { & $jdk17Java -version }
  Add-Result 'JDK 17 已安装' 'PASS' ("$jdk17Java -> $v")
} else {
  Add-Result 'JDK 17 已安装' 'FAIL' "未找到 $jdk17Java"
}
$defJava = Get-FirstLine { java -version }
if ($defJava -match '"17\.') {
  Add-Result '默认 java 版本' 'PASS' $defJava
} else {
  Add-Result '默认 java 版本' 'WARN' ("默认 java 不是 17：$defJava ；构建时需在当前会话设置 JAVA_HOME=$JdkHome17（不修改系统变量）")
}
if ($env:JAVA_HOME) {
  $jh = $env:JAVA_HOME.TrimEnd('\')
  if ($jh -ieq $JdkHome17) { Add-Result 'JAVA_HOME' 'PASS' $env:JAVA_HOME }
  else { Add-Result 'JAVA_HOME' 'WARN' ("当前指向 $($env:JAVA_HOME)，Maven 将使用该 JDK/JRE") }
} else { Add-Result 'JAVA_HOME' 'WARN' '未设置' }

# 3. Maven（需 3.6.3+；以 JDK17 运行）
if (Test-Path $jdk17Java) {
  $oldJH = $env:JAVA_HOME
  $env:JAVA_HOME = $JdkHome17
  $mvnOut = (cmd /c "mvn -v 2>&1" | Out-String)
  $env:JAVA_HOME = $oldJH
  $mvnVer = [regex]::Match($mvnOut, 'Apache Maven (\d+\.\d+\.\d+)').Groups[1].Value
  $mvnJava = [regex]::Match($mvnOut, 'Java version: ([^,\r\n]+)').Groups[1].Value
  if ($mvnVer -and $mvnJava -like '17*') { Add-Result 'Maven(JDK17 会话)' 'PASS' "Maven $mvnVer / Java $mvnJava" }
  elseif ($mvnVer) { Add-Result 'Maven(JDK17 会话)' 'FAIL' "Maven $mvnVer 未跑在 JDK17：Java $mvnJava" }
  else { Add-Result 'Maven(JDK17 会话)' 'FAIL' '无法执行 mvn -v' }
} else { Add-Result 'Maven(JDK17 会话)' 'FAIL' '缺少 JDK17，无法验证' }

# 4. Node / 包管理器 / Git
$node = Get-FirstLine { node -v }
if ($node -match 'v(\d+)\.' -and [int]$Matches[1] -ge 18) { Add-Result 'Node.js' 'PASS' $node } else { Add-Result 'Node.js' 'FAIL' "需 >= 18：$node" }
$pnpm = Get-FirstLine { pnpm -v }
$npm = Get-FirstLine { npm -v }
if ($pnpm -or $npm) { Add-Result 'npm/pnpm' 'PASS' ("npm=$npm pnpm=$pnpm") } else { Add-Result 'npm/pnpm' 'FAIL' '均不可用' }
$git = Get-FirstLine { git --version }
if ($git) { Add-Result 'Git' 'PASS' $git } else { Add-Result 'Git' 'WARN' '不可用（非阻塞）' }

# 5. Docker 守护进程（只读 docker info / ps）
$dockerVer = Get-FirstLine { docker --version }
if (-not $dockerVer) {
  Add-Result 'Docker CLI' 'FAIL' '未安装'
} else {
  Add-Result 'Docker CLI' 'PASS' $dockerVer
  $info = (docker info --format '{{.ServerVersion}}' 2>&1 | Out-String).Trim()
  if ($LASTEXITCODE -eq 0 -and $info -and $info -notmatch 'failed|error|cannot') {
    Add-Result 'Docker 守护进程' 'PASS' "Server $info"
    $ps = (docker ps --format '{{.Names}} | {{.Image}} | {{.Ports}}' 2>&1 | Out-String).Trim()
    Add-Result 'Docker 运行中容器' 'PASS' ($ps -replace "`r?`n", ' ; ')
  } else {
    Add-Result 'Docker 守护进程' 'FAIL' '无法连接 Docker 引擎（请先启动 Docker Desktop）'
  }
}

# 6. 中间件 TCP 连通性（只做 TCP 握手，不发业务命令）
$ports = @(
  @{ Name = 'MySQL';             Port = $MysqlPort },
  @{ Name = 'Redis';             Port = $RedisPort },
  @{ Name = 'Nacos HTTP';        Port = $NacosPort },
  @{ Name = 'Nacos gRPC';        Port = $NacosGrpcPort },
  @{ Name = 'RocketMQ NameSrv';  Port = $RocketNameSrvPort },
  @{ Name = 'RocketMQ Broker';   Port = $RocketBrokerPort }
)
foreach ($p in $ports) {
  if (Test-Tcp $HostName $p.Port) { Add-Result ("{0} :{1}" -f $p.Name, $p.Port) 'PASS' 'TCP 可连接' }
  else { Add-Result ("{0} :{1}" -f $p.Name, $p.Port) 'FAIL' ("{0}:{1} 不可达" -f $HostName, $p.Port) }
}

# 7. 磁盘空间（E: 工程盘，< 5GB 警告）
try {
  $di = New-Object System.IO.DriveInfo 'E'
  $freeGb = [math]::Round($di.AvailableFreeSpace / 1GB, 1)
  if ($freeGb -ge 5) { Add-Result '磁盘 E:' 'PASS' "$freeGb GB 可用" } else { Add-Result '磁盘 E:' 'WARN' "仅 $freeGb GB 可用" }
} catch { Add-Result '磁盘 E:' 'WARN' '无法读取' }

$results | Format-Table -AutoSize -Wrap
$fail = ($results | Where-Object { $_.Status -eq 'FAIL' }).Count
$warn = ($results | Where-Object { $_.Status -eq 'WARN' }).Count
Write-Output ("SUMMARY: PASS={0} WARN={1} FAIL={2}" -f ($results.Count - $fail - $warn), $warn, $fail)
if ($fail -gt 0) { exit 1 } else { exit 0 }
