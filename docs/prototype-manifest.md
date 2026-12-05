# 前端原型与联调交付清单（prototype-manifest.md）

## 1. 创建快照

- `[已确认]` **执行模式**：`执行修改`（在用户确认复用既有正式前端工程并批准选项 A 与 `PD-01`～`PD-05` 后进入实施与真实浏览器验证）。
- `[已确认]` **创建/验收日期**：`2026-12-05`
- `[已确认]` **输入计划**：[prototype-plan.md](./prototype-plan.md)（就绪裁决：`READY`；关键 `PD-01`～`PD-05` 全部为 `Approved`）
- `[已确认]` **上游依据**：[constitution.md](../constitution.md)（v3.2）、[AGENTS.md](../AGENTS.md)（v3.2）、[spec.md](./spec.md)、[plan.md](./plan.md)、[tasks.md](./tasks.md)、[prototype-brief.md](./prototype-brief.md)
- `[已确认]` **目标项目与技术形态**：南京工业职业技术大学产业数据库与人才需求预测系统前端工程；Vue 3.5.13 + TypeScript 5.8.2 + Vite 6.2.4 + Pinia 2.3.1 + Vue Router 4.5.0 + Element Plus 2.9.8 + ECharts 5.6.0 + Axios 1.8.4 + `pnpm`（`10.26.0`），连接真实 `gateway-service`（`/api/v1`）与 4 个 Spring Boot 3.5.0 微服务。
- `[已确认]` **源码根目录与入口**：`frontend`；应用入口 [main.ts](../frontend/src/main.ts)、根组件 [App.vue](../frontend/src/App.vue)、路由入口 [router/index.ts](../frontend/src/router/index.ts)（15 条正式路由，默认登录页 `/login`，鉴权后按角色 `defaultRoute` 落地）。

---

## 2. 源码路径与运行说明

### 本阶段新增与修改文件
- `[观察]` 本阶段遵循 `PD-01` 复用既有工程，**未新建平行原型目录，未修改 `frontend/package.json` 与 `frontend/pnpm-lock.yaml`**：
  - [prototype-plan.md](./prototype-plan.md)：补充 `## 2. 关键原型决策（Approved PD-01～PD-05）` 及桌面端浏览器验证要求。
  - [prototype-manifest.md](./prototype-manifest.md)：本交接清单文档。
  - [auth.ts](../frontend/src/stores/auth.ts)：新增 `hasAnyPermission` 与基于权限码的 `defaultRoute` 计算属性。
  - [LoginView.vue](../frontend/src/views/login/LoginView.vue) & [router/index.ts](../frontend/src/router/index.ts)：按用户所持权限决定登录后与已登录访问 `/login` 时的默认落地路由，避免无 `dashboard:read` 角色（如 `SYSTEM_ADMIN`、`SECURITY_ADMIN`、`AUDITOR`）触发首屏 `403`。
  - [AppLayout.vue](../frontend/src/layouts/AppLayout.vue)：按登录会话权限码显隐左侧导航菜单项与分组，并为右侧内容区增加 `min-width: 0` 防止桌面视口下图表/表格挤压溢出。
  - [CoursesView.vue](../frontend/src/views/teaching/CoursesView.vue)：Tab 1 `发布新版本生效` 按钮补充 `course_revision:write` 权限可见性判断，使 `TEACHER` 视角不可见负责人专属发版操作。
  - [SkillsView.vue](../frontend/src/views/analysis/SkillsView.vue)、[ForecastsView.vue](../frontend/src/views/analysis/ForecastsView.vue)、[ReportsView.vue](../frontend/src/views/reports/ReportsView.vue)、[UsersView.vue](../frontend/src/views/settings/UsersView.vue)：在发起 `/model-config-versions`、`/roles` 附属查询前先核验 `model_config:read` / `role:read` 权限，避免无权角色后台触发 `403`。
  - [DashboardView.vue](../frontend/src/views/dashboard/DashboardView.vue)：补充柱状/折线图 `containLabel: true` 边距、饼图半径与标签省略以及窗口缩放自适应重绘。
  - [ProjectsView.vue](../frontend/src/views/teaching/ProjectsView.vue)：将 5 环节卡片网格调整为 `repeat(auto-fit, minmax(175px, 1fr))` 以消除 `1280×800` 下右侧内层超出。
  - [router.spec.ts](../frontend/tests/unit/router.spec.ts)：补充 `AUDITOR` / `SYSTEM_ADMIN` / `PROGRAM_DIRECTOR` 的 `defaultRoute` 与 `AppLayout` 菜单权限隔离单测。
- `[观察]` **主要视图源码路径**：15 条正式路由承载 16 个 `SCR`，源码位于 `frontend/src/views/`（[LoginView.vue](../frontend/src/views/login/LoginView.vue)、[SourcesView.vue](../frontend/src/views/data/SourcesView.vue)、[QualityView.vue](../frontend/src/views/data/QualityView.vue)、[PostingsView.vue](../frontend/src/views/analysis/PostingsView.vue)、[DashboardView.vue](../frontend/src/views/dashboard/DashboardView.vue)、[SkillsView.vue](../frontend/src/views/analysis/SkillsView.vue)、[ForecastsView.vue](../frontend/src/views/analysis/ForecastsView.vue)、[ProgramsView.vue](../frontend/src/views/teaching/ProgramsView.vue)、[CoursesView.vue](../frontend/src/views/teaching/CoursesView.vue)、[ProjectsView.vue](../frontend/src/views/teaching/ProjectsView.vue)、[ReportsView.vue](../frontend/src/views/reports/ReportsView.vue)、[UsersView.vue](../frontend/src/views/settings/UsersView.vue)、[ParamsView.vue](../frontend/src/views/settings/ParamsView.vue)、[AuditView.vue](../frontend/src/views/settings/AuditView.vue)、[ModelsView.vue](../frontend/src/views/settings/ModelsView.vue)）。
- `[已确认]` **后续反馈增量闭环变更（`SDD-01` + `Approved CHG-01`/`CHG-02`/`CHG-03`）**：
  - 后端新增 [V2__add_encrypted_api_key.sql](../backend/ai-service/src/main/resources/db/migration/V2__add_encrypted_api_key.sql)、[ApiKeyCipher.java](../backend/ai-service/src/main/java/io/github/chipsking/talentforecast/ai/infrastructure/security/ApiKeyCipher.java) 与 [V2__grant_sysadmin_model_config_permissions.sql](../backend/user-service/src/main/resources/db/migration/V2__grant_sysadmin_model_config_permissions.sql)，支持外部大模型 API Key 在服务端 AES-256-GCM 加密入库、脱敏返回并授予 `SYSTEM_ADMIN` 与 `DATA_ANALYST` 模型配置权限。
  - 前端新增 [ModelsView.vue](../frontend/src/views/settings/ModelsView.vue)（`/settings/models`、`SCR-16` / `FLOW-14`）、[SkillsView.vue](../frontend/src/views/analysis/SkillsView.vue) 与 [ReportsView.vue](../frontend/src/views/reports/ReportsView.vue) 快捷跳转入口，以及按 `CHG-01` 对 [SourcesView.vue](../frontend/src/views/data/SourcesView.vue)、[AuditView.vue](../frontend/src/views/settings/AuditView.vue) 与 [ModelsView.vue](../frontend/src/views/settings/ModelsView.vue) 执行 `1280×800` 响应式与表格列宽优化。
  - 归档报告 [showcase-report.md](./showcase-report.md) 与 [prototype-feedback.md](./prototype-feedback.md) 均已同步形成完整闭环证据链。

### 运行前置、启动命令与目标环境
- `[已确认]` **运行前提**：JDK `17.0.16`（会话设置 `$env:JAVA_HOME='C:\Program Files\Java\jdk-17'`）、Maven `3.9.8`、Node `v24.12.0`、`pnpm 10.26.0`、Docker Desktop（`nacos/nacos-server:latest`、`apache/rocketmq:5.3.1`、`mysql:8.0`、`redis:8-alpine`）。前端复用既有的 `frontend/node_modules`，未执行任何网络安装。
- `[观察]` **中间件启动命令**（`8848`/`9848`/`18080`/`9876`/`10911`/`3316`/`6380`）：
  ```powershell
  docker compose -f ops\deploy\docker-compose.yml up -d
  docker start talent-mysql talent-redis
  ```
- `[观察]` **后端与前端启动命令**（若宿主机 `8080`～`8083` 空闲可直接按各 `application.yml` 默认端口启动并用 `pnpm --dir frontend run dev`；本次因宿主机联想组件占用了 `127.0.0.1:8080`～`8083`，通过临时会话脚本与 `vite.runtime.mjs` 将 5 个微服务改绑 `18090`～`18094` 且未修改仓库配置文件）：
  - 正常默认启动：`java -jar` 依次启动 `user-service(:8081)`、`ai-service(:8082)`、`data-service(:8083)`、`curriculum-service(:8084)`、`gateway-service(:8080)`，再运行 `pnpm --dir frontend run dev`。
  - 访问 URL：前端 `http://127.0.0.1:5173`，网关健康检查 `http://127.0.0.1:8080/actuator/health`（本次冲突规避端口为 `:18090`），Nacos 控制台 `http://127.0.0.1:18080/index.html`。
- `[已确认]` **目标浏览器与视口**：Chromium 桌面浏览器，主验证视口 `1440×900`，次验证视口 `1280×800`。

---

## 3. 运行生命周期与清理

### 启动与停止记录
- `[观察]` **本次运行进程 PID 与端口记录**（冲突规避运行）：
  - 启动器守护进程 `run-stack.ps1`：PID `34428`（后台任务 `task-2870`）
  - `gateway-service`：PID `35336` 监听 `0.0.0.0:18090`
  - `user-service`：PID `11044` 监听 `0.0.0.0:18091`
  - `ai-service`：PID `33832` 监听 `0.0.0.0:18092`
  - `data-service`：PID `20512` 监听 `0.0.0.0:18093`
  - `curriculum-service`：PID `6844` 监听 `0.0.0.0:18094`
  - Vite 前端 `frontend`：包装进程 `cmd.exe` PID `34684`、监听子进程 Node PID `23200` 监听 `127.0.0.1:5173`
- `[观察]` **停止命令与端口释放结果**：
  - 通过任务管理中止后台守护进程 `task-2870`，并对上述 PID 与监听端口执行 `taskkill /T /F /PID ...` 进程树清理；随后执行 `netstat -ano | findstr ":5173 :18090 :18091 :18092 :18093 :18094" | findstr "LISTENING"` 返回空（`LEFTOVER_PORTS=NONE`）。
  - 通过 `docker compose -f ops\deploy\docker-compose.yml stop` 与 `docker stop talent-mysql talent-redis` 停止全部容器；复查 `docker ps` 无运行中容器。

### 临时产物、数据重置与工作树状态
- `[观察]` **本次运行已清理的临时产物**：已删除本次启动产生于会话临时目录的 `scratch\logs\*.log`、`scratch\logs\status.txt`、`scratch\logs\pids.json` 与临时 `scratch\vite.runtime.mjs`。
- `[观察]` **保留且来源明确的会话外部内容（未删用户已有数据）**：
  - 隔离容器 `talent-mysql`（仅 `stop` 未 `rm`）保留已初始化库表与此前经真实接口导入的 2,800 条长三角岗位、10,736 条质量事件、20 个技能标签、预测任务 #1、6 个单角色演练账号及审计记录；后续重启 `talent-mysql` 即可复现。
  - 会话临时目录 `scratch\` 下保留先前生成的引导脚本与附件（`run-stack.ps1`、`seed-preview-users.sql`、`ingest-uploaded-xlsx.py`、`storage\batches\task-1\...zhaopin-2024-it.xlsx` 及早期 `probe-*.ps1`/`nacos-smoke.ps1`），未清除。
- `[观察]` **演示数据重置方式**：开发阶段若需清零业务数据，可通过 `docker rm -f talent-mysql` 后重新拉起容器并执行 4 个服务的 Flyway 迁移与 `OptionalAdminBootstrapRunner` 重建初始空库。
- `[观察]` **清理后工作树核对**：工作区 `项目工作区` 未初始化 Git 仓库；按修改范围核对，本阶段仅新增 [prototype-manifest.md](./prototype-manifest.md)、更新 [prototype-plan.md](./prototype-plan.md) 及按 `PD-04` 对 `frontend/src/`（9 个源码文件）与 `frontend/tests/unit/router.spec.ts` 进行最小化缺陷修正；`frontend/package.json` 与 `frontend/pnpm-lock.yaml` SHA-256 哈希与基线完全一致，后端与权威规格文档未改。

---

## 4. SCR 覆盖

| SCR | 源码路径 | 入口（路由 / 页签） | 职责摘要 | 验证状态 |
|---|---|---|---|---|
| `SCR-01` | [LoginView.vue](../frontend/src/views/login/LoginView.vue) | `/login` | 账号密码登录、错误反馈、按权限落地跳转 | `[已确认]` 真实浏览器通过 |
| `SCR-02` | [SourcesView.vue](../frontend/src/views/data/SourcesView.vue) | `/data/sources` | 合规来源登记、采集任务维护、上传/接口/补录与批次轮询 | `[已确认]` 列表与任务展示真实浏览器通过；上传轮询 Vitest 单测通过 |
| `SCR-03` | [QualityView.vue](../frontend/src/views/data/QualityView.vue) | `/data/quality` | 质量事件台账、`score=NULL` 缺依据展示、归并复核 `409` 与溯源 | `[已确认]` 10,736 条台账真实浏览器通过；归并 `409` Vitest 单测通过 |
| `SCR-04` | [PostingsView.vue](../frontend/src/views/analysis/PostingsView.vue) | `/analysis/postings` | 省市/企业/岗位/技能/日期组合筛选、合法空状态与来源溯源弹窗 | `[已确认]` 筛选、合法空及溯源弹窗真实浏览器通过 |
| `SCR-05` | [DashboardView.vue](../frontend/src/views/dashboard/DashboardView.vue) | `/dashboard` | 长三角分布、月度趋势、学历结构 ECharts 与薪资 KPI | `[已确认]` 2,800 条实数图表渲染与双视口无溢出真实浏览器通过 |
| `SCR-06` | [SkillsView.vue](../frontend/src/views/analysis/SkillsView.vue) | `/analysis/skills` | 技能标签维护、单条/批量抽取、排行/趋势/共现、人工校正与 `?skillId=` 跳转 | `[已确认]` 20 标签与 Top 15 排行真实浏览器通过；抽取/校正 Vitest 通过 |
| `SCR-07` | [ForecastsView.vue](../frontend/src/views/analysis/ForecastsView.vue) | `/analysis/forecasts` | 预测受理与轮询、`<3` 月 `422`、趋势图、±20% 预警依据、留出 MAE 与 `?runId=` | `[已确认]` `runId=1` 12 条预警与图表真实浏览器通过；`<3` 月/MAE Vitest 通过 |
| `SCR-08` | [ProgramsView.vue](../frontend/src/views/teaching/ProgramsView.vue) | `/teaching/programs` | 年度 ≥4 项核查、产业依据直达、专业调整建议登记与审阅确认 | `[已确认]` 页面与计数核查真实浏览器通过；审阅闭环 Vitest 通过 |
| `SCR-09` | [CoursesView.vue](../frontend/src/views/teaching/CoursesView.vue) | `/teaching/courses`（Tab 1） | 课程体系选择、当前生效版本、知识技能点、授权下载与乐观锁发版 | `[已确认]` `SE_AI` 3 门课、下载与 `TEACHER` 隐藏发版按钮真实浏览器通过 |
| `SCR-10` | [CoursesView.vue](../frontend/src/views/teaching/CoursesView.vue) | `/teaching/courses`（Tab 2） | 教师提交更新建议、退回关联原单重提、负责人审批及与生效版本解耦 | `[已确认]` Tab 切换与双方权限显隐真实浏览器通过；重提/审批 Vitest 通过 |
| `SCR-11` | [ProjectsView.vue](../frontend/src/views/teaching/ProjectsView.vue) | `/teaching/projects` | 5 大工程环节覆盖看板、技能/预测依据跳转与资源授权下载 | `[已确认]` 5 环节网格及 `1280×800` 适配真实浏览器通过；登记/下载 Vitest 通过 |
| `SCR-12` | [ReportsView.vue](../frontend/src/views/reports/ReportsView.vue) | `/reports` | 常规/AI 摘要报告编制、异步轮询、未成功禁导出与 Word/PDF/Excel 下载 | `[已确认]` 页面控件真实浏览器通过；生成/禁导出/导出 Vitest 通过 |
| `SCR-13` | [UsersView.vue](../frontend/src/views/settings/UsersView.vue) | `/settings/users` | 账号与三员互斥管理、角色授权、策略配置、`202` 双人复核队列与禁自审 | `[已确认]` `admin`/`secadmin` 页面真实浏览器通过（`admin` 背景 `/roles` 缓存观察另见第 11 节） |
| `SCR-14` | [ParamsView.vue](../frontend/src/views/settings/ParamsView.vue) | `/settings/params` | 7 项系统可配置参数查询与编辑 | `[已确认]` 7 项默认参数真实浏览器通过；更新契约 Vitest 通过 |
| `SCR-15` | [AuditView.vue](../frontend/src/views/settings/AuditView.vue) | `/settings/audit` | 安全审计台账只读查询与 CSV 导出 | `[已确认]` `auditor` 落地与 1,031 条台账真实浏览器通过；导出 Vitest 通过；`1280×800` 列宽收窄见 `CHG-01` |
| `SCR-16` | [ModelsView.vue](../frontend/src/views/settings/ModelsView.vue) | `/settings/models` | AI 模型与加密 API Key 配置（AES-256-GCM 密文落库、脱敏展示、轮换保留、清空与快捷跳转） | `[已确认]` 全栈端到端浏览器与 MySQL 密文核验通过；`models.spec.ts` + `ai-service` 19/19 通过 |

---

## 5. FLOW 覆盖

| FLOW | 目标 | 关键步骤与分支 | 入口 | 验证结果 |
|---|---|---|---|---|
| `FLOW-01` | 建立或结束会话 | 未登录拦截跳 `/login` → 错密 `401` 提示 → 正确登录按 `defaultRoute` 落地 → 登出清会话 | `/login` | `[已确认]` 真实浏览器端到端全部通过 |
| `FLOW-02` | 从合法来源取得数据 | 核对来源与任务 → 模板/接口/补录提交 → `JobView` 轮询 → 超范围/错格式分离 | `/data/sources` | `[观察]` 浏览器验证已导入源与任务展示；批量导入、轮询与隔离由后端 `data-service` + Vitest 覆盖 |
| `FLOW-03` | 核查质量与处理异常 | 查质量事件与评分依据 → 识别 `score=NULL` 缺依据 → 跨来源归并复核及 `409` 冲突提示 | `/data/quality` | `[观察]` 浏览器验证 10,736 条质量与空分值依据展示；归并及 `409` 由 Vitest + 后端集成测试覆盖 |
| `FLOW-04` | 查证招聘与技能分布 | 组合省市/企业/岗位/技能/时间查询 → 比对总览 ECharts 与明细 → 合法空提示 → 来源溯源弹窗 | `/dashboard` · `/analysis/postings` | `[已确认]` 真实浏览器端到端全部通过 |
| `FLOW-05` | 抽取、核对并维护技能标签 | 标签词典维护 → 单条/批量抽取（T-01 合法空区分）→ 人工确认/驳回校正 → 热榜趋势 | `/analysis/skills` | `[观察]` 浏览器验证 20 标签与词典抽取后的 Top 15 分布；外调 LLM 抽取/校正在后端契约测试与 Vitest 覆盖 |
| `FLOW-06` | 执行预测并核对评估 | 选模型/范围/期数发起 → 轮询趋势/排行/预警依据 → 留出法计算 `HOLDOUT_MAE` → `<3` 月拒算 | `/analysis/forecasts` | `[已确认]` 浏览器验证 `runId=1` 预测趋势、预警与评估展示；`<3` 月 `422` 与提交轮询由 Vitest + 后端覆盖 |
| `FLOW-07` | 审阅专业调整并核查年度交付 | 跳转查产业依据 → 新增建议 → 确认审阅 → 核查年度 `≥4` 达成徽标 | `/teaching/programs` | `[观察]` 浏览器验证页面与达标计数器；创建与审阅流转由 Vitest + 后端覆盖 |
| `FLOW-08` | 查阅课程与下载资料 | 选 `SE_AI` 体系与课程 → 查当前版本与知识技能点 → 下载授权教学大纲 → 越权拦截 | `/teaching/courses`（Tab 1） | `[已确认]` 浏览器验证课程/知识技能点展示、下载按钮及 `TEACHER` 隐藏负责人发版入口 |
| `FLOW-09` | 提交、审批和查询课程建议 | 教师提交 → 退回关联原单重提 → 负责人审批（与生效版本解耦）→ 凭 `expectedCurrentRevisionId` 乐观锁发版 | `/teaching/courses`（Tab 2 / 发版弹窗） | `[观察]` 浏览器验证 Tab 2 及角色显隐边界；提交、重提、审批、乐观锁 `409` 与并发保护由 Vitest + `curriculum-service` 10/10 测试覆盖 |
| `FLOW-10` | 核查实践案例并获取资源 | 跳转核对技能/预测依据 → 检查 5 大工程环节覆盖与缺口 → 登记项目并下载授权附件 | `/teaching/projects` | `[观察]` 浏览器验证 5 环节覆盖看板及 `1280×800` 适配；登记与下载由 Vitest + 后端覆盖 |
| `FLOW-11` | 编制和导出报告 | 常规同步或 AI 摘要异步编制 → 非 `SUCCEEDED` 禁导出 → 导出 Word/PDF/Excel | `/reports` | `[观察]` 浏览器验证编制表单及 AI 摘要开关；生成/导出契约由 Vitest + 后端覆盖 |
| `FLOW-12` | 管理系统参数或复核关键操作 | `admin` 参数配置与停用发起、`secadmin` 角色/策略调整 → `202` 进入复核队列 → 独立复核且禁自审 | `/settings/users` · `/settings/params` | `[观察]` 浏览器验证 `admin` 与 `secadmin` 三员分立界面与 7 项参数；`202` 与复核由 Vitest + 后端覆盖 |
| `FLOW-13` | 查验并导出安全审计 | `auditor` 只读登录直达审计页 → 检索登录/操作审计日志 → 导出 CSV | `/settings/audit` | `[已确认]` 真实浏览器端到端验证直达页面、1,031 条记录、菜单隔离与导出按钮 |
| `FLOW-14` | 配置 AI 模型与加密密钥 | `admin`/`analyst` 打开配置页 → 新增或更新外部模型及 API Key → 仅脱敏展示、留空保留或清空 → 技能/报告快捷跳转与非授权角色隔离 | `/settings/models` | `[已确认]` 真实浏览器 + MySQL 密文核验（`v1:` 前缀、零明文泄漏）、留空保留/清空与 `auditor`/`director` 隔离全部通过 |

---

## 6. STATE 覆盖

| STATE | 状态描述 | 触发与页面实现 | 恢复 / 退出条件 | 验证证据 |
|---|---|---|---|---|
| `STATE-01` | 身份有效 | `POST /auth/login` 成功写会话并跳 `defaultRoute` | 点击“退出登录”或令牌失效 | `[已确认]` 浏览器实测 |
| `STATE-02` | 登录失败或会话失效 | 错密 `401` 显示 `errorText + requestId`；过期跳 `/login?redirect=` | 重新输入正确凭据登录 | `[已确认]` 浏览器实测 |
| `STATE-03` | 无访问或操作权限 | 按 `permissionCodes` 隐藏菜单/发版按钮，后端 `@PreAuthorize` 兜底 `403` | 切换至获授权账号 | `[已确认]` 浏览器实测菜单/发版隐藏与 `403` 提示（`UsersView` 遗留缓存观察见 §11） |
| `STATE-04` | 异步受理或处理中 | `JobView` 轮询 `QUEUED`/`RUNNING` 及进度条展示 | 轮询至 `SUCCEEDED` 或 `FAILED` | `[已确认]` Vitest（`SourcesView`/`SkillsView`/`ForecastsView`/`ReportsView`） |
| `STATE-05` | 数据接入完成 | `SUCCEEDED` 后展示 `zhaopin_2024_it` 与导入成果（2,800 条） | 查看主题明细或继续补录 | `[已确认]` 浏览器实测 + 后端流水线 |
| `STATE-06` | 输入不合格或超范围 | 无出处/缺必填/非长三角或非 IT 行业隔离或 `422` | 补齐字段/依据或复核隔离台账 | `[已确认]` 浏览器实测 10,736 条隔离台账 + Vitest |
| `STATE-07` | 异步处理失败 | 展示 `failureCode` + 真实失败说明 | 核对输入/依赖后重新发起 | `[已确认]` Vitest + 后端集成测试 |
| `STATE-08` | 质量结果可复核 | 质量表展示规则检测问题、扣分与来源链接 | 查看明细或执行归并复核 | `[已确认]` 浏览器实测 + Vitest |
| `STATE-09` | 缺评分依据 | `score = null` 展示 `留空（缺依据）` 与缺失原因 | 补充依据后再评分 | `[已确认]` 浏览器实测（`QualityView`）+ Vitest |
| `STATE-10` | 状态或并发冲突 | 归并冲突/课程乐观锁/复核状态冲突显式提示 `409` | 刷新读取最新状态后再试 | `[已确认]` Vitest + 后端集成测试（含 `curriculum-service` 并发测试） |
| `STATE-11` | 查询条件生效 | `dashboard` 与 `postings` 联动展示匹配总量与范围说明 | 清空或重置条件 | `[已确认]` 浏览器实测 |
| `STATE-12` | 查询无匹配记录 | `2020-01-01`～`2020-01-02` 触发合法空提示与 `暂无数据`，非报错 | 点击“重置”恢复全部记录 | `[已确认]` 浏览器实测（`PostingsView`） |
| `STATE-13` | 标签结果可查 | 20 个标准标签与 Top 15 频次排行展示 | 点击跳转关联分析或校正 | `[已确认]` 浏览器实测（`SkillsView`） |
| `STATE-14` | 抽取成功但无新技能 | `SkillsView` 区分合法空（绿色提示）与模型报错（红色提示） | 查看原有标签或换岗位抽取 | `[已确认]` Vitest（`m2Views.spec.ts`） |
| `STATE-15` | 预测训练期不足 | `<3` 个有效观测月返回 `422` 拒算原因，清空错误状态展示 | 扩宽日期范围 ≥3 个月再发起 | `[已确认]` Vitest（`m3Views.spec.ts`） |
| `STATE-16` | 预测结果及评估可查 | `runId=1` 展示 12 条区域预测、趋势图、`SURGE` 预警及 `MAE` | 用于教学建议或项目依据引用 | `[已确认]` 浏览器实测（`ForecastsView`） |
| `STATE-17` | 预测可查，评估依据不足 | 留出期无配对时 `metricValue=null` 并展示说明 | 补足留出观测期后重新评估 | `[已确认]` Vitest（`m3Views.spec.ts`） |
| `STATE-18` | 年度核查已完成 | `ProgramsView` 实时显示确认数、目标阈值（4 项）与达标/未达标签 | 确认更多建议直至达标 | `[已确认]` 浏览器实测计数展示 + Vitest |
| `STATE-19` | 课程资料可用 | `SE_AI` 课程详情、知识技能点表及授权下载按钮 | 点击下载或基于此提建议 | `[已确认]` 浏览器实测（`CoursesView` Tab 1） |
| `STATE-20` | 课程建议待审批 | 提交后展示 `PENDING` 记录与提交人 | 等待负责人批准或退回 | `[已确认]` Vitest（`m4Views.spec.ts`） |
| `STATE-21` | 课程建议已批准 | 展示 `APPROVED` 且 `currentRevisionId` 未自动变更，提供“按此建议发版” | 由负责人另行发版生效 | `[已确认]` Vitest（`m4Views.spec.ts`） |
| `STATE-22` | 课程建议已退回 | 展示 `REJECTED` 退回理由并提供“基于原单重提” | 教师关联原单重新提交 | `[已确认]` Vitest（`m4Views.spec.ts`） |
| `STATE-23` | 课程新版本生效 | 携带 `expectedCurrentRevisionId` 发版后版本号/知识技能点刷新 | 供全员查阅新版本资料 | `[已确认]` Vitest + 后端测试 |
| `STATE-24` | 实践资源与覆盖结果可查 | 5 大工程环节卡片展示覆盖/缺口状态、依据直达与下载 | 补登缺失环节项目或下载附件 | `[已确认]` 浏览器实测 5 环节看板 + Vitest |
| `STATE-25` | 报告已生成 | `SUCCEEDED` 行启用 Word / PDF / Excel 导出按钮 | 选择格式下载文件 | `[已确认]` Vitest（`m3Views.spec.ts`） |
| `STATE-26` | 报告当前不可导出 | `QUEUED`/`RUNNING`/`FAILED` 行禁用导出按钮并展示失败原因 | 等待完成或修正参数重编 | `[已确认]` 浏览器表单检查 + Vitest |
| `STATE-27` | 关键操作待复核 | `202` 响应展示 `operationId` 并列入“关键操作双人复核队列” | 等待另一有权管理员复核 | `[已确认]` 浏览器队列展示 + Vitest |
| `STATE-28` | 关键操作复核结果可查 | 同意/驳回后刷新状态；自审返 `403` 提示不吞错 | 查询用户状态/策略生效结果 | `[已确认]` Vitest（`settings.spec.ts`）+ 后端 33/33 测试 |
| `STATE-29` | 审计记录可读且可导出 | `AuditView` 展示 1,031 条记录与 CSV 导出按钮 | 条件筛选或导出报表 | `[已确认]` 浏览器实测 |
| `STATE-30` | 参数变更结果可查 | `ParamsView` 展示 7 项配置并支持弹窗编辑更新 | 保存后刷新核对新参数 | `[已确认]` 浏览器展示 + Vitest 更新契约 |

---

## 7. 应用的 Approved PD

| PD 编号 | 批准证据 | 实施位置 | 可观察结果 |
|---|---|---|---|
| `PD-01` | [已确认] 2026-12-05 用户明确选择复用既有前端并批准选项 A | `frontend`（无平行 `prototype/` 目录） | 直接运行既有 Vue 3 + Element Plus + ECharts 正式工程 |
| `PD-02` | [已确认] 2026-12-05 用户批准选项 A 及 `SDD-01`/`CHG-02`；对齐 [router/index.ts](../frontend/src/router/index.ts) | 15 条路由 + `CoursesView.vue` 双页签 | 全部 `SCR-01`～`SCR-16` 可导航直达，无占位符页 |
| `PD-03` | [已确认] 2026-12-05 用户批准选项 A | [AppLayout.vue](../frontend/src/layouts/AppLayout.vue)、[DashboardView.vue](../frontend/src/views/dashboard/DashboardView.vue)、[ProjectsView.vue](../frontend/src/views/teaching/ProjectsView.vue) | `1440×900` 与 `1280×800` 双桌面视口下全页面 `html` 无横向溢出，图表/5 环节卡片不裁切 |
| `PD-04` | [已确认] 2026-12-05 用户批准选项 A 及 `SDD-01`/`CHG-02` | [auth.ts](../frontend/src/stores/auth.ts)、[LoginView.vue](../frontend/src/views/login/LoginView.vue)、[AppLayout.vue](../frontend/src/layouts/AppLayout.vue)、[CoursesView.vue](../frontend/src/views/teaching/CoursesView.vue)、[SkillsView.vue](../frontend/src/views/analysis/SkillsView.vue)、[ForecastsView.vue](../frontend/src/views/analysis/ForecastsView.vue)、[ReportsView.vue](../frontend/src/views/reports/ReportsView.vue)、[UsersView.vue](../frontend/src/views/settings/UsersView.vue)、[ModelsView.vue](../frontend/src/views/settings/ModelsView.vue) 与 `V2__grant_sysadmin_model_config_permissions.sql` | 不同角色仅见授权菜单与按钮；`SYSTEM_ADMIN` 与 `DATA_ANALYST` 可配置模型密钥，`auditor`/`director` 保持菜单隔离 |
| `PD-05` | [已确认] 2026-12-05 用户批准选项 A 与此前移除离线 Demo 决定 | [vite.config.ts](../frontend/vite.config.ts) `/api` 代理 + 本地 Docker 隔离中间件（`:3316`/`:6380`） | 无离线前端假数据，界面展示均为真实后端与 2,800 条长三角样本计算结果 |

---

## 8. Mock / 模拟 / 外部依赖替代

- `[已确认]` **前端零 Mock / 零离线演示适配器**：此前已按用户要求彻底移除所有 `demoAdapter` / `VITE_DEMO_MODE`；浏览器联调期间全部页面请求均经 Vite `/api` 代理转发至真实 `gateway-service` 与 4 个 Java 微服务，UI 中不含假数据提示。
- `[已确认]` **业务数据来源说明（教学联调演练数据）**：主题库中的 2,800 条有效岗位、10,736 条质量事件来自用户本人上传的脱敏智联招聘 2024 Excel 样本经真实导入流水线写入；`user_db` 中的 6 个单角色演练账号与 `curriculum_db` 的 `SE_AI` 课程体系用于角色流转演练。
- `[观察]` **技能抽取模式替代说明**：由于本机启动会话未配置外部 LLM 服务地址与 API Key，本轮样本的 1,000 条岗位技能抽取通过真实接口的**词典精确匹配模式**（`useModel: false`）执行；AI 需求预测使用 `ai_db` 内置统计基线模型 `LINEAR_TREND` 执行，未触发外部大模型调用。
- `[已确认]` **单测环境替身**：`frontend/tests/unit/*.spec.ts` 在 Vitest 中对 `@/api/*` 模块使用 `vi.mock` 隔离后端网络以验证前端组件契约，该替身仅存在于单元测试，不进入应用运行代码。

---

## 9. 限制与非生产边界

- `[已确认]` **隔离环境与宿主机边界**：本地运行连接隔离 Docker 容器（MySQL `:3316`、Redis `:6380`、`talent-nacos`、`talent-rmq-*`），宿主机默认 `:3306` 与 `:6379`（存在独立口令认证）未动。本次因宿主机第三方进程 `Lenovo WSPluginHost.exe` 占用 `127.0.0.1:8080`～`8083`，验证启动时临时改用 `18090`～`18094` 端口并配套 `vite.runtime.mjs`，未更改仓库内默认端口配置。
- `[已确认]` **已补全前端加密 API Key 配置入口**：用户现可通过 `/settings/models` 在前端提交外部大模型 Endpoint 与 API Key（服务端以 AES-256-GCM 密文落库并绑定外部主密钥 `APP_LLM_KEY_ENCRYPTION_SECRET`）；生产部署前仍需配置生产主密钥、真实外部商用大模型 Endpoint，并切换为正式 Nginx 静态托管与 `vite build` 产物。
- `[观察]` **桌面视口范围边界（依 `PD-03`）**：已按决策聚焦 `1440×900` 与 `1280×800` 桌面浏览器，未做移动端（`390×844` / `320px`）窄屏布局与 WCAG 2.2 八维专项无障碍审计。
- `[已确认]` **历史工作产物注释已闭环（`Approved CHG-03`）**：[prototype-brief.md](./prototype-brief.md) 第 8 节中的 `Q-01` 与 `Q-04` 已追加 `2026-12-05` 闭环注记，与当前实现及展示核验一致。

---

## 10. 验证记录

### 工程静态检查与单测（2026-12-05 最新编辑后实跑）
- `[已确认]` `pnpm --dir frontend run typecheck`：通过，0 错误。
- `[已确认]` `pnpm --dir frontend run test`：通过，**9 个测试文件 / 35 条用例全部 PASS**（含 [models.spec.ts](../frontend/tests/unit/models.spec.ts) 与更新后的 [router.spec.ts](../frontend/tests/unit/router.spec.ts)；[ai-service](../backend/ai-service/pom.xml) 19/19 通过、[user-service](../backend/user-service/pom.xml) 33/33 通过）。注：Vitest stdout 中有 `happy-dom` 默认 `fetch` 无法连本地 `3000` 端口的沙箱网络拦截告警（`EACCES`），不影响断言且全部测试通过。
- `[已确认]` `pnpm --dir frontend run build`：通过，2,293 模块打包输出 `dist/`。
- `[已确认]` 依赖与锁文件校验：
  - `frontend/package.json` SHA-256：`71545E06DF66FFD704761A2B901C74951AAD1D570E9A8CF6B976C47AB98641B0`（零变化）
  - `frontend/pnpm-lock.yaml` SHA-256：`6D2C77A89E9C51D8E42124B881FED2F392A091DB53502A1F96D2AFA06C2ADCEA`（零变化）

### 真实浏览器验证（Chromium，`1440×900` & `1280×800`，经宿主 `BROWSER_HOST_FACTS` 核验 `visited_origins: http://127.0.0.1:5173`，`blocked_origins: none`）
- `[观察]` **第一轮全量只读走查**（暴露并定位 2 类缺陷，见 §2 修复）：
  - 验证了未登录 `/dashboard` 重定向 `/login?redirect=/dashboard`、`Tab` 键盘焦点切换、错密 `401` 提示（`requestId: 539157ce-...`）、`director`（大屏 `2800`、`postings` 筛选/合法空/溯源弹窗、`skills` 20 标签+15 排行、`forecasts?runId=1` 12 条与图表、`programs`、`courses` Tab1/Tab2、`projects`、`reports`）、`analyst`（`sources`/`quality` 10,736 条）、`teacher`（`courses` 下载与建议）、`admin`（`users`/`params`）、`secadmin`（`users` 6 角色）、`auditor`（`audit` 1,031 条与 CSV 导出）。
  - 发现缺陷：菜单未按权限隐身、`auditor` 登录后落地 `/dashboard` 报 `403`、`teacher` 仍见 `发布新版本生效`、`director` 打开技能/预测/报告触发 `/model-config-versions 403`、大屏图表首跳窄列裁切、`1280×800` 下 `projects` 5 环节格右侧超出（`1325.67`）。
- `[观察]` **第二轮修正后全项复验**（通过）：
  - `director`：侧栏不再显示 `产业数据中心` 与 `系统与安全审计`；`/dashboard` 在 `1440×900` 渲染 `521×240`/`521×240`/`328×240`、在 `1280×800` 渲染 `441×240`/`441×240`/`275×240`，坐标与标签清晰无页面横向溢出；`/analysis/skills`、`/analysis/forecasts?runId=1`、`/reports` 全部 **0 次 `403`、0 控制台错误**；`/teaching/projects` 在 `1280×800` 下 5 环节最大右边缘 `1222.67 <= 1280`。
  - `teacher`：`/teaching/courses` Tab 1 中 `[data-testid="publish-revision-btn"]` 与 `"发布新版本生效"` DOM 计数均为 `0`，下载按钮保留，0 报错。
  - `admin`（由 `/dashboard` 登录重定向上限分流）：直接落地 `/settings/users`，侧栏仅见 `系统与安全审计`（`用户权限与复核`、`系统参数配置`），硬刷新后在 `1440×900`（`1440×900`）与 `1280×800`（`1280×800`）下 6 账号与双人复核队列完整渲染无裁切、0 控制台错误（注：开发态 `Vite` 模块缓存对 `/roles` 请求的观察见 §11）。
  - `auditor`（由 `/dashboard` 登录重定向上限分流）：直接落地 `/settings/audit`，侧栏仅见 `安全操作审计`，渲染 1,031 条记录与 `导出 CSV`，**0 次 `403`/4xx、0 控制台错误**，双视口无页面横向溢出。
- `[已确认]` **第三轮（`2026-12-05 13:04` `Approved CHG-01` & `/settings/models` 双视口复验）**（通过）：
  - `/data/sources`（`analyst`）：`1440×900` 左右并排（`617.5px` / `522.5px`），`1280×800` 自动堆叠（`996px`）；两张表格均 `hBarVisible: false`；`停用` 按钮右缘在 `1280×800` 为 `1210.33px <= 1256px`（卡片右界），无裁切，**0 控制台错误、0 `HTTP >= 400`**。
  - `/settings/audit`（`auditor`）：`1440×900`（`1115px`）与 `1280×800`（`939px`）均 `hBarVisible: false`，最右侧 `详情` 列右缘 `1219.67px <= 1240.67px`，免横向滚动完整可见，**0 报错**。
  - `/settings/models`（`admin`）：`1440×900`（`1115px`）与 `1280×800`（`955px`）均 `hBarVisible: false`，`编辑 / 配置密钥` 按钮右缘 `1215.01px <= 1256px`，零裁切；加密密钥新增/留空更新/清空与 MySQL 密文核验均已通过（终态截图 final_step_168.png）。清理后 `LEFTOVER_PORTS=NONE`、`docker ps` 为空。

---

## 11. 未实现与未验证项

- `[已确认]` **早期 `admin` 访问 `/settings/users` Vite Dev 态 `/roles -> 403` 缓存观察已核销**：在后续冷启 Vite 服务的多轮实测中（`2026-12-05 10:02`、`11:08`、`13:02`），`admin` 访问 `/settings/users` 仅发起 `critical-operations`（`200`）与 `users`（`200`），已确认 **0 次 `/roles` 调用与 0 次 `403`**。
- `[观察]` **核心业务写操作与文件导出流由单测/集成测试覆盖（`/settings/models` 除外）**：`/settings/models` 的新增、AES-256-GCM 密文落库、留空保留及清空已于浏览器 + MySQL 端到端实测通过；其余业务表单写入（上传批次、归并审批、模型抽取、预测发起、专业调整确认、课程提交/审批/发版、实践项目登记、报告导出流、双人复核与系统参数保存）由 **Vitest 35/35 前端单测** 与 **后端各服务 MySQL/Docker 集成测试** 覆盖，未在展示期执行破坏性提交。
- `[观察]` **外部商用付费大模型在线推理未直连**：真实商用/Ollama 接口需校方在生产/测试环境通过 `/settings/models` 填入对应 Endpoint 与 API Key 后联调（`ai-service` `ModelConfigAndLlmAdapterIntegrationTest` 搭配 Mock LLM HTTP 服务已验证密文解密与 `Authorization: Bearer` 注入；本地统计预测模型与词典抽取已真实跑通）。

---

## 12. 展示入口

1. **推荐展示顺序**：
   - 先使用 **`director` / `Admin@123456`** 登录 → 自动进入 `/dashboard`（`SCR-05`，2,800 条长三角样本可视化大屏）→ `/analysis/postings`（多维组合筛选与出处溯源）→ `/analysis/skills`（20 个技能标签与排行）→ `/analysis/forecasts?runId=1`（地区预测与 `SURGE` 预警）→ `/teaching/programs` → `/teaching/courses`（`SE_AI` 课程与资源下载）→ `/teaching/projects` → `/reports`。
   - 切换 **`analyst` / `Admin@123456`** → 查看 `/data/sources`（`zhaopin_2024_it` 数据源与导入任务）、`/data/quality`（10,736 条超范围与质量事件台账），以及 `/settings/models`（AI 模型与加密密钥配置，也可从技能抽取/报告页快捷跳转进入）。
   - 切换 **`teacher` / `Admin@123456`** → 验证 `/teaching/courses` 教师视角下载与更新建议提交流程。
   - 依次切换 **`admin`**（自动落 `/settings/users`、可配置 `/settings/params` 与 `/settings/models`）、**`secadmin`**（角色权限策略）与 **`auditor`**（自动落 `/settings/audit`）→ 展示三员互斥与权限隔离。
2. **入口 URL 与视口**：`http://127.0.0.1:5173/login`，桌面浏览器 `1440×900` 或 `1280×800`。
3. **数据前置与重置**：前置已含 2,800 条导入数据与 6 个单角色账号；如需演示全流程新增/审批，可直接在界面操作，演练后按 §3 重建隔离 MySQL 容器即可恢复初态。
