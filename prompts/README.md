# 对话提示词与工程 Prompt 归档（`prompts/`）

本目录用于归档人机协作研发过程中使用的全部**用户侧对话提示词**与**可复用工程 Prompt 模板**，与系统业务侧调用大模型所用的提示词规格文档（[docs/ai-prompts.md](../docs/ai-prompts.md)，T-01 ~ T-06）相互独立、职责分离。

---

## 目录结构

- [conversations/](./conversations/)：按会话 ID 导出的完整用户输入时间线（已完成按 `step_index` 去重、`/compact` 过滤及本机隐私路径脱敏）
- [templates/](./templates/)：从会话记录中完整拆出的可复用结构化工程 Prompt 模板（共 8 份）
- [export-prompts.ps1](./export-prompts.ps1)：可重复执行的 PowerShell 导出脚本（UTF-8 无 BOM、LF 换行）

---

## 已导出会话清单

| 会话 ID | 时间范围（+08:00） | 原始条数 | 去重后条数 | 跳过 `/compact` | 实际导出 | 隐私脱敏 | 导出文件 |
|---|---|---|---|---|---|---|---|
| `f8f0cef5-3725-4dd3-bcc1-89a4b31ad223` | `2026-11-30 22:52:15` ~ `2026-12-11 13:22:28` | 80 | 73 | 4 | 69 | 2 | [f8f0cef5-3725-4dd3-bcc1-89a4b31ad223.md](./conversations/f8f0cef5-3725-4dd3-bcc1-89a4b31ad223.md) |
| `621383ba-98fc-4fe6-8b17-bc174f5519b8` | `2026-12-11 13:28:42` ~ `2026-12-11 18:48:45` | 11 | 11 | 0 | 11 | 0 | [621383ba-98fc-4fe6-8b17-bc174f5519b8.md](./conversations/621383ba-98fc-4fe6-8b17-bc174f5519b8.md) |

---

## 可复用模板清单

| 编号 | 模板主题 | 版本 | 来源会话 / Step | 文件 |
|---|---|---|---|---|
| 01 | 任务实现 Prompt | 3.3 | `f8f0cef5` / Step 1694 | [01-task-implementation-prompt-v3.3.md](./templates/01-task-implementation-prompt-v3.3.md) |
| 02 | 前端原型创建 Prompt | 1.0 | `f8f0cef5` / Step 2810 | [02-frontend-prototype-create-v1.0.md](./templates/02-frontend-prototype-create-v1.0.md) |
| 03 | 前端原型展示 Prompt | 1.0 | `f8f0cef5` / Step 2993 | [03-frontend-prototype-showcase-v1.0.md](./templates/03-frontend-prototype-showcase-v1.0.md) |
| 04 | 前端原型反馈归纳 Prompt | 1.0 | `f8f0cef5` / Step 3277 | [04-frontend-prototype-feedback-v1.0.md](./templates/04-frontend-prototype-feedback-v1.0.md) |
| 05 | 前端原型调整 Prompt | 1.0 | `f8f0cef5` / Step 3394 | [05-frontend-prototype-adjust-v1.0.md](./templates/05-frontend-prototype-adjust-v1.0.md) |
| 06 | Playwright E2E SDD Prompt | 1.2 | `f8f0cef5` / Step 3633 | [06-playwright-e2e-sdd-prompt-v1.2.md](./templates/06-playwright-e2e-sdd-prompt-v1.2.md) |
| 07 | 基于 Java 技术栈的现有系统容器化打包 Prompt | 2.0 | `621383ba` / Step 0 | [07-java-containerization-dockerfile-v2.0.md](./templates/07-java-containerization-dockerfile-v2.0.md) |
| 08 | 用于 Vue 前端项目容器化打包 Prompt | 2.0 | `621383ba` / Step 91 | [08-vue-containerization-dockerfile-v2.0.md](./templates/08-vue-containerization-dockerfile-v2.0.md) |

---

## 如何继续导出提示词

Antigravity 会在本地自动将每段会话记录写入以下路径（UTF-8 JSONL 格式）：

```text
%USERPROFILE%\.gemini\antigravity\brain\<conversation-id>\.system_generated\logs\transcript_full.jsonl
```

在仓库根目录执行以下命令即可导出任意会话 ID 的全部提示词（也可传入多个 ID）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\prompts\export-prompts.ps1 -ConversationIds <conversation-id>
```

脚本默认会自动完成以下处理：
1. 筛选 `source == "USER_EXPLICIT"` 且 `type == "USER_INPUT"` 的条目，提取 `<USER_REQUEST>` 正文并转换为北京时间（`+08:00`）。
2. 按 `step_index` 对同一步骤的重复提交/重试记录去重，保留最后一次提交内容。
3. 默认跳过纯 `/compact` 指令（如需保留可加 `-IncludeCompact` 开关）。
4. 自动将包含 `xwechat_files` 的本机路径和 `wxid_*` 标识替换为 `<REDACTED_LOCAL_WECHAT_FILE>` 与 `<REDACTED_WXID>`。
5. 以 UTF-8（无 BOM）+ LF 换行符输出到 `prompts/conversations/<conversation-id>.md`。
