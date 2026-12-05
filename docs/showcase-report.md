# 前端原型展示报告（showcase-report.md）

## 1. 展示快照

- `[已确认]` **展示日期**：2026-12-05
- `[已确认]` **执行模式**：`执行修改`（在用户批准选项 A 后先完成 `FLOW-01`～`FLOW-13` 只读展示，并在完成 `/settings/models` 加密 API Key 能力建设及端到端联调且获用户“进行这个页面的联调并写showcasereport”授权后落盘本报告）
- `[已确认]` **报告写入状态**：`WRITTEN`（已写入 `showcase-report.md`）
- `[已确认]` **展示与联调轮次**：
  1. **第一轮（基线全流程展示）**：按 [prototype-plan.md](./prototype-plan.md) 与 [prototype-manifest.md](./prototype-manifest.md) 完成 14 条路由、`SCR-01`～`SCR-15`、`FLOW-01`～`FLOW-13` 全角色只读演示，工作区源码、配置、锁文件与既有文档全程只读未改动。
  2. **第二轮（补充页端到端联调）**：针对新增的 `/settings/models`（AI 模型与 AES-256-GCM 加密 API Key 配置页）完成 Flyway `V2` 迁移、浏览器实操（新增、脱敏展示、留空更新保留原密钥、清空密钥、快捷跳转、`auditor`/`director` 权限隔离）与 MySQL 密文核验。
- `[已确认]` **工作树与依赖基线**：`项目工作区` 未初始化 Git；两轮展示及联调前后，前端依赖锁文件零变化：
  - [package.json](../frontend/package.json) SHA-256：`71545E06DF66FFD704761A2B901C74951AAD1D570E9A8CF6B976C47AB98641B0`
  - [pnpm-lock.yaml](../frontend/pnpm-lock.yaml) SHA-256：`6D2C77A89E9C51D8E42124B881FED2F392A091DB53502A1F96D2AFA06C2ADCEA`
  - [prototype-plan.md](./prototype-plan.md) SHA-256：`EACECF0BDCD613983A2818EC3847485F93C907BEBFD4836F916671B2339A8C8E`
  - [prototype-manifest.md](./prototype-manifest.md) SHA-256：`A714601022052723BF7FDAB4736EB3CE09B409B8385575B647ECFD48DB9E452C`

---

## 2. 环境 / 命令 / 入口 URL

- `[已确认]` **运行前提**：JDK `17.0.16`、Maven `3.9.8`、Node `v24.12.0`、`pnpm 10.26.0`、Docker Desktop `29.10.1`；直接复用 `frontend/node_modules`（未安装或升级任何依赖）。
- `[观察]` **启动命令与端口映射**：
  1. 中间件：`docker compose -f ops\deploy\docker-compose.yml up -d; docker start talent-mysql talent-redis`（`talent-nacos` `8848`/`9848`/`18080`，`talent-rmq-namesrv` `9876`，`talent-rmq-broker` `10911`，`talent-mysql` `3316`，`talent-redis` `6380`）。
  2. 微服务与前端：因宿主机 `Lenovo WSPluginHost.exe`（PID `21960`）占用 `127.0.0.1:8080`～`8083`，通过会话脚本 `scratch\run-stack.ps1` 与临时 `scratch\vite.runtime.mjs` 将 5 个微服务绑至 `18090`～`18094`（Gateway `:18090`、User `:18091`、AI `:18092`、Data `:18093`、Curriculum `:18094`），Vite 前端运行于 `http://127.0.0.1:5173`。
- `[已确认]` **入口 URL 与路由**：`http://127.0.0.1:5173/login`（第一轮覆盖 14 条原规划路由承载 `SCR-01`～`SCR-15`；第二轮联调同步覆盖新增的第 15 条正式路由 `/settings/models`）。
- `[已确认]` **目标浏览器与视口**：内置 `webview_browser`（Chromium 引擎，经宿主 `BROWSER_HOST_FACTS` 核验 `visited_origins: http://127.0.0.1:5173`、`blocked_origins: none`），主视口 `1440×900`、次视口 `1280×800`。
- `[观察]` **工具限制说明**：先前回建的 `chrome_devtools` 代理因宿主 Chrome 未开启远程调试端口（`DevToolsActivePort ENOENT`）不可用，两轮演示及联调均采用内置 `webview_browser` 代理 `077b7541-d025-4938-adec-55c79d3bbbef` 从登出硬刷新后的洁净态执行。

---

## 3. 运行生命周期 / 清理 / 数据重置

### 第一轮（基线全流程展示）
- `[已确认]` **展示前基线**：工作树无 `showcase-report.md`；端口 `5173` 与 `18090`～`18094` 空闲；`talent-mysql` 11 张追踪表基线：`user_account=6`、`audit_event=1034`、`recruitment_posting=2800`、`quality_event=10736`、`skill_tag=20`、`forecast_run=1`、`analysis_report=0`、`course_revision=3`、`course_update_submission=0`、`program_adjustment=0`、`practice_project=0`。
- `[观察]` **进程与清理记录**：`gateway-service` PID `10476`（`:18090`）、`user-service` PID `32820`（`:18091`）、`ai-service` PID `31956`（`:18092`）、`data-service` PID `6956`（`:18093`）、`curriculum-service` PID `35248`（`:18094`）、Vite 前端 PID `18464`/`1720`（`:5173`）、守护启动器 PID `34928`；展示后全部停止并核实 `LEFTOVER_PORTS=NONE`，业务表保持一致（`audit_event: 1034 -> 1047`）。

### 第二轮（`/settings/models` 加密 API Key 端到端联调与清理）
- `[已确认]` **Flyway `V2` 迁移核验（`talent-mysql`）**：
  - `ai_db.flyway_schema_history`：`1 init`、`2 add encrypted api key`（`success=1`）；`ai_db.model_config_version` 已新增 `api_key_ciphertext TEXT NULL` 与 `api_key_masked VARCHAR(32) NULL`，内置 3 个基线模型保持 `NULL`。
  - `user_db.flyway_schema_history`：`1 init`、`2 grant sysadmin model config permissions`（`success=1`）；`SYSTEM_ADMIN` 已具备 `model_config:read` 与 `model_config:write`。
- `[观察]` **启动进程记录（2026-12-05 11:08 `STATUS=READY`）**：`gateway-service` PID `34444`（`:18090`）、`user-service` PID `27324`（`:18091`）、`ai-service` PID `20512`（`:18092`）、`data-service` PID `33812`（`:18093`）、`curriculum-service` PID `9608`（`:18094`）、Vite 前端 PID `25536`（`:5173`）、守护启动器 PID `8116`（`task-3225`）。
- `[已确认]` **数据重置与清理结果**：
  - 浏览器末步于 `/login` 完成退出登录并验证未鉴权访问 `/settings/models` 重定向回 `/login?redirect=/settings/models`。
  - 联调验证结束后从 `talent-mysql` 删除临时测试记录 `DELETE FROM ai_db.model_config_version WHERE model_key = 'demo-llm-verify'`，复核 `ai_db.model_config_version` 恢复为 `3` 条内置记录；11 张基线表核对：`user_account=6`、`audit_event=1056`（联调登录登出审计自然递增 `+9`）、`recruitment_posting=2800`、`quality_event=10736`、`skill_tag=20`、`forecast_run=1`、`analysis_report=0`、`course_revision=3`、`course_update_submission=0`、`program_adjustment=0`、`practice_project=0`。
  - 已中止 `task-3225` 并按 PID 树结束全部 Java/Vite 进程，`netstat` 复查 `:5173`、`:18090`～`:18094` 返回 `LEFTOVER_PORTS=NONE`；已停止全部 Docker 容器（`docker ps` 输出为空，`talent-mysql` 数据保留未 `rm`）；已清理 `scratch\logs\*` 与临时 `scratch\vite.runtime.mjs`。

---

## 4. 展示脚本

| 顺序 | FLOW / 用例 | 目标 SCR / STATE | URL / 路由 | 视口 | 前置数据 | 操作步骤 | 待反馈问题 |
|---|---|---|---|---|---|---|---|
| 0 | 基线检查 | 守卫重定向 | `/dashboard -> /login` | `1440×900` | 无会话 | 登出并硬刷新直访 `/dashboard` | 登录拦截重定向与提示是否清晰？ |
| 1 | `FLOW-01` | `SCR-01` / `STATE-01`～`03` | `/login` → `/dashboard` | `1440×900` | 账号 `analyst` | `Tab` 焦点测试 → 错密提交 → 正确登录 → 核查侧栏显隐 | 登录错误 `requestId` 展示及角色菜单范围是否直观？ |
| 2 | `FLOW-02` | `SCR-02` / `STATE-05` | `/data/sources` | `1440×900`、`1280×800` | `analyst` | 查看 `zhaopin_2024_it` 数据源、任务 ID `1` 及上传/补录页签 | 采集与导入双栏卡片在 `1280` 下布局是否满意？ |
| 3 | `FLOW-03` | `SCR-03` / `STATE-08`、`09` | `/data/quality` | `1440×900`、`1280×800` | `analyst` | 查看 10,736 条质量事件、`留空（缺依据）`与归并复核区 | 缺依据空分值与归并提示表达是否清晰？ |
| 4 | `FLOW-04` | `SCR-05`、`04` / `STATE-11`、`12` | `/dashboard`、`/analysis/postings` | `1440×900`、`1280×800` | `analyst` | 查看 2,800 条大屏图表双视口；在明细页筛选 `2020-01-01` 空态、重置并开关出处弹窗 | 大屏图表密度、配色及合法空态反馈是否合适？ |
| 5 | `FLOW-05` | `SCR-06` / `STATE-13` | `/analysis/skills` | `1440×900` | `analyst` | 查看 20 个标准技能标签与 Top 15 排行分布 | 技能标签分类与排行趋势展示是否直观？ |
| 6 | `FLOW-06` | `SCR-07` / `STATE-16` | `/analysis/forecasts?runId=1` | `1440×900`、`1280×800` | `analyst` | 核对 3 个预测模型、`runId=1` 12 条结果、`SURGE` 预警与趋势图 | 预测预警标识与依据展开方式是否足够清晰？ |
| 7 | `FLOW-07` | `SCR-08` / `STATE-18` | `/teaching/programs` | `1440×900`、`1280×800` | 切换 `director` | 核对侧栏隐身、`0 / 4` 年度达标计数与建议表 | 年度 ≥4 项核查进度标识是否醒目？ |
| 8 | `FLOW-08` & `FLOW-09` | `SCR-09`、`10` / `STATE-19`、`03` | `/teaching/courses` | `1440×900`、`1280×800` | `director` → `teacher` | 负责人查看 `SE_AI` 3 门课、发版按钮与 Tab 2 审批；教师核对无发版按钮但可下载及提建议 | 双页签承载课程资料与审批流程是否顺手？ |
| 9 | `FLOW-10` | `SCR-11` / `STATE-24` | `/teaching/projects` | `1440×900`、`1280×800` | `director` | 查看 5 大工程环节覆盖看板与双视口布局对齐 | 5 大工程环节覆盖状态展示是否明确？ |
| 10 | `FLOW-11` | `SCR-12` / `STATE-25`、`26` | `/reports` | `1440×900`、`1280×800` | `director` | 检查报告编制表单、`启用AI摘要(异步)` 开关与报表区 | 报告编制与异步摘要配置入口是否清晰？ |
| 11 | `FLOW-12` | `SCR-13`、`14` / `STATE-03`、`27`、`28`、`30` | `/settings/users`、`/settings/params` | `1440×900`、`1280×800` | `admin`、`secadmin` | 从 `/dashboard` 登录验证分流落地 `/settings/users`、无 `/roles` 403、7 项参数及策略控制 | 三员互斥提示、复核队列与分流落地页体验如何？ |
| 12 | `FLOW-13` | `SCR-15` / `STATE-03`、`29` | `/settings/audit` | `1440×900`、`1280×800` | `auditor` | 验证直达 `/settings/audit`、1,047 条审计记录、`导出 CSV` 按钮与退出清空 | 审计员纯只读首页与菜单隔离是否符合预期？ |
| 13 | 新增页面联调 | 加密模型配置与密钥管理（`AC-04` / `AC-11`） | `/settings/models`、`/analysis/skills`、`/reports` | `1440×900`、`1280×800` | `admin`、`analyst`、`auditor`、`director` | `admin` 新增带 API Key 模型 → 核验 DB `v1:` 密文与页面 `sk-****9988` → 留空改超时保留原密钥 → 勾选清空密钥并核验 DB 置空 → `analyst` 经快捷入口跳转 `/settings/models` → `auditor`/`director` 核验菜单隔离 | 模型密钥表单字段、脱敏标记及快捷入口位置是否满足配置需求？ |

---

## 5. 已演示 FLOW / STATE

- `[已确认]` **浏览器真实演示与联调覆盖**：
  - `FLOW-01`～`FLOW-13`（含 `SCR-01`～`SCR-15`）及只读/错误/空态/越权边界状态 `STATE-01`、`STATE-02`、`STATE-03`、`STATE-05`、`STATE-08`、`STATE-09`、`STATE-11`、`STATE-12`、`STATE-13`、`STATE-16`、`STATE-18`、`STATE-19`、`STATE-24`、`STATE-29`、`STATE-30`。
  - `/settings/models` 端到端写/改/清空与权限闭环：`POST /api/v1/model-config-versions`（`201` + AES-256-GCM 密文落库 + `hasApiKey/apiKeyMasked` 脱敏返回）、`PUT /api/v1/model-config-versions/{id}`（留空保留原密钥 & `clearApiKey=true` 清空密文）、`admin`/`analyst` 访问与快捷跳转、以及 `auditor`/`director` 菜单隐藏隔离。
- `[已确认]` **第一轮未在浏览器触发提交的状态**：异步进度/失败/冲突与教学/报告提交写操作 `STATE-04`、`STATE-06`、`STATE-07`、`STATE-10`、`STATE-14`、`STATE-15`、`STATE-17`、`STATE-20`～`STATE-23`、`STATE-25`～`STATE-28`（均已在单元/集成测试与后台流水线验证，第一轮只读演示期未在浏览器实点写提交）。

---

## 6. 观察

| 观察编号 | 证据标签 | 关联 SCR / FLOW / STATE | URL / 路由 | 视口 | 操作步骤 | 预期 | 实际 | 证据引用 |
|---|---|---|---|---|---|---|---|---|
| `OBS-01` | `[已确认]` | `SCR-01` / `FLOW-01` / `STATE-01`、`02` | `/dashboard` → `/login` → `/dashboard` | `1440×900` | 未登录进 `/dashboard`；`Tab` 移动焦点；`analyst` 错密登录再正确登录 | 拦截至 `/login`；`Tab` 可聚焦；错密报 `401` 含 `requestId`；登录后进 `/dashboard` 并隐藏非数据侧栏 | 全部符合预期，登录后侧栏隐藏 `教学协同闭环` 与 `系统与安全审计`（第一轮） | final_step_138.png 所属会话 |
| `OBS-02` | `[观察]` | `SCR-02` / `FLOW-02` / `STATE-05` | `/data/sources` | `1440×900`、`1280×800` | 以 `analyst` 查看来源与任务卡片 | `zhaopin_2024_it` 与 `TEMPLATE_IMPORT` 任务可见且无溢出 | 内容完整、`0` 报错；`html` 宽 `1440`/`1280`；右侧任务表内操作列 `停用` 按钮存在边缘文字裁切（`1280` 下延至 `x=1290.32` 内卷区） | `webview_browser` 第一轮步 2 |
| `OBS-03` | `[已确认]` | `SCR-03` / `FLOW-03` / `STATE-08`、`09` | `/data/quality` | `1440×900`、`1280×800` | 查看质量事件台账与归并区 | 显示 10,736 条事件与缺依据留空说明 | 正确渲染 `10736` 条、`OUT_OF_SCOPE_REGION`、`ISOLATED`、`留空（缺依据）`；`0` 报错 | `webview_browser` 第一轮步 3 |
| `OBS-04` | `[已确认]` | `SCR-05`、`04` / `FLOW-04` / `STATE-11`、`12` | `/dashboard`、`/analysis/postings` | `1440×900`、`1280×800` | 核对大屏 KPI 与 3 个图表；明细页筛 `2020-01-01`～`02` 空态、重置、开/关出处弹窗 | 2,800 岗位与 3 画布完整可读；空筛选显合法空态；出处弹窗正常开闭 | 画布 `521×240`/`521×240`/`328×240`（`1440`）与 `441×240`/`441×240`/`275×240`（`1280`）无裁切；空筛选与溯源弹窗均正常，`0` 报错 | `webview_browser` 第一轮步 4 |
| `OBS-05` | `[已确认]` | `SCR-06`、`07` / `FLOW-05`、`06` / `STATE-13`、`16` | `/analysis/skills`、`/analysis/forecasts?runId=1` | `1440×900`、`1280×800` | 查看技能词典排行与 `runId=1` 预测评估 | 20 标签、Top 15、3 个基线模型、12 条 `SURGE` 预警及图渲染无报错 | 全部加载成功，`运维 75`/`Java 71`/`Linux 65`、趋势图 `1115×240`，`0` 报错/`403` | `webview_browser` 第一轮步 5–6 |
| `OBS-06` | `[已确认]` | `SCR-08`～`12` / `FLOW-07`～`11` / `STATE-03`、`18`、`19`、`24` | `/teaching/*`、`/reports` | `1440×900`、`1280×800` | 切换 `director` 浏览全部教学与报告页，再切 `teacher` 查 `/teaching/courses` 与权限显隐 | `director` 可见发版与 4/5 环节看板且不触发 `403`；`teacher` 不可见 `发布新版本生效` 与 `专业动态调整` | 均符合预期，`teacher` 下 `publish-revision-btn` DOM 为 `0`，`projects` 5 环节在 `1280` 最大右缘 `1222.67 <= 1280`，全流程 `0` 个 `>=400` 报错 | `webview_browser` 第一轮步 7–12 |
| `OBS-07` | `[已确认]` | `SCR-13`、`14` / `FLOW-12` / `STATE-03`、`27`、`30` | `/settings/users`、`/settings/params` | `1440×900`、`1280×800` | 经 `/dashboard` 登录后分别用 `admin`、`secadmin` 验证分流与界面 | 自动落地 `/settings/users`；`admin` 仅发 `critical-operations` 与 `users` 请求且零 `403`；显示 7 项系统参数与 6 角色策略 | 冷启后 `admin` 零 `/roles` 请求、`0` 报错；`secadmin` 切换视口时出现 1 条良性 `ResizeObserver` 提示，业务功能与列表完全正常 | `webview_browser` 第一轮步 13 |
| `OBS-08` | `[观察]` | `SCR-15` / `FLOW-13` / `STATE-03`、`29` | `/settings/audit` | `1440×900`、`1280×800` | 经 `/dashboard` 用 `auditor` 登录并核对审计台账与溢出 | 直接落地 `/settings/audit`、仅显审计菜单、无 `403`、无溢出 | 落地 `/settings/audit` 渲染 1,047 条记录与 `导出 CSV`，`0` 次 `>=400`；`1280×800` 下内表宽 `1070` 略微在表容器内裁切最右侧 `详情` 列文字 | `webview_browser` 第一轮步 14 |
| `OBS-09` | `[已确认]` | `/settings/models` 加密密钥与权限联调（`AC-04` / `AC-11`） | `/settings/models`、`/analysis/skills`、`/reports` | `1440×900`、`1280×800` | 1. `admin` 登录打开 `/settings/models` 核对 3 条内置算法；2. 新增 `demo-llm-verify` 并填入 `测试密钥（已隐去）`；3. 留空 `apiKey` 编辑超时 `12000 -> 18000`；4. 查 MySQL `ai_db.model_config_version`；5. 勾选 `clearApiKey` 清空并复查 MySQL；6. `analyst` 从 `/analysis/skills` 与 `/reports` 快捷跳转 `/settings/models`；7. `auditor`/`director` 检查侧栏隐藏与退出清理 | 创建返回 `201`、编辑返回 `200`、表格显示 `sk-****9988`；响应与 DOM 无明文与密文；DB 存 `v1:` 密文不含明文；留空编辑不丢密钥；清空后状态恢复 `未配置 / 环境变量` 且 DB 置 `NULL`；`analyst` 可快捷跳转；`auditor`/`director` 无入口 | 全部验证通过：第 `4` 号记录 `POST -> 201`、`PUT -> 200`，页面与接口 6 项泄漏检查全 `false`；MySQL 实查 `ct_prefix=v1:[已隐去]`、`ct_len=71`、`has_v1_prefix=1`、`leaks_plaintext=0`、`api_key_masked=sk-****9988`；清空后 DB `api_key_ciphertext=NULL`、`api_key_masked=NULL`；`analyst` 两次跳转零报错；`1440×900` 零溢出，`1280×800` 页面级零溢出（内层表格宽 `1100` 位于 `main 1044` 可滚动包装内）；全流程 `0` 控制台错误、`0` 意外 `HTTP >= 400` | final_step_148.png、final_step_158.png 及 MySQL 实查输出 |

---

## 7. 阻塞 / 冲突

- `[已确认]` **核心展示与联调无阻塞（无熔断）**。
- `[观察]` **冲突与环境偏差记录**：
  1. [prototype-brief.md](./prototype-brief.md) 第 8 节仍保留早期 `Q-01`/`Q-04` 待补口注释，而实际源码与联调确认相关页面及交互已补全；展示报告如实记录此历史表述差异，未改动 `prototype-brief.md`。
  2. 宿主机第三方组件 `WSPluginHost.exe` 占用 `8080`～`8083`，故两轮运行均以临时端口 `18090`～`18094` 完成等价启动验证；`chrome_devtools` 因本机未开 Chrome 远程调试不可用，由同为浏览器环境的 `webview_browser` 替代完成真实渲染验证。
  3. 仅在 Pass B 执行“勾选清空密钥点击保存”的单步脚本末尾收集请求 URL 时发生 1 次脚本工具异常（`SCRIPT_ERROR: r.url is not a function`），但随后一步直接重新读取 `/settings/models` 表格状态、控制台/网络错误并核查 MySQL 字段值（`api_key_ciphertext=NULL`、`api_key_masked=NULL`），确认业务结果已真实生效。

---

## 8. Mock / 模拟 / 限制

- `[已确认]` **零前端离线 Mock**：所有页面请求均经 Vite `/api` 代理直连真实 Gateway 与 4 个 Java 微服务。
- `[已确认]` **演练数据与外部模型边界**：主题库中的 2,800 条长三角岗位与 10,736 条质量记录来自用户上传的脱敏智联 2024 样本，技能标签抽取通过真实后台的**词典精确匹配**（`useModel=false`）产出，需求预测由内置统计模型 `LINEAR_TREND` 计算；前端现已具备 `/settings/models` 加密 API Key 配置能力并已通过浏览器与 MySQL 端到端联调（实际推理解密请求亦由 `ai-service` `ModelConfigAndLlmAdapterIntegrationTest` 搭配本地 Mock LLM HTTP 服务验证通过），孤立演示环境未连接外部商用付费大模型。
- `[已确认]` **桌面视口边界（依 `PD-03`）**：仅覆盖 `1440×900` 与 `1280×800`，未测试手机端窄屏或八维专项无障碍键盘读屏。

---

## 9. 待反馈问题

1. （`SCR-02` / `FLOW-02`）`/data/sources` 左右双栏布局下，右侧采集任务表在 `1280×800` 出现操作按钮“停用”右侧边缘轻微裁切，是否希望后续调整列宽或改为上下布局？
2. （`SCR-05` / `FLOW-04`）总览大屏目前展示 3 个核心数字 KPI、3 张 ECharts 图表和 2 张榜单表，字段维度、图例与交互筛选是否满足评审展示诉求？
3. （`SCR-09` & `SCR-10` / `FLOW-08`、`09`）课程体系资料查看与课程更新提交/审批采用同路由双页签承载，切换流转和文案提示（解耦提示、`expectedCurrentRevisionId` 基线说明）是否符合日常使用习惯？
4. （`SCR-15` / `FLOW-13` & `/settings/models`）`/settings/audit`（内表宽 `1070`）与 `/settings/models`（内表宽 `1100`）在 `1280×800` 下因侧栏占 `236px` 后右侧主区宽 `1044px`，表格最右侧列需要内表横向滚动才可看全，是否需要收窄列宽以适应 `1280` 无横向滚动条？

---

## 10. 原始反馈

| 反馈来源 | 发生时点 | 关联 SCR / FLOW / STATE | 原始反馈 | 记录方式（原话 / 忠实转述） | 上下文 / 限定 |
|---|---|---|---|---|---|
| 用户 | 第一轮展示前模式确认（2026-12-05 09:59） | 全局展示方案 | A | 原话 | 针对展示执行选项 A（`执行修改` 模式，先跑全流程只读展示并输出完整 `showcase-report.md` 草案等待授权写入）的直接确认。 |
| 用户 | `/settings/models` 实现完成后（2026-12-05 11:03） | `/settings/models`、全局展示报告 | 进行这个页面的联调并写showcasereport | 原话 | 授权执行新增模型与加密密钥配置页的真实全栈联调，并将结果写入 `showcase-report.md`。 |

---

## 11. 证据引用

- **上游文档与清单**：[prototype-plan.md](./prototype-plan.md)、[prototype-manifest.md](./prototype-manifest.md)、[prototype-brief.md](./prototype-brief.md)、[spec.md](./spec.md)、[plan.md](./plan.md)、db-design.md
- **浏览器实机截图基线（`webview_browser` `077b7541-d025-4938-adec-55c79d3bbbef`）**：
  - 第一轮全流程基线：final_step_138.png
  - 第二轮 `/settings/models` Pass A（`1440×900` / `1280×800`）：final_step_148.png（含 `step_148_shot_1_models_1440.png`、`step_148_shot_2_models_1280.png`）
  - 第二轮 `/settings/models` Pass B 终态清理登录页：final_step_158.png
- **加密与权限测试证据**：`ai-service` Maven 19/19 通过（[ApiKeyCipherTest.java](../backend/ai-service/src/test/java/io/github/chipsking/talentforecast/ai/infrastructure/security/ApiKeyCipherTest.java)、[AiSchemaFlywayIntegrationTest.java](../backend/ai-service/src/test/java/io/github/chipsking/talentforecast/ai/AiSchemaFlywayIntegrationTest.java)、[ModelConfigAndLlmAdapterIntegrationTest.java](../backend/ai-service/src/test/java/io/github/chipsking/talentforecast/ai/ModelConfigAndLlmAdapterIntegrationTest.java)）；`user-service` Maven 33/33 通过（[UserSchemaFlywayIntegrationTest.java](../backend/user-service/src/test/java/io/github/chipsking/talentforecast/user/UserSchemaFlywayIntegrationTest.java)）；前端 Vitest 9 文件 / 35 项测试通过（含 [models.spec.ts](../frontend/tests/unit/models.spec.ts)、[router.spec.ts](../frontend/tests/unit/router.spec.ts)）。
- **数据库与清理审计**：`talent-mysql` `ai_db.model_config_version` 密文格式与清空核查输出、测试行删除后基线表统计（`model_config_version=3`、`recruitment_posting=2800`）、端口清理核对（`LEFTOVER_PORTS=NONE`、`docker ps` 为空）。

---

## 12. 下一阶段建议

- 本文件 [showcase-report.md](./showcase-report.md) 已完成落盘，可正式移交**反馈归纳阶段**，结合第 6、9、10 节的实测观察决定是否推进 `1280×800` 下 `/data/sources`、`/settings/audit`、`/settings/models` 表格列宽自适应微调，以及后续在生产/测试环境填入真实商用模型 Endpoint 与 API Key。
