# ops/backup：4 逻辑库与文件存储定时备份及恢复演练指南

> 依据 [plan.md §4 非功能性设计](../../plan.md) 建设。

## 备份范围

1. **4 个 MySQL 8.0 逻辑库**：`user_db`（9 表）、`ai_db`（2 表）、`data_db`（19 表）、`curriculum_db`（14 表），合计 44 张表。
2. **本地文件存储目录**：`app.storage.local-root`（包含原始采集模板、多格式导出报告与课程/实践项目资源附件）。
3. **完整性清单**：每次快照生成 `manifest.json`，记录备份时间戳、覆盖库清单、存储目录与所有制品的 `SHA-256` 校验和。

## 手动与定时执行

```powershell
# 手动全量备份（通过环境变量传入凭据，不在命令历史保留明文密码）
$env:MYSQL_USER = 'root'
$env:MYSQL_PASSWORD = '<your-password>'
powershell -NoProfile -ExecutionPolicy Bypass -File ops\backup\backup-all.ps1
```

Windows 计划任务每日凌晨 02:30 定时备份示例：

```powershell
schtasks /Create /TN "TalentForecastDailyBackup" /SC DAILY /ST 02:30 `
  /TR "powershell.exe -NoProfile -ExecutionPolicy Bypass -File E:\2\ops\backup\backup-all.ps1"
```

## 隔离环境恢复演练

```powershell
# 在隔离 MySQL 实例（如容器端口 3317）上校验 SHA-256 并导入 4 库 + 存储附件 + 核对 44 张表及核心基线
powershell -NoProfile -ExecutionPolicy Bypass -File ops\backup\restore-drill.ps1 `
  -SnapshotDir E:\2\ops\backup\snapshots\<timestamp> `
  -TargetMysqlHost 127.0.0.1 -TargetMysqlPort 3317 -TargetMysqlUser root
```

## 2026-12-01 隔离演练实测记录（全部 PASS）

- **演练拓扑**：源库隔离容器 `127.0.0.1:3316`（MySQL 8.0，含 4 库 DDL 与种子数据）→ `backup-all.ps1` → 目标隔离容器 `127.0.0.1:3317` → `restore-drill.ps1`。
- **校验结果**：4 个 SQL 导出与 `storage.zip` 的 `SHA-256` 校验全部通过；`user_db`（9 表 / 6 角色 / 7 系统参数）、`ai_db`（2 表）、`data_db`（19 表 / 4 省基线）、`curriculum_db`（14 表 / 5 环节 / 3 课程 / 9 知识技能点）共 **44 张表**及 **2 份存储文件**均恢复并通过自动核查。
