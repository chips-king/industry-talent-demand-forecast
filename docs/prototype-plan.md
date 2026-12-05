# 前端页面与原型映射规划（精简版）

## 1. 规划定位与工程约束

- **执行日期**：2026-12-01（2026-12-05 补充原型决策与浏览器验收入口） | **就绪裁决**：**`READY`**
- **实现策略（全量走正式前端工程，不平行新建离线假原型）**：严格依据 [constitution.md](../constitution.md) 极简原则，直接复用并补齐 [frontend/](../frontend/package.json) 正式 Vue 3 + Element Plus + ECharts 工程，连接真实 Gateway（`/api/v1`）与 4 个后端微服务，按 [prototype-brief.md](./prototype-brief.md) 的 `SCN-01`～`SCN-03`、`REQ-01`～`REQ-11`、`AC-01`～`AC-11`、`SCR-01`～`SCR-15`、`FLOW-01`～`FLOW-13`、`STATE-01`～`STATE-30` 全映射交付。
- **砍掉的过度设计**：
  - 删除平行新建 `frontend/prototype/` 离线假系统的方案与额外 Mock 脚手架；
  - 砍掉手机端（`390×844` / `320px`）窄屏重排与 WCAG 2.2 八维专项无障碍审计，收口为桌面浏览器基线（`1440×900` / `1280×800`，符合 [spec.md](./spec.md)“通过校园网使用浏览器访问”）；
  - 砍掉双浏览器 15 条手工截图验收（`V-01`～`V-15`）、`NAV-*` 冗余元流程与重复状态大表；核心技术与交付口径收口为下方 `Approved PD-01`～`PD-05`。

| 上游依据 | 权威层级 | 用途 |
|---|---|---|
| [constitution.md](../constitution.md) · [AGENTS.md](../AGENTS.md) | 治理 | 规范极简交付与最小改动边界 |
| [spec.md](./spec.md) · [plan.md](./plan.md) · [tasks.md](./tasks.md) | 业务与实施事实 | 锁定 `SCN-01`～`SCN-03`、`REQ-01`～`REQ-11`、`AC-01`～`AC-11` 与前端里程碑 |
| [prototype-brief.md](./prototype-brief.md) | 映射输入 | 保留 `SCR-01`～`SCR-15`、`FLOW-01`～`FLOW-13`、`STATE-01`～`STATE-30` 与 `Q-01`～`Q-06` |
| [frontend/package.json](../frontend/package.json) · [vite.config.ts](../frontend/vite.config.ts) | 工程基线 | 复用 Vue 3 + TypeScript + Vite 6 + `pnpm`（`dev` / `typecheck` / `test` / `build`） |

---

## 2. 关键原型决策（Approved PD-01～PD-05）

| PD 编号 | 关键性 | 决策内容 | 状态 | 批准证据 | 影响范围 |
|---|---|---|---|---|---|
| `PD-01` | 关键 | 直接复用正式 [frontend/](../frontend/package.json)（Vue 3 + TypeScript + Element Plus + ECharts + Vite 6 + `pnpm`）工程，不平行新建 `frontend/prototype/` 离线 Mock 假系统 | `Approved` | 2026-12-05 用户明确确认“这样的话是在复用之前做好的前端吗，如果是就选A”；符合 [constitution.md](../constitution.md) §4 极简原则与 [plan.md](./plan.md) §1 技术约束 | 全局工程形态、源码根目录与入口 |
| `PD-02` | 关键 | 以 15 条正式路由承载全部 16 个 `SCR`（`/teaching/courses` 双页签承载 `SCR-09` 课程资料与 `SCR-10` 更新提交审批；新增 `/settings/models` 为 `SCR-16` / `FLOW-14`） | `Approved` | 2026-12-05 用户批准选项 A，并于 2026-12-05 12:56 明确批准 `SDD-01` 与 `CHG-02`（同步写入 `spec.md`、`prototype-plan.md` 与 `prototype-manifest.md`）；对齐 [router/index.ts](../frontend/src/router/index.ts) 与 [plan.md](./plan.md) §3 | 全部页面地图与导航（`SCR-01`～`SCR-16`） |
| `PD-03` | 关键 | 目标视口收口为桌面浏览器基线 `1440×900` 与 `1280×800`，不实施手机窄屏（`390×844` / `320px`）重排与 WCAG 2.2 八维专项审计 | `Approved` | 2026-12-05 用户批准选项 A；符合 [spec.md](./spec.md)“通过校园网使用浏览器访问” | 布局、响应式与基础可访问性验证 |
| `PD-04` | 关键 | 前端菜单与操作严格按登录会话返回的 RBAC 权限码（对齐 [V1__init.sql](../backend/user-service/src/main/resources/db/migration/V1__init.sql) 及 [V2__grant_sysadmin_model_config_permissions.sql](../backend/user-service/src/main/resources/db/migration/V2__grant_sysadmin_model_config_permissions.sql)，使 `SYSTEM_ADMIN` 与 `DATA_ANALYST` 共同持有 `model_config:read/write`）显隐，禁止前端硬编码绕过后端鉴权 | `Approved` | 2026-12-05 用户批准选项 A 及 `SDD-01` / `CHG-02`；对齐 [spec.md](./spec.md) `REQ-11`/`AC-11` 与三员分立隔离要求 | `SCR-01`、`SCR-06`～`SCR-16` 权限显隐与三员分立 |
| `PD-05` | 关键 | 前端直连真实 Gateway（`/api/v1`）与 4 个微服务，不引入离线前端 Mock；本地演练使用隔离 Docker MySQL(`:3316`)/Redis(`:6380`)、6 个单角色演练账号与已灌入的 2024 智联招聘样本 | `Approved` | 2026-12-05 用户批准选项 A 及此前显式移除离线 Demo 决定；对齐 [plan.md](./plan.md) §3 联调边界 | 运行方式、数据边界与 [prototype-manifest.md](./prototype-manifest.md) 限制声明 |

---

## 3. 完整映射总表（Route ↔ SCR ↔ FLOW ↔ STATE ↔ AC）

共 15 条正式路由承载全部 16 个 `SCR`（`SCR-09` 与 `SCR-10` 共用 `/teaching/courses` 双页签；新增 `/settings/models` 为 `SCR-16`）：

| 正式路由（`frontend/src/router/index.ts`） | SCR | 对应视图文件 | 流程（`FLOW`） | 覆盖状态（`STATE`） | 验收与场景 | 实现内容与状态 |
|---|---|---|---|---|---|---|
| `/login` | `SCR-01` 登录与会话 | `views/login/LoginView.vue` | `FLOW-01` | `01`～`03` | `AC-11` | 已实现：JWT 登录与未登录拦截跳转 |
| `/data/sources` | `SCR-02` 来源与采集任务 | `views/data/SourcesView.vue` | `FLOW-02` | `04`～`07` | `AC-01`/`AC-02`/`AC-11` | 已实现：合规来源登记、模板/接口/补录、批次 `JobView` 轮询 |
| `/data/quality` | `SCR-03` 数据质量台账 | `views/data/QualityView.vue` | `FLOW-02`、`FLOW-03` | `05`～`10` | `AC-01`/`AC-02` | 已实现：`score=NULL` 缺依据展示、归并复核 `409` 冲突、出处溯源 |
| `/analysis/postings` | `SCR-04` 招聘明细与多维查询 | `views/analysis/PostingsView.vue` | `FLOW-04`、`FLOW-07` | `11`、`12` | `AC-03`/`AC-06`/`SCN-01` | 已补口（`Q-01`）：省市/企业/岗位/技能/日期组合筛选、合法空提示、出处弹窗 |
| `/dashboard` | `SCR-05` 产业人才总览 | `views/dashboard/DashboardView.vue` | `FLOW-04` | `11`、`12` | `AC-03` | 已实现：长三角分布、趋势与学历结构 ECharts 图 |
| `/analysis/skills` | `SCR-06` 岗位技能与标签 | `views/analysis/SkillsView.vue` | `FLOW-04`、`FLOW-05`、`FLOW-07`、`FLOW-10` | `04`、`07`、`11`～`14` | `AC-03`/`AC-04`/`AC-06`/`AC-09` | 已实现：词典维护、单条/批量抽取、T-01 合法空及采纳校正 |
| `/analysis/forecasts` | `SCR-07` 人才需求预测与评估 | `views/analysis/ForecastsView.vue` | `FLOW-06`、`FLOW-07`、`FLOW-10` | `04`、`07`、`15`～`17` | `AC-05`/`AC-06`/`AC-09` | 已实现：预测任务轮询、`<3` 月 `422` 拒算、ECharts 趋势、±20% 预警、留出 MAE |
| `/teaching/programs` | `SCR-08` 专业动态调整 | `views/teaching/ProgramsView.vue` | `FLOW-07` | `18` | `AC-06`/`SCN-01` | 已实现：年度 ≥4 项核查统计、产业依据直达、新增与审阅确认 |
| `/teaching/courses`（Tab 1） | `SCR-09` 课程体系与资料 | `views/teaching/CoursesView.vue` | `FLOW-08`、`FLOW-09` | `03`、`19`、`23` | `AC-07`/`AC-08`/`SCN-02` | 已实现（与 `SCR-10` 共入口，`Q-05`）：课程/当前版本/知识技能点/授权下载/发版乐观锁 |
| `/teaching/courses`（Tab 2） | `SCR-10` 课程更新提交与审批 | `views/teaching/CoursesView.vue` | `FLOW-09` | `03`、`10`、`20`～`23` | `AC-08`/`SCN-02` | 已实现：教师提交、退回关联原单重提、审批结论与当前生效版本解耦 |
| `/teaching/projects` | `SCR-11` 实践案例与资源 | `views/teaching/ProjectsView.vue` | `FLOW-10` | `03`、`24` | `AC-09`/`SCN-03` | 已实现：5 个工程环节覆盖看板、技能/预测依据引用与授权资源下载 |
| `/reports` | `SCR-12` 分析与年度报告 | `views/reports/ReportsView.vue` | `FLOW-11` | `04`、`07`、`25`、`26` | `AC-10` | 已实现：常规同步 / AI 摘要异步生成、非 `SUCCEEDED` 禁导出、Word/PDF/Excel 下载 |
| `/settings/users` | `SCR-13` 用户授权与关键复核 | `views/settings/UsersView.vue` | `FLOW-12` | `03`、`10`、`27`、`28` | `AC-11` | 已补口（`Q-04`）：三员互斥管理、`202` 双人复核队列、同意/驳回与禁自审 |
| `/settings/params` | `SCR-14` 系统参数 | `views/settings/ParamsView.vue` | `FLOW-12` | `30` | `AC-11` | 已实现：系统可配置参数查询与更新 |
| `/settings/audit` | `SCR-15` 审计查询与导出 | `views/settings/AuditView.vue` | `FLOW-13` | `03`、`29` | `AC-11` | 已实现：安全审计台账只读查询与 CSV 导出 |
| `/settings/models` | `SCR-16` AI 模型与加密密钥配置 | `views/settings/ModelsView.vue` | `FLOW-14` | `03`、`30` | `AC-04`/`AC-11` | 已实现（`SDD-01` + `CHG-02`）：登记/编辑模型配置、AES-256-GCM 密文存储与脱敏展示、清空密钥与快捷跳转 |

---

## 4. 工程与浏览器校验标准

- **静态类型检查**：`pnpm --dir frontend run typecheck`
- **前端契约单测**：`pnpm --dir frontend run test`（覆盖登录、路由守卫、`AC-01`～`AC-11` 全部页面组件）
- **生产构建**：`pnpm --dir frontend run build`
- **桌面端真实浏览器验证**：在 `1440×900` 与 `1280×800` 视口验证核心 `SCR`/`FLOW`/`STATE`、权限显隐、键盘焦点、布局无横向溢出及控制台零异常，并在验证结束后停止临时服务释放端口
