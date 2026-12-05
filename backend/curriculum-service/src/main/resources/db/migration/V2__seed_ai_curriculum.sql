-- Seed 1 complete AI-collaborative Software Engineering curriculum system + 3 core courses + 9 knowledge/skill points (T-M4-03 / AC-07)
INSERT INTO program (program_code, program_name, direction_name)
VALUES ('SE_AI', '软件工程', 'AI 协同开发方向');

SET @prog_id = (SELECT id FROM program WHERE program_code = 'SE_AI' LIMIT 1);

INSERT INTO curriculum_scheme (program_id, scheme_name, scheme_version)
VALUES (@prog_id, 'AI 协同软件工程课程体系（2026 版）', '2026.1');

SET @scheme_id = (SELECT id FROM curriculum_scheme WHERE program_id = @prog_id AND scheme_version = '2026.1' LIMIT 1);

INSERT INTO course (course_code, course_name, state_code) VALUES
    ('SE-AI-101', 'AI 工程基础与提示词工程', 'ACTIVE'),
    ('SE-AI-201', '智能化软件设计与微服务架构', 'ACTIVE'),
    ('SE-AI-301', 'AI 协同软件测试与智能运维', 'ACTIVE');

INSERT INTO curriculum_course (scheme_id, course_id)
SELECT @scheme_id, id FROM course WHERE course_code IN ('SE-AI-101', 'SE-AI-201', 'SE-AI-301');

INSERT INTO course_revision (course_id, source_submission_id, revision_no, content, effective_at)
SELECT id, NULL, 1,
       '{"summary":"面向长三角 IT 服务业的 AI 工程化与结构化提示词设计基础课程。","syllabus":"模块1：大模型接口协议；模块2：JSON Schema 约束生成；模块3：领域知识库与 RAG 协同。","resources":[{"resourceKey":"syllabus-se-ai-101","fileName":"SE-AI-101-教学大纲.md","contentType":"text/markdown; charset=UTF-8","inlineContent":"# SE-AI-101 AI 工程基础与提示词工程\\n\\n## 课程目标\\n掌握面向生产软件系统的结构化提示词设计与模型评测方法。\\n"}]}',
       CURRENT_TIMESTAMP(6)
FROM course WHERE course_code = 'SE-AI-101';

INSERT INTO course_revision (course_id, source_submission_id, revision_no, content, effective_at)
SELECT id, NULL, 1,
       '{"summary":"聚焦 Spring Cloud 微服务架构与 AI 辅助设计评审的工程实践课程。","syllabus":"模块1：领域驱动建模；模块2：异步消息队列与幂等设计；模块3：多服务安全治理与三员分立。","resources":[{"resourceKey":"syllabus-se-ai-201","fileName":"SE-AI-201-教学大纲.md","contentType":"text/markdown; charset=UTF-8","inlineContent":"# SE-AI-201 智能化软件设计与微服务架构\\n\\n## 课程目标\\n掌握高可靠微服务拆分、异步解耦与 AI 辅助架构审查实践。\\n"}]}',
       CURRENT_TIMESTAMP(6)
FROM course WHERE course_code = 'SE-AI-201';

INSERT INTO course_revision (course_id, source_submission_id, revision_no, content, effective_at)
SELECT id, NULL, 1,
       '{"summary":"覆盖契约测试、大模型评估基线与可观测运维的综合实训课程。","syllabus":"模块1：TDD 与 Testcontainers 容器测试；模块2：时间序列基线评估 MAE；模块3：容器化部署与备份恢复演练。","resources":[{"resourceKey":"syllabus-se-ai-301","fileName":"SE-AI-301-教学大纲.md","contentType":"text/markdown; charset=UTF-8","inlineContent":"# SE-AI-301 AI 协同软件测试与智能运维\\n\\n## 课程目标\\n建立测试先行的质量保障体系与智能运维可观测链路。\\n"}]}',
       CURRENT_TIMESTAMP(6)
FROM course WHERE course_code = 'SE-AI-301';

UPDATE course c
JOIN course_revision r ON r.course_id = c.id AND r.revision_no = 1
SET c.current_revision_id = r.id
WHERE c.course_code IN ('SE-AI-101', 'SE-AI-201', 'SE-AI-301');

INSERT INTO knowledge_skill_point (course_revision_id, point_name, content)
SELECT r.id, kp.point_name, kp.content
FROM course c
JOIN course_revision r ON r.course_id = c.id AND r.revision_no = 1
JOIN (
    SELECT 'SE-AI-101' AS cc, '结构化提示词契约' AS point_name, '使用 JSON Schema 严格约束模型输出字段与缺失处理' AS content UNION ALL
    SELECT 'SE-AI-101', '模型参数与超时治理', '配置超时重试与密钥隔离，防止生产级凭证泄漏' UNION ALL
    SELECT 'SE-AI-101', '岗位文本信息抽取', '从招聘文本提取标准技能、工具与工程能力并回溯原文引文' UNION ALL
    SELECT 'SE-AI-201', '微服务领域边界划分', '依据数据与变更频率拆分服务边界与幂等接口契约' UNION ALL
    SELECT 'SE-AI-201', '消息队列异步削峰', '使用 RocketMQ 处理长耗时批任务并支持幂等投递与状态追踪' UNION ALL
    SELECT 'SE-AI-201', '三员分立与双人复核', '关键安全操作实施发起与独立复核分离及会话淘汰' UNION ALL
    SELECT 'SE-AI-301', '测试驱动开发与容器集成', '基于真实 MySQL 与 Redis 容器验证端到端数据一致性' UNION ALL
    SELECT 'SE-AI-301', '时间序列基线与 MAE 评估', '使用留出法检验预测模型平均绝对误差并设置 ±20% 预警' UNION ALL
    SELECT 'SE-AI-301', '备份恢复演练与审计追踪', '周期备份逻辑库与本地资源文件，验证全链路审计可追溯性'
) kp ON kp.cc = CAST(c.course_code AS CHAR);
