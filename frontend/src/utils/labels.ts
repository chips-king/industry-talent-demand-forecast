function mapLabel(dict: Record<string, string>, code: string | null | undefined, fallback = '-'): string {
  if (!code || !code.trim()) {
    return fallback;
  }
  const normalized = code.trim();
  return dict[normalized] ?? dict[normalized.toUpperCase()] ?? normalized;
}

const STATE_LABELS: Record<string, string> = {
  ACTIVE: '启用',
  DISABLED: '停用',
  PAUSED: '已暂停',
  MERGED: '已归并',
  QUEUED: '排队中',
  RUNNING: '执行中',
  SUCCEEDED: '已成功',
  FAILED: '已失败',
  COMPLETED: '已完成',
  PENDING: '待审批',
  APPROVED: '已批准',
  CONFIRMED: '已确认',
  REJECTED: '已退回',
  EXECUTED: '已执行',
  CANCELLED: '已取消',
  AI_EXTRACTED: 'AI 抽取',
  MANUAL_CONFIRMED: '人工确认',
  MANUAL_REJECTED: '人工驳回',
  DICT_MATCHED: '词典匹配'
};

const ROLE_LABELS: Record<string, string> = {
  SYSTEM_ADMIN: '系统管理员',
  SYS_ADMIN: '系统管理员',
  SECURITY_ADMIN: '安全管理员',
  SEC_ADMIN: '安全管理员',
  AUDITOR: '审计员',
  PROGRAM_DIRECTOR: '专业负责人',
  TEACHER: '课程教师',
  DATA_ANALYST: '数据分析员'
};

const PERMISSION_LABELS: Record<string, string> = {
  'user:read': '查看账号',
  'user:create': '创建账号',
  'user:disable': '停用账号',
  'role:read': '查看角色',
  'role:assign': '分配角色',
  'access_policy:write': '调整权限策略',
  'system_config:read': '查看系统参数',
  'system_config:write': '修改系统参数',
  'critical_operation:read': '查看关键操作',
  'critical_operation:initiate': '发起关键操作',
  'critical_operation:review': '复核关键操作',
  'audit:read': '查看审计日志',
  'audit:export': '导出审计报表',
  'dashboard:read': '查看产业大屏',
  'data_source:read': '查看数据源',
  'data_source:write': '管理数据源',
  'ingestion:read': '查看采集任务',
  'ingestion:write': '发起采集导入',
  'quality:read': '查看质量台账',
  'quality:write': '处置质量事件',
  'posting:read': '查看招聘数据',
  'posting:merge': '复核岗位归并',
  'skill:read': '查看技能分析',
  'skill:write': '管理技能与抽取',
  'model_config:read': '查看模型配置',
  'model_config:write': '管理模型与密钥',
  'forecast:read': '查看需求预测',
  'forecast:write': '发起预测与评估',
  'report:read': '查看分析报告',
  'report:write': '编制分析报告',
  'report:export': '导出分析报告',
  'program_adjustment:read': '查看专业调整',
  'program_adjustment:write': '提交专业调整',
  'program_adjustment:review': '审阅专业调整',
  'curriculum:read': '查看课程体系',
  'curriculum:write': '管理课程体系',
  'course:read': '查看课程资料',
  'course_revision:write': '发布课程版本',
  'course_submission:read': '查看更新建议',
  'course_submission:write': '提交更新建议',
  'course_submission:review': '审批更新建议',
  'practice_project:read': '查看实践项目',
  'practice_project:write': '管理实践项目',
  'resource:download': '下载教学资源'
};

const SERVICE_LABELS: Record<string, string> = {
  'user-service': '用户权限服务',
  'data-service': '产业数据服务',
  'ai-service': 'AI 模型服务',
  'curriculum-service': '教学业务服务',
  'gateway-service': 'API 网关'
};

const AUDIT_EVENT_LABELS: Record<string, string> = {
  LOGIN: '用户登录',
  USER_LOGIN_SUCCESS: '用户登录',
  LOGOUT: '退出登录',
  PASSWORD_CHANGE: '修改密码',
  USER_CREATE: '创建账号',
  USER_UPDATE: '更新账号',
  ACCOUNT_DISABLE: '停用账号',
  USER_DISABLE: '停用账号',
  ROLE_ASSIGNMENT: '分配角色',
  ACCESS_POLICY_UPDATE: '调整权限策略',
  SYSTEM_CONFIG_UPDATE: '更新系统参数',
  CRITICAL_OPERATION_INITIATED: '发起关键操作',
  CRITICAL_OPERATION_REVIEWED: '复核关键操作',
  CRITICAL_OPERATION_EXECUTED: '执行关键操作',
  CRITICAL_OPERATION_REJECTED: '驳回关键操作',
  INGESTION_BATCH_SUCCEEDED: '采集批次成功',
  INGESTION_BATCH_FAILED: '采集批次失败',
  POSTING_MERGE_REVIEW: '岗位归并复核',
  SKILL_EXTRACTION_DICT: '词典技能抽取',
  SKILL_EXTRACTION_MODEL: '模型技能抽取',
  SKILL_EXTRACTION_EMPTY: '技能抽取空结果',
  SKILL_EXTRACTION_JOB_SUCCEEDED: '批量技能抽取成功',
  POSTING_SKILL_CORRECTION: '人工校正技能',
  FORECAST_RUN_SUCCEEDED: '需求预测完成',
  REPORT_CREATED: '生成常规报告',
  REPORT_AI_SUMMARY_SUCCEEDED: 'AI 摘要报告成功',
  REPORT_AI_SUMMARY_FAILED: 'AI 摘要报告失败',
  REPORT_EXPORTED: '导出分析报告',
  CURRICULUM_REGISTER: '登记课程体系',
  COURSE_REVISION_CREATE: '发布课程版本',
  COURSE_RESOURCE_DOWNLOAD: '下载课程资料',
  COURSE_SUBMISSION_CREATE: '提交课程建议',
  COURSE_SUBMISSION_REVIEW: '审批课程建议',
  PROGRAM_ADJUSTMENT_CREATE: '提交专业调整',
  PROGRAM_ADJUSTMENT_REVIEW: '审阅专业调整',
  PRACTICE_PROJECT_CREATE: '登记实践项目',
  PRACTICE_RESOURCE_DOWNLOAD: '下载实践资源'
};

const RESULT_LABELS: Record<string, string> = {
  SUCCESS: '成功',
  FAILURE: '失败',
  FAILED: '失败',
  DENIED: '拒绝',
  FORBIDDEN: '拒绝',
  REJECTED: '已驳回',
  PENDING: '处理中'
};

const CRITICAL_OP_LABELS: Record<string, string> = {
  ACCOUNT_DISABLE: '账号停用',
  USER_DISABLE: '账号停用',
  ROLE_ASSIGNMENT: '角色分配变更',
  ACCESS_POLICY_UPDATE: '角色权限策略变更'
};

const TARGET_TYPE_LABELS: Record<string, string> = {
  USER: '用户账号',
  ROLE: '角色策略',
  CUSTOM: '自定义对象',
  TARGET: '目标对象'
};

const CHANNEL_LABELS: Record<string, string> = {
  TEMPLATE: '模板导入',
  API: '接口接入',
  MANUAL: '手工补录',
  CRAWLER: '合规采集'
};

const INGESTION_METHOD_LABELS: Record<string, string> = {
  TEMPLATE_IMPORT: '模板文件导入',
  API: '上游接口接入',
  API_CONNECTOR: '上游接口接入',
  SCHEDULED: '定时调度采集',
  MANUAL: '手工补录',
  MANUAL_ENTRY: '手工补录',
  INCREMENTAL: '游标增量采集'
};

const QUALITY_RULE_LABELS: Record<string, string> = {
  OUT_OF_SCOPE_REGION: '超范围地区',
  OUT_OF_SCOPE_INDUSTRY: '超范围行业',
  MISSING_SALARY: '薪资缺失',
  MISSING_REQUIRED: '必填字段缺失',
  MISSING_PUBLISHED_DATE: '发布日期缺失',
  SUSPECTED_DUPLICATE: '疑似重复记录',
  FORMAT_ANOMALY: '格式异常',
  SCORE_EVALUATION: '规则扣分评估'
};

const QUALITY_EVENT_LABELS: Record<string, string> = {
  ISOLATED: '隔离留存',
  DETECTED: '规则检出',
  QUALITY_CHECK: '质量评分检测',
  SCORED: '已评分',
  UNSCORED_NO_BASIS: '缺依据留空',
  RESOLVED: '已处置解决',
  IGNORED: '已忽略'
};

const EDUCATION_LABELS: Record<string, string> = {
  UNLIMITED: '不限',
  BELOW_HIGH_SCHOOL: '初中及以下',
  HIGH_SCHOOL: '高中/中专',
  VOCATIONAL: '中职/技校',
  JUNIOR_COLLEGE: '大专',
  BACHELOR: '本科',
  MASTER: '硕士',
  DOCTOR: '博士',
  EMBA: 'EMBA/MBA',
  UNKNOWN: '未注明'
};

const EXPERIENCE_LABELS: Record<string, string> = {
  UNLIMITED: '经验不限',
  NO_EXP: '无经验/应届',
  LT_1_YEAR: '1年以内',
  '1_3_YEARS': '1-3年',
  '3_5_YEARS': '3-5年',
  '5_10_YEARS': '5-10年',
  GT_10_YEARS: '10年以上',
  UNKNOWN: '未注明'
};

const SKILL_KIND_LABELS: Record<string, string> = {
  PROFESSIONAL_SKILL: '专业技能',
  DEV_TOOL: '开发工具',
  ENGINEERING_ABILITY: '工程能力',
  ENGINEERING_CAPABILITY: '工程能力',
  AI_CAPABILITY: 'AI 能力'
};

const CAPABILITY_LABELS: Record<string, string> = {
  SKILL_EXTRACTION: '岗位技能抽取',
  SKILL_TAG_MAPPING: '技能标签归一化建议',
  FIELD_MAPPING: '异构样本字段映射建议',
  REPORT_SUMMARY: '分析与年度报告摘要',
  DEMAND_FORECAST: '人才需求基线预测'
};

const FORECAST_ALERT_LABELS: Record<string, string> = {
  SURGE: '需求激增预警',
  SURGE_ALERT: '需求激增预警',
  DROP: '需求骤降预警',
  DROP_ALERT: '需求骤降预警',
  SIGNIFICANT_GROWTH: '显著增长预警'
};

const REPORT_KIND_LABELS: Record<string, string> = {
  ANNUAL: '年度报告',
  REGULAR: '常规分析'
};

const STAGE_LABELS: Record<string, string> = {
  REQUIREMENTS: '需求分析',
  DESIGN: '系统设计',
  IMPLEMENTATION: '编码实现',
  TESTING: '测试验证',
  DEPLOYMENT_OPS: '部署运维'
};

export function formatStateCode(code: string | null | undefined): string {
  return mapLabel(STATE_LABELS, code);
}

export function formatRoleCode(code: string | null | undefined): string {
  return mapLabel(ROLE_LABELS, code);
}

export function formatPermissionCode(code: string | null | undefined): string {
  if (!code || !code.trim()) return '-';
  const trimmed = code.trim();
  return PERMISSION_LABELS[trimmed] ?? trimmed;
}

export function formatPermissionList(codes: string[] | null | undefined): string {
  if (!codes || codes.length === 0) return '-';
  return codes.map((c) => formatPermissionCode(c)).join('、');
}

export function formatServiceName(code: string | null | undefined): string {
  if (!code || !code.trim()) return '-';
  const trimmed = code.trim();
  return SERVICE_LABELS[trimmed] ?? trimmed;
}

export function formatAuditEventType(code: string | null | undefined): string {
  return mapLabel(AUDIT_EVENT_LABELS, code);
}

export function formatResultCode(code: string | null | undefined): string {
  return mapLabel(RESULT_LABELS, code);
}

export function formatCriticalOperationType(code: string | null | undefined): string {
  return mapLabel(CRITICAL_OP_LABELS, code);
}

export function formatTargetType(code: string | null | undefined): string {
  return mapLabel(TARGET_TYPE_LABELS, code);
}

export function formatChannel(code: string | null | undefined): string {
  return mapLabel(CHANNEL_LABELS, code);
}

export function formatIngestionMethod(code: string | null | undefined): string {
  return mapLabel(INGESTION_METHOD_LABELS, code);
}

export function formatQualityRuleCode(code: string | null | undefined): string {
  return mapLabel(QUALITY_RULE_LABELS, code);
}

export function formatQualityEventType(code: string | null | undefined): string {
  return mapLabel(QUALITY_EVENT_LABELS, code);
}

export function formatEducationCode(code: string | null | undefined): string {
  return mapLabel(EDUCATION_LABELS, code);
}

export function formatExperienceCode(code: string | null | undefined): string {
  return mapLabel(EXPERIENCE_LABELS, code);
}

export function formatSkillKindCode(code: string | null | undefined): string {
  return mapLabel(SKILL_KIND_LABELS, code);
}

export function formatCapabilityCode(code: string | null | undefined): string {
  return mapLabel(CAPABILITY_LABELS, code);
}

export function formatForecastAlertCode(code: string | null | undefined): string {
  return mapLabel(FORECAST_ALERT_LABELS, code);
}

export function formatReportKind(code: string | null | undefined): string {
  return mapLabel(REPORT_KIND_LABELS, code);
}

export function formatStageCode(code: string | null | undefined): string {
  return mapLabel(STAGE_LABELS, code);
}
