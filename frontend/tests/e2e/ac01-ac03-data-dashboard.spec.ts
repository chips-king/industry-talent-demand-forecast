import { expect, test } from '@playwright/test';
import {
  attachErrorMonitor,
  getVisibleDialog,
  loginAsRole,
  openSidebarRoute,
  selectElOption
} from './helpers/auth';
import { cleanupDataSourcesAndPostings } from './helpers/teardown';

const RUN_TAG = `e2e_${Date.now()}`;
const createdSourceKeys: string[] = [];

test.describe('AC-01 ~ AC-03: 数据接入、质量治理与大屏多维查询', () => {
  test.afterEach(() => {
    cleanupDataSourcesAndPostings(createdSourceKeys);
    createdSourceKeys.length = 0;
  });

  test('AC1 should reject manual entry without originRef and ingest manual record with traceable origin', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    const sourceKey = `${RUN_TAG}_src1`;
    const sourceName = `E2E样本源_${RUN_TAG}`;
    const originRef = `e2e://manual/${RUN_TAG}/001`;
    createdSourceKeys.push(sourceKey);

    await loginAsRole(page, request, 'analyst', '/dashboard');
    await openSidebarRoute(page, '产业数据中心', '数据源与采集');
    await expect(page).toHaveURL(/\/data\/sources/);

    // 1. 登记合法数据来源
    await page.getByTestId('open-create-source-btn').click();
    const srcDialog = await getVisibleDialog(page, '登记合法数据来源');
    await srcDialog.locator('.el-form-item', { hasText: '来源编码' }).locator('input').fill(sourceKey);
    await srcDialog.locator('.el-form-item', { hasText: '来源名称' }).locator('input').fill(sourceName);
    await selectElOption(page, srcDialog.locator('.el-form-item', { hasText: '渠道' }), '手工补录');
    await srcDialog.locator('.el-form-item', { hasText: '原始出处' }).locator('input').fill(originRef);
    await srcDialog
      .locator('.el-form-item', { hasText: '合规依据' })
      .locator('input')
      .fill('E2E测试授权样本');
    await srcDialog.getByRole('button', { name: '保存' }).click();
    await expect(srcDialog).toBeHidden();
    await expect(page.locator('.el-table').first()).toContainText(sourceName);

    // 2. 新建采集任务并选中
    await page.getByTestId('open-create-task-btn').click();
    const taskDialog = await getVisibleDialog(page, '新建采集任务');
    await selectElOption(page, taskDialog.locator('.el-form-item', { hasText: '来源 ID' }), sourceName);
    await selectElOption(page, taskDialog.locator('.el-form-item', { hasText: '方式' }), '手工补录');
    const createTaskRespPromise = page.waitForResponse(
      (r) => r.url().endsWith('/api/v1/ingestion-tasks') && r.request().method() === 'POST'
    );
    await taskDialog.getByRole('button', { name: '创建' }).click();
    const createTaskResp = await createTaskRespPromise;
    expect(createTaskResp.status()).toBe(201);
    const createdTask = (await createTaskResp.json()) as { taskId: string };
    await expect(taskDialog).toBeHidden();

    const taskRow = page.locator('.el-table').nth(1).locator('tr', { hasText: createdTask.taskId });
    await expect(taskRow).toContainText('手工补录');
    await taskRow.getByRole('button', { name: '选中' }).click();
    await expect(page.locator('.card-header', { hasText: `当前任务 ID：${createdTask.taskId}` })).toBeVisible();

    // 3. 切换手工补录 Tab，先校验缺原始出处被拦截，再提交合规长三角记录
    const manualTab = page.getByRole('tab', { name: /手工补录/ });
    await manualTab.scrollIntoViewIfNeeded();
    await manualTab.click();

    await page.getByTestId('manual-submit-btn').click();
    await expect(page.getByTestId('sources-error')).toContainText('必须填写岗位名称与可核对原始出处');

    const manualCard = page.locator('.el-tab-pane:visible');
    const uniqueJobName = `E2E智能后端_${RUN_TAG}`;
    await manualCard.locator('.el-form-item', { hasText: '企业名称' }).locator('input').fill(`南京E2E科技_${RUN_TAG}`);
    await manualCard.locator('.el-form-item', { hasText: '岗位名称' }).locator('input').fill(uniqueJobName);
    await manualCard.locator('.el-form-item', { hasText: '工作城市' }).locator('input').fill('南京');
    await manualCard.locator('.el-form-item', { hasText: '发布日期' }).locator('input').fill('2024-08-20');
    await manualCard.locator('.el-form-item', { hasText: '薪资文本' }).locator('input').fill('15-22K');
    await manualCard.locator('.el-form-item', { hasText: '原始出处' }).locator('input').fill(originRef);

    await page.getByTestId('manual-submit-btn').click();
    await expect(page.getByTestId('job-status-card')).toContainText('已成功', { timeout: 30_000 });
    await expect(page.getByTestId('job-status-card')).toContainText('1 / 1');

    // 4. 在招聘明细页验证可追溯来源与原始出处
    await openSidebarRoute(page, '技能与需求预测', '招聘多维分析');
    await expect(page).toHaveURL(/\/analysis\/postings/);
    const postingRow = page.locator('.el-table').first().locator('tr', { hasText: uniqueJobName });
    await expect(postingRow).toBeVisible();
    await postingRow.getByRole('button', { name: '查看出处' }).click();

    const provDialog = await getVisibleDialog(page, '招聘数据来源溯源');
    await expect(provDialog).toContainText(uniqueJobName);
    await expect(provDialog).toContainText('启用');
    await expect(provDialog).toContainText('手工补录');
    await expect(provDialog).toContainText(originRef);
    await provDialog.locator('.el-dialog__headerbtn').click();

    monitor.assertNoUnexpectedErrors();
  });

  test('AC2 should display null-score basis in quality ledger, submit quality event, and surface 409 merge conflict', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    const mergeSourceKey = `${RUN_TAG}_merge_src`;
    createdSourceKeys.push(mergeSourceKey);

    const session = await loginAsRole(page, request, 'analyst', '/dashboard');
    const authHeaders = { Authorization: `Bearer ${session.accessToken}` };

    // 准备两条独立的合成 E2E 发布用于安全归并测试，不污染智联 2800 基线
    const srcResp = await request.post('/api/v1/data-sources', {
      headers: authHeaders,
      data: {
        sourceKey: mergeSourceKey,
        sourceName: `E2E归并源_${RUN_TAG}`,
        channel: 'MANUAL',
        originRef: `e2e://merge/${RUN_TAG}`,
        complianceBasis: 'E2E归并验证'
      }
    });
    expect(srcResp.status()).toBe(201);
    const { sourceId } = (await srcResp.json()) as { sourceId: string };

    const taskResp = await request.post('/api/v1/ingestion-tasks', {
      headers: authHeaders,
      data: { sourceId, methodCode: 'MANUAL_ENTRY', stateCode: 'ACTIVE' }
    });
    expect(taskResp.status()).toBe(201);
    const { taskId } = (await taskResp.json()) as { taskId: string };

    const candJob = `E2E归并候选_${RUN_TAG}`;
    const targetJob = `E2E归并目标_${RUN_TAG}`;
    for (const [idx, jobName] of [candJob, targetJob].entries()) {
      const batchResp = await request.post(`/api/v1/ingestion-tasks/${taskId}/batches`, {
        headers: { ...authHeaders, 'Idempotency-Key': `${RUN_TAG}-m-${idx}` },
        data: {
          mode: 'MANUAL_ENTRY',
          record: {
            enterpriseName: `杭州E2E软件_${RUN_TAG}`,
            originalJobName: jobName,
            cityName: '杭州',
            industryName: 'IT服务',
            publishedDate: '2024-08-18',
            salaryText: '14-20K',
            originRef: `e2e://merge/${RUN_TAG}/${idx}`
          }
        }
      });
      expect(batchResp.status()).toBe(202);
      const { jobId } = (await batchResp.json()) as { jobId: string };
      await expect
        .poll(async () => {
          const st = await request.get(`/api/v1/ingestion-batches/${jobId}`, { headers: authHeaders });
          const body = (await st.json()) as { status: string };
          return body.status;
        }, { timeout: 25_000 })
        .toBe('SUCCEEDED');
    }

    const postingsResp = await request.get('/api/v1/postings?limit=20', { headers: authHeaders });
    expect(postingsResp.ok()).toBe(true);
    const postingsBody = (await postingsResp.json()) as {
      items: Array<{ postingId: string; originalJobName: string }>;
    };
    const candPosting = postingsBody.items.find((p) => p.originalJobName === candJob);
    const targetPosting = postingsBody.items.find((p) => p.originalJobName === targetJob);
    expect(candPosting).toBeDefined();
    expect(targetPosting).toBeDefined();

    await openSidebarRoute(page, '产业数据中心', '质量治理与归并');
    await expect(page).toHaveURL(/\/data\/quality/);
    await expect(page.locator('.el-table').first()).toContainText('留空（缺依据）');
    await expect(page.locator('.el-table').first()).toContainText('超范围地区');

    // 1. 提交一条质量规则评分事件到目标发布
    const evalCard = page.locator('.el-card').filter({ hasText: '质量评分检测 / 处理事件串联' });
    await evalCard.locator('.el-form-item', { hasText: '发布 ID' }).locator('input').fill(targetPosting!.postingId);
    await evalCard.locator('.el-form-item', { hasText: '依据说明' }).locator('input').fill('E2E质量检查验证');
    await page.getByTestId('quality-submit-btn').click();
    await expect(page.getByTestId('quality-notice')).toContainText('质量事件已记录');

    // 2. 跨来源归并复核成功 -> 二次归并同一候选发布触发 409 冲突
    const mergeCard = page.locator('.el-card').filter({ hasText: '跨来源岗位归并复核' });
    await mergeCard.locator('.el-form-item', { hasText: '候选发布 ID' }).locator('input').fill(candPosting!.postingId);
    await mergeCard.locator('.el-form-item', { hasText: '目标发布 ID' }).locator('input').fill(targetPosting!.postingId);
    await mergeCard.locator('.el-form-item', { hasText: '复核依据' }).locator('input').fill('同企业同岗位重复归并');
    await page.getByTestId('merge-submit-btn').click();
    await expect(page.getByTestId('quality-notice')).toContainText('归并复核已记录');

    // 再次归并同一候选发布触发 409
    await page.getByTestId('merge-submit-btn').click();
    await expect(page.getByTestId('quality-error')).toBeVisible();

    // 3. 按目标发布 ID 筛选台账并打开来源溯源弹窗
    const ledgerCard = page.locator('.el-card').filter({ hasText: '筛选台账' });
    await ledgerCard.getByPlaceholder('发布 ID').fill(targetPosting!.postingId);
    await page.getByTestId('quality-filter-btn').click();
    const targetRow = ledgerCard.locator('tbody tr').first();
    await expect(targetRow).toContainText(targetPosting!.postingId);
    await targetRow.getByRole('button', { name: '查看来源' }).click();

    const provDialog = await getVisibleDialog(page, '招聘发布来源溯源证据链');
    await expect(provDialog).toContainText(targetJob);
    await expect(provDialog).toContainText('手工补录');
    await expect(provDialog).toContainText(candPosting!.postingId);
    await provDialog.locator('.el-dialog__headerbtn').click();

    monitor.assertNoUnexpectedErrors();
  });

  test('AC3 should keep dashboard overview consistent with filtered postings and display empty state for unmatched filter', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    await loginAsRole(page, request, 'analyst', '/dashboard');

    await expect(page.locator('.kpi-val').first()).toContainText('2800');
    const canvases = page.locator('canvas');
    await expect(canvases).toHaveCount(3);
    for (let i = 0; i < 3; i++) {
      const box = await canvases.nth(i).boundingBox();
      expect(box?.width).toBeGreaterThan(0);
      expect(box?.height).toBeGreaterThan(0);
    }

    // 筛选江苏省并记录大屏总岗位数
    const dashboardToolbar = page.locator('.toolbar').first();
    await selectElOption(page, dashboardToolbar.locator('.el-select').first(), '江苏省');
    const overviewRespPromise = page.waitForResponse(
      (r) => r.url().includes('/api/v1/dashboard/overview') && r.request().method() === 'GET'
    );
    await page.getByTestId('dashboard-refresh-btn').click();
    const overviewResp = await overviewRespPromise;
    expect(overviewResp.ok()).toBe(true);
    const overviewJson = (await overviewResp.json()) as { totalPostings: number };
    expect(overviewJson.totalPostings).toBeGreaterThan(0);
    await expect(page.locator('.kpi-val').first()).toContainText(String(overviewJson.totalPostings));

    // 到招聘多维分析选同一省份验证统计口径完全一致
    await openSidebarRoute(page, '技能与需求预测', '招聘多维分析');
    await expect(page).toHaveURL(/\/analysis\/postings/);
    const postingsToolbar = page.locator('.toolbar').first();
    await selectElOption(page, postingsToolbar.locator('.el-select').first(), '江苏省');
    await page.getByTestId('postings-filter-btn').click();
    await expect(page.locator('.kpi-val').first()).toContainText(String(overviewJson.totalPostings));
    await expect(page.locator('.el-table').first()).toContainText('本科');

    // 不存在的企业 ID 验证合法空结果提示
    await page.getByTestId('filter-enterprise').fill('999999999');
    await page.getByTestId('postings-filter-btn').click();
    await expect(page.getByTestId('postings-empty')).toBeVisible();

    // 重置恢复全量列表
    await page.getByTestId('postings-reset-btn').click();
    await expect(page.getByTestId('postings-empty')).toBeHidden();
    await expect(page.locator('.el-table__row').first()).toBeVisible();

    monitor.assertNoUnexpectedErrors();
  });
});
