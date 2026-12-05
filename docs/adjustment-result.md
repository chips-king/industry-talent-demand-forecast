# 前端原型调整结果报告（adjustment-result.md）

## 1. 调整快照

- `[已确认]` **调整与交付日期**：2026-12-05
- `[已确认]` **执行模式**：`执行修改`（在既有 `Approved CHG-01`、`Approved CHG-02`、`Approved CHG-03` 已完成最小实施基础上，补跑完整相邻流程浏览器实机回归并统一收口验证）
- `[已确认]` **目标范围**：`CHG-01`、`CHG-02`、`CHG-03`（覆盖 `SCR-02`、`SCR-04`、`SCR-06`～`SCR-16`、`FLOW-02`～`FLOW-14`、`STATE-03`/`05`/`11`/`27`～`30`、`PD-02`～`PD-04`、`AC-01`/`03`/`04`/`10`/`11`）
- `[已确认]` **调整与验证状态**：`DONE`
- `[已确认]` **报告目标路径**：`adjustment-result.md`
- `[已确认]` **报告内容状态**：`COMPLETE`
- `[已确认]` **报告文件写入授权与状态**：`WRITTEN`（独立写入授权来源：`2026-12-05 13:24` 用户明确选择 A2“授予 `adjustment-result.md` 独立写入权限，不回写上游 `prototype-feedback.md`”；上游 [prototype-feedback.md](./prototype-feedback.md) 保持只读未改，SHA-256 未变）
- `[已确认]` **原型版本与工作树基线**：`frontend`（Vue 3.5.13 + TypeScript 5.8.2 + Vite 6.2.4 + Element Plus 2.9.8 + ECharts 5.6.0，15 条正式路由；未初始化 Git；本阶段及回归前后依赖锁文件 SHA-256 零变化）：
  - [package.json](../frontend/package.json)：`71545E06DF66FFD704761A2B901C74951AAD1D570E9A8CF6B976C47AB98641B0`
  - [pnpm-lock.yaml](../frontend/pnpm-lock.yaml)：`6D2C77A89E9C51D8E42124B881FED2F392A091DB53502A1F96D2AFA06C2ADCEA`
- `[已确认]` **明确排除项**：不实施未获批或已确认为无需变更的项（`FB-08` 大屏已确认满足、`FB-09` 课程双页签已确认符合、`FB-10`/`SDD-02` 外部部署运维前置）；不修改权威 [spec.md](./spec.md)（已于前置 `SDD-01` 流程完成）与 [plan.md](./plan.md)；不升级或新增任何依赖/锁文件变动；不包含用户排除的 2 条历史发言。

---

## 2. 目标 CHG 与批准证据

> 注：[prototype-feedback.md](./prototype-feedback.md) 的报告写入状态 `WRITTEN` 仅表明归纳报告已落盘，不自动等于批准；以下三项均逐条具有来自用户 `RAW-11` 的具名针对性批准证据，且涉及 `spec.md` 的 `SDD-01` 已于 `CHG-02` 之前完成更新对齐。

| CHG | 原报告态 | 批准内容 | 批准范围边界 | 批准者 / 时点 | 批准证据位置 | SDD 对齐结论 | 门禁结论 |
|---|---|---|---|---|---|---|---|
| `CHG-01` | `Approved` | 对 `/data/sources` 双栏响应布局，以及 `/data/sources`、`/settings/audit`、`/settings/models` 表格列宽在 `1280×800` 下执行调整收窄修复 | 仅限 [SourcesView.vue](../frontend/src/views/data/SourcesView.vue)、[AuditView.vue](../frontend/src/views/settings/AuditView.vue)、[ModelsView.vue](../frontend/src/views/settings/ModelsView.vue) 布局与列宽样式，不改业务逻辑、API 或依赖 | 用户（项目负责人） / `2026-12-05 12:56` | [prototype-feedback.md](./prototype-feedback.md) §2 `RAW-11`（“1 调整 ... 4 收窄 ... 缺陷也进行修复”）& §9 | 不涉及权威 `spec.md`/`plan.md` 变更，符合 `PD-03` | 通过 |
| `CHG-02` | `Approved`（前置依赖 `SDD-01`） | 同步 `prototype-plan.md` 与 `prototype-manifest.md` 至 15 条正式路由（新增 `/settings/models` 为 `SCR-16` / `FLOW-14`）、`PD-02`/`PD-04` 与实测基线 | 仅限 [prototype-plan.md](./prototype-plan.md) 与 [prototype-manifest.md](./prototype-manifest.md) 映射/交接同步，严禁未先更新 `spec.md` 即实施 | 用户（项目负责人 / 原型决策批准者） / `2026-12-05 12:56` | [prototype-feedback.md](./prototype-feedback.md) §2 `RAW-11`（“还有这次裁定的冲突 spec也写入”）& §9 | `SDD-01` 已先更新 [spec.md](./spec.md)（SHA-256 `5FB0BF26...`），[plan.md](./plan.md) 与 [db-design.md](./db-design.md) 已一致 | 通过 |
| `CHG-03` | `Approved` | 在保留历史原文前提下于 [prototype-brief.md](./prototype-brief.md) 第 8/9 节对 `Q-01`/`Q-04` 追加已闭环注记 | 仅限 [prototype-brief.md](./prototype-brief.md) §8/§9 追加闭环说明，不得删除或篡改原有问题记录 | 用户（项目/文档负责人） / `2026-12-05 12:56` | [prototype-feedback.md](./prototype-feedback.md) §2 `RAW-11`（“brief补全的也写入”）& §9 | 不涉及权威需求改变，与 `showcase-report.md` 一致 | 通过 |

---

## 3. 影响分析

| CHG | 直接影响文件 / 文档 | 直接关联 `SCR / FLOW / STATE / PD / AC` | 相邻影响范围 | 影响类型 | 风险 | 回归要求 |
|---|---|---|---|---|---|---|
| `CHG-01` | [SourcesView.vue](../frontend/src/views/data/SourcesView.vue)、[AuditView.vue](../frontend/src/views/settings/AuditView.vue)、[ModelsView.vue](../frontend/src/views/settings/ModelsView.vue) | `SCR-02`、`SCR-15`、`SCR-16`；`FLOW-02`、`FLOW-13`、`FLOW-14`；`STATE-05`、`29`、`30`；`PD-03`；`AC-01`、`04`、`11` | `/data/sources` 选中任务联动与下半区 3 页签切换、`/data/quality`（相邻 `FLOW-03`）、`/analysis/skills` & `/reports` 跳 `/settings/models` 快捷按钮、`/settings/users` & `/settings/params` 导航切换、`auditor` 侧栏隔离 | 直接 + 相邻 | 列宽过窄可能导致局部省略或字符折行，双栏断点切换可能挤压下半区工作台 | 执行前端 `typecheck`/Vitest/`build`，并在 `1440×900` 与 `1280×800` 双视口实机浏览器验证直接修改页与全部 6 项相邻流程 |
| `CHG-02` | [prototype-plan.md](./prototype-plan.md)、[prototype-manifest.md](./prototype-manifest.md) | `SCR-16`、`FLOW-14`、`STATE-03`/`30`、`PD-02`/`04`、`AC-04`/`11` | `router/index.ts`、`AppLayout.vue`、`V2__grant_sysadmin_model_config_permissions.sql` 与权威 `spec.md`/`plan.md` 编号口径一致性 | 直接（文档） | 仅文档与实现/规格交叉核对遗漏 | 五方路由数（15 路由 / 16 `SCR` / 14 `FLOW`）、权限代码与 `spec.md`/`plan.md` 核对一致；`/settings/models` 由真实全栈联调支撑 |
| `CHG-03` | [prototype-brief.md](./prototype-brief.md) | `SCR-04`、`SCR-07`～`13`、`FLOW-04`、`06`～`12`、`STATE-11`/`27`/`28`、`AC-03`/`11` | 与 `prototype-plan.md` §3 及 `showcase-report.md` 状态对齐 | 直接（文档） | 覆盖历史原文会破坏审计可追溯性 | 核对原文保留且追加注记引用事实准确 |

---

## 4. 修改文件

| 文件路径 | 对应 CHG | 修改目的 | 保留不变项 | 他人/既有改动保护与锁文件检查 |
|---|---|---|---|---|
| [SourcesView.vue](../frontend/src/views/data/SourcesView.vue) | `CHG-01` | 将顶部两列 `<el-row>` 替换为 `.sources-grid`（`1440` 左右并排、`<=1360px` 单列堆叠），并收紧两表列宽与启用 `show-overflow-tooltip` | API 调用、轮询逻辑、手工补录/API 接入页签表单、弹窗与 `defineExpose` 契约零改动 | 保留既有采集/上传逻辑与 `sources.spec.ts` 单测；未动 `package.json` / 锁文件 |
| [AuditView.vue](../frontend/src/views/settings/AuditView.vue) | `CHG-01` | 收缩审计表 8 列宽（总计 `854px`），长字段补充 `show-overflow-tooltip` | 查询条件、分页游标、CSV 导出按钮与 `settings.spec.ts` 断言零改动 | 仅改 `<el-table-column>` 宽度；未动其它文件 |
| [ModelsView.vue](../frontend/src/views/settings/ModelsView.vue) | `CHG-01` | 收缩模型表 8 列宽（总计 `894px`），编码/版本/标识列补充 `show-overflow-tooltip` | 加密提交表单、留空保留、清空密钥、权限禁用逻辑与 `models.spec.ts` 零改动 | 仅改 `<el-table-column>` 宽度；未动服务端或路由 |
| [prototype-plan.md](./prototype-plan.md) | `CHG-02` | 修订 `PD-02`/`PD-04` 与 §3 映射表为 15 路由 / 16 `SCR`（纳入 `/settings/models` 为 `SCR-16`/`FLOW-14`） | 保留原 `Approved PD-01`/`03`/`05` 及 1～15 `SCR` 原表内容 | 在 `SDD-01`（[spec.md](./spec.md)）完成后同步 |
| [prototype-manifest.md](./prototype-manifest.md) | `CHG-02` | 同步 15 路由、`SCR-16` / `FLOW-14`、`V2` 迁移说明、`CHG-01` 实测数据与 35 项单测基线 | 保留第一/二轮历史运行记录、容器及数据边界说明 | 已逐行核销早期 `Vite Dev /roles 403` 已解决观察 |
| [prototype-brief.md](./prototype-brief.md) | `CHG-03` | 为 `Q-01`、`Q-04` 与 §9 追加 `2026-12-05` 闭环实施注记 | 保留 §8 早期问题原文与 `Q-02`/`03`/`05`/`06` 原记录不被删除 | 原文 100% 保留 |

> **本回归/收口阶段额外写入文件**：仅新增 [adjustment-result.md](./adjustment-result.md)（按用户 `A2` 独立授权）；上述 6 个文件及 `spec.md`、`plan.md`、`prototype-feedback.md`、`package.json`、`pnpm-lock.yaml` 在回归前后 SHA-256 100% 一致。

---

## 5. 前后对比

| CHG | 对比维度 | 调整前 | 调整后 | 证据 | 是否符合批准范围 |
|---|---|---|---|---|---|
| `CHG-01` | 行为 | `/data/sources`、`audit`、`models` 数据操作可用，但 `1280×800` 下需拖动内表横向滚动条才能完整看到最右侧按钮/列 | 操作行为（选中任务、切页签、筛选、编辑密钥）完全一致，在 `1280×800` 下免内表横滚直接触达全部按钮与列 | [SourcesView.vue](../frontend/src/views/data/SourcesView.vue)、`webview_browser` `13:04` 与 `13:30` 实测 | 是 |
| `CHG-01` | 视觉（`1280×800` / `1440×900`） | `/data/sources` 右表 `停用` 延至 `x=1290.32` 边缘裁切；`/settings/audit` 内表宽 `1070px`（`详情` 列裁切）；`/settings/models` 内表宽 `1100px > 1044px` | `/data/sources` `1440` 并排（`617.5`/`522.5`）、`1280` 堆叠（`996px`），两表 `hBarVisible: false`，`停用` 右缘 `1210.33 <= 1256px`；`/settings/audit` 表宽 `939px`（`详情` 右缘 `1219.67 <= 1240.67px`，`hBarVisible: false`）；`/settings/models` 表宽 `955px`（`编辑 / 配置密钥` 右缘 `1215.01 <= 1256px`，`hBarVisible: false`） | final_step_168.png、final_step_192.png | 是 |
| `CHG-01` | 文件 | 仅 3 个目标 `.vue` 视图列宽/栅格待优化 | 仅修改上述 3 个 `.vue` 文件（锁文件、构建配置、后端及测试零修改） | SHA-256 哈希核对 & `task-3337` | 是 |
| `CHG-02` | 文档与追踪 | `prototype-plan.md` 与 `prototype-manifest.md` 仍写 14 路由 / 15 `SCR` / 32 单测，与 `spec.md`/`plan.md`/实测 15 路由存在漂移 | 统一同步为 15 路由 / `SCR-01`～`SCR-16` / `FLOW-01`～`FLOW-14`、`PD-02`/`PD-04` 含 `SYSTEM_ADMIN` 模型配置权限及 35 项单测基线 | [prototype-plan.md](./prototype-plan.md)、[prototype-manifest.md](./prototype-manifest.md) | 是 |
| `CHG-03` | 文档与追踪 | `prototype-brief.md` §8 `Q-01`/`Q-04` 仍保留“未补齐/占位视图”过时描述 | 保留原文并追加 `2026-12-05` 闭环实现与浏览器核验注记 | [prototype-brief.md](./prototype-brief.md#L209-L224) | 是 |

---

## 6. SCR/FLOW/STATE/PD/AC 追踪

| CHG | 来源 `FB / FIND` | 实施文件 / 文档 | 覆盖 `SCR` | 覆盖 `FLOW` | 覆盖 `STATE` | 覆盖 `PD` | 覆盖 `AC` | 验证位置 |
|---|---|---|---|---|---|---|---|---|
| `CHG-01` | `FB-03`、`FB-04`、`FB-05`、`FB-11`（`FIND: N/A`） | [SourcesView.vue](../frontend/src/views/data/SourcesView.vue)、[AuditView.vue](../frontend/src/views/settings/AuditView.vue)、[ModelsView.vue](../frontend/src/views/settings/ModelsView.vue) | `SCR-02`、`SCR-15`、`SCR-16`（相邻：`SCR-03`、`06`、`12`～`14`） | `FLOW-02`、`FLOW-13`、`FLOW-14`（相邻：`FLOW-03`、`05`、`11`、`12`） | `STATE-03`、`05`、`29`、`30`（相邻：`STATE-01`、`08`、`09`、`27`） | `PD-03`、`PD-04` | `AC-01`、`AC-04`、`AC-11` | `typecheck`/Vitest 35/35/`build` + 双轮浏览器 `13:04`/`13:30` 实测 |
| `CHG-02` | `FB-07`、`FB-11`（`FIND: N/A`） | [prototype-plan.md](./prototype-plan.md)、[prototype-manifest.md](./prototype-manifest.md) | `SCR-01`～`SCR-16` | `FLOW-01`～`FLOW-14` | `STATE-01`～`30` | `PD-02`、`PD-04` | `AC-04`、`AC-11` | 五方文档交叉一致性核查 + `/settings/models` 端到端实测 |
| `CHG-03` | `FB-06`、`FB-11`（`FIND: N/A`） | [prototype-brief.md](./prototype-brief.md) | `SCR-04`、`SCR-07`～`SCR-13` | `FLOW-04`、`FLOW-06`～`12` | `STATE-11`、`27`、`28` | `PD-02` | `AC-03`、`AC-11` | 原文保留核查 + 对应页面 `showcase-report.md` `OBS-04`/`06`/`07` 实测映射 |

---

## 7. 验证与回归

| CHG | 验证项 | 类型 | 命令 / 步骤 / 视口 | 预期 | 实际 | 证据标签 | 结果 |
|---|---|---|---|---|---|---|---|
| `CHG-01` | 前端类型检查与生产构建 | 静态检查 & 构建 | `pnpm --dir frontend run typecheck`、`pnpm --dir frontend run build`（`task-3337`） | 0 类型错误，生产打包成功，锁文件零变化 | `tsc --noEmit` 0 错误；`vite build` 2,293 模块成功（59.55s）；锁文件 SHA-256 零变化 | `[已确认]` | 通过 |
| `CHG-01` | 前端组件与路由单元测试 | 单元测试 | `pnpm --dir frontend run test`（`task-3337`） | 全部测试文件通过 | 9 个测试文件 / **35 项测试全部 PASS**（含 `sources.spec.ts`、`settings.spec.ts`、`models.spec.ts`、`router.spec.ts`） | `[已确认]` | 通过 |
| `CHG-01` | 改动页面双视口直接验证 | 浏览器端到端（`13:04`） | `1440×900` & `1280×800` 访问 `/data/sources`（`analyst`）、`/settings/audit`（`auditor`）、`/settings/models`（`admin`） | 表格无内表横滚，操作按钮与最右列无裁切，0 报错 | 三页 `hBarVisible: false`；`停用` 右缘 `1210.33 <= 1256`、`详情` 右缘 `1219.67 <= 1240.67`、`编辑/配置密钥` 右缘 `1215.01 <= 1256`；0 控制台报错，0 `HTTP >= 400` | `[已确认]` | 通过 |
| `CHG-01` | 相邻流程回归 1：`/data/sources` 选中任务与下半区页签 | 浏览器端到端回归（`13:30`） | `analyst` 于 `1440×900` & `1280×800` 点击任务 `#1` `选中` 并依次切换底部 3 页签 | 标题显示 `当前任务 ID：1`，3 页签无溢出/裁切，0 报错 | `paneRightEdge=906.99`（`1440`）/ `813.66`、`804.72`（`1280`），0 控制台报错，0 `HTTP >= 400` | `[已确认]` | 通过 |
| `CHG-01` | 相邻流程回归 2：`/data/quality`（`FLOW-03`） | 浏览器端到端回归（`13:30`） | `analyst` 于 `1280×800` 侧栏点击进入 `/data/quality` | 正常加载 10,736 条事件，页面级 `html <= 1280`，0 报错 | 渲染 `共 10736 条`（`htmlWidth=1264.67 <= 1280`；该页内表宽 `965` vs `939.33`，未改范围外文件），0 报错 | `[已确认]` | 通过 |
| `CHG-01` | 相邻流程回归 3～4：`/analysis/skills` & `/reports` 快捷跳转 | 浏览器端到端回归（`13:30`） | `analyst` 于 `1280×800` 分别点击 `[data-testid="skills-goto-model-settings"]` 与 `reports-goto-model-settings` | 均直达 `/settings/models` 且表格 `hBarVisible: false`，0 报错 | 两次均落地 `/settings/models`（`wrapWidth=954.67` vs `955`，`hBarVisible: false`），0 控制台报错，0 `HTTP >= 400` | `[已确认]` | 通过 |
| `CHG-01` | 相邻流程回归 5：`/settings/users`～`params`～`models` 联动 | 浏览器端到端回归（`13:30`） | `admin` 于 `1280×800` 登录落地 `/settings/users`，切换 `/settings/params` 与 `/settings/models` | 无 `/roles 403`，7 项参数与 3 条内置模型正常渲染，0 报错 | `rolesCallCount=0`，7 配置与 3 模型渲染，`hBarVisible: false`，0 报错 | `[已确认]` | 通过 |
| `CHG-01` | 相邻流程回归 6：`auditor` 隔离与登出守卫 | 浏览器端到端回归（`13:30`） | `auditor` 于 `1280×800` 登录查 `/settings/audit`、侧栏菜单及登出后直访 `/settings/models` | 仅见 `安全操作审计`，`hBarVisible: false`；登出拦截跳 `/login?redirect=/settings/models` | `hasModelsMenu=false`，`wrapWidth=939.33` vs `939`（`hBarVisible: false`），重定向正常，0 报错 | `[已确认]` | 通过 |
| `CHG-02` / `CHG-03` | 上下游文档追踪与原文保护校验 | 文档交叉审查 | 逐行核对 `spec.md`、`plan.md`、`prototype-brief.md`、`prototype-plan.md`、`prototype-manifest.md`、`router/index.ts` | 15 路由 / 16 `SCR` / 14 `FLOW` 与 `Q-01`/`Q-04` 原文+闭环注记完全匹配 | 全部字段、编号、权限与 SHA-256 基线一致 | `[已确认]` | 通过 |
| `CHG-02` / `CHG-03` | 纯文档同步之独立视觉回归 | 适用性说明 | `N/A`（纯文档条目无独立 DOM 变更；其对应页面 `/settings/models` 已包含于 `CHG-01` 实机浏览器覆盖） | 确认不适用原因 | `N/A`：仅编辑 Markdown 文档，界面表现已由 `/settings/models` 端到端实测证明 | `[已确认]` | `N/A` |

---

## 8. 浏览器或等价端到端证据

| 用例 | 入口 URL / 路由 | 目标视口 | 前置数据 | 操作步骤与观察 | 预期与实际对比 | 截图 / 宿主证据 |
|---|---|---|---|---|---|---|
| `CHG-01` 直接视觉验证（`13:04`） | `/data/sources`、`/settings/audit`、`/settings/models` | `1440×900`、`1280×800` | 隔离 MySQL `2,800` 岗位、`1,062` 审计、3 内置模型 | 硬刷新登录 `analyst`/`auditor`/`admin` 分别测量各表容器宽、`scrollWidth`、最右按钮/列右缘 | 实测 `1280×800` 下三页均为 `hBarVisible: false`、`停用` `1210.33 <= 1256`、`详情` `1219.67 <= 1240.67`、`编辑 / 配置密钥` `1215.01 <= 1256`，0 报错 | `BROWSER_HOST_FACTS`（`visited_origins=http://127.0.0.1:5173`，`blocked_origins=none`），final_step_168.png |
| `CHG-01` 相邻流程全回归（`13:30`） | `/login` → `/data/sources` → `/data/quality` → `/analysis/skills` → `/reports` → `/settings/users` → `/settings/params` → `/settings/models` → `/settings/audit` → `/login?redirect=/settings/models` | `1440×900`、`1280×800` | 同上（只读回归，不写入测试模型） | `analyst` 选中任务 #1 并切换 3 个下栏页签；进入 `quality`；从 `skills`/`reports` 点击快捷按钮跳转 `models`；切换 `admin` 验证 `users`/`params`/`models` 无 403；切换 `auditor` 验证隔离并登出复查拦截 | 全流程 **0 控制台报错、0 `HTTP >= 400`**，`/data/sources` 3 页签在双视口下 `fitsViewport: true`，`skills`/`reports` 跳转正确，登出后拦截生效 | `BROWSER_HOST_FACTS`（`visited_origins=http://127.0.0.1:5173`，`blocked_origins=none`），final_step_192.png（含 `step_186_shot_2_check1_sources_1280.png`、`step_190_shot_1_check4_models_1280.png`、`step_192_shot_1_check6_auditor_1280.png`） |
| `CHG-02` / `CHG-03` | `N/A`（文档类调整） | `N/A` | 文档文本变更 | 纯文档变更不涉及新增浏览器 UI 操作；涉及的 `/settings/models` 与 `Q-01`/`Q-04` 对应界面已在上方及 `showcase-report.md` 具备完整端到端证据 | 无偏离 | 参见上方证据及 [showcase-report.md](./showcase-report.md) `OBS-04`/`06`/`07`/`09` |

---

## 9. Mock / 模拟 / 限制

- `[已确认]` **零前端离线 Mock**：所有界面网络请求直连本地真实 `gateway-service` 与 4 个微服务，未引入离线假数据适配器。
- `[已确认]` **隔离容器与端口冲突边界**：本地连接隔离 Docker 容器（`talent-mysql:3316`、`talent-redis:6380`、`talent-nacos:8848`、`talent-rmq-*`），未触碰宿主机 `:3306`/`:6379` 或真实外部系统；因宿主机 `Lenovo WSPluginHost.exe` 占用 `8080`～`8083`，临时会话脚本将 5 个微服务绑定至 `18090`～`18094`，未改动仓库内默认配置。
- `[观察]` **未改范围之外的历史观察**：回归时观察到相邻页 `/data/quality` 在 `1280×800` 下内表宽 `965px` 略宽于包装器 `939.33px`（相差 `25.67px`，页面级 `htmlWidth=1264.67 <= 1280` 无页面溢出），因 `/data/quality` 不在 `Approved CHG-01` 批准文件范围内，严格遵守最小边界未予触碰。
- `[观察]` **外部大模型与生产部署边界（`SDD-02`）**：孤立回归期间未连接外部商用付费大模型或写入真实账号数据。

---

## 10. CHG 最终状态

| CHG | 原状态 | 实施情况 | 核心验证与端到端结论 | 必要回归结论 | 最终状态 | 未完成原因 / 后续入口 |
|---|---|---|---|---|---|---|
| `CHG-01` | `Approved` | 已按最小范围完成 `SourcesView.vue`、`AuditView.vue`、`ModelsView.vue` 调整 | `typecheck`/Vitest 35/35/`build` 全绿；`1440×900` 与 `1280×800` 实机浏览器确认 3 页无内表横滚与按钮裁切 | 6 项相邻流程实机浏览器回归全部通过（0 报错 / 0 `HTTP >= 400`） | **`Completed`** | 无未完成项；可进入原型评估 |
| `CHG-02` | `Approved` | 已在 `SDD-01` 完成后同步 `prototype-plan.md` 与 `prototype-manifest.md`（15 路由 / `SCR-16` / `FLOW-14` / `PD-02` / `PD-04`） | 上下游 5 份文档与路由/权限代码交叉核对完全一致；关联界面 `/settings/models` 通过浏览器端到端实测 | 相邻菜单显隐、快捷键跳转与 `auditor`/`director` 隔离实测通过 | **`Completed`** | 无未完成项；可进入原型评估 |
| `CHG-03` | `Approved` | 已在 `prototype-brief.md` 第 8/9 节保留原文前提下追加 `Q-01`/`Q-04` 闭环注记 | 原文完整保留且闭环说明与 `showcase-report.md` / 当前实现一致 | 关联 `PostingsView` 与 `UsersView` 在相邻及前序浏览走查正常 | **`Completed`** | 无未完成项；可进入原型评估 |

---

## 11. 未完成项

- `[已确认]` **目标 `CHG-01`～`CHG-03` 均已真实完成并验证，无未实施、未验证或阻塞项。**
- `[观察]` **范围外非阻塞提示（供后续评估或独立提案参考，未越权修改）**：
  1. `/data/quality` 内表在 `1280×800` 下存在 `25.67px` 表内横向滚动（不在 `CHG-01` 批准范围内）；
  2. 正式上线/校内验收前按 `SDD-02` 配置生产 `APP_LLM_KEY_ENCRYPTION_SECRET`、真实商用大模型 Endpoint/API Key 并清理宿主机 `8080`～`8083` 端口占用。

---

## 12. 文档同步检查

| 文档 | 是否需要再更新 | 当前权限 | 本阶段处理 | 后续动作 |
|---|---|---|---|---|
| [spec.md](./spec.md) | 否（无需再改） | 本阶段禁止修改权威 SDD | 未修改（`SDD-01` 已于前置流程完成更新，SHA-256 `5FB0BF26...` 回归前后零变化） | 直接供后续评估引用 |
| [plan.md](./plan.md) | 否（无需再改） | 本阶段禁止修改权威 SDD | 未修改（已于 `10:34` 与 `db-design.md` 同步，SHA-256 `8CE978EB...` 零变化） | 直接供后续评估引用 |
| [prototype-plan.md](./prototype-plan.md) / [prototype-manifest.md](./prototype-manifest.md) | 否（已同步） | `Approved CHG-02` 范围内 | 已同步并在本轮复核一致性，SHA-256 零变化 | 交付评估阶段 |
| [prototype-brief.md](./prototype-brief.md) | 否（已同步） | `Approved CHG-03` 范围内 | 已追加闭环注记并在本轮复核，SHA-256 零变化 | 交付评估阶段 |
| [prototype-feedback.md](./prototype-feedback.md) | 否（保持原样） | 用户 `A2` 明示不回写 | **严格未修改**（SHA-256 `7BE0A50F...` 回归前后完全一致） | 如流程需要，可由外部审阅者引用本报告 |

---

## 13. 运行生命周期与清理

- `[已确认]` **回归前基线（`2026-12-05 13:25`）**：工作树无 `adjustment-result.md`；目标端口 `5173`、`18090`～`18094` 空闲；`talent-mysql` 基线行数：`model_config_version=3`、`user_account=6`、`audit_event=1062`、`recruitment_posting=2800`、`quality_event=10736`、`skill_tag=20`、`forecast_run=1`、`analysis_report=0`、`course_revision=3`、`course_update_submission=0`、`program_adjustment=0`、`practice_project=0`。
- `[观察]` **启动进程记录（`2026-12-05 13:28 STATUS=READY`）**：守护启动器 `run-stack.ps1` PID `32920`（`task-3412`），`gateway-service` PID `33972`（`:18090`），`user-service` PID `36664`（`:18091`），`ai-service` PID `17036`（`:18092`），`data-service` PID `36584`（`:18093`），`curriculum-service` PID `33860`（`:18094`），`frontend` Vite PID `30492`（`127.0.0.1:5173`）。
- `[已确认]` **浏览器存储与隔离数据核对**：
  - 通过界面点击“退出登录”恢复认证前基线并清除本应用已知会话状态（未整体盲清未知存储键），随后访问 `/settings/models` 验证自动拦截跳回 `/login?redirect=/settings/models`。
  - 回归后实查 `talent-mysql`：11 张业务与模型配置表行数与回归前 **100% 一致**（仅 `user_db.audit_event` 因本轮真实登录/登出操作自然记账 `1062 -> 1068`，`+6` 条）。
- `[已确认]` **停机、临时生成物与工作树清理结果**：
  - 已中止后台任务 `task-3412` 并按 PID 树结束所有 Java 与 Vite 进程，`netstat` 复查 `:5173`、`:18090`～`:18094` 返回 `LEFTOVER_PORTS=NONE`。
  - 已停止全部 Docker 容器（`docker ps` 输出为空，保留 `talent-mysql` 已入库样本数据）。
  - 已删除本阶段临时创建的 `scratch\vite.runtime.mjs` 与 `scratch\logs\*`；回归前已存在的会话辅助脚本保留未动。
  - 清理后复核所有核心文档、上游反馈报告与 `frontend/package.json`、`frontend/pnpm-lock.yaml` SHA-256 哈希与回归前 **100% 一致**，工作区仅合规新增交付 [adjustment-result.md](./adjustment-result.md)。

---

## 14. 下一阶段

- `Completed CHG-01`、`Completed CHG-02`、`Completed CHG-03` 及其全套验证与浏览器实测证据链已完整齐备，可正式交付进入**原型评估阶段（生成 `evaluation-report.md`）**或**校内部署验收准备**。
