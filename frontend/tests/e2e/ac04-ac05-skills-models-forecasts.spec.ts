import { expect, test } from '@playwright/test';
import {
  attachErrorMonitor,
  getVisibleDialog,
  loginAsRole,
  openSidebarRoute,
  selectElOption
} from './helpers/auth';
import {
  cleanupAiModelConfigs,
  cleanupForecastEvaluationsByIds,
  cleanupForecastRunsByIds,
  cleanupSkillTags
} from './helpers/teardown';

const RUN_TAG = `e2e_${Date.now()}`;
const createdSkillCodes: string[] = [];
const createdModelKeys: string[] = [];
const createdForecastRunIds: string[] = [];
const createdEvaluationIds: string[] = [];

test.describe('AC-04 ~ AC-05: 技能分析、模型密钥安全配置与人才需求预测', () => {
  test.afterAll(() => {
    cleanupSkillTags(createdSkillCodes);
    cleanupAiModelConfigs(createdModelKeys);
    cleanupForecastEvaluationsByIds(createdEvaluationIds);
    cleanupForecastRunsByIds(createdForecastRunIds);
  });

  test('AC4 should create skill tag, run dictionary extraction, render trend and co-occurrence analytics, and enforce encrypted API key cross-origin guard', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    const skillCode = `${RUN_TAG}_skill`;
    const skillName = `E2E技能_${RUN_TAG}`;
    const modelKey = `${RUN_TAG}-llm`;
    createdSkillCodes.push(skillCode);
    createdModelKeys.push(modelKey);

    const session = await loginAsRole(page, request, 'analyst', '/dashboard');
    await openSidebarRoute(page, '技能与需求预测', '岗位技能抽取');
    await expect(page).toHaveURL(/\/analysis\/skills/);

    // 1. 验证补齐后的月度趋势折线图与共现关联表 + 纯中文技能类别
    const trendChart = page.getByTestId('skill-trend-chart');
    await expect(trendChart).toBeVisible();
    const chartBox = await trendChart.locator('canvas').boundingBox();
    expect(chartBox?.width).toBeGreaterThan(0);
    expect(chartBox?.height).toBeGreaterThan(0);

    await expect(page.getByTestId('skill-cooccurrence-table')).toBeVisible();
    await expect(page.getByTestId('skill-top-table')).toBeVisible();

    // 2. 新增技能标签（选用工程能力验证枚举）
    const dictCard = page.locator('.el-card').filter({ hasText: '标准化技能标签库' });
    await dictCard.getByPlaceholder('编码').fill(skillCode);
    await dictCard.getByPlaceholder('技能名称').fill(skillName);
    await selectElOption(page, dictCard.locator('.el-select'), '工程能力');
    await page.getByTestId('skill-tag-create-btn').click();
    await expect(dictCard).toContainText(skillName);
    await expect(dictCard).toContainText('工程能力');

    // 3. 关闭 LLM 开关对真实岗位运行零模型词典匹配（无外部大模型费用依赖）
    const postingsResp = await request.get('/api/v1/postings?limit=1', {
      headers: { Authorization: `Bearer ${session.accessToken}` }
    });
    expect(postingsResp.ok()).toBe(true);
    const postingsJson = (await postingsResp.json()) as { items: Array<{ postingId: string }> };
    const postingId = postingsJson.items[0].postingId;

    const extractCard = page.locator('.el-card').filter({ hasText: '单条技能抽取与批量异步任务' });
    await extractCard.locator('.el-switch').click();
    await extractCard.getByPlaceholder('单条抽取必填').fill(postingId);
    const extractRespPromise = page.waitForResponse(
      (r) => r.url().includes(`/api/v1/postings/${postingId}/skill-extractions`) && r.request().method() === 'POST'
    );
    await page.getByTestId('skill-extract-single-btn').click();
    const extractResp = await extractRespPromise;
    expect(extractResp.status()).toBe(201);
    await expect(page.locator('.el-alert--success')).toContainText('抽取完成');

    // 4. 跳转模型配置页验证 AES-256-GCM 加密入库、脱敏展示与跨源改址防沿用旧密钥
    await page.getByTestId('skills-goto-model-settings').click();
    await expect(page).toHaveURL(/\/settings\/models/);

    await page.getByTestId('add-model-config-btn').click();
    const createDialog = await getVisibleDialog(page, '新增 AI 模型与加密密钥配置');
    await expect(createDialog).not.toContainText('apiKeyEnv');
    await createDialog.locator('.el-form-item', { hasText: '模型标识' }).locator('input').fill(modelKey);
    await createDialog.locator('.el-form-item', { hasText: '配置版本号' }).locator('input').fill('v1');
    await createDialog
      .locator('.el-form-item', { hasText: '接口 Base URL' })
      .locator('input')
      .fill('https://provider-a.example.com/compatible-mode');
    await createDialog.locator('.el-form-item', { hasText: '上游模型名' }).locator('input').fill('qwen-e2e');
    await createDialog.getByTestId('model-api-key-input').fill('sk-e2e-alpha-1234');
    await page.getByTestId('model-config-submit-btn').click();

    await expect(createDialog).toBeHidden();
    const modelRow = page.locator('.el-table').first().locator('tr', { hasText: modelKey });
    await expect(modelRow).toContainText('岗位技能抽取');
    await expect(modelRow).toContainText('sk-****1234');
    await expect(modelRow).toContainText('启用');

    // 编辑模型跨源变更域名但留空密钥 -> 触发警告与拦截
    await modelRow.getByRole('button', { name: '编辑 / 配置密钥' }).click();
    const editDialog = await getVisibleDialog(page, '编辑模型配置');
    const endpointInput = editDialog.locator('.el-form-item', { hasText: '接口 Base URL' }).locator('input');
    await endpointInput.fill('https://provider-b.example.com/v1');
    await expect(page.getByTestId('models-cross-origin-alert')).toBeVisible();
    await page.getByTestId('model-config-submit-btn').click();
    await expect(page.locator('.el-alert--error')).toContainText('更换模型接口地址来源');

    // 填写新密钥后保存 -> 脱敏更新为新尾号
    await page.getByTestId('model-api-key-input').fill('sk-e2e-beta-5678');
    await page.getByTestId('model-config-submit-btn').click();
    await expect(editDialog).toBeHidden();
    await expect(modelRow).toContainText('sk-****5678');

    // 勾选清空密钥后保存 -> 显示未配置密钥
    await modelRow.getByRole('button', { name: '编辑 / 配置密钥' }).click();
    const clearDialog = await getVisibleDialog(page, '编辑模型配置');
    await clearDialog.getByTestId('models-clear-key-checkbox').click();
    await page.getByTestId('model-config-submit-btn').click();
    await expect(clearDialog).toBeHidden();
    await expect(modelRow).toContainText('未配置密钥');

    monitor.assertNoUnexpectedErrors();
  });

  test('AC5 should load forecast results with surge alerts, surface 422 on insufficient periods, and record holdout MAE evaluation', async ({
    page,
    request
  }) => {
    const monitor = attachErrorMonitor(page);
    await loginAsRole(page, request, 'analyst', '/dashboard');
    await openSidebarRoute(page, '技能与需求预测', '人才需求预测');
    await expect(page).toHaveURL(/\/analysis\/forecasts/);

    // 1. 加载基线预测 runId=1，验证 ECharts 折线图与中文预警标签
    await page.getByTestId('forecast-lookup-input').fill('1');
    await page.getByTestId('forecast-load-btn').click();
    await expect(page.locator('.el-card').first()).toContainText('任务 #1 · 已成功');

    const chartBox = await page.locator('canvas').first().boundingBox();
    expect(chartBox?.width).toBeGreaterThan(0);
    expect(chartBox?.height).toBeGreaterThan(0);
    await expect(page.locator('.el-table').first()).toContainText('需求激增预警');

    // 2. 提交不足 3 个自然月的窄时间窗口 -> 显式返回 422 失败
    await page.getByPlaceholder('训练起 YYYY-MM-DD').fill('2024-08-01');
    await page.getByPlaceholder('训练止 YYYY-MM-DD').fill('2024-09-10');
    const forecastSubmitRespPromise = page.waitForResponse(
      (r) => r.url().endsWith('/api/v1/forecast-runs') && r.request().method() === 'POST'
    );
    await page.getByTestId('forecast-submit-btn').click();
    const forecastSubmitResp = await forecastSubmitRespPromise;
    if (forecastSubmitResp.ok()) {
      const createdRun = (await forecastSubmitResp.json()) as { jobId?: string };
      if (createdRun.jobId) {
        createdForecastRunIds.push(createdRun.jobId);
      }
    }
    expect(forecastSubmitResp.status()).toBe(422);
    await expect(page.getByTestId('forecast-error')).toContainText('不足');

    // 3. 重新加载 runId=1 并登记留出法 MAE 评估
    await page.getByTestId('forecast-lookup-input').fill('1');
    await page.getByTestId('forecast-load-btn').click();
    await expect(page.locator('.el-card').first()).toContainText('任务 #1 · 已成功');
    await page.getByPlaceholder('截止训练月 YYYY-MM').fill('2024-08');
    await page.getByPlaceholder('留出验证月 YYYY-MM').fill('2024-09');
    const evalRespPromise = page.waitForResponse(
      (r) => r.url().endsWith('/api/v1/forecast-runs/1/evaluations') && r.request().method() === 'POST'
    );
    await page.getByTestId('forecast-eval-btn').click();
    const evalResp = await evalRespPromise;
    if (evalResp.ok()) {
      const createdEval = (await evalResp.json()) as { evaluationId?: string };
      if (createdEval.evaluationId) {
        createdEvaluationIds.push(createdEval.evaluationId);
      }
    }
    expect(evalResp.status()).toBe(201);
    await expect(page.getByTestId('forecast-eval-result')).toContainText('平均绝对误差 (MAE)');

    monitor.assertNoUnexpectedErrors();
  });
});
