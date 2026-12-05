# 前端原型反馈归纳报告（prototype-feedback.md）

## 1. 反馈归纳快照

- `[已确认]` **归纳日期**：2026-12-05
- `[已确认]` **执行模式**：`执行修改`（在输出完整草案并获得用户 `2026-12-05 12:56` 明确裁决与写入指令后落盘本报告；本报告忠实记录归纳态与批准证据，不越权改动无关模块）
- `[已确认]` **报告写入状态**：`WRITTEN`（已写入 `prototype-feedback.md`）
- `[已确认]` **目标原型版本**：`frontend`（Vue 3.5.13 + TypeScript 5.8.2 + Vite 6.2.4 + Element Plus 2.9.8 + ECharts 5.6.0，实测含 15 条正式路由；`package.json` SHA-256 `71545E06DF66FFD704761A2B901C74951AAD1D570E9A8CF6B976C47AB98641B0`、`pnpm-lock.yaml` SHA-256 `6D2C77A89E9C51D8E42124B881FED2F392A091DB53502A1F96D2AFA06C2ADCEA`；后端已应用 `ai-service` 与 `user-service` Flyway `V2` 迁移）
- `[已确认]` **反馈范围与轮次**：消费 [showcase-report.md](./showcase-report.md)（`2026-12-05` 第一轮 `FLOW-01`～`FLOW-13` 全流程只读展示 + 第二轮 `/settings/models` 加密 API Key 端到端联调）、上游文档事实及用户针对草案与 4 项待反馈问题的裁决回复；不含用户明示排除的 2 条历史备注。
- `[已确认]` **实际读取输入清单与版本/哈希**：
  - [constitution.md](../constitution.md)（v3.2，`E6B68970...`）、[AGENTS.md](../AGENTS.md)（v3.2，`C2580E85...`）
  - [spec.md](./spec.md)（`2026-12-01` 归纳输入基线，`D7D70239...`）、[plan.md](./plan.md)（`2026-12-05 10:34`，`8CE978EB...`）、[db-design.md](./db-design.md)（`2026-12-05 10:34`，`446D9E89...`）
  - [prototype-brief.md](./prototype-brief.md)（`2026-12-01` 归纳输入基线，`D578D6F5...`）、[prototype-plan.md](./prototype-plan.md)（`2026-12-05 09:17`，`EACECF0B...`）、[prototype-manifest.md](./prototype-manifest.md)（`2026-12-05 09:37`，`A7146010...`）
  - [showcase-report.md](./showcase-report.md)（`2026-12-05 11:12`，`WRITTEN`，`18367665...`）
- `[已确认]` **输入缺口说明**：
  1. `evaluation-report.md` 不存在（`Test-Path=False`），无 `FIND-*` 输入，追踪矩阵中 `FIND` 列显式记为 `N/A`。
  2. 此前不存在 `prototype-feedback.md`，无历史 `FB-*`/`CHG-*` 编号冲突，自 `FB-01`/`CHG-01` 起编。

---

## 2. 原始反馈

> 以下先完整保全原始记录，不预先合并、不润色改写、不附加未表达意图；保留 `RAW-01`～`RAW-10` 与用户针对草案的补充裁决 `RAW-11`。

| 原始记录序号 | 来源 | 发生时点 | 原话 / 忠实转述 | 记录方式 | 展示上下文 | 限定 / 缺口 |
|---|---|---|---|---|---|---|
| `RAW-01` | 用户（决策人） | `2026-12-05 09:59` | `A` | 原话 | `showcase-report.md` §10；展示前执行模式确认 | 仅确认展示模式，不构成变更批准 |
| `RAW-02` | 用户（决策人） | `2026-12-05 11:03` | `进行这个页面的联调并写showcasereport` | 原话 | `showcase-report.md` §10；`/settings/models` 实现完成后 | 仅授权联调与写入 `showcase-report.md`，不构成 `CHG-*` 批准 |
| `RAW-03` | 展示主持人独立观察 | `2026-12-05` 第一轮展示 | `/data/sources` 左右双栏布局下，右侧任务表内操作列 `停用` 按钮存在边缘文字裁切（`1280×800` 下延至 `x=1290.32` 内卷区） | 原文摘录 | `showcase-report.md` §6 `OBS-02` & §9 问题 1；`SCR-02` / `FLOW-02` / `1280×800` | 第一轮展示时待确认；后续由 `RAW-11` 答复“1 调整” |
| `RAW-04` | 展示主持人独立观察 | `2026-12-05` 第一轮展示 | `/settings/audit` 在 `1280×800` 下内表宽 `1070`，略微在表容器内裁切最右侧 `详情` 列文字 | 原文摘录 | `showcase-report.md` §6 `OBS-08` & §9 问题 4；`SCR-15` / `FLOW-13` / `1280×800` | 第一轮展示时待确认；后续由 `RAW-11` 答复“4 收窄” |
| `RAW-05` | 展示主持人独立观察 | `2026-12-05` 第二轮联调 | `/settings/models` 在 `1280×800` 下页面级零溢出，内层 Element Plus 表格宽 `1100` 位于 `main 1044` 可滚动包装内（超出 `56px` 需内表横向滚动） | 原文摘录 | `showcase-report.md` §6 `OBS-09` & §9 问题 4；`/settings/models` / `1280×800` | 第二轮联调时待确认；后续由 `RAW-11` 答复“4 收窄” |
| `RAW-06` | 展示主持人冲突记录 | `2026-12-05` 第一轮展示 | `prototype-brief.md` 第 8 节仍保留早期 `Q-01`/`Q-04` 待补口注释，而实际源码与联调确认相关页面及交互已补全 | 原文摘录 | `showcase-report.md` §7 条目 1；`prototype-brief.md` §8（L209/L212） | 后续由 `RAW-11` 批准“brief补全的也写入” |
| `RAW-07` | 展示产物跨版本核对 | `2026-12-05` 第二轮联调后 | `prototype-plan.md`（`PD-02`）与 `prototype-manifest.md` 仍登记为 14 条路由承载 15 个 `SCR`（未含 `/settings/models` 与 Flyway `V2` 变更），而 `plan.md`、`db-design.md` 与当前实现已扩展为 15 条路由含 `/settings/models`；`spec.md` 仍停留在 `2026-12-01` 未显式写明系统管理员管理模型加密密钥职责 | 忠实转述（基于仓库文档实查） | `showcase-report.md` §1/§2、`prototype-plan.md` §2/§3、`plan.md` §3/§4、`db-design.md` `TABLE-10`、`spec.md` L32 | 后续由 `RAW-11` 裁决“spec也写入” |
| `RAW-08` | 展示主持人待反馈问题 | `2026-12-05` 第一轮展示 | 总览大屏目前展示 3 个核心数字 KPI、3 张 ECharts 图表和 2 张榜单表，字段维度、图例与交互筛选是否满足评审展示诉求？ | 原文摘录 | `showcase-report.md` §9 问题 2；`SCR-05` / `FLOW-04` | 后续由 `RAW-11` 答复“2 满足” |
| `RAW-09` | 展示主持人待反馈问题 | `2026-12-05` 第一轮展示 | 课程体系资料查看与课程更新提交/审批采用同路由双页签承载，切换流转和文案提示（解耦提示、`expectedCurrentRevisionId` 基线说明）是否符合日常使用习惯？ | 原文摘录 | `showcase-report.md` §9 问题 3；`SCR-09`、`SCR-10` / `FLOW-08`、`FLOW-09` | 后续由 `RAW-11` 答复“3 符合” |
| `RAW-10` | 展示主持人环境约束记录 | `2026-12-05` 两轮运行 | 宿主机第三方组件 `WSPluginHost.exe`（PID `21960`）占用 `8080`～`8083` 致本地以 `18090`～`18094` 规避；`chrome_devtools` 因本机未开 Chrome 远程调试不可用改由 `webview_browser` 验证；孤立演示环境未连接外部商用付费大模型 | 忠实转述（基于 `showcase-report.md` §7 条目 2 & §8） | `showcase-report.md` §7 条目 2、§8 | 属本地环境与外部验收依赖边界 |
| `RAW-11` | 用户（决策人 / 项目负责人） | `2026-12-05 12:56` | `1 调整 2 满足 3 符合 4 收窄，还有这次裁定的冲突 spec也写入，brief补全的也写入，缺陷也进行修复` | 原话 | 针对 `showcase-report.md` §9 全部 4 项问题及 `prototype-feedback.md` 草案中 `CONF-01`/`CONF-02`/`SDD-01`/`CHG-01`～`CHG-03` 的裁决与批准 | 明确裁定：第 1/4 项修复、第 2/3 项保持现状、`spec.md` 先回写、同步更新 `prototype-brief.md`/`prototype-plan.md`/`prototype-manifest.md`、落地修复 `CHG-01` 缺陷 |

---

## 3. FB 清单与分类

> 以下主分类与关系分类均为**分析者归纳判断**（非反馈者原话），严格区分反馈事实、归纳解释与建议方向。

| FB | 原始记录序号 | 主分类 | 关系分类 | 证据标签 | 分类依据 | 反馈事实 | 归纳解释 | 建议方向 |
|---|---|---|---|---|---|---|---|---|
| `FB-01` | `RAW-01` | 观察 | 无 | `[已确认]` | `showcase-report.md` §10 原话 `A` | 用户确认展示阶段仅落盘展示报告 | 属流程门禁确认，不触发原型变更 | 仅保全归档 |
| `FB-02` | `RAW-02` | 观察 | 无 | `[已确认]` | `showcase-report.md` §10 授权记录 | 用户授权联调 `/settings/models` 并写入展示报告 | 说明展示报告 `WRITTEN` 合法 | 仅保全归档 |
| `FB-03` | `RAW-03` | 缺陷候选 | 重复（`DUP-01`） | `[观察]` | `webview_browser` 实测 `1280×800` 下按钮右缘延至 `x=1290.32` | `/data/sources` 右表 `停用` 按钮在 `1280×800` 轻微裁切 | 属桌面次视口窄列布局问题 | 纳入候选 `CHG-01`（已获 `RAW-11`“1 调整”批准） |
| `FB-04` | `RAW-04` | 缺陷候选 | 重复（`DUP-01`） | `[观察]` | `webview_browser` 实测 `1280×800` 下内表宽 `1070 > 1044` | `/settings/audit` `详情` 列在 `1280×800` 进入内表横滚区 | 属窄屏宽表可读性问题，页面级无溢出 | 纳入候选 `CHG-01`（已获 `RAW-11`“4 收窄”批准） |
| `FB-05` | `RAW-05` | 缺陷候选 | 重复（`DUP-01`） | `[观察]` | `webview_browser` 实测 `1280×800` 下内表宽 `1100 > 1044` | `/settings/models` 表格在 `1280×800` 超主区 `56px` 需横滚 | 与 `FB-03`/`FB-04` 同属 `1280×800` 表格列宽问题 | 纳入候选 `CHG-01`（已获 `RAW-11`“4 收窄”批准） |
| `FB-06` | `RAW-06` | 冲突 | 无 | `[冲突]` | `prototype-brief.md` §8 旧待补口注释与实测已实现矛盾 | `Q-01`/`Q-04` 仍写“待补齐/占位视图” | 上游工作产物历史状态未同步 | 纳入候选 `CHG-03`（已获 `RAW-11`“brief补全的也写入”批准） |
| `FB-07` | `RAW-07` | 冲突 | 需求变更 / 技术约束 | `[冲突]` | `spec.md`（`2026-12-01`）+ `PD-02`/manifest（14 路由）与 `plan.md`/`db-design.md`/实测（15 路由含加密密钥配置）不一致 | 路由数、安全加密存储与管理员权限在多份文档间版本不同步 | 须按 `spec.md > plan.md > Approved PD > 原型产物` 先完成 `SDD-01` 再同步规划与清单 | 进入 `SDD-01` + `CHG-02`（已获 `RAW-11`“spec也写入”裁决） |
| `FB-08` | `RAW-08` | 偏好 | 由 `FB-11` 澄清确认 | `[已确认]` | `RAW-08` 提问 + `RAW-11` 原话答复“2 满足” | 总览大屏维度、图例与筛选已获确认“满足” | 现有 `SCR-05` 满足诉求，无需变更 | 保持现状，不生成 `CHG-*` |
| `FB-09` | `RAW-09` | 偏好 | 由 `FB-11` 澄清确认 | `[已确认]` | `RAW-09` 提问 + `RAW-11` 原话答复“3 符合” | 课程双页签流转与解耦文案已获确认“符合” | 现有 `SCR-09`/`SCR-10` 符合使用习惯，无需变更 | 保持现状，不生成 `CHG-*` |
| `FB-10` | `RAW-10` | 技术约束 | 无 | `[观察]` | 两轮真实启动日志与 `showcase-report.md` §7/§8 证实 | 宿主机 `8080`～`8083` 冲突、缺 Chrome 远程调试、未连外部商用 LLM | 属部署运维与验收环境外部条件约束 | 归入 `SDD-02` 验收前置说明 |
| `FB-11` | `RAW-11` | 观察 | 裁决与答复汇总（响应 `FB-03`～`FB-09`） | `[已确认]` | 用户 `2026-12-05 12:56` 原话直接给出全部体验确认、冲突裁决与变更授权 | 用户确认大屏满足、课程页签符合，批准 `1`/`4` 布局收窄修复、回写 `spec.md`、补全 `brief` 与同步规划 | 为 `SDD-01` 与 `CHG-01`～`CHG-03` 提供具名时点的明确批准证据 | 按 `SDD-01 -> CHG-03/CHG-02 -> CHG-01` 顺序交接执行 |

---

## 4. 追踪矩阵

| FB | SCR | FLOW | STATE | AC | PD | FIND | 追踪依据 | 证据标签 | 缺口 |
|---|---|---|---|---|---|---|---|---|---|
| `FB-01` | `N/A` | `N/A` | `N/A` | `N/A` | `PD-01`～`05` | `N/A` | `showcase-report.md` §10 全局展示模式确认 | `[已确认]` | 无 `evaluation-report.md` |
| `FB-02` | `N/A`（`/settings/models` 原未编 SCR） | `N/A` | `N/A` | `AC-04`、`AC-11` | `PD-04`、`PD-05` | `N/A` | `showcase-report.md` §10 联调与写入授权 | `[已确认]` | 待随 `CHG-02` 编入 `SCR-16`/`FLOW-14` |
| `FB-03` | `SCR-02` | `FLOW-02` | `STATE-05` | `AC-01` | `PD-03` | `N/A` | `showcase-report.md` `OBS-02`；`prototype-plan.md` §3 | `[观察]` | 由 `FB-11` 确认调整 |
| `FB-04` | `SCR-15` | `FLOW-13` | `STATE-29` | `AC-11` | `PD-03` | `N/A` | `showcase-report.md` `OBS-08`；`prototype-plan.md` §3 | `[观察]` | 由 `FB-11` 确认收窄 |
| `FB-05` | `[待确认]`（待 `CHG-02` 编为 `SCR-16`） | `[待确认]`（待 `CHG-02` 编为 `FLOW-14`） | `STATE-03`、`STATE-30` | `AC-04`、`AC-11` | `PD-03`、`PD-04` | `N/A` | `showcase-report.md` `OBS-09`；`plan.md` §3 L188 | `[观察]` | 由 `FB-11` 确认收窄并随 `CHG-02` 编目 |
| `FB-06` | `SCR-04`、`SCR-07`～`13` | `FLOW-04`、`FLOW-06`～`12` | `STATE-11`、`STATE-27`、`STATE-28` | `AC-03`、`AC-11` | `PD-02` | `N/A` | `prototype-brief.md` §8（L209/L212）vs `showcase-report.md` §7 条目 1 | `[冲突]` | 已由 `FB-11` 裁决回写注记 |
| `FB-07` | `SCR-06`、`SCR-12`、`[待确认]`（`/settings/models`） | `FLOW-05`、`FLOW-11`、`FLOW-12` | `STATE-03`、`STATE-30` | `AC-04`、`AC-10`、`AC-11` | `PD-02`、`PD-04` | `N/A` | `spec.md` L32/L71/L93、`plan.md` L188/L222/L283、`db-design.md` L622-L625、`prototype-plan.md` L26-L35 | `[冲突]` | 已由 `FB-11` 裁决先执行 `SDD-01` |
| `FB-08` | `SCR-05` | `FLOW-04` | `STATE-11` | `AC-03` | `PD-03` | `N/A` | `showcase-report.md` §9 问题 2 + `RAW-11` | `[已确认]` | 无（已答复“2 满足”） |
| `FB-09` | `SCR-09`、`SCR-10` | `FLOW-08`、`FLOW-09` | `STATE-19`～`23` | `AC-07`、`AC-08` | `PD-02` | `N/A` | `showcase-report.md` §9 问题 3 + `RAW-11` | `[已确认]` | 无（已答复“3 符合”） |
| `FB-10` | `N/A`（全局运行环境） | `FLOW-05`、`FLOW-11`（外部 LLM 关联） | `STATE-04`、`STATE-07`、`STATE-14` | `AC-04`、`AC-10` | `PD-05` | `N/A` | `showcase-report.md` §7 条目 2 & §8；`plan.md` §4 L283 | `[观察]` | 验收前需提供真实 LLM 凭据与生产 KEK |
| `FB-11` | `SCR-02`、`SCR-05`、`SCR-09`、`SCR-10`、`SCR-15`、`/settings/models` | `FLOW-02`、`FLOW-04`、`FLOW-08`、`FLOW-09`、`FLOW-13` | `STATE-05`、`STATE-11`、`STATE-19`～`23`、`STATE-29`、`STATE-30` | `AC-01`、`AC-03`、`AC-04`、`AC-07`、`AC-08`、`AC-11` | `PD-02`、`PD-03`、`PD-04` | `N/A` | `RAW-11`（`2026-12-05 12:56` 用户裁决） | `[已确认]` | 无 |

---

## 5. 重复关系

| 关系组 | FB 成员 | 各自来源保留 | 共同主题 | 差异 | 是否可形成共同候选 |
|---|---|---|---|---|---|
| `DUP-01` | `FB-03`、`FB-04`、`FB-05` | 保留全部 3 条独立记录：`FB-03`（`OBS-02` `/data/sources`）、`FB-04`（`OBS-08` `/settings/audit`）、`FB-05`（`OBS-09` `/settings/models`） | `1280×800` 桌面次视口下右侧表格操作列裁切或超出 `1044px` 主内容区触发横滚 | `FB-03` 为双栏右卡按钮边缘文字裁切；`FB-04` 为 `1070px` 审计表 `详情` 列入滚动区；`FB-05` 为 `1100px` 模型表超主区 `56px` | 是，共同支持 `CHG-01` |

---

## 6. 冲突关系

| 冲突组 | FB / 文档 / 决策各方 | 各方观点 | 证据与标签 | 无法同时成立之处 | 可继续部分 | 所需裁决与结果 |
|---|---|---|---|---|---|---|
| `CONF-01` | `FB-06`：`prototype-brief.md` §8（`Q-01`/`Q-04`）vs 源码 + `prototype-plan.md` §3 + `showcase-report.md` `OBS-04`/`06`/`07` | Brief 记录筛选缺失与 5 个占位页/`UsersView` 缺复核区；实际实现与双轮验证确认均已补全 | `[冲突]`（文件实查 + 浏览器验证 + Vitest 35/35） | “尚未补口”与“已实现并通过验证”互斥 | 前端原型运行与演示不阻塞 | 由用户/项目负责人 `RAW-11`（`2026-12-05 12:56`）裁决批准 `CHG-03` 追加闭环注记 |
| `CONF-02` | `FB-07`：`spec.md`（`2026-12-01`）+ `prototype-plan.md`（`PD-02` 14 路由）+ `prototype-manifest.md`（14 路由）vs `plan.md`（`2026-12-05` 15 路由）+ `db-design.md`（`TABLE-10` 加密列）+ 当前 15 路由实现 | 前者仍以 14 路由及旧角色/密钥边界为基线；后者经用户授权已同步 `/settings/models`、AES-256-GCM 密文落库及 `SYSTEM_ADMIN` 权限并完成联调 | `[冲突]`（`spec.md` L32/L71 vs `plan.md` L188/L222/L283 vs `prototype-plan.md` L26） | “14 条路由”与“15 条路由”不能同真；`plan.md` 新增角色与安全要求尚未回写最高权威 `spec.md` | 不争议的 `CHG-01`、`CHG-03` 可继续 | 由用户/项目负责人 `RAW-11`（`2026-12-05 12:56`）裁决先回写评审 `spec.md`（`SDD-01`），再同步更新 `CHG-02` |

---

## 7. 候选 CHG

> 下表记录归纳产生的候选调整建模（归纳初始建模状态为 **`Proposed`**，具体裁决及批准证据见第 9 节）。

| CHG | 初始候选状态 | 来源 FB / FIND | 问题或目标 | 影响范围 | 建议变更 | 风险 | 验证方式 | SDD 回写 | 所需批准者 |
|---|---|---|---|---|---|---|---|---|---|
| `CHG-01` | `Proposed` | `FB-03`、`FB-04`、`FB-05`、`FB-11`（`FIND: N/A`） | 消除 `1280×800` 桌面视口下 `/data/sources`、`/settings/audit`、`/settings/models` 表格右侧裁切与非必要横向滚动 | `frontend/src/views/data/SourcesView.vue`、`frontend/src/views/settings/AuditView.vue`、`frontend/src/views/settings/ModelsView.vue`；`SCR-02`、`SCR-15`、`SCR-16`、`PD-03` | 优化 3 张表列宽与 `show-overflow-tooltip`；在 `<=1360px` 视口下将 `/data/sources` 顶部双栏卡片改为响应式单列堆叠 | 列宽收窄可能导致长文本折行或省略提示增多 | `1440×900` 与 `1280×800` 浏览器实测 3 页表格 `scrollWidth <= clientWidth`、按钮文字完整无裁切、`0` 报错，且 `typecheck`/`test`/`build` 全部通过 | 无需 | 项目负责人 / 前端界面评审人 |
| `CHG-02` | `Proposed` | `FB-07`、`FB-11`（`FIND: N/A`） | 对齐原型规划、交付清单与最新权威方案及 15 路由实测状态 | `prototype-plan.md`（`PD-02`、`PD-04`、§3 映射表）、`prototype-manifest.md`（§1、§2、§4、§5、§7、§8、§10） | 将 `/settings/models` 正式编入 `SCR-16` 与 `FLOW-14`，同步 `PD-02` 为 15 路由与 `PD-04` 含 `SYSTEM_ADMIN` 模型密钥权限，并更新 `prototype-manifest.md` 测试计数与加密密钥边界 | 未先更新 `spec.md` 即改规划会违背优先级原则 | 核对 `spec.md`、`plan.md`、`prototype-plan.md`、`prototype-manifest.md`、`router/index.ts` 五方路由、权限与映射编号完全一致 | **必须先完成 `SDD-01`** | 需求与项目负责人（`SDD-01`）+ 原型决策批准者（`CHG-02`） |
| `CHG-03` | `Proposed` | `FB-06`、`FB-11`（`FIND: N/A`） | 消除 `prototype-brief.md` §8 早期 `Q-01`/`Q-04` 待补口注释造成的文档状态冲突 | `prototype-brief.md` §8（`L209`、`L212`）与 §9 | 保留历史原文不删除，仅追加“已于 `2026-12-05` 补齐并通过展示验证”的闭环注记 | 若直接覆盖旧文会损失追溯记录，须仅追加注记 | 核对 `prototype-brief.md` 原文完整保留且闭环状态与 `showcase-report.md` 一致 | 无需 | 项目负责人 / 文档维护负责人 |

---

## 8. SDD 回馈

> 涉及业务规则、范围、`AC-*`、API、权限或关键安全技术方案的变化必须按 `记录变化 -> 更新并评审 spec.md / plan.md -> 重新映射与规划 -> 提出/批准 CHG-*` 执行。

| SDD 回馈项 | 来源 FB / CHG | 变化类型 | 涉及 spec / plan | 当前冲突或缺口 | 必须先完成的动作 | 重新映射入口 |
|---|---|---|---|---|---|---|
| `SDD-01` | `FB-07`、`FB-11` / `CHG-02` | 权限边界与安全存储规格回溯同步 | `spec.md` §用户与角色（L31-L32）、§功能需求 `REQ-11`（L71）、§非功能需求（L93）；对照已同步的 `plan.md`（L188、L222、L257、L283）与 `db-design.md`（L622-L625） | `plan.md` 与 `db-design.md` 已写入 `/settings/models`、AES-256-GCM 密文落库及 `SYSTEM_ADMIN` 模型密钥权限，但最高权威 `spec.md` 尚未显式记载 | 在 `spec.md` 中补充“外部大模型 API Key 密文落库与主密钥分离”安全要求及 `SYSTEM_ADMIN` / `DATA_ANALYST` 模型配置职责，并完成评审 | `spec.md` 更新评审 → 复核 `plan.md` → 重新映射 `prototype-plan.md`（`CHG-02` 修订 `PD-02`/`PD-04`） |
| `SDD-02` | `FB-10` | 外部模型与部署运维依赖说明 | `spec.md` §外部依赖与约束（L95-L108）、`plan.md` §4 外部配置（L283） | 孤立展示未接入外部付费大模型且本机 `8080`～`8083` 存在第三方端口占用 | 校内正式验收前由运维/校方提供合法模型 Endpoint/API Key、生产级 `APP_LLM_KEY_ENCRYPTION_SECRET` 与端口分配 | 纳入正式部署验收准备，不反向修改原型 |

---

## 9. 批准请求与裁决证据

| CHG / 事项 | 批准状态与裁决证据 | 批准的具体内容 | 批准者 / 裁决者 | 批准后可进入阶段 |
|---|---|---|---|---|
| `SDD-01`（`spec.md` 回写） | **`Approved`** — `2026-12-05 12:56` 用户原话 `RAW-11`（“还有这次裁定的冲突 spec也写入”） | 批准先更新 `spec.md` 补充 `SYSTEM_ADMIN`/`DATA_ANALYST` 模型配置职责、`REQ-11` 及密文存储安全规范 | 用户（需求与项目负责人） | 权威文档 `spec.md` 修订 |
| `CHG-03`（`prototype-brief.md` 闭环注记） | **`Approved`** — `2026-12-05 12:56` 用户原话 `RAW-11`（“brief补全的也写入”） | 批准在保留原文基础上于 `prototype-brief.md` §8/§9 追加 `Q-01`/`Q-04` 已闭环注记 | 用户（项目/文档负责人） | 原型文档同步 |
| `CHG-02`（`prototype-plan.md` / `manifest` 对齐） | **`Approved（前置依赖 SDD-01）`** — `2026-12-05 12:56` 用户原话 `RAW-11` | 在 `SDD-01` 完成 `spec.md` 写入后，同步更新 `prototype-plan.md` 与 `prototype-manifest.md` 至 15 路由（`SCR-16` / `FLOW-14`）及 `PD-02`/`PD-04` | 用户（项目负责人 / 原型决策批准者） | 仅在 `SDD-01` 完成后执行映射与清单同步 |
| `CHG-01`（`1280×800` 表格与布局修复） | **`Approved`** — `2026-12-05 12:56` 用户原话 `RAW-11`（“1 调整 ... 4 收窄 ... 缺陷也进行修复”） | 批准对 `/data/sources` 顶部双栏响应式调整，以及对 `/data/sources`、`/settings/audit`、`/settings/models` 收窄表格列宽并验证 `1280×800`/`1440×900` 无裁切 | 用户（项目负责人 / 前端界面评审人） | 原型调整与验证阶段 |
| `FB-08`、`FB-09`（大屏与课程双页签确认） | **无需变更（Closed）** — `2026-12-05 12:56` 用户原话 `RAW-11`（“2 满足 3 符合”） | 确认总览大屏维度与课程双页签设计满足需求，维持现状 | 用户（业务裁决人） | 闭环留档 |

---

## 10. 阻塞与熔断

| 阻塞对象 | 熔断原因（归纳阶段约束） | 受影响结论 / CHG | 仍可保存内容 | 最小修正路径（已获裁决） |
|---|---|---|---|---|
| `CHG-02`（`CONF-02` / `FB-07`） | 涉及路由扩展（14→15 条）、加密密钥落库策略与 `SYSTEM_ADMIN` 权限扩展，必须先回写最高权威 `spec.md` 再同步原型规划与清单 | 约束执行顺序：先 `SDD-01`，后 `CHG-02` | 全部 `RAW-01`～`RAW-11`、`FB-01`～`FB-11`、追踪矩阵、`DUP-01`、`CONF-01`/`CONF-02` 与 `CHG-01`/`CHG-03` | 用户已于 `RAW-11` 选定“先更新 `spec.md`（`SDD-01`），再同步 `CHG-02`” |

---

## 11. 下一阶段入口

- **严格执行链路**：
  1. **先执行 `SDD-01`**：按已批准范围更新 [spec.md](./spec.md)（补充模型密钥加密存储与 `SYSTEM_ADMIN`/`DATA_ANALYST` 权限边界）。
  2. **再执行 `Approved CHG-03` 与 `Approved CHG-02`**：在 [prototype-brief.md](./prototype-brief.md) 追加 `Q-01`/`Q-04` 闭环注记；在 [prototype-plan.md](./prototype-plan.md) 与 [prototype-manifest.md](./prototype-manifest.md) 完成 15 路由 / `SCR-16` / `FLOW-14` / `PD-02` / `PD-04` 同步。
  3. **再执行 `Approved CHG-01`**：对 `SourcesView.vue`、`AuditView.vue`、`ModelsView.vue` 执行 `1280×800` 响应式与列宽修复，并通过 `typecheck`/`test`/`build` 及 `1440×900`、`1280×800` 实机浏览器复验。
- **不进入调整的事项**：`FB-08`（大屏已确认满足）、`FB-09`（课程双页签已确认符合）、`FB-10`（归入部署验收前置清单）。
