# 技术实施方案

## 1. 审查结论与架构决策

| 文档信息 | 内容 |
|---|---|
| 项目 | 南京工业职业技术大学产业数据库与人才需求预测系统 |
| 日期与状态 | 2026-12-01，已收敛，可进入实施（含可配置的首期默认业务口径） |
| 需求与数据基线 | [spec.md](./spec.md)、[db-design.md](./db-design.md) |
| 治理依据 | [constitution.md](./constitution.md)、[AGENTS.md](./AGENTS.md) |
| 项目参考依据 | `docs/requirements/AI实战项目需求.docx`、`docs/prototypes/`、`docs/samples/zhaopin-2024.xlsx`、`docs/samples/cnopendata-sample.xlsx` |

### Spec 审查结果

| 状态 | 事项 | 对方案和后续阶段的影响 |
|---|---|---|
| 已明确 | 三个首期场景及 `REQ-01`～`REQ-11`、`AC-01`～`AC-11`。数据可追溯、三员分立、关键操作双人复核、年度交付数量要求均有文档依据。 | 按三个场景共享的数据能力设计，验收逐项追溯。 |
| 已明确 | 首期数据建设和业务验收面向江苏、浙江、上海、安徽的软件和信息技术服务业。 | 接入与业务查询使用同一地区及行业范围，按可核对证据执行。 |
| 已确认 | Java 17、Spring Boot 3.x、五个后端部署单元、本系统账号登录。数据库采用 MySQL 8.0 和四个逻辑库，搭配本机容器 Nacos、RocketMQ、Redis。 | 固定本方案服务、组件与数据归属。具体小版本通过启动自检核定。 |
| 已收敛 | 账号认证与会话采用 BCrypt + JWT + Redis，服务间通过网关签名内部上下文及内部 Service Token 鉴权。 | 无需额外凭据/会话表与 mTLS 证书管理，登录与会话撤销直接进入 M1 实现。 |
| 已收敛 | 异步任务（批次导入、批量技能抽取、预测、AI 摘要报告）与跨服务审计事件均由 RocketMQ 驱动，接口幂等由 Redis `SETNX` 短期锁承接。 | 移除自研租约扫描机、Audit Outbox 表、DB 幂等摘要列及假想历史迁移逻辑，绿地库由 Flyway 初始化。 |
| 已冻结首期默认口径（可配置） | 质量评分（满分 100 扣分制）、预测周期与预警（月聚合、基线模型 + 留出 MAE + ±20% 环比预警、`< 3` 期报 422）、年度计数（≥ 4 项）、软件工程 5 环节、关键操作清单与双人复核（1 发起 + 1 独立复核，`requiredReviewers = 1`）。 | 全部通过 `user_db.system_config` 或字典表配置化，消除实施前阻塞，校方验收前可按需调参。 |

### 合宪性与关键决策

以 `spec.md` 中的行为、规则和验收为业务依据。服务归属和事务设计沿用 [db-design.md](./db-design.md)。关键规则集中在领域或应用层，验收测试从 `AC` 派生。若实现必须偏离权威文档，按治理规则先提出影响和待裁决项，经授权更新文档后再恢复实现。

| 决策 | 采用方案与取舍 | 来源 |
|---|---|---|
| D-01 服务部署 | 采用原架构图的网关、用户、AI、数据、课程五个独立后端单元，保留已确认的服务职责与数据库归属，便于按微服务演示和后续演进。 | 原始架构图、用户确认、db-design |
| D-02 版本及构建 | Java 17，Spring Boot 3.x（候选兼容线：Spring Boot 3.5.x、Spring Cloud 2025.0.x、Spring Cloud Alibaba 2025.0.x）。采用 Maven BOM 统一依赖矩阵，初始化骨架时验证启动、依赖树、MySQL 驱动、Nacos 注册与 RocketMQ/Redis 连通性。 | 用户确认、官方兼容表 |
| D-03 所有权与一致性 | 库内使用 InnoDB 事务、唯一约束和外键。业务服务通过归属方校验跨库业务 ID，保持逻辑库边界清晰。 | db-design、REQ-02、REQ-08、REQ-11 |
| D-04 登录与权限 | 用户服务在 `user_db.user_account` 存储 `BCrypt` 密码摘要并签发标准 JWT（HMAC-SHA256）；**Redis** 保存有效会话标识、撤销状态与角色权限缓存（支持登出、改密踢下线与账号停用即时失效）。网关校验 JWT、剥离客户端伪造头，向业务服务透传经网关签名的内部身份上下文；业务服务可结合 Redis 会话校验与内部共享密钥（Service Token）访问 `user-service` 内部接口。 | 用户确认、REQ-11、AC-11 |
| D-05 异步与失败语义 | 采集/导入批次、批量技能抽取、人才需求预测、AI 摘要报告均先在 `data_db` 持久化 `QUEUED` 记录，再经 **RocketMQ** 异步派发消费；利用 RocketMQ 内置重试与死信队列处理瞬时异常，任务表维护 `QUEUED / RUNNING / SUCCEEDED / FAILED`、进度统计与真实 `failure_code / failure_reason`。文件导入支持整批重跑（靠 `source_record` 唯一键防重）。 | REQ-01、REQ-04、REQ-05、constitution |
| D-06 工程目录 | 工程根采用当前项目根（`E:/2`），`backend/` 保留五个可独立部署的 Maven 模块，`frontend/` 组织 Vue 3 工程及测试。 | D-01、D-02、当前项目布局 |
| D-07 跨服务审计 | `data-service` 与 `curriculum-service` 通过 **RocketMQ 审计 Topic**（重要业务操作如归并、审批在 MQ 发送失败时同步回退调用 `user-service` 内部审计接口）投递事件；`user_db.audit_event` 通过 `(source_service, source_event_id)` 唯一约束幂等去重，不再维护业务库 Outbox 表与轮询器。 | REQ-02、REQ-08、REQ-11、AC-11 |
| D-08 请求防重与幂等 | 受理/提交类写接口统一使用 **Redis `SETNX` + `Idempotency-Key`（默认 TTL 10 分钟）** 拦截网络重试与重复提交；`course_update_submission` 保留 `uk_submission_previous` 唯一约束防止同一退回单重复重提；审批与课程版本生效保持各自独立边界。 | REQ-01、REQ-04、REQ-05、REQ-08、AC-08 |

### 技术版本与适配约束

- **后端**：Java 17、Spring Boot 3.5.x、Spring Cloud 2025.0.x、Spring Cloud Alibaba 2025.0.x、Spring MVC、MyBatis、Flyway（四库绿地建表）、Jackson、SLF4J/Logback、MapStruct、Spring Security（BCrypt + JWT）。外部同步 HTTP 调用（含 `ai-service` 对接大模型 OpenAI 兼容 API）使用配置了连接与读取超时的 `RestTemplate`。
- **前端**：Vue 3、TypeScript、Vite、Vue Router、Pinia、**Element Plus**、**ECharts**（含长三角地图 GeoJSON、趋势折线、排行柱状与技能关联图）。构建前校验本机 Node.js 与包管理器版本。
- **中间件与容器组件（本机容器）**：
  - **Nacos**：服务注册发现与公共配置管理。
  - **RocketMQ**：批次导入、批量技能抽取、预测运行、AI 摘要报告及跨服务审计事件异步通道。
  - **Redis**：登录会话与撤销状态、角色权限缓存、接口 `Idempotency-Key` 防重锁、可视化大屏与高频看板聚合缓存（带短 TTL）。
  - **MySQL 8.0**：承载 `user_db`、`ai_db`、`data_db`、`curriculum_db` 四个逻辑库。
- **文件存储抽象**：一期通过统一端口 `FileStoragePort` 对接可配置的本地持久化目录（`app.storage.local-root`），存放导入样本文件、导出报告及课程/实践教学资源，后续可无缝切换 MinIO/OSS。
- **一期刻意裁剪项（避免隐式遗漏）**：
  - **Elasticsearch 与向量数据库**：一期不引入，多维组合筛选与关键词查询由 MySQL 8.0 联合索引承接，语义匹配由词典规则 + `ai-service` 模型调用承接。
  - **XXL-Job**：一期不强制引入独立调度中心，定时采集由 `data-service` 内置 Spring `@Scheduled`（读取 `ingestion_task.schedule_ref`）触发入队 RocketMQ，预留后续对接 XXL-Job 适配器。
  - **Spring Boot 3.5.x 维护状态提示**：作为开发实战基线继续使用，生产发布前确认补丁策略。

### 工程根目录与模块布局

**工程根目录为当前项目根**（`E:/2`），构建配置与任务路径使用相对路径：

| 用途 | 根目录相对位置 | 约束 |
|---|---|---|
| Maven 聚合构建 | `backend/pom.xml` | 管理五个部署单元的 BOM 与共用构建设置。 |
| 网关 | `backend/gateway-service/pom.xml` | 负责入口路由、JWT 校验与内部身份头签发。 |
| 用户和权限 | `backend/user-service/pom.xml` | 归属 `user_db`，含系统参数与审计接收。 |
| 模型适配 | `backend/ai-service/pom.xml` | 归属 `ai_db`，封装大模型 API 与基线预测模型调用。 |
| 产业数据 | `backend/data-service/pom.xml` | 归属 `data_db`，含采集、治理、技能抽取、预测、看板与报告。 |
| 教学业务 | `backend/curriculum-service/pom.xml` | 归属 `curriculum_db`，含专业调整、课程体系、审批与实践资源。 |
| Vue 工程 | `frontend/package.json`、`frontend/src/` | `api/`、`api/types/`、`stores/`、`router/`、`views/`、`components/` 分层清晰。 |
| 前端测试 | `frontend/tests/unit/`、`frontend/tests/mocks/`、`frontend/tests/e2e/` | 单元测试可用 Mock，集成/E2E 经网关连接实际服务。 |
| 文档与样本 | `docs/requirements/`、`docs/prototypes/`、`docs/samples/` | 存放需求原文、原型图与 CnOpenData 样本数据。 |
| 运维 | `ops/backup/`、`ops/deploy/` | 存放 Docker Compose 校验脚本、备份恢复与部署说明。 |

后端包名前缀统一为 `io.github.chipsking.talentforecast`，服务子包依次为 `gateway`、`user`、`ai`、`data`、`curriculum`；各业务服务内部分为 `domain/`、`application/`、`infrastructure/`、`interfaces/web/`，Flyway 迁移脚本位于各服务 `src/main/resources/db/migration/V1__init.sql`。

---

## 2. 领域建模与核心抽象

### 部署与数据归属

| 部署单元 | 业务职责 | 数据归属及调用边界 |
|---|---|---|
| `gateway-service` | 路由、入口 JWT 鉴权、请求 `requestId` 生成/透传、统一错误透传。 | 校验 JWT 及 Redis 会话有效性，剥离外部伪造身份头，附加签名内部上下文头转发。 |
| `user-service` | 本系统账号登录/登出、用户与角色、三员分立、双人复核、系统参数配置、操作审计与导出。 | `user_db` + Redis 会话/权限缓存；消费 RocketMQ 审计事件并接收内部审计回退请求。 |
| `ai-service` | 管理 AI 能力与模型配置版本，适配大模型 HTTP API（T-01～T-06）及预测基线模型执行。 | `ai_db`。应答携带实际配置版本或明确失败原因，无状态执行。 |
| `data-service` | 区域/企业/岗位/技能字典、来源与任务调度、导入批次、质量治理、单条/批量技能抽取、统计看板与大屏、预测任务与报告导出。 | `data_db` + Redis 大屏缓存/幂等锁；向 RocketMQ 发送长任务与审计消息，同步调用 `ai-service`。 |
| `curriculum-service` | 专业调整建议、课程体系与版本、知识技能点、课程提交与审批、实践项目与软件工程环节、资源下载。 | `curriculum_db` + Redis 幂等锁；查询产业分析依据时调用 `data-service`，关键写入前核验归属并投递审计至 RocketMQ。 |
| Vue Web 前端 | 大屏展示、多维分析、数据治理、教学业务与系统管理交互。 | 经网关调用 `/api/v1/**`。按钮与路由控制仅作交互引导，权限以服务端裁决为准。 |

### 核心模型、分层与职责

| 领域能力 | 核心模型 | 领域规则与应用编排 |
|---|---|---|
| 数据接入和归并 | 数据来源、采集任务、导入批次、来源记录、招聘发布、企业、标准岗位、行政地区。 | 同一来源版本保持唯一可追溯；跨来源归并仅由数据分析员凭证据确认；写入主题库前校验长三角省市与行业范围。 |
| 岗位技能与预测 | 技能标签、发布技能关联、批量抽取任务、预测任务及结果、评估记录、模型配置版本。 | 同一发布和技能只保留一个有效当前关联；预测结果关联可查范围与配置版本，周期不足显式返回失败。 |
| 教学业务 | 专业、专业调整建议、项目案例、工程环节、实践资源、课程体系、课程、内容版本、知识技能点、提交与审批。 | 同次提交只产生一个最终审批结果；退回后重提关联前次；生效版本由后续获授权更新独立设定。 |
| 权限、配置与复核 | 账号、角色、功能与数据范围、系统参数、关键操作、复核记录、审计事件。 | 三员分立角色互斥；关键操作默认 `1 名发起人 + 1 名独立有权复核人（禁止自审，requiredReviewers = 1 可配置）`；操作审计只读可导出。 |

- **分层约束**：`domain` 仅依赖领域模型与 Java 标准库，表达不变量、状态流转与领域服务；`application` 组织用例、权限校验、事务边界与 MQ/HTTP 外部调用；`infrastructure` 实现 MyBatis Mapper、Redis、RocketMQ 与文件存储适配器；`interfaces/web` 负责参数校验、DTO 映射与 `ErrorView` 统一异常处理。

### 数据范围与接入

对应 `spec.md` 范围边界、`REQ-01`、`AC-01`：
- **区域与行业**：`data_db.region` 预置江苏、浙江、上海、安徽及下辖地市（上海按直辖市处理），支持查询与配置扩展。行业归属依据企业核验分类或可核对原始行业信息（如 `初级分类=IT服务`）判定；多地点招聘仅将首期范围内地点纳入主题数据，超范围城市（如智联 2024 样本中的 10,664 条非长三角记录）或证据不明记录保留在来源及质量台账，不污染主题统计。
- **结构化字段与流式清洗解析**：针对万行以上大体积 Excel（如 `智联招聘数据库2024` 共 13,464 行），文件导入强制采用 **EasyExcel / Apache POI SAX 流式分批读取与写入（每批 500 行）**，禁止全量 DOM 加载。入库清洗阶段同步执行：**① `job_description` HTML 标签（`<div>`/`<p>`/`<br>`）剥离与空白规范化**；**② Excel 日期序列值解析**（如 `45456` → `2024-06-13`）；**③ 薪资/学历/经验结构化映射**（直接映射整数 `最低月薪`/`最高月薪` 或解析 `salary_text`、`education_requirement`、`experience_requirement` 至 `salary_min`、`salary_max`、`education_code`、`experience_code`，保留原文本核对）。
- **来源去重键非空兜底**：`source_record.source_identity` 为 `NOT NULL`；来源具备业务 ID 时对业务 ID 生成 SHA-256 摘要，缺失原生业务 ID 时统一以必填的确定性 `origin_ref`（文件标识/Sheet/行号或接口定位）生成 SHA-256 摘要兜底，确保 `(source_id, source_identity, content_hash)` 唯一约束在整批重跑时严格生效。
- **接入方式统一闭环**：配置化合法采集、模板导入（支持智联 2024 19 列模板及 CnOpenData 样本表头映射，支持 T-03 辅助字段映射建议）、授权接口接入、定时调度（`@Scheduled` 读取启用任务）、增量更新（推进 `ingestion_task.incremental_cursor`）、手工补录共用来源登记、批次记录与质量校验。

| 接入方式 | 实施安排 | AC-01 验证 |
|---|---|---|
| 合法采集与模板导入 | `data-service` 按已批准的来源配置或导入模板读取输入，经统一批次接口入队 RocketMQ，记录来源及原始定位。 | 用已授权来源核对采集流程；用 CnOpenData 样本核对模板映射、实际采集时间与原始出处。 |
| 接口接入 | `data-service` 按已登记来源的授权接口及字段映射获取数据，依来源契约校验响应及原始定位，通过批次状态反馈结果。 | 对获授权来源接口发起批次，核对正常入库和出处；检查依赖不可用或响应不合规时的真实 `FAILED` 状态。 |
| 定时更新 | `data-service` 定时任务按 `ingestion_task.schedule_ref` 与启用状态触发批次入队；结合 Redis 短锁防同周期重复触发。 | 核对触发后可查实际批次和结果，重复触发不产生重复入库，停用任务停止新触发。 |
| 增量更新 | 从来源契约允许的最后成功游标（`ingestion_task.incremental_cursor`）继续读取，成功提交业务数据与质量事件后推进游标。 | 两次连续更新核对新增/变更及版本去重；注入失败核对游标不推进及重跑恢复。 |
| 手工补录 | 工作台提交一条结构化记录及可核对出处，复用统一入库校验授权、字段和首期范围。 | 核对操作人、实际接收时间、出处和入库结果；检查无出处或越权时的明确 `422/403` 反馈。 |

### 数据质量与来源追溯

对应 `REQ-02`、`AC-02`：
- 检测缺失、重复、异常记录，通过 `quality_event`（含 `preceding_event_id` 串联检测→处理→复核）留证。
- **质量评分默认口径**：满分 100 分，按 `system_config` 中配置的规则权重扣分并记录规则说明于 `basis` 供独立复算；若缺少评分必需字段依据，则 `score` 显式置 `NULL` 并在 `basis` 写明原因。
- 通过 `source_record_id` 可从质量台账和招聘明细一路回溯来源渠道、实际采集时间与原始出处。

### 状态流转与不变量（课程审批）

```mermaid
stateDiagram-v2
    direction LR
    state "已提交" as Submitted
    state "已批准" as Approved
    state "已退回" as Returned
    state "新提交已创建" as Resubmitted
    state "后续课程更新" as Revision
    state "新课程版本生效" as Effective
    [*] --> Submitted
    Submitted --> Approved: 专业负责人审批通过
    Submitted --> Returned: 专业负责人退回
    Returned --> Resubmitted: 教师新建重提并关联前次提交
    Approved --> Revision: 另行发起获授权的内容更新
    Revision --> Effective: 校验并提交生效版本
    Effective --> [*]
```

### 账号凭据与会话（Redis + JWT）

对应 `D-04`、`REQ-11`、`AC-11`：
- `user_db.user_account` 保存 `password_hash`（Spring Security `BCryptPasswordEncoder`）与 `credential_version`（默认 1，改密递增）。
- 登录校验密码和账号启用状态后，生成随机 `sessionId`（`sid`），写入 Redis 键 `auth:session:{sid}`（存 `userId`、`credentialVersion`、`roleCodes`、`permissionCodes`、`dataScopes`，TTL 与 JWT 过期时间一致），签发含 `sub`、`sid`、`ver`、`exp` 的标准 JWT，并在同事务/同步逻辑写入登录审计事件（失败登录亦记录审计，未知账号时 `actor_id` 为空）。
- **即时失效机制**：主动登出删除 `auth:session:{sid}`；修改密码或停用账号时，递增 `credential_version` / 变更状态并清除该账号在 Redis 中的活跃会话集合，后续请求即使持有未过期 JWT 也会在网关/服务校验时返回 `401`。
- **服务间内部鉴权**：网关验证 JWT 与 Redis 会话后，剥离客户端可能伪造的 `X-User-*` 头，注入内部网关签名头（`X-User-Id`、`X-Session-Id`、`X-Gateway-Signature`）；业务服务校验内部签名，并可按需查询 Redis 权限缓存或调用 `user-service` 内部接口（携带共享 `X-Internal-Token`）。

### 异步任务与 RocketMQ 执行

对应 `D-05`、`AC-01`、`AC-04`、`AC-05`、`AC-10`：
- 适用范围：`ingestion_batch`（数据导入/采集批次）、`skill_extraction_job`（批量技能抽取）、`forecast_run`（人才需求预测）、`analysis_report`（启用 AI 摘要时的异步报告编制）。
- **执行链路**：
  1. 受理接口鉴权并检验 Redis `Idempotency-Key` 后，在 `data_db` 插入 `QUEUED` 状态记录并向 RocketMQ 发送任务消息（含 `jobType`、`jobId`、`requestId`）：`ingestion_batch`、`skill_extraction_job`、`forecast_run` 返回 `202 JobView`；启用 AI 摘要的 `analysis_report` 返回 `202 ReportView`。
  2. Worker 消费消息时按条件抢占执行：前三类任务表使用 `UPDATE ... SET state_code = 'RUNNING', started_at = :claimedStartedAt WHERE id = ? AND (state_code = 'QUEUED' OR (state_code = 'RUNNING' AND started_at < NOW(6) - INTERVAL 15 MINUTE))`（抢占时由服务生成并记录本次 `claimedStartedAt`，同时兜底 15 分钟僵尸任务接管）；`analysis_report`（`TABLE-28` 无 `started_at` 列）通过 `WHERE id = ? AND state_code = 'QUEUED'` 抢占。外部模型调用与流式分批解析（每批 500 行）在长事务外完成，前三类任务每批独立更新进度计数（`processed_count / total_count`）。
  3. 终态提交防越权覆盖：前三类任务带 `WHERE id = ? AND state_code = 'RUNNING' AND started_at = :claimedStartedAt` 更新结果与 `SUCCEEDED`/`FAILED` 及 `finished_at`（`analysis_report` 带 `WHERE id = ? AND state_code = 'RUNNING'` 更新 `report_content` 与终态）；业务数据不足等不可重试错误直接标记 `FAILED` 与 `failure_code / failure_reason`；遇到瞬时依赖故障时，在 `catch` 块中先将 `state_code` 退回 `QUEUED` 再抛出异常交由 RocketMQ 重试，确保重投消息可正常再次抢占；超过最大重试次数进入死信或终态置 `FAILED` 并记录原因。
  4. 文件导入若中途失败，支持用户重新发起或重投任务；依赖 `source_record` 的 `(source_id, source_identity, content_hash)` 非空唯一约束防止重复入库。

### 跨服务审计与请求幂等

- **跨服务审计（D-07）**：`data-service` 和 `curriculum-service` 在业务操作提交后，向 RocketMQ 审计 Topic 发送携带全局唯一 `eventId`（UUID）、`sourceService`、`actorId`、`eventType`、`targetRef`、`resultCode`、`occurredAt`、`detail` 的审计消息（重要业务操作如归并、审批若 MQ 发送失败则同步回退调用 `POST /internal/v1/audit-events`）。`user-service` 写入 `user_db.audit_event`，依靠 `(source_service, source_event_id)` 唯一索引自动去重。
- **请求幂等（D-08）**：受理与提交类写接口要求请求头携带 `Idempotency-Key`（UUID）。服务在 Redis 使用 `SET key value NX EX 600` 校验（键含接口与当前 `userId`），并比对请求摘要：同键同输入命中缓存直接返回原响应，同键不同输入返回 `409`，锁未释放的并发请求返回 `409`。`course_update_submission` 额外保留 `uk_submission_previous` 数据库唯一约束，杜绝同一退回建议被并发重提两次。

### 事务边界与并发

| 核心操作 | 原子范围与并发保护 |
|---|---|
| 批次受理、批量抽取、预测任务 | `data_db` 插入 `QUEUED` 记录后发送 RocketMQ；Worker 通过 `state_code = 'QUEUED'`（及 `RUNNING` 超时 15 分钟接管）条件更新防重复执行，瞬时故障退回 `QUEUED` 供 MQ 重试；Redis `Idempotency-Key` 防并发重复受理。 |
| 人工跨来源归并 | `data_db` 单事务保存 `posting_merge_review`、更新 `posting_source`、标记被归并发布及 `merged_into_id`；前置校验双方当前均为有效状态，并发冲突返回 `409`。 |
| 标签提取与校正 | AI 调用在事务外；入库时检查发布未被归并及 `posting_skill` 唯一约束；人工校正优先，冲突返回 `409`。 |
| 课程提交、审批与版本生效 | 提交时 `uk_submission_previous` 防重提冲突；审批单记录主键 `submission_id` 兜底唯一终态，状态已变返回 `409`；课程版本生效校验 `current_revision_id` 乐观匹配，并发修改返回 `409`。 |
| 角色授权、双人复核与审计 | `账号停用`、`角色分配变更`、`角色权限策略变更` 入口强制生成 `critical_operation`（返回 `202`），禁止发起人自审，达到 `requiredReviewers`（默认 1）复核通过后，与 `user_db.audit_event` 在**同一个 `user_db` 本地 InnoDB 事务**内原子提交并淘汰 Redis 会话/权限缓存（无跨服务审计丢失窗口）。 |

---

## 3. 前后端边界与 API 契约

### 页面与数据职责

| 页面路由骨架 | 页面职责 | Store、Composable 与 Service |
|---|---|---|
| `/login` | 本系统账号登录及错误反馈。 | Auth Store 保存令牌、身份与权限视图，Auth Service 调用登录/登出接口。 |
| `/dashboard` | **长三角产业与人才需求可视化大屏/总览看板**（ECharts 区域地图、岗位与技能热度排行、需求趋势、学历/薪资结构）。 | Dashboard Service 请求 `/api/v1/dashboard/overview`（支持省市与时间范围切换）。 |
| `/data/sources`、`/data/quality` | 数据源登记、采集/导入任务配置与启停、批量导入进度、手工补录、质量分值、台账溯源与归并复核。 | Data Service 封装 API，轮询 `JobView` 进度与失败原因。 |
| `/analysis/postings`、`/analysis/skills`、`/analysis/forecasts` | 多维招聘明细、统计趋势、单条与批量技能抽取、标签库维护、需求预测任务、排行/预警与 MAE 评估。 | URL 同步筛选条件，ECharts 渲染服务端返回的趋势与关联图表。 |
| `/teaching/programs`、`/teaching/courses`、`/teaching/projects` | 专业调整建议与年度 ≥4 核对、课程体系与知识技能点、资料授权下载、教师提交与负责人审批、实践项目 5 环节覆盖与下载。 | Teaching Service 维护教学契约与文件下载流处理。 |
| `/reports`、`/settings/users`、`/settings/params`、`/settings/models`、`/settings/audit` | 同步/异步分析报告编制与 Word/PDF/Excel 导出；用户/角色与三员权限、关键操作双人复核、系统参数配置、AI 模型与密钥配置（登记/编辑模型能力配置、API Key AES-256-GCM 密文保存与脱敏展示、启停状态切换；供系统管理员与数据分析员使用）、审计查询导出。 | Report / Access / SystemConfig / ModelConfig Service 各自封装请求与错误处理。 |

### 核心 RESTful API 路由骨架

公共入口前缀为 `/api/v1`，异常响应统一返回 `ErrorView`（`errorCode`、`message`、`requestId`、`details`）。

| 接口路径 (URL) | Method | 功能描述 | 核心 Request / Response | 异常状态码 | 需求 |
|---|---|---|---|---|---|
| `/api/v1/auth/login` | `POST` | 本系统账号登录 | `LoginRequest` → `200 SessionView` | 400、401、503 | REQ-11 |
| `/api/v1/auth/logout` | `POST` | 登出并撤销 Redis 会话 | 认证上下文 → `204` | 401 | REQ-11 |
| `/api/v1/auth/me` | `GET` | 查询当前身份与权限 | 认证上下文 → `200 SessionView` | 401 | REQ-11 |
| `/api/v1/users` | `GET / POST` | 查询或创建校内账号 | `UserQuery` / `CreateUserRequest` → `PageView<UserView>` / `201 UserView` | 400、401、403、409 | REQ-11 |
| `/api/v1/users/{userId}` | `GET / PUT` | 查询或发起用户状态变更（账号停用命中关键操作，返回 `202` 进入复核） | `userId` → `200 UserView` / `202 CriticalOperationView` | 401、403、404、409 | REQ-11 |
| `/api/v1/users/{userId}/roles` | `PUT` | 发起用户角色授权变更（校验三员互斥，返回 `202` 经双人复核生效） | `RoleAssignmentRequest` → `202 CriticalOperationView` | 400、401、403、404、409 | REQ-11 |
| `/api/v1/roles`、`/api/v1/roles/{roleId}/access-policy` | `GET / PUT` | 查询角色或发起功能与数据范围变更（`PUT` 返回 `202` 经双人复核生效） | `RoleAccessRequest` → `200 RoleAccessView` / `202 CriticalOperationView` | 400、401、403、404、409 | REQ-11 |
| `/api/v1/system-configs`、`/api/v1/system-configs/{configKey}` | `GET / PUT` | 查询或更新系统参数（复核阈值、质量权重、预警阈值等） | `SystemConfigRequest` → `200 SystemConfigView` | 400、401、403、404 | REQ-11 |
| `/api/v1/audit-events` | `GET` | 按授权范围分页查询审计事件 | `AuditQuery` → `200 PageView<AuditEventView>` | 400、401、403 | REQ-11 |
| `/api/v1/audit-events/export` | `GET` | 导出审计报表 | `AuditQuery, format` → `200 文件` | 400、401、403 | REQ-11 |
| `/api/v1/critical-operations`、`/api/v1/critical-operations/{operationId}` | `GET / POST` | 发起或查询关键操作及复核状态 | `CriticalOperationView` | 400、401、403、404 | REQ-11 |
| `/api/v1/critical-operations/{operationId}/reviews` | `POST` | 提交关键操作复核（禁止自审，达阈值触发执行） | `CriticalReviewRequest` → `201 CriticalOperationView` | 400、401、403、404、409 | REQ-11 |
| `/api/v1/regions` | `GET / POST` | 查询或配置长三角省市行政区域字典 | `RegionRequest` → `RegionView` | 400、401、403、409 | REQ-01、REQ-03 |
| `/api/v1/enterprises`、`/api/v1/standard-jobs` | `GET` | 查询已治理企业库与标准岗位库 | `PageQuery` → `200 PageView` | 401、403 | REQ-01、REQ-03 |
| `/api/v1/data-sources` | `GET / POST` | 查询或登记合法数据来源与合规依据 | `DataSourceRequest` → `DataSourceView` | 400、401、403、409 | REQ-01、REQ-02 |
| `/api/v1/ingestion-tasks` | `GET / POST` | 查询或创建采集/导入/定时/增量任务 | `IngestionTaskRequest` → `IngestionTaskView` | 400、401、403、422 | REQ-01 |
| `/api/v1/ingestion-tasks/{taskId}` | `PUT` | 更新任务配置、启用/停用定时调度 | `IngestionTaskRequest` → `200 IngestionTaskView` | 400、401、403、404 | REQ-01 |
| `/api/v1/ingestion-tasks/{taskId}/batches` | `POST` | 受理采集、接口接入、模板导入或单条补录批次（RocketMQ） | `IngestionStartRequest` / `multipart` → `202 JobView` | 400、401、403、404、409、413、422 | REQ-01、REQ-02 |
| `/api/v1/ingestion-batches/{batchId}` | `GET` | 查询批次状态、进度与处理结果 | `batchId` → `200 JobView` | 401、403、404 | REQ-01、REQ-02 |
| `/api/v1/quality-events` | `GET / POST` | 查询质量台账/评分/来源或记录人工处理事件 | `QualityEventQuery / Request` → `QualityEventView` | 400、401、403、404、409、422 | REQ-02 |
| `/api/v1/posting-merge-reviews` | `POST` | 记录数据分析员的跨来源归并复核 | `PostingMergeReviewRequest` → `201 PostingMergeReviewView` | 400、401、403、404、409、422 | REQ-02、REQ-11 |
| `/api/v1/dashboard/overview` | `GET` | 获取可视化大屏聚合统计（省市分布、排行、趋势、结构） | `DashboardQuery` → `200 DashboardOverviewView` | 400、401、403、422 | REQ-03 |
| `/api/v1/postings` | `GET` | 多维组合查询招聘明细（含结构化薪资/学历/经验） | `PostingQuery` → `200 PageView<PostingView>` | 400、401、403、422 | REQ-03 |
| `/api/v1/posting-analytics` | `GET` | 招聘统计汇总与趋势分析 | `PostingAnalyticsQuery` → `200 PostingAnalyticsView` | 400、401、403、422 | REQ-03 |
| `/api/v1/postings/{postingId}/sources` | `GET` | 查证发布对应的原始来源记录与出处 | `postingId` → `200 PostingEvidenceView` | 401、403、404 | REQ-02 |
| `/api/v1/skill-tags`、`/api/v1/skill-tags/{skillId}` | `GET / POST / PUT` | 查询、新增或维护标准技能标签库 | `SkillTagRequest` → `SkillTagView` | 400、401、403、409 | REQ-04 |
| `/api/v1/model-config-versions`、`/api/v1/model-config-versions/{id}` | `GET / POST / PUT` | 查询、登记或更新获授权的模型配置版本与加密密钥 | `ModelConfigVersionRequest` / `ModelConfigVersionUpdateRequest`（支持只写 `apiKey` / `clearApiKey`；`configRef` 按白名单校验；已有密钥且跨源变更接口地址时禁止留空沿用旧密钥，须填写新 `apiKey` 或传 `clearApiKey=true`，否则返回 `422`） → `ModelConfigVersionView`（仅投影安全字段 `endpoint`、`model`、`readTimeoutMs`、`builtinRef`、`hasApiKey`、`apiKeyMasked`，不回传原始 `configRef`、明文或密文） | 400、401、403、404、409、422 | REQ-04、REQ-05 |
| `/api/v1/postings/{postingId}/skill-extractions` | `POST` | 单条岗位发布技能抽取（T-01/T-02） | `SkillExtractionRequest` → `201 PostingSkillsView` | 400、401、403、404、409、422、502、503、504 | REQ-04 |
| `/api/v1/skill-extraction-jobs`、`/api/v1/skill-extraction-jobs/{jobId}` | `POST / GET` | 受理或查询批量异步岗位技能抽取任务（RocketMQ） | `BatchSkillExtractionRequest` → `202 / 200 JobView` | 400、401、403、409、422 | REQ-04 |
| `/api/v1/postings/{postingId}/skills/{skillId}` | `PUT` | 人工采纳推荐或校正发布技能关联 | `SkillCorrectionRequest` → `200 PostingSkillsView` | 400、401、403、404、409、422 | REQ-04 |
| `/api/v1/skill-analytics` | `GET` | 技能热度、趋势与共现关联分析 | `SkillAnalyticsQuery` → `200 SkillAnalyticsView` | 400、401、403、422 | REQ-03、REQ-04 |
| `/api/v1/forecast-runs` | `POST` | 受理人才需求预测任务（RocketMQ） | `ForecastRunRequest` → `202 JobView` | 400、401、403、409、422 | REQ-05 |
| `/api/v1/forecast-runs/{runId}` | `GET` | 查询预测任务状态与依据 | `runId` → `200 JobView` | 401、403、404 | REQ-05 |
| `/api/v1/forecast-runs/{runId}/results` | `GET` | 查询预测趋势、排行与预警 | `runId, range, cursor` → `200 ForecastResultsView` | 400、401、403、404、409 | REQ-05 |
| `/api/v1/forecast-runs/{runId}/evaluations` | `POST` | 登记留出法 MAE 等预测评估 | `ForecastEvaluationRequest` → `201 ForecastEvaluationView` | 400、401、403、404、409、422 | REQ-05 |
| `/api/v1/reports` | `GET / POST` | 查询或编制分析/年度报告（常规同步 `201 ReportView`；AI 摘要异步 `202 ReportView`） | `ReportRequest` → `201 / 202 ReportView` | 400、401、403、404、422 | REQ-10 |
| `/api/v1/reports/{reportId}` | `GET` | 轮询报告生成状态（`QUEUED/RUNNING/SUCCEEDED/FAILED`）、正文、依据与失败原因 | `reportId` → `200 ReportView` | 401、403、404 | REQ-10 |
| `/api/v1/reports/{reportId}/export` | `GET` | 导出 Word（`.docx`）、PDF（`.pdf`）或 Excel（`.xlsx`）报告（仅 `stateCode = 'SUCCEEDED'` 可导出，否则 `409`） | `reportId, format` → `200 文件` | 400、401、403、404、409 | REQ-10 |
| `/api/v1/program-adjustments` | `GET / POST` | 查询或创建专业调整建议及配套项目 | `ProgramAdjustmentRequest` → `ProgramAdjustmentView` | 400、401、403、404、422 | REQ-06 |
| `/api/v1/program-adjustments/{adjustmentId}/review` | `PUT` | 专业负责人审阅或确认调整建议 | `ProgramAdjustmentReviewRequest` → `200 ProgramAdjustmentView` | 400、401、403、404、409 | REQ-06 |
| `/api/v1/curricula` | `GET / POST` | 查询或登记 AI 协同课程体系 | `CurriculumRegistrationRequest` → `CurriculumView` | 400、401、403、404、409、422 | REQ-07 |
| `/api/v1/courses/{courseId}` | `GET` | 查课程、生效内容、知识技能点与可下载资料 | `courseId` → `200 CourseView` | 401、403、404 | REQ-07 |
| `/api/v1/courses/{courseId}/revisions` | `POST` | 执行获授权的后续课程内容更新并生效 | `CourseRevisionRequest` → `201 CourseRevisionView` | 400、401、403、404、409、422 | REQ-07、REQ-08 |
| `/api/v1/courses/{courseId}/revisions/{revisionId}/resources/{resourceKey}/download` | `GET` | 按授权下载课程资料 | `courseId, revisionId, resourceKey` → `200 文件` | 401、403、404 | REQ-07、REQ-11 |
| `/api/v1/course-update-submissions` | `POST` | 教师提交课程更新建议或退回关联重提 | `CourseUpdateSubmissionRequest` → `201 CourseUpdateSubmissionView` | 400、401、403、404、409、422 | REQ-08 |
| `/api/v1/course-update-submissions/{submissionId}` | `GET` | 查询提交记录及审批结果 | `submissionId` → `200 CourseUpdateSubmissionView` | 401、403、404 | REQ-08 |
| `/api/v1/course-update-submissions/{submissionId}/review` | `PUT` | 专业负责人审批课程更新建议 | `CourseUpdateReviewRequest` → `200 CourseUpdateSubmissionView` | 400、401、403、404、409 | REQ-08、REQ-11 |
| `/api/v1/practice-projects` | `GET / POST` | 查询或登记项目案例与软件工程环节覆盖 | `PracticeProjectRequest` → `PracticeProjectView` | 400、401、403、404、409、422 | REQ-09 |
| `/api/v1/practice-projects/{projectId}/resources/{resourceId}/download` | `GET` | 按授权下载实践资源 | `projectId, resourceId` → `200 文件` | 401、403、404 | REQ-09、REQ-11 |

### 核心 DTO 与异常契约

- 跨边界业务 ID 统一用十进制字符串，避免前端 JavaScript 数值精度截断；日期用 ISO 日期（`YYYY-MM-DD`），事件时刻用带明确偏移量的 ISO 8601。后台保存的双人复核状态、作者、归属服务及来源证据以服务端记录为准。

| DTO 组 | 核心结构与契约说明 |
|---|---|
| `LoginRequest`、`SessionView`、`CreateUserRequest`、`UserView`、`RoleAssignmentRequest`、`RoleAccessRequest` | `LoginRequest` 含 `accountKey`、`password`。`SessionView` 含 `userId`、角色及权限摘要、`accessToken`、`expiresAt`（登录/登出/身份查询不回传密码摘要）。`RoleAssignmentRequest` 传 `roleIds`（校验三员互斥）；`RoleAccessRequest` 传 `permissionCodes` 与 `dataScopes`。 |
| `SystemConfigRequest`、`SystemConfigView`、`AuditQuery`、`AuditEventView`、`CriticalOperationView`、`CriticalReviewRequest` | `SystemConfigView` 含 `configKey`、`configValue`、`description`、`updatedBy`、`updatedAt`。`AuditQuery` 支持 `actorId`、`eventType`、时间区间与 `cursor`；`AuditEventView` 含事件类型、实际结果、发生时间、操作者与目标引用。`CriticalReviewRequest` 含 `decision`、`reason`，后端校验禁止自审并按 `requiredReviewers` 判定终态。 |
| `DataSourceRequest`、`IngestionTaskRequest`、`IngestionStartRequest`、`JobView`、`PageView` | 来源含渠道、原始出处、合法使用依据；任务含 `sourceId`、`method`、`scheduleRef`、`stateCode`。`JobView` 统一用于采集批次、批量技能抽取与预测任务，含 `jobId`、`status`（`QUEUED`/`RUNNING`/`SUCCEEDED`/`FAILED`）、`progress`（`totalCount`、`processedCount`、`failedCount`）、`acceptedAt`、`startedAt`、`finishedAt`、`failureCode`、`message`、`requestId`。`PageView` 含 `items`、`nextCursor`、`total`。 |
| `DashboardOverviewView`、`PostingQuery`、`PostingView`、`PostingEvidenceView`、`PostingAnalyticsQuery`、`PostingAnalyticsView` | `DashboardOverviewView` 返回长三角各省市岗位分布、热门岗位/技能 Top N、月度趋势、学历与薪资区间结构。`PostingQuery` 含 `provinceId`、`cityId`、`enterpriseId`、`standardJobId`、`skillId`、`dateFrom`、`dateTo`、`cursor`（省市同时传入校验归属）。`PostingView` 含 `postingId`、企业、标准岗位、原始岗位名、地点、发布时间，以及结构化 `salaryMin`、`salaryMax`（元/月）、`educationCode`、`experienceCode` 与原始文本。`PostingAnalyticsView` 返回去重汇总、分时段趋势与口径说明。 |
| `QualityEventQuery`、`QualityEventRequest`、`QualityEventView`、`PostingMergeReviewRequest`、`PostingMergeReviewView` | 质量台账按来源、批次或问题筛选，含 `sourceRecordId`、`postingId`、`precedingEventId`、`ruleCode`、`eventType`、实际 `score`（缺依据时为空）、`basis`、操作人、时间及原始出处。归并请求含 `candidatePostingId`、`targetPostingId`、`decision`、`evidenceRefs`，响应返回 `reviewId`、复核状态与最终目标。 |
| `SkillTagRequest`、`SkillTagView`、`ModelConfigVersionRequest`、`ModelConfigVersionUpdateRequest`、`ModelConfigVersionView`、`SkillExtractionRequest`、`BatchSkillExtractionRequest`、`SkillCorrectionRequest`、`PostingSkillsView`、`SkillAnalyticsQuery`、`SkillAnalyticsView` | `SkillTagView` 含 `skillId`、`skillCode`、`skillName`、`kindCode`、`stateCode`。`ModelConfigVersionRequest` 与 `ModelConfigVersionUpdateRequest` 可选传只写字段 `apiKey`（更新时支持 `clearApiKey`；仅同源编辑或未改 `configRef` 时留空保留原密钥，跨源变更地址且已有密钥时必须填写新 `apiKey` 或传 `clearApiKey=true`，否则返回 `422 API_KEY_RESET_REQUIRED`）；`configRef` 强制按白名单规范化校验（仅允许 `endpoint`、`model`、`readTimeoutMs` 或 `builtin://`），严禁 `apiKeyEnv`、未定义字段、URL 内嵌 `userInfo`/`query`/`fragment` 及明文密钥（均返回 `422`）。`ModelConfigVersionView` 不返回原始 `configRef`，仅投影安全字段 `endpoint`、`model`、`readTimeoutMs`、`builtinRef`、`hasApiKey` 与 `apiKeyMasked`。抽取接口支持单条 `SkillExtractionRequest`（返回 `PostingSkillsView` 含 `skills`、`extractedCount`、`mappingSuggestions`）及批量 `BatchSkillExtractionRequest`（返回 `202 JobView`）。校正含 `desiredState` 与原文 `evidence`。`SkillAnalyticsView` 返回技能热度、趋势与共现关联矩阵。 |
| `ForecastRunRequest`、`ForecastResultsView`、`ForecastEvaluationRequest`、`ForecastEvaluationView`、`ReportRequest`、`ReportView` | `ForecastRunRequest` 含 `modelConfigVersionId`、`inputScope`（含目标时段）。`ForecastResultsView` 返回维度、时段、`metricCode`、`metricValue`、排行及预警（`alertCode`、`alertBasis`）。评估请求与视图记录数据源、指标（如留出 MAE）与依据。`ReportRequest` 含 `reportKind`、`reportYear`、`scope`、`forecastRunId`、`enableAiSummary`；`ReportView` 含 `reportId`、`stateCode`（`QUEUED`/`RUNNING`/`SUCCEEDED`/`FAILED`）、`failureReason`（异步失败时可查）、`title`、`basis`、`reportContent`；导出支持 `Word`、`PDF`、`Excel`（仅 `SUCCEEDED` 态可导出，非终态或失败态返回 `409`）。 |
| `ProgramAdjustmentRequest`、`ProgramAdjustmentReviewRequest`、`ProgramAdjustmentView`、`CurriculumRegistrationRequest`、`CurriculumView`、`CourseView`、`CourseRevisionRequest`、`CourseRevisionView`、`CourseUpdateSubmissionRequest`、`CourseUpdateReviewRequest`、`CourseUpdateSubmissionView`、`PracticeProjectRequest`、`PracticeProjectView` | `ProgramAdjustmentView` 含 `programId`、`deliveryYear`、`suggestion`、配套 `projectIds` 与审阅状态。`CourseView` 含 `courseId`、当前生效版本、知识技能点与授权可下载资料 `resourceKey`。`CourseUpdateSubmissionRequest` 含 `courseId`、`proposalContent`、`previousSubmissionId`；审批响应独立于课程生效版本。`PracticeProjectView` 含 `programId`、案例内容、工程环节覆盖及资源下载元数据。 |

### 教学资料与实践项目依据

- **`SCN-01` 专业动态调整**：专业负责人通过招聘、技能和预测查询核验产业依据，再审阅并确认专业调整建议、核对配套项目清单；按默认口径核查年度已确认条目 ≥ 4 项（`AC-06`）。
- **`SCN-02` 课程内容更新**：按《建设目标》第（4）项交付 1 套 AI 协同课程体系及配套知识技能点并登记入库；教师按授权查看当前生效课程内容、知识技能点并下载资料（`AC-07`），结合产业分析提出更新建议并提交；专业负责人按权限审批，退回可关联原单重提，生效版本由后续获授权更新独立提交（`AC-08`）。
- **`SCN-03` 实践项目建设**：`curriculum-service` 通过 `data-service` 核查案例所引用的岗位技能分析和预测结果；按默认 5 个标准软件工程环节（需求分析、系统设计、编码实现、测试验证、部署运维）核对覆盖情况与教师授权下载（`AC-09`）。

### 异常契约与联动验证

业务失败统一返回结构化 `ErrorView`（`errorCode`、`message`、`requestId` 及适用的字段级 `details`）：`400` 参数/格式错误、`401` 身份失效、`403` 越权、`404` 不存在或不可访问、`409` 状态/并发/幂等冲突、`422` 业务数据条件不满足（如预测周期 `< 3` 期、职位描述为空）、`413` 上传超限、`502/503/504` 外部依赖异常、`500` 未预期系统故障。

| 约束目标 | 约束内容 | 验证方式 |
|---|---|---|
| 环境与配置 | 前端 API Client `baseURL` 与网关 `/api/v1` 前缀及 Vite 代理一致。 | 本地容器与校内环境启动检查及首批 API 冒烟。 |
| 类型契约 | `frontend/src/api/types/` 与后端 Java DTO 字段、空值、枚举、十进制 ID 一致。 | 核对后端序列化与前端 `tsc --noEmit` 类型检查。 |
| 异常拦截 | 前端统一拦截器解析 `ErrorView`，清除加载态并触发相应提示或登录跳转。 | 注入 401、403、409、422、503 与超时场景验证组件状态。 |
| 契约同步 | 路由、DTO 或状态码变更时同步更新后端、前端 Service 与测试。 | 评审与 CI 同步校验契约测试与前端构建结果。 |

---

## 4. 非功能性设计

- **显式失败**：数据不足、归并冲突、越权、审批状态冲突返回结构化 `ErrorView`（400/401/403/404/409/422）；数据库、Redis、RocketMQ、模型 API 异常分别映射为 502/503/504/500 并记录真实上下文，禁止静默吞错。
- **外部配置与密钥保护**：各服务通过 `application.yml` + Nacos + 环境变量配置 MySQL、Redis、RocketMQ、模型加密主密钥及本地存储路径 `app.storage.local-root`。模型 API Key 可在前端配置并通过 **AES-256-GCM 密文**持久化于 `ai_db.model_config_version.api_key_ciphertext`，加密主密钥由外部环境变量 `APP_LLM_KEY_ENCRYPTION_SECRET` 注入（与数据库严格分离；本地 `application.yml` 仅提供 dev 默认值，生产环境必须通过环境变量/Nacos 覆盖）。`ai-service` 严禁通过模型配置表单或 `config_ref`（已移除 `apiKeyEnv`）读取任意服务端环境变量，服务端兜底密钥 `APP_LLM_API_KEY` 仅绑定同源 `APP_LLM_BASE_URL` 使用，绝不向其他外部模型地址发送。编辑已有密钥的模型配置时，仅同源地址更新允许留空沿用原密文密钥，跨源变更协议/主机/端口时强制要求显式轮换新密钥或清空原密钥，防止旧密钥外发至新地址。敏感密钥明文、密文与原始配置字符串均严禁写入代码库、`config_ref`、日志与接口返回。
- **可观测性**：网关统一生成或接续 `X-Request-Id`，日志附带服务名、请求 ID 与关键业务 ID；Spring Boot Actuator `/actuator/health` 暴露服务与依赖健康状态。
- **定时备份与恢复演练**：运维目录 `ops/backup/` 提供 4 个逻辑库 `mysqldump` 定时备份脚本与本地文件存储目录（`app.storage.local-root`）打包脚本，记录备份时间、覆盖范围、存放位置与校验和；上线前在测试/隔离环境执行恢复演练，核对 4 库及跨库业务引用，并验证登录、招聘来源追溯、课程及实践资源下载等核心路径可用。

---

## 5. 测试驱动与验收契约

### 分层测试

| 层级 | 目标 | 工具与策略 |
|---|---|---|
| 领域单元测试 | 校验状态流转、质量扣分、预测基线/MAE/预警阈值、三员互斥与自审禁止等规则。 | JUnit 5 参数化表格驱动测试。 |
| 应用层测试 | 校验权限先行、Redis 会话/幂等交互、RocketMQ 消息派发与失败语义。 | JUnit 5 + Mockito。 |
| API 与数据集成 | 校验真实 MySQL 8.0 Flyway 建表、约束防重、HTTP 状态码与 `ErrorView`。 | Spring Boot Test + Testcontainers / 本机容器实例。 |
| 前端组件与 E2E | 校验登录守卫、筛选联动、大屏图表渲染、异步进度轮询、审批与下载反馈。 | Vitest + Vue Test Utils + Playwright/网关冒烟。 |

### 表格驱动测试设计示例

| 核心规则 | 输入与前态 | 操作 | 期望行为 |
|---|---|---|---|
| 首期地域与行业（`AC-01`、`AC-03`） | 含长三角范围内、超范围、行业不明及跨范围多地点记录 | 接入后按相同授权与组合条件查询 | 仅范围内记录及地点进入主题统计，超范围或不明记录留存质量台账；传入超范围地区条件报 422。 |
| 异步批次与防重（`AC-01`） | CnOpenData 样本或接口输入，带 `Idempotency-Key` | 发起导入、同键重放与失败后整批重跑 | 受理返回 202 并经 RocketMQ 执行；同键同输入命中 Redis 防重返回原任务，整批重跑靠 `source_record` 唯一键不重复入库。 |
| 质量评分与缺依据（`AC-02`） | 分别准备字段齐全样本与缺少评分依据样本 | 执行质量检查并查询台账 | 齐全样本按默认扣分规则算出可复算分值；缺依据样本 `score` 为 `NULL` 且 `basis` 说明原因，可追溯原记录。 |
| 跨来源归并冲突（`AC-02`、`AC-11`） | 两条来源记录；或已被另一事务归并 | 提交归并复核 | 正常归并生成审核记录并保留历史追溯；目标已变返回 409；无权或缺证据返回 403/422。 |
| 看板与大屏一致（`AC-03`） | 存在多地点、多技能及解析后薪资的发布 | 查询 `/postings`、`/posting-analytics`、`/dashboard/overview` | 同一筛选条件下明细、汇总、大屏省市分布与趋势口径一致，同一发布不重复计数。 |
| 批量技能抽取与标签（`AC-04`） | 多条带职位描述的发布，或空白描述 | 发起单条抽取与批量抽取任务 | 有效发布生成带原文引文的正式标签及映射建议；空白描述报 422；批量任务更新进度至终态。 |
| 预测基线、预警与不足（`AC-05`） | 智联 2024 长三角 5 个有效观测月（`2024-05-09`～`2024-09-28`，含 6～8 月 3 个完整自然月）vs `< 3` 个观测月测试夹具 | 运行 `LINEAR_TREND`/`MOVING_AVG_3` 预测与留出 MAE 评估 | 周期充足时输出趋势、排行、相对上个有效观测月实测值 ±20% 预警及 MAE（`input_scope` 保留首尾日期边界）；`< 3` 期测试夹具显式返回 422 数据不足。 |
| 课程提交、审批与版本生效（`AC-07`、`AC-08`） | 待审批提交、已退回提交、不同课程记录 | 重放提交、跨课程重提、重复审批、发布版本 | Redis `Idempotency-Key` 拦截重复提交；仅同课程退回单可关联重提；重复审批返回 409；版本生效独立可控。 |
| 登录撤销与双人复核（`AC-11`） | 启用账号改密/停用；关键操作发起人与同人/另一有权人 | 持旧 JWT 访问受保护接口；提交复核 | 改密/停用清除 Redis 会话后旧 JWT 返回 401；同人自审返回 403/409；另一独立有权人确认通过（默认 `requiredReviewers=1`）后生效，审计员只读导出。 |

**课程体系交付核对**　M4 按原文 2.1.1.2《建设目标》第（4）项核对项目交付的 1 套 AI 协同课程体系及配套知识技能点；`AC-07` 核查平台课程资源展示、知识技能点一致性及教师授权下载与越权阻断。

### 追踪关系

每项设计均映射到 `spec.md` 的 `SCN` / `REQ` / `AC`，`tasks.md` 中的每条任务均需以对应 `AC` 编写先行的失败测试，再进行最小实现与验证。范围边界关联 `AC-01`、`AC-03`；`SCN-01` 关联 `AC-03`～`AC-06`；`SCN-02` 关联 `AC-07`、`AC-08`；`SCN-03` 关联 `AC-04`、`AC-05`、`AC-09`；报告与权限审计贯穿 `AC-10`、`AC-11`。

### 验收场景映射

| 验收标准 | 核查主题 | 验证重点 | 里程碑 |
|---|---|---|---|
| `AC-01` | 数据采集、导入与来源追溯 | 智联 2024（13,464 行流式导入 + HTML 清洗）与 CnOpenData 样本、接口/定时/增量/补录、长三角过滤与来源追溯。 | M1 |
| `AC-02` | 清洗、质量评分与归并 | 缺失/重复/异常检测（如 408 条缺薪资、按四列判出的 77 条疑似重复）、规则扣分与缺依据留空、归并防冲突（409）与溯源。 | M2 |
| `AC-03` | 组合查询与可视化大屏 | 省市/企业/岗位/技能/时间条件组合查询、统计汇总、`/dashboard` 区域地图与图表一致。 | M2 |
| `AC-04` | 岗位技能抽取与标签维护 | 单条与 RocketMQ 批量异步抽取（T-01/T-02）、词典维护、热度/趋势/关联分析。 | M2 |
| `AC-05` | 人才需求预测与评估 | `LINEAR_TREND`/`MOVING_AVG_3` 经 RocketMQ 运行（在长三角 `2024-05-09`～`2024-09-28` 共 5 个有效观测月验证，首尾日期如实记录）、相对上期 ±20% 预警、留出法 MAE 评估及 `< 3` 期报 422。 | M3 |
| `AC-06` | 年度专业调整 | 专业负责人审阅确认调整建议及配套项目，按默认口径核查年度 ≥ 4 项。 | M4 |
| `AC-07` | 课程体系查看与授权下载 | 1 套 AI 协同课程体系与知识技能点展示，教师授权下载与越权阻断。 | M4 |
| `AC-08` | 课程更新提交与审批 | 教师提交（Redis 防重）、退回重提唯一约束、负责人审批（409 冲突控制）与独立版本生效。 | M4 |
| `AC-09` | 实践项目与 5 环节覆盖 | 5 个标准软件工程环节覆盖核查、依据回查与教师授权下载。 | M4 |
| `AC-10` | 分析与年度报告导出 | 常规同步与 AI 摘要异步（T-05）报告生成，Word/PDF/Excel 导出可读且依据一致。 | M3 |
| `AC-11` | 权限、审计与双人复核 | 登录/登出及 Redis 即时撤销、三员互斥、关键操作 1 发起 + 1 独立复核（禁自审）、RocketMQ 审计去重与导出。 | M1、M2、M4 |

---

## 6. 实施路径与只读自检

### 端到端里程碑

| 里程碑 | 纵向交付闭环 | 验收覆盖 |
|---|---|---|
| M0 骨架与环境基线 | 完成 Maven 5 模块 + 4 库 Flyway 初始化 + Vue 3/Element Plus/ECharts 骨架 + 网关连通冒烟。 | 工程可编译、可启动 |
| M1 登录认证与数据接入 | 完成账号/Redis 会话/审计/系统参数 + 长三角字典/来源/任务/CnOpenData 导入与补录。 | `AC-01`、基础 `AC-11` |
| M2 质量治理、技能分析与大屏 | 完成质量台账与归并 + 模型配置与批量技能抽取（T-01/T-02）+ 多维看板与 `/dashboard` 大屏。 | `AC-02`、`AC-03`、`AC-04` |
| M3 预测评估与报告导出 | 完成基线预测（T-04）/MAE 评估/±20% 预警 + 同步/异步报告（T-05）与 Word/PDF/Excel 导出。 | `AC-05`、`AC-10` |
| M4 教学三大场景与双人复核 | 完成专业调整（≥4 项）、课程体系/审批、5 环节实践项目与关键操作双人复核全流程。 | `AC-06`～`AC-09`、完整 `AC-11` |

### 实施前只读自检与可配置参数表

进入编码前仅需执行一次只读环境核对（不阻塞任务拆解）：
1. **本机工具链**：核对 JDK 17、Maven、Node.js（LTS）版本。
2. **容器中间件**：核对 Docker 中 MySQL 8.0、Redis、Nacos、RocketMQ 端口与账号连通性。
3. **预设系统参数与默认枚举码值（Flyway `V1__init.sql` 预置，支持后台调整）**：
   - **系统参数（`user_db.system_config`）**：
     - `security.dual_review.required_reviewers = 1`（1 发起 + 1 独立复核）
     - `security.dual_review.critical_operations = ["ACCOUNT_DISABLE","ROLE_ASSIGNMENT","ACCESS_POLICY_UPDATE"]`
     - `quality.score.deduction_rules = {"base":100,"missing_required":20,"missing_salary":10,"duplicate_record":30,"format_anomaly":15,"min":0}`
     - `forecast.min_periods = 3`（训练输入最少有效观测月数）、`forecast.default_model = "LINEAR_TREND"`、`forecast.alert.mom_change_threshold = 0.20`
     - `program_adjustment.annual_min_items = 4`
   - **默认枚举常量**：
     - `role_code`：`SYSTEM_ADMIN`、`SECURITY_ADMIN`、`AUDITOR`、`PROGRAM_DIRECTOR`、`TEACHER`、`DATA_ANALYST`
     - `skill_tag.kind_code`：`PROFESSIONAL_SKILL`（专业技能）、`DEV_TOOL`（开发工具）、`ENGINEERING_CAPABILITY`（工程能力）
     - `engineering_stage.stage_code`：`REQUIREMENTS`（需求分析）、`DESIGN`（系统设计）、`IMPLEMENTATION`（编码实现）、`TESTING`（测试验证）、`DEPLOYMENT_OPS`（部署运维）
     - `education_code`：`UNLIMITED`、`BELOW_HIGH_SCHOOL`、`HIGH_SCHOOL`、`VOCATIONAL`、`JUNIOR_COLLEGE`、`BACHELOR`、`MASTER`、`DOCTOR`、`EMBA`
     - `experience_code`：`UNLIMITED`、`NO_EXP`、`LT_1_YEAR`、`1_3_YEARS`、`3_5_YEARS`、`5_10_YEARS`、`GT_10_YEARS`
