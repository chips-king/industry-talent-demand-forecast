# ops/deploy：本地环境基线与自检

> 对应任务 `T-M0-01`（只读自检）。自检脚本不创建/修改/删除任何库表或文件，不含任何生产口令。

## 快速启停中间件容器（Nacos + RocketMQ 5.3.1）

```powershell
# 启动 Nacos 与 RocketMQ（MySQL 8.0 与 Redis 使用本机 Windows 服务）
docker compose -f ops\deploy\docker-compose.yml up -d

# 停止容器（不删除镜像与本机服务）
docker compose -f ops\deploy\docker-compose.yml down
```

## 运行环境自检

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File ops\deploy\check-env.ps1
```

- 必需项失败时退出码为 `1`，全部通过为 `0`。
- 端口可用环境变量覆盖：`MYSQL_PORT`、`REDIS_PORT`、`NACOS_PORT`、`NACOS_GRPC_PORT`、`ROCKETMQ_NAMESRV_PORT`、`ROCKETMQ_BROKER_PORT`。
- 在受限沙箱中本机 TCP 探测会误报不可达，需在宿主机终端运行才反映真实状态。

## 2026-12-01 实测基线（PASS=16 / WARN=2 / FAIL=0）

| 项目 | 状态 | 实测结果与说明 |
|---|---|---|
| JDK 17 | `PASS` | `C:\Program Files\Java\jdk-17`（`17.0.16 LTS`）；同机另有 11、21、1.8 |
| 默认 `java` / `JAVA_HOME` | `WARN` | 默认指向 32 位 `jre1.8.0_472`；构建时须在**当前会话**设置 `$env:JAVA_HOME='C:\Program Files\Java\jdk-17'`（不改系统变量） |
| Maven | `PASS` | `3.9.8`（在 JDK 17 会话下实测 Java `17.0.16`） |
| Node.js / npm / pnpm | `PASS` | `v24.12.0` / `11.6.2` / `10.26.0` |
| Git / 磁盘 `E:` | `PASS` | `git 2.55.0` / `E:` 盘 `754.9 GB` 可用 |
| MySQL (`:3306`) | `PASS` | 本机 Windows 服务 `MySQL80` 运行中 |
| Redis (`:6379`) | `PASS` | 本机 Windows 服务 `Redis` 运行中 |
| Nacos (`:8848` / `:9848` / `:18080`) | `PASS` | Docker 容器 `talent-nacos`（`nacos/nacos-server:latest`），`8848` HTTP、`9848` gRPC、`18080` 控制台（避开网关 `8080`） |
| RocketMQ (`:9876` / `:10911`) | `PASS` | Docker 容器 `talent-rmq-namesrv` + `talent-rmq-broker`（`apache/rocketmq:5.3.1`，`brokerIP1=127.0.0.1`） |

## 对 `T-M0-02` / `T-M0-03` 的选型与配置说明

- **Maven 依赖选型**：`Spring Boot 3.5.x + Spring Cloud 2025.0.x + Spring Cloud Alibaba 2025.0.x`，RocketMQ 5.3.1 对接选用 `rocketmq-spring-boot-starter` `2.3.x`（连接 NameServer `127.0.0.1:9876`）。
- **4 个逻辑库**：`user_db`、`ai_db`、`data_db`、`curriculum_db`；`T-M0-03` Flyway 初始化所需 MySQL 凭据请通过环境变量 `MYSQL_USER`、`MYSQL_PASSWORD` 提供，禁止写入代码仓库。
