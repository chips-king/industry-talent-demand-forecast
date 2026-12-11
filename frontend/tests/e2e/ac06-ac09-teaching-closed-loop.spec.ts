import fs from 'node:fs';
import { expect, test } from '@playwright/test';
import {
  attachErrorMonitor,
  getVisibleDialog,
  loginAsRole,
  openSidebarRoute
} from './helpers/auth';
import { cleanupTeachingArtifacts } from './helpers/teardown';

const RUN_TAG = `e2e_${Date.now()}`;
const ISOLATED_YEAR = 2033;
const ADJUSTMENT_PREFIX = `${RUN_TAG}_建议_`;
const SUBMISSION_PREFIX = `${RUN_TAG}_sub`;
const PROJECT_PREFIX = `${RUN_TAG}_proj`;

let targetProgramId = '';
let targetCourseId = '';
const createdRevisionIds: string[] = [];

test.describe('AC-06 ~ AC-09: 专业调整、课程体系与审批、实践项目全环节', () => {
  test.beforeAll(async ({ request }) => {
    const loginResp = await request.post('/api/v1/auth/login', {
      data: { accountKey: 'director', password: process.env.E2E_PASSWORD || 'Admin@123456' }
    });
    expect(loginResp.ok()).toBe(true);
    const { accessToken } = (await loginResp.json()) as { accessToken: string };
    const curriculaResp = await request.get('/api/v1/curricula', {
      headers: { Authorization: `Bearer ${accessToken}` }
    });
    expect(curriculaResp.ok()).toBe(true);
    const curricula = (await curriculaResp.json()) as Array<{
      programId: string;
      courses: Array<{ courseId: string }>;
    }>;
    targetProgramId = curricula[0].programId;
    targetCourseId = curricula[0].courses[0].courseId;
  });

  test.afterAll(() => {
    cleanupTeachingArtifacts({
      deliveryYear: ISOLATED_YEAR,
      adjustmentSuggestionPrefix: ADJUSTMENT_PREFIX,
      projectNamePrefix: PROJECT_PREFIX,
      submissionPrefix: SUBMISSION_PREFIX,
      courseId: targetCourseId,
      createdRevisionIds,
      revisionContentMarker: RUN_TAG
    });
  });

  test('AC6 should confirm 4 program adjustments in isolated year until annual target is met', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    await loginAsRole(page, request, 'director', '/teaching/programs');

    // 切换到隔离年度 2033 核查初始未达标
    const summaryCard = page.getByTestId('annual-summary');
    await summaryCard.locator('input[role="spinbutton"]').fill(String(ISOLATED_YEAR));
    await summaryCard.getByRole('button', { name: '刷新核查' }).click();
    await expect(page.getByTestId('annual-target-tag')).toContainText('未达年度要求');

    // 新增 4 条调整建议并逐条确认（+1 条退回用于核对不计入）
    for (let i = 1; i <= 5; i++) {
      await page.getByTestId('open-create-adjustment-btn').click();
      const dlg = await getVisibleDialog(page, '提交年度专业调整建议');
      await dlg.locator('.el-form-item', { hasText: '专业标识' }).locator('input').fill(targetProgramId);
      await dlg.locator('.el-form-item', { hasText: '交付年度' }).locator('input[role="spinbutton"]').fill(String(ISOLATED_YEAR));
      await dlg
        .locator('.el-form-item', { hasText: '建议内容' })
        .locator('textarea')
        .fill(`${RUN_TAG}_建议_${i}`);
      await dlg.getByRole('button', { name: '提交' }).click();
      await expect(dlg).toBeHidden();

      const row = page.locator('tbody tr', { hasText: `${RUN_TAG}_建议_${i}` });
      await expect(row).toContainText('待审批');
      if (i <= 4) {
        await row.locator('[data-testid^="confirm-adj-"]').click();
        await expect(row).toContainText('已确认');
      } else {
        await row.locator('[data-testid^="reject-adj-"]').click();
        await expect(row).toContainText('已退回');
      }
    }

    await expect(page.getByTestId('annual-target-tag')).toContainText('已达年度 ≥4 项要求');

    monitor.assertNoUnexpectedErrors();
  });

  test('AC7 should allow teacher to view curriculum knowledge points and download authorized course resource without publish button', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    await loginAsRole(page, request, 'teacher', '/teaching/courses');

    await expect(page.getByTestId('course-detail-card')).toBeVisible();
    await expect(page.getByTestId('publish-revision-btn')).toHaveCount(0);
    await expect(page.locator('.el-table').first().locator('tbody tr')).toHaveCount(3);

    const downloadPromise = page.waitForEvent('download');
    await page.locator('[data-testid^="download-course-res-"]').first().click();
    const download = await downloadPromise;
    const filePath = await download.path();
    expect(filePath).toBeTruthy();
    expect(fs.statSync(filePath!).size).toBeGreaterThan(0);

    monitor.assertNoUnexpectedErrors();
  });

  test('AC8 should complete teacher submit, director reject, linked resubmit, approval decoupled from active revision, and explicit revision publish', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    const proposalText = `${SUBMISSION_PREFIX}_增加RAG实训模块`;

    // 1. teacher 提交更新建议
    await loginAsRole(page, request, 'teacher', '/teaching/courses');
    await page.getByRole('tab', { name: '课程更新提交与审批' }).click();
    await expect(page.getByTestId('open-submit-proposal-btn')).toBeEnabled();
    await page.getByTestId('open-submit-proposal-btn').click();

    const submitDlg = await getVisibleDialog(page, '提交课程更新建议');
    await submitDlg.locator('.el-form-item', { hasText: '课程标识' }).locator('input').fill(targetCourseId);
    await submitDlg.locator('.el-form-item', { hasText: '更新建议内容' }).locator('textarea').fill(proposalText);
    await submitDlg.getByRole('button', { name: '提交' }).click();
    await expect(submitDlg).toBeHidden();

    const firstSubRow = page.locator('tbody tr', { hasText: proposalText }).first();
    await expect(firstSubRow).toContainText('待审批');

    // 2. director 退回该建议（且不可新建提交建议）
    await loginAsRole(page, request, 'director', '/teaching/courses');
    await page.getByRole('tab', { name: '课程更新提交与审批' }).click();
    await expect(page.getByTestId('open-submit-proposal-btn')).toBeDisabled();
    const rowForDirectorReject = page.locator('tbody tr', { hasText: proposalText }).first();
    await rowForDirectorReject.locator('[data-testid^="reject-sub-"]').click();
    await expect(rowForDirectorReject).toContainText('已退回');

    // 3. teacher 关联退回原单重提
    await loginAsRole(page, request, 'teacher', '/teaching/courses');
    await page.getByRole('tab', { name: '课程更新提交与审批' }).click();
    await page.locator('tbody tr', { hasText: proposalText }).first().locator('[data-testid^="resubmit-sub-"]').click();
    const resubmitDlg = await getVisibleDialog(page, '提交课程更新建议');
    await expect(
      resubmitDlg.locator('.el-form-item', { hasText: '关联退回原单ID' }).locator('input')
    ).not.toHaveValue('');
    await resubmitDlg.getByRole('button', { name: '提交' }).click();
    await expect(resubmitDlg).toBeHidden();

    const resubmittedText = `${proposalText}（按审批退回意见补充）`;
    const resubRow = page.locator('tbody tr', { hasText: resubmittedText }).first();
    await expect(resubRow).toContainText('待审批');

    // 4. director 批准重提单 -> 校验当前生效版本保持 v1（与审批解耦）-> 点击按此建议发版生效
    await loginAsRole(page, request, 'director', '/teaching/courses');
    await page.getByRole('tab', { name: '课程更新提交与审批' }).click();
    const rowToApprove = page.locator('tbody tr', { hasText: resubmittedText }).first();
    await rowToApprove.locator('[data-testid^="approve-sub-"]').click();
    await expect(rowToApprove).toContainText('已批准');
    await expect(page.getByTestId('courses-notice')).toContainText('当前生效课程版本保持不变');

    // 切回课程详情验证仍是 v1
    await page.getByRole('tab', { name: '课程体系、知识技能点与资料下载' }).click();
    await expect(page.getByTestId('course-detail-card')).toContainText('当前生效版本 v1');

    // 切回建议表点击“按此建议发版”并发布 v2
    await page.getByRole('tab', { name: '课程更新提交与审批' }).click();
    await page.locator('tbody tr', { hasText: resubmittedText }).first().locator('[data-testid^="publish-from-sub-"]').click();
    const revDlg = await getVisibleDialog(page, '发布课程新版本生效');
    await revDlg.locator('.el-form-item', { hasText: '修订摘要' }).locator('input').fill(`${RUN_TAG}_合并RAG实验`);
    const publishRespPromise = page.waitForResponse(
      (r) => r.url().includes(`/api/v1/courses/${targetCourseId}/revisions`) && r.request().method() === 'POST'
    );
    await revDlg.getByRole('button', { name: '确认发布生效' }).click();
    const publishResp = await publishRespPromise;
    if (publishResp.ok()) {
      const publishedRev = (await publishResp.json()) as { revisionId?: string };
      if (publishedRev.revisionId) {
        createdRevisionIds.push(publishedRev.revisionId);
      }
    }
    expect(publishResp.status()).toBe(201);
    await expect(revDlg).toBeHidden();
    await expect(page.getByTestId('courses-notice')).toContainText('已生效');

    await page.getByRole('tab', { name: '课程体系、知识技能点与资料下载' }).click();
    await expect(page.getByTestId('course-detail-card')).toContainText('当前生效版本 v2');

    monitor.assertNoUnexpectedErrors();
  });

  test('AC9 should cover all 5 engineering stages with deep links and allow teacher authorized resource download', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    const projectName = `${PROJECT_PREFIX}_全链路实训`;

    // 获取一个有效 skillId 供跨库依据核验与深链跳转
    const dirSession = await loginAsRole(page, request, 'director', '/teaching/projects');
    const skillsResp = await request.get('/api/v1/skill-tags', {
      headers: { Authorization: `Bearer ${dirSession.accessToken}` }
    });
    expect(skillsResp.ok()).toBe(true);
    const skillList = (await skillsResp.json()) as Array<{ skillId: string }>;
    const firstSkillId = skillList[0].skillId;

    // 1. director 登记覆盖全部 5 个环节且带依据与资源的项目
    await page.getByTestId('open-create-project-btn').click();
    const dlg = await getVisibleDialog(page, '登记软件工程实践项目');
    await dlg.locator('.el-form-item', { hasText: '专业标识' }).locator('input').fill(targetProgramId);
    await dlg.locator('.el-form-item', { hasText: '项目名称' }).locator('input').fill(projectName);
    await dlg.locator('.el-form-item', { hasText: '案例内容' }).locator('textarea').fill('覆盖需求到运维的完整产业项目案例');

    for (const label of ['需求分析', '系统设计', '编码实现', '测试验证']) {
      await dlg.locator('.el-checkbox', { hasText: label }).click();
    }
    await dlg.locator('.el-form-item', { hasText: '引用技能ID' }).locator('input').fill(firstSkillId);
    await dlg.locator('.el-form-item', { hasText: '引用预测runId' }).locator('input').fill('1');
    await dlg.locator('.el-form-item', { hasText: '配套资源名称' }).locator('input').fill('E2E实践任务书');
    await dlg.getByTestId('project-resource-content').fill('实践任务指导内容');
    await dlg.getByRole('button', { name: '提交登记' }).click();
    await expect(dlg).toBeHidden();

    await expect(page.getByTestId('stage-coverage')).toContainText('已覆盖 5 / 5 环节');
    const projRow = page.locator('tbody tr', { hasText: projectName });
    await expect(projRow).toContainText('需求分析');
    await expect(projRow).toContainText('部署运维');

    // 2. teacher 登录核验新增按钮禁用、下载资源、并验证技能与预测深链跳转
    await loginAsRole(page, request, 'teacher', '/teaching/projects');
    await expect(page.getByTestId('open-create-project-btn')).toBeDisabled();

    const teacherProjRow = page.locator('tbody tr', { hasText: projectName });
    const dlPromise = page.waitForEvent('download');
    await teacherProjRow.locator('[data-testid^="download-project-res-"]').first().click();
    const dl = await dlPromise;
    const dlPath = await dl.path();
    expect(dlPath).toBeTruthy();
    expect(fs.statSync(dlPath!).size).toBeGreaterThan(0);

    await teacherProjRow.locator('[data-testid^="jump-skill-"]').first().click();
    await expect(page).toHaveURL(new RegExp(`/analysis/skills\\?skillId=${firstSkillId}`));
    await expect(page.getByTestId('focused-skill-banner')).toContainText(`#${firstSkillId}`);

    await openSidebarRoute(page, '教学协同闭环', '实践项目建设');
    await page.locator('tbody tr', { hasText: projectName }).locator('[data-testid^="jump-forecast-"]').click();
    await expect(page).toHaveURL(/\/analysis\/forecasts\?runId=1/);
    await expect(page.locator('.el-card').first()).toContainText('任务 #1 · 已成功');

    monitor.assertNoUnexpectedErrors();
  });
});
