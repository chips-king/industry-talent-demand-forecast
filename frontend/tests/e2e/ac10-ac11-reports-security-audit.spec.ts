import fs from 'node:fs';
import { expect, test } from '@playwright/test';
import {
  attachErrorMonitor,
  E2E_ACCOUNTS,
  getVisibleDialog,
  loginAsRole,
  loginViaUi,
  logoutViaUi,
  openSidebarRoute
} from './helpers/auth';
import {
  cleanupReportsByTitlePrefix,
  cleanupSyntheticUsers
} from './helpers/teardown';

const RUN_TAG = `e2e_${Date.now()}`;
const REPORT_PREFIX = `${RUN_TAG}_report`;
const createdAccountKeys: string[] = [];
const createdOperationIds: string[] = [];

test.describe('AC-10 ~ AC-11: 报告编制导出与权限审计双人复核', () => {
  test.afterAll(() => {
    cleanupReportsByTitlePrefix(REPORT_PREFIX);
    cleanupSyntheticUsers(createdAccountKeys, createdOperationIds);
  });

  test('AC10 should generate regular sync report, export Word/PDF/Excel downloads, and validate AI summary model requirement', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    const reportTitle = `${REPORT_PREFIX}_年度分析报告`;

    await loginAsRole(page, request, 'analyst', '/dashboard');
    await openSidebarRoute(page, null, '分析与年度报告');
    await expect(page).toHaveURL(/\/reports/);

    // 1. 校验空标题拦截及启用 AI 摘要缺模型拦截
    await page.getByTestId('report-create-btn').click();
    await expect(page.getByTestId('reports-error')).toContainText('请输入报告标题');

    await page.getByTestId('report-title-input').fill(reportTitle);
    const aiSwitch = page.locator('.el-switch').first();
    await aiSwitch.click();
    await expect(page.getByTestId('report-model-select')).toBeVisible();
    await page.getByTestId('report-create-btn').click();
    await expect(page.getByTestId('reports-error')).toContainText('分析与年度报告摘要');

    // 2. 切回常规同步并生成报告
    await aiSwitch.click();
    const createRespPromise = page.waitForResponse(
      (r) => r.url().endsWith('/api/v1/reports') && r.request().method() === 'POST'
    );
    await page.getByTestId('report-create-btn').click();
    const createResp = await createRespPromise;
    expect(createResp.status()).toBe(201);
    const createdReport = (await createResp.json()) as { reportId: string };

    const reportRow = page.locator('tbody tr', { hasText: reportTitle });
    await expect(reportRow).toContainText('年度报告');
    await expect(reportRow).toContainText('已成功');
    await expect(page.getByTestId('report-detail-card')).toContainText(reportTitle);

    // 3. 依次导出 Word / PDF / Excel 并校验真实文件下载字节非空
    for (const [testIdPrefix, ext] of [
      ['export-docx', 'docx'],
      ['export-pdf', 'pdf'],
      ['export-xlsx', 'xlsx']
    ] as const) {
      const dlPromise = page.waitForEvent('download');
      await page.getByTestId(`${testIdPrefix}-${createdReport.reportId}`).click();
      const dl = await dlPromise;
      expect(dl.suggestedFilename()).toBe(`report-${createdReport.reportId}.${ext}`);
      const dlPath = await dl.path();
      expect(dlPath).toBeTruthy();
      expect(fs.statSync(dlPath!).size).toBeGreaterThan(0);
    }

    monitor.assertNoUnexpectedErrors();
  });

  test('AC11 should enforce login guard, role isolation, three-admin separation, two-person critical review without self-approval, and auditor CSV export', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);

    // 1. 未登录守卫重定向与错误密码拒绝
    await page.goto('/dashboard');
    await expect(page).toHaveURL(/\/login\?redirect=(?:%2F|\/)dashboard/);

    await page.getByTestId('login-account').fill('analyst');
    await page.getByTestId('login-password').fill('WrongPass123!');
    await page.getByTestId('login-submit').click();
    await expect(page.getByTestId('login-error')).toBeVisible();

    // 2. 通过 secadmin 获取 TEACHER 角色 ID，并由 admin 创建隔离测试账号
    const secLoginResp = await request.post('/api/v1/auth/login', {
      data: E2E_ACCOUNTS.secadmin
    });
    expect(secLoginResp.ok()).toBe(true);
    const secSession = (await secLoginResp.json()) as { accessToken: string };
    const rolesResp = await request.get('/api/v1/roles', {
      headers: { Authorization: `Bearer ${secSession.accessToken}` }
    });
    expect(rolesResp.ok()).toBe(true);
    const roleList = (await rolesResp.json()) as Array<{ roleId: string; roleCode: string }>;
    const teacherRoleId = roleList.find((r) => r.roleCode === 'TEACHER')!.roleId;

    const testAccountKey = `${RUN_TAG}_u`;
    createdAccountKeys.push(testAccountKey);

    await loginViaUi(page, E2E_ACCOUNTS.admin.accountKey, E2E_ACCOUNTS.admin.password);
    await expect(page).toHaveURL(/\/settings\/users/);
    await expect(page.getByTestId('roles-access-denied')).toContainText('无角色查看权限');

    const adminSession = await page.evaluate(() =>
      JSON.parse(sessionStorage.getItem('talent_forecast_session') || '{}')
    );
    const createUserResp = await request.post('/api/v1/users', {
      headers: { Authorization: `Bearer ${adminSession.accessToken}` },
      data: {
        accountKey: testAccountKey,
        displayName: `E2E临时用户_${RUN_TAG}`,
        password: 'TempPass@123',
        roleIds: [teacherRoleId]
      }
    });
    expect(createUserResp.status()).toBe(201);

    await page.reload();
    const targetUserRow = page.locator('.el-table').first().locator('tr', { hasText: testAccountKey });
    await expect(targetUserRow).toContainText('课程教师');
    await expect(targetUserRow).toContainText('启用');

    // 3. admin 发起账号停用（命中双人复核）并尝试自审（必须拦截）
    const disableRespPromise = page.waitForResponse(
      (r) => r.url().includes('/api/v1/users/') && r.request().method() === 'PUT'
    );
    await targetUserRow.getByRole('button', { name: '停用' }).click();
    const disableResp = await disableRespPromise;
    expect(disableResp.status()).toBe(202);
    const op = (await disableResp.json()) as { operationId: string };
    createdOperationIds.push(op.operationId);

    const opsCard = page.getByTestId('critical-ops-card');
    await expect(opsCard).toContainText('账号停用');
    await expect(opsCard).toContainText('待审批');

    await page.getByTestId(`critical-approve-${op.operationId}`).click();
    await expect(page.getByTestId('users-error')).toContainText('禁止自审');

    // 4. 退出登录并验证会话撤销；切换 secadmin 验证角色策略可见并独立完成复核
    await logoutViaUi(page);
    await page.goto('/settings/users');
    await expect(page).toHaveURL(/\/login/);

    await loginViaUi(page, E2E_ACCOUNTS.secadmin.accountKey, E2E_ACCOUNTS.secadmin.password);
    await expect(page).toHaveURL(/\/settings\/users/);
    await expect(page.getByTestId('roles-access-denied')).toHaveCount(0);
    await expect(page.locator('.el-card', { hasText: '角色权限与数据范围策略' })).toContainText('安全管理员');

    await page.getByTestId(`critical-approve-${op.operationId}`).click();
    await expect(page.getByTestId('users-notice')).toContainText('已执行');
    await expect(
      page.locator('.el-table').first().locator('tr', { hasText: testAccountKey })
    ).toContainText('停用');
    await logoutViaUi(page);

    // 5. auditor 登录验证三员只读隔离、审计列表全中文与 CSV 导出
    await loginViaUi(page, E2E_ACCOUNTS.auditor.accountKey, E2E_ACCOUNTS.auditor.password);
    await expect(page).toHaveURL(/\/settings\/audit/);
    await expect(page.locator('.el-menu-item')).toHaveCount(1);
    await expect(page.locator('.el-table').first()).toContainText('用户登录');
    await expect(page.locator('.el-table').first()).toContainText('停用账号');
    await expect(page.locator('.el-table').first()).toContainText('产业数据服务');
    await expect(page.locator('.el-table').first()).toContainText('成功');

    const auditDlPromise = page.waitForEvent('download');
    await page.getByTestId('audit-export-btn').click();
    const auditDl = await auditDlPromise;
    expect(auditDl.suggestedFilename()).toBe('audit-events.csv');
    const auditPath = await auditDl.path();
    expect(auditPath).toBeTruthy();
    expect(fs.statSync(auditPath!).size).toBeGreaterThan(0);

    monitor.assertNoUnexpectedErrors();
  });
});
