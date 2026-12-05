# Web 实施任务清单

> 项目　南京工业职业技术大学产业数据库与人才需求预测系统  
> 模板　Web 任务清单 Prompt 3.2（SDD 垂直切片执行版）  
> 状态　就绪，可按里程碑执行  
> 修订日期　2026-12-01

## 前置预检报告

| 检查项 | 结果 | 依据 |
|---|---|---|
| 规格与方案一致性 | 通过。三个首期场景（`SCN-01`～`SCN-03`）、`REQ-01`～`REQ-11` 与 `AC-01`～`AC-11` 完全对齐；质量扣分、月度基线预测与 ±20% 预警、年度 ≥4 项、5 环节清单及默认 `1 发起 + 1 独立复核（禁自审）` 均已冻结为可配置默认值。 | [spec.md](./spec.md) · [plan.md](./plan.md) |
| 技术栈与中间件 | 后端：Java 17、Spring Boot 3.5.x、Spring Cloud 2025.0.x、Spring Cloud Alibaba 2025.0.x、Maven、MyBatis、Flyway；前端：Vue 3、TypeScript、Vite、Vue Router、Pinia、Element Plus、ECharts；中间件：MySQL 8.0（4 逻辑库）、Nacos、RocketMQ、Redis。 | [技术版本与适配约束](./plan.md#技术版本与适配约束) |
| 数据库与提示词对齐 | `db-design.md` 已精简至 44 张核心表（新增 `system_config`、`skill_extraction_job`，保留 `TABLE-01`～`TABLE-42` 编号稳定），`ai-prompts.md` 已同步单条/批量抽取、RocketMQ 审计与异步报告规则。 | [db-design.md](./db-design.md) · [ai-prompts.md](./ai-prompts.md) |
| 工程目录与边界 | 工程根为 `E:/2`，后端位于 `backend/`（5 个独立部署模块），前端位于 `frontend/`，规范包名为 `io.github.chipsking.talentforecast`。 | [工程根目录与模块布局](./plan.md#工程根目录与模块布局) |
| 治理与测试原则 | 严格遵守 `constitution.md` 与 `AGENTS.md`：所有代码任务必须执行 **先写直接引用 `AC-xx` 的失败测试 → 最小实现 → 运行验证**，不得沉默吞错，不得夹带未要求功能。 | [constitution.md](./constitution.md) · [AGENTS.md](./AGENTS.md) |

---

## 执行任务清单

> 约定：每个任务均需完成“先写失败测试（含 `AC-xx` 命名与断言）→ 最小实现 → 运行测试验证通过”；前端接口联调统一经 `gateway-service` 访问 `/api/v1/**`。

### Milestone M0：环境自检与多模块工程骨架

- [x] **T-M0-01** | M0 | `S` | `[infra]` **本机工具链与容器中间件只读自检**
  - **路径**：`ops/deploy/README.md`、`ops/deploy/check-env.ps1`
  - **依据**：[plan.md §6](./plan.md#实施路径与只读自检)
  - **依赖**：无
  - **内容**：核对 JDK 17、Maven、Node.js 版本及本机容器 MySQL 8.0（4 库初始化权限）、Redis、Nacos、RocketMQ 端口连通性，沉淀只读自检脚本与本地启动说明；验证脚本可重复只读执行并输出 PASS/FAIL。

- [x] **T-M0-02** | M0 | `M` | `[backend/gateway]` `[backend/user]` `[backend/ai]` `[backend/data]` `[backend/curriculum]` **初始化 Maven 聚合工程与 5 服务骨架**
  - **路径**：`backend/pom.xml`、`backend/*/pom.xml`、`backend/*/src/main/java/io/github/chipsking/talentforecast/*`、`backend/*/src/main/resources/application.yml`
  - **依据**：`D-01`、`D-02`、`D-06`（[plan.md §1](./plan.md#工程根目录与模块布局)）
  - **依赖**：`T-M0-01`
  - **内容**：搭建父 POM BOM、5 个可独立启动的 Spring Boot 模块及公共 `ErrorView` / `PageView` / `JobView` 契约；配置 Nacos 注册、Actuator `/actuator/health` 与统一 `X-Request-Id` 透传；先写上下文启动与健康检查/网关路由转发失败测试，实现后全部编译与测试通过。

- [x] **T-M0-03** | M0 | `M` | `[infra]` `[backend/user]` `[backend/ai]` `[backend/data]` `[backend/curriculum]` **编写 4 逻辑库 Flyway `V1__init.sql` 与基础种子数据**
  - **路径**：`backend/user-service/src/main/resources/db/migration/V1__init.sql`、`backend/ai-service/src/main/resources/db/migration/V1__init.sql`、`backend/data-service/src/main/resources/db/migration/V1__init.sql`、`backend/curriculum-service/src/main/resources/db/migration/V1__init.sql`
  - **依据**：[db-design.md](./db-design.md)
  - **依赖**：`T-M0-02`
  - **内容**：按 `TABLE-01`～`TABLE-44` 编写绿地建表 DDL 与外键/唯一索引，并预置长三角省市（苏浙沪皖）、5 个标准软件工程环节、三员与业务角色及 `system_config` 默认参数；先写 Flyway 迁移与外键约束集成测试，验证 4 库自动建表与约束生效。

- [x] **T-M0-04** | M0 | `M` | `[frontend]` **初始化 Vue 3 + TypeScript + Element Plus + ECharts 前端骨架**
  - **路径**：`frontend/package.json`、`frontend/vite.config.ts`、`frontend/src/api/client.ts`、`frontend/src/api/types/common.ts`、`frontend/src/router/index.ts`、`frontend/tests/unit/client.spec.ts`
  - **依据**：[plan.md §1](./plan.md#技术版本与适配约束)、[plan.md §3](./plan.md#异常契约与联动验证)
  - **依赖**：`T-M0-02`
  - **内容**：初始化 Vite + Vue 3 + TS + Pinia + Vue Router + Element Plus + ECharts；配置 `/api/v1` 代理、统一 `ErrorView` 拦截器与基础布局壳；先写客户端错误拦截与路由守卫 Vitest 失败测试，实现后 `vitest` 与 `tsc --noEmit` 通过。

---

### Milestone M1：账号认证、三员与系统参数 + 数据采集与来源追溯闭环

- [x] **T-M1-01** | M1 | `M` | `[backend/user]` **实现账号登录/登出、BCrypt + JWT + Redis 会话与登录审计**
  - **路径**：`backend/user-service/src/main/java/io/github/chipsking/talentforecast/user/`、`backend/user-service/src/test/java/io/github/chipsking/talentforecast/user/`
  - **依据**：`REQ-11`、`AC-11`、`D-04`
  - **依赖**：`T-M0-03`
  - **内容**：实现 `/api/v1/auth/login`、`logout`、`me`；支持 BCrypt 校验、JWT 签发、Redis 会话写入与登出/改密/停用即时踢出，成功与失败登录均记入 `audit_event`；先写 `AC-11` 参数化单测与集成测试（正确/错误密码、登出/改密后旧令牌 401、审计记录完整），实现后通过。

- [x] **T-M1-02** | M1 | `S` | `[backend/gateway]` **实现网关 JWT 校验、Redis 会话核验与内部签名头透传**
  - **路径**：`backend/gateway-service/src/main/java/io/github/chipsking/talentforecast/gateway/`、`backend/gateway-service/src/test/java/io/github/chipsking/talentforecast/gateway/`
  - **依据**：`REQ-11`、`AC-11`、`D-04`
  - **依赖**：`T-M1-01`
  - **内容**：网关校验 Bearer JWT 与 Redis 活跃会话，剥离客户端伪造的 `X-User-*` 头，注入内部网关签名头转发下游；先写篡改令牌/失效会话返回 401 及伪造头清洗测试，验证通过。

- [x] **T-M1-03** | M1 | `M` | `[backend/user]` **实现用户/角色授权（三员互斥）、系统参数配置与审计查询导出**
  - **路径**：`backend/user-service/src/main/java/io/github/chipsking/talentforecast/user/`、`backend/user-service/src/test/java/io/github/chipsking/talentforecast/user/`
  - **依据**：`REQ-11`、`AC-11`、`D-07`
  - **依赖**：`T-M1-01`
  - **内容**：实现 `/api/v1/users`、`/roles`、`/system-configs`、`/audit-events`、`/audit-events/export` 及 RocketMQ 审计消费者（按 `source_service + source_event_id` 幂等去重）；校验系统管理员/安全管理员/审计员三员互斥与审计员只读边界；先写 `AC-11` 越权阻断、三员互斥与 RocketMQ 审计重投去重测试。

- [x] **T-M1-04** | M1 | `M` | `[backend/data]` **实现区域/企业/岗位字典、来源登记、采集任务 CRUD 与文件存储端口**
  - **路径**：`backend/data-service/src/main/java/io/github/chipsking/talentforecast/data/`、`backend/data-service/src/test/java/io/github/chipsking/talentforecast/data/`
  - **依据**：`REQ-01`、`REQ-02`、`REQ-03`、`AC-01`
  - **依赖**：`T-M0-03`、`T-M1-02`
  - **内容**：实现 `/api/v1/regions`、`/enterprises`、`/standard-jobs`、`/data-sources`、`/ingestion-tasks`（含 `GET/POST/PUT` 启停与调度配置）及 `FileStoragePort` 本地持久化实现；先写长三角省市归属校验、无合法依据拒绝入库及权限拦截测试。

- [x] **T-M1-05** | M1 | `M` | `[backend/data]` **实现批次受理（Redis 幂等）、RocketMQ 异步流式导入与多方式接入闭环**
  - **路径**：`backend/data-service/src/main/java/io/github/chipsking/talentforecast/data/`、`backend/data-service/src/test/java/io/github/chipsking/talentforecast/data/`
  - **依据**：`REQ-01`、`AC-01`、`D-05`、`D-08`
  - **依赖**：`T-M1-04`
  - **内容**：实现 `/api/v1/ingestion-tasks/{taskId}/batches`、`/ingestion-batches/{batchId}` 与 RocketMQ Worker（瞬时故障 `catch` 退回 `QUEUED` 重试 + 15 分钟 `RUNNING` 僵尸任务接管）；使用 EasyExcel/POI SAX 每批 500 行流式读取防止万行 Excel 卡死，完成 `job_description` HTML 标签剥离、Excel 序列日期解析、薪资/学历/经验结构化映射及 `source_identity` 非空哈希兜底；支持智联 2024（13,464 条）与 CnOpenData 样本导入、接口接入、`@Scheduled` 定时触发、增量游标推进与手工补录，严格过滤长三角与软件服务业；先写 `AC-01`（同键冲突 409、MQ 重试恢复、整批重跑零重复、超范围记录隔离、来源追溯）集成测试。

- [x] **T-M1-06** | M1 | `M` | `[frontend]` **实现登录页、系统管理页（用户/参数/审计）与数据源接入工作台**
  - **路径**：`frontend/src/views/login/`、`frontend/src/views/settings/`、`frontend/src/views/data/SourcesView.vue`、`frontend/src/stores/auth.ts`、`frontend/tests/unit/`
  - **依据**：`REQ-01`、`REQ-11`、`AC-01`、`AC-11`
  - **依赖**：`T-M0-04`、`T-M1-03`、`T-M1-05`
  - **内容**：实现 `/login`、`/settings/users`、`/settings/params`、`/settings/audit`、`/data/sources` 页面与 Store/Service；支持模板文件上传、批次 `JobView` 进度轮询、手工补录与审计导出；先写登录状态流转与上传进度展示组件测试，并跑通 M1 端到端冒烟。

---

### Milestone M2：数据治理、批量技能分析与可视化大屏

- [x] **T-M2-01** | M2 | `M` | `[backend/data]` **实现数据质量检测、规则扣分评分、处理台账与跨来源归并复核**
  - **路径**：`backend/data-service/src/main/java/io/github/chipsking/talentforecast/data/`、`backend/data-service/src/test/java/io/github/chipsking/talentforecast/data/`
  - **依据**：`REQ-02`、`AC-02`
  - **依赖**：`T-M1-05`
  - **内容**：实现缺失/重复/异常规则检测、`system_config` 可配置扣分评分（缺依据时 `score = NULL` 并写明 `basis`）、`/api/v1/quality-events`（串联 `preceding_event_id`）及 `/api/v1/posting-merge-reviews`（并发目标变更返回 409）与 `/postings/{postingId}/sources`；先写 `AC-02` 评分复算、缺依据留空、归并防冲突及溯源测试。

- [x] **T-M2-02** | M2 | `M` | `[backend/ai]` **实现模型配置版本管理与 LLM 适配器（T-01、T-02、T-03）**
  - **路径**：`backend/ai-service/src/main/java/io/github/chipsking/talentforecast/ai/`、`backend/ai-service/src/test/java/io/github/chipsking/talentforecast/ai/`
  - **依据**：`REQ-01`、`REQ-04`、`AC-04`、[ai-prompts.md §1-§3](./ai-prompts.md)
  - **依赖**：`T-M0-03`、`T-M1-02`
  - **内容**：实现 `/api/v1/model-config-versions` 及内部模型调用契约（超时 `RestTemplate` + OpenAI 兼容协议 + 严格 JSON Schema 与逐字引文校验）；先写 `T01-01`～`T01-10`、`T02-01`～`T02-07` 与 `T03` 契约测试（Mock HTTP 服务覆盖合法空结果、502 非法输出、503 不可用、504 超时）。

- [x] **T-M2-03** | M2 | `M` | `[backend/data]` **实现技能标签库维护、单条与 RocketMQ 批量异步技能抽取及人工校正**
  - **路径**：`backend/data-service/src/main/java/io/github/chipsking/talentforecast/data/`、`backend/data-service/src/test/java/io/github/chipsking/talentforecast/data/`
  - **依据**：`REQ-04`、`AC-04`、`D-05`
  - **依赖**：`T-M2-01`、`T-M2-02`
  - **内容**：实现 `/api/v1/skill-tags` CRUD、单条 `/postings/{postingId}/skill-extractions`、批量异步 `/api/v1/skill-extraction-jobs`（RocketMQ 消费逐条抽取并更新 `processed_count / failed_count`）与 `/postings/{postingId}/skills/{skillId}` 人工校正（保护人工结论防覆盖 409）；先写 `AC-04` 单条/批量抽取、词典匹配零模型调用及并发校正冲突测试。

- [x] **T-M2-04** | M2 | `M` | `[backend/data]` **实现多维组合查询、技能分析与 Redis 缓存的可视化大屏聚合接口**
  - **路径**：`backend/data-service/src/main/java/io/github/chipsking/talentforecast/data/`、`backend/data-service/src/test/java/io/github/chipsking/talentforecast/data/`
  - **依据**：`REQ-03`、`REQ-04`、`AC-03`、`AC-04`
  - **依赖**：`T-M2-01`、`T-M2-03`
  - **内容**：实现 `/api/v1/postings`、`/posting-analytics`、`/skill-analytics` 与 `/dashboard/overview`（带 Redis 短 TTL 缓存与条件失效）；确保多地点/多技能按当前发布身份去重计数，统一省市/企业/岗位/技能/时间筛选口径；先写 `AC-03` 一致性测试（明细、汇总、趋势与大屏分布完全一致，超范围筛选报 422）。

- [x] **T-M2-05** | M2 | `M` | `[frontend]` **实现质量治理台账、岗位与技能分析页及 `/dashboard` 可视化大屏**
  - **路径**：`frontend/src/views/data/QualityView.vue`、`frontend/src/views/dashboard/DashboardView.vue`、`frontend/src/views/analysis/`、`frontend/tests/unit/`
  - **依据**：`REQ-02`、`REQ-03`、`REQ-04`、`AC-02`、`AC-03`、`AC-04`
  - **依赖**：`T-M1-06`、`T-M2-03`、`T-M2-04`
  - **内容**：实现 `/data/quality`（评分/溯源/归并）、`/analysis/postings`、`/analysis/skills`（单条/批量抽取进度与标签采纳校正、词典维护）及 `/dashboard`（ECharts 长三角区域分布图、热门排行、月度趋势与学历薪资结构）；先写筛选联动与图表组件渲染测试，验证 M2 闭环。

---

### Milestone M3：人才需求预测、评估与多格式报告导出

- [x] **T-M3-01** | M3 | `M` | `[backend/ai]` `[backend/data]` **实现线性趋势/移动平均基线预测（T-04）、留出法 MAE 评估与 ±20% 预警**
  - **路径**：`backend/ai-service/src/main/java/io/github/chipsking/talentforecast/ai/`、`backend/data-service/src/main/java/io/github/chipsking/talentforecast/data/`、`backend/*/src/test/java/`
  - **依据**：`REQ-05`、`AC-05`、`D-05`、[ai-prompts.md §4](./ai-prompts.md)
  - **依赖**：`T-M2-02`、`T-M2-04`
  - **内容**：在 `ai-service` 实现按月聚合的 `LINEAR_TREND` / `MOVING_AVG_3` 算法（保留 `NAIVE` 对照组）与留出法 MAE，在 `data-service` 实现 `/api/v1/forecast-runs`（Redis 幂等 + RocketMQ 异步执行）、`/results` 与 `/evaluations`；读取 `system_config` 中的 `forecast.min_periods`（默认 3）和 `forecast.alert.mom_change_threshold`（默认相对上个有效观测月实测值 0.20）；先写 `T04-01`～`T04-05` 失败测试（周期 `< 3` 报 422、在智联 2024 长三角 `2024-05-09`～`2024-09-28` 共 5 个有效观测月上完成趋势/排行/±20% 预警及 `2024-09` 留出 MAE 验证，如实保留首尾日期边界）。

- [x] **T-M3-02** | M3 | `M` | `[backend/ai]` `[backend/data]` **实现常规同步与 AI 摘要异步（T-05）报告编制及 Word/PDF/Excel 导出**
  - **路径**：`backend/data-service/src/main/java/io/github/chipsking/talentforecast/data/`、`backend/ai-service/src/main/java/io/github/chipsking/talentforecast/ai/`、`backend/*/src/test/java/`
  - **依据**：`REQ-10`、`AC-10`、[ai-prompts.md §5](./ai-prompts.md)
  - **依赖**：`T-M3-01`
  - **内容**：实现 `/api/v1/reports`（常规同步 201；启用 AI 摘要走 RocketMQ 异步 202 并调用 T-05 核验事实白名单）、`/reports/{reportId}` 与 `/reports/{reportId}/export`（生成真实可读 `.docx`、`.pdf`、`.xlsx` 文件）；先写 `T05-01`～`T05-04` 与 `AC-10` 三格式导出内容核对测试。

- [x] **T-M3-03** | M3 | `M` | `[frontend]` **实现人才需求预测工作台与报告编制导出页**
  - **路径**：`frontend/src/views/analysis/ForecastsView.vue`、`frontend/src/views/reports/ReportsView.vue`、`frontend/tests/unit/`
  - **依据**：`REQ-05`、`REQ-10`、`AC-05`、`AC-10`
  - **依赖**：`T-M2-05`、`T-M3-01`、`T-M3-02`
  - **内容**：实现 `/analysis/forecasts`（发起预测、轮询 `JobView`、ECharts 预测趋势图、排行与预警高亮、MAE 评估登记、数据不足 422 提示）与 `/reports`（常规/AI 摘要编制、异步状态查询、Word/PDF/Excel 下载）；先写组件测试并跑通 M3 闭环。

---

### Milestone M4：教学三大场景闭环与关键操作双人复核

- [x] **T-M4-01** | M4 | `M` | `[backend/user]` **实现关键操作强制拦截与双人复核（1 发起 + 1 独立复核，禁自审）**
  - **路径**：`backend/user-service/src/main/java/io/github/chipsking/talentforecast/user/`、`backend/user-service/src/test/java/io/github/chipsking/talentforecast/user/`
  - **依据**：`REQ-11`、`AC-11`、`CONSTRAINT-112`
  - **依赖**：`T-M1-03`
  - **内容**：实现 `/api/v1/critical-operations` 与 `/{operationId}/reviews`，并强制 `PUT /users/{userId}`（停用）、`PUT /users/{userId}/roles`、`PUT /roles/{roleId}/access-policy` 入口返回 `202 CriticalOperationView` 拦截生效；读取 `system_config` 的 `security.dual_review.required_reviewers`（默认 1）；禁止自审与重复复核，达标后落库并淘汰 Redis 缓存；先写 `AC-11` 权限变更未复核不生效、自审拒绝及 2 人复核生效闭环测试。

- [x] **T-M4-02** | M4 | `M` | `[backend/curriculum]` **实现专业调整建议审阅与年度不少于 4 项核查**
  - **路径**：`backend/curriculum-service/src/main/java/io/github/chipsking/talentforecast/curriculum/`、`backend/curriculum-service/src/test/java/io/github/chipsking/talentforecast/curriculum/`
  - **依据**：`SCN-01`、`REQ-06`、`AC-06`
  - **依赖**：`T-M3-02`
  - **内容**：实现 `/api/v1/program-adjustments` 与 `/{adjustmentId}/review`；写入前跨库核验 `data-service` 报告/预测依据，支持专业负责人审阅确认与年度已确认建议及配套项目数量统计（默认对照 `program_adjustment.annual_min_items = 4`）；先写 `AC-06` 权限约束、跨库依据校验与年度计数测试。

- [x] **T-M4-03** | M4 | `M` | `[backend/curriculum]` **实现 AI 协同课程体系、版本生效、教师提交重提与负责人审批**
  - **路径**：`backend/curriculum-service/src/main/java/io/github/chipsking/talentforecast/curriculum/`、`backend/curriculum-service/src/test/java/io/github/chipsking/talentforecast/curriculum/`
  - **依据**：`SCN-02`、`REQ-07`、`REQ-08`、`AC-07`、`AC-08`、`D-08`
  - **依赖**：`T-M1-02`、`T-M1-03`
  - **内容**：实现 `/api/v1/curricula`、`/courses/{courseId}`、`/courses/{courseId}/revisions`、授权资料下载及 `/course-update-submissions`（Redis `Idempotency-Key` 防重 + `uk_submission_previous` 同课程退回重提唯一约束）与 `/{submissionId}/review`（409 重复审批冲突控制）；按《建设目标》第（4）项预置并导入 1 套 AI 协同课程体系及知识技能点演示数据；先写 `AC-07`、`AC-08` 授权下载、越权阻断、退回重提与审批版本解耦测试。

- [x] **T-M4-04** | M4 | `M` | `[backend/curriculum]` **实现实践项目案例、5 环节覆盖核查与授权资源下载**
  - **路径**：`backend/curriculum-service/src/main/java/io/github/chipsking/talentforecast/curriculum/`、`backend/curriculum-service/src/test/java/io/github/chipsking/talentforecast/curriculum/`
  - **依据**：`SCN-03`、`REQ-09`、`AC-09`
  - **依赖**：`T-M2-04`、`T-M3-01`、`T-M4-03`
  - **内容**：实现 `/api/v1/practice-projects` 与 `/{projectId}/resources/{resourceId}/download`；核验案例引用的技能分析与预测依据，按默认 5 个标准软件工程环节（需求分析、系统设计、编码实现、测试验证、部署运维）核对覆盖情况并投递 RocketMQ 审计；先写 `AC-09` 环节覆盖统计、跨库依据核查与教师授权下载测试。

- [ ] **T-M4-05** | M4 | `M` | `[frontend]` **实现教学业务三大页面、双人复核交互与全链路 E2E 验收**
  - **路径**：`frontend/src/views/teaching/`、`frontend/src/views/settings/UsersView.vue`、`frontend/tests/e2e/`、`ops/backup/`
  - **依据**：`SCN-01`～`SCN-03`、`AC-01`～`AC-11`
  - **依赖**：`T-M3-03`、`T-M4-01`、`T-M4-02`、`T-M4-03`、`T-M4-04`
  - **内容**：实现 `/teaching/programs`、`/teaching/courses`、`/teaching/projects` 及双人复核审批界面；编写覆盖 `SCN-01`～`SCN-03` 与 `AC-01`～`AC-11` 的端到端测试（经真实网关和 4 库容器运行）以及 `ops/backup/` 备份恢复演练脚本并完成全量验证。
