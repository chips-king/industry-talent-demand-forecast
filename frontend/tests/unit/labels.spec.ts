import { describe, expect, it } from 'vitest';
import {
  formatAuditEventType,
  formatCapabilityCode,
  formatChannel,
  formatCriticalOperationType,
  formatEducationCode,
  formatExperienceCode,
  formatForecastAlertCode,
  formatIngestionMethod,
  formatPermissionCode,
  formatPermissionList,
  formatQualityEventType,
  formatQualityRuleCode,
  formatReportKind,
  formatResultCode,
  formatRoleCode,
  formatServiceName,
  formatSkillKindCode,
  formatStageCode,
  formatStateCode,
  formatTargetType
} from '@/utils/labels';

describe('labels Chinese localization mapping', () => {
  it('maps core states, roles, permissions, services, and audit events', () => {
    expect(formatStateCode('ACTIVE')).toBe('启用');
    expect(formatStateCode('SUCCEEDED')).toBe('已成功');
    expect(formatStateCode('PENDING')).toBe('待审批');
    expect(formatRoleCode('DATA_ANALYST')).toBe('数据分析员');
    expect(formatRoleCode('PROGRAM_DIRECTOR')).toBe('专业负责人');
    expect(formatPermissionCode('model_config:write')).toBe('管理模型与密钥');
    expect(formatPermissionList(['user:read', 'audit:export'])).toBe('查看账号、导出审计报表');
    expect(formatServiceName('data-service')).toBe('产业数据服务');
    expect(formatAuditEventType('USER_LOGIN_SUCCESS')).toBe('用户登录');
    expect(formatAuditEventType('POSTING_MERGE_REVIEW')).toBe('岗位归并复核');
    expect(formatResultCode('SUCCESS')).toBe('成功');
    expect(formatCriticalOperationType('ACCOUNT_DISABLE')).toBe('账号停用');
    expect(formatTargetType('USER')).toBe('用户账号');
  });

  it('maps governance, posting, skill, forecast, report, and teaching codes', () => {
    expect(formatChannel('TEMPLATE')).toBe('模板导入');
    expect(formatIngestionMethod('TEMPLATE_IMPORT')).toBe('模板文件导入');
    expect(formatQualityRuleCode('OUT_OF_SCOPE_REGION')).toBe('超范围地区');
    expect(formatQualityEventType('UNSCORED_NO_BASIS')).toBe('缺依据留空');
    expect(formatEducationCode('BACHELOR')).toBe('本科');
    expect(formatExperienceCode('1_3_YEARS')).toBe('1-3年');
    expect(formatSkillKindCode('ENGINEERING_ABILITY')).toBe('工程能力');
    expect(formatCapabilityCode('REPORT_SUMMARY')).toBe('分析与年度报告摘要');
    expect(formatForecastAlertCode('SURGE')).toBe('需求激增预警');
    expect(formatReportKind('ANNUAL')).toBe('年度报告');
    expect(formatStageCode('DEPLOYMENT_OPS')).toBe('部署运维');
  });

  it('falls back safely on empty or unknown codes', () => {
    expect(formatStateCode(null)).toBe('-');
    expect(formatStateCode('   ')).toBe('-');
    expect(formatAuditEventType('CUSTOM_EVENT_X')).toBe('CUSTOM_EVENT_X');
    expect(formatPermissionList([])).toBe('-');
  });
});
