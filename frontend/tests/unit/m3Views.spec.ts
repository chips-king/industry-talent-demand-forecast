import { beforeEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount } from '@vue/test-utils';
import ElementPlus from 'element-plus';
import { createPinia, setActivePinia } from 'pinia';
import { routeLocationKey } from 'vue-router';
import ForecastsView from '@/views/analysis/ForecastsView.vue';
import ReportsView from '@/views/reports/ReportsView.vue';
import { ApiError } from '@/api/types/common';
import * as analyticsApi from '@/api/analytics';
import * as forecastsApi from '@/api/forecasts';

vi.mock('echarts', () => ({
  init: vi.fn(() => ({
    setOption: vi.fn(),
    resize: vi.fn(),
    dispose: vi.fn()
  }))
}));

vi.mock('@/api/analytics', () => ({
  listModelConfigVersions: vi.fn()
}));

vi.mock('@/api/forecasts', () => ({
  submitForecastRun: vi.fn(),
  getForecastRunStatus: vi.fn(),
  getForecastRunResults: vi.fn(),
  evaluateForecastRun: vi.fn(),
  listReports: vi.fn(),
  createReport: vi.fn(),
  getReport: vi.fn(),
  exportReport: vi.fn()
}));

describe('M3 forecasts & reports views contract (AC-05/AC-10)', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    vi.clearAllMocks();
    vi.mocked(analyticsApi.listModelConfigVersions).mockResolvedValue([]);
  });

  it('ac05ShouldSurface422InsufficientPeriodsAndNullMaeBasisInForecastsView', async () => {
    vi.mocked(forecastsApi.submitForecastRun).mockRejectedValue(
      new ApiError({
        status: 422,
        errorCode: 'INSUFFICIENT_OBSERVATION_PERIODS',
        message: '有效训练观测月不足（至少需要 3 个月）',
        requestId: 'req-fc-422'
      })
    );
    vi.mocked(forecastsApi.getForecastRunStatus).mockResolvedValue({
      jobId: '101',
      status: 'SUCCEEDED',
      progress: { totalCount: 1, processedCount: 1, failedCount: 0 },
      acceptedAt: '2026-12-01T10:00:00+08:00',
      startedAt: '2026-12-01T10:00:01+08:00',
      finishedAt: '2026-12-01T10:00:02+08:00',
      failureCode: null,
      message: '完成',
      requestId: 'req-fc-101'
    });
    vi.mocked(forecastsApi.getForecastRunResults).mockResolvedValue({
      runId: '101',
      modelConfigVersionId: '20',
      inputScope: { dateFrom: '2024-05-09', dateTo: '2024-09-28', observedMonths: 5 },
      results: [
        {
          resultId: '1',
          standardJobId: '11',
          standardJobName: 'AI应用工程师',
          skillId: null,
          skillName: null,
          regionId: null,
          regionName: null,
          periodStart: '2024-10-01',
          periodEnd: '2024-10-31',
          metricCode: 'POSTING_COUNT',
          metricValue: 486,
          rankNo: 1,
          alertCode: 'SURGE_ALERT',
          alertBasis: { momChangeRate: '+26.2%' }
        }
      ],
      nextCursor: null
    });
    vi.mocked(forecastsApi.evaluateForecastRun).mockResolvedValue({
      evaluationId: '90',
      runId: '101',
      metricCode: 'MAE',
      metricValue: null,
      basis: { reason: '留出期缺少有效观测配对' },
      evaluatedAt: '2026-12-01T10:05:00+08:00'
    });

    const wrapper = mount(ForecastsView, { global: { plugins: [ElementPlus] } });
    await flushPromises();

    const vm = wrapper.vm as unknown as {
      submitRun: () => Promise<void>;
      loadResults: (id?: string) => Promise<void>;
      submitEvaluation: () => Promise<void>;
    };

    await vm.submitRun();
    await flushPromises();
    expect(wrapper.get('[data-testid="forecast-error"]').text()).toContain('有效训练观测月不足');

    await vm.loadResults('101');
    await flushPromises();
    expect(wrapper.text()).toContain('AI应用工程师');
    expect(wrapper.text()).toContain('SURGE_ALERT');
    expect(wrapper.text()).toContain('2024-05-09');

    await vm.submitEvaluation();
    await flushPromises();
    expect(wrapper.get('[data-testid="forecast-eval-result"]').text()).toContain('NULL');
  });

  it('ac10ShouldDisableExportWhenNotSucceededAndExportBlobWhenSucceeded', async () => {
    vi.mocked(forecastsApi.listReports).mockResolvedValue({
      items: [
        {
          reportId: '1',
          forecastRunId: '101',
          authorId: '6',
          reportKind: 'ANNUAL',
          reportYear: 2026,
          title: '已完成年度报告',
          basis: { forecastRunId: '101' },
          reportContent: '报告正文内容',
          stateCode: 'SUCCEEDED',
          failureReason: null
        },
        {
          reportId: '2',
          forecastRunId: '101',
          authorId: '6',
          reportKind: 'REGULAR',
          reportYear: 2026,
          title: '生成中异步报告',
          basis: {},
          reportContent: null,
          stateCode: 'RUNNING',
          failureReason: '处理中'
        }
      ],
      nextCursor: null,
      total: 2
    });
    vi.mocked(forecastsApi.exportReport).mockResolvedValue(new Blob(['docx-bytes']));

    const createObjectUrlSpy = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:report-docx');
    const revokeObjectUrlSpy = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {});

    const wrapper = mount(ReportsView, { global: { plugins: [ElementPlus] } });
    await flushPromises();

    expect(wrapper.get('[data-testid="export-docx-2"]').attributes('disabled')).toBeDefined();
    expect(wrapper.get('[data-testid="export-docx-1"]').attributes('disabled')).toBeUndefined();

    await wrapper.get('[data-testid="export-docx-1"]').trigger('click');
    await flushPromises();
    expect(forecastsApi.exportReport).toHaveBeenCalledWith('1', 'docx');

    createObjectUrlSpy.mockRestore();
    revokeObjectUrlSpy.mockRestore();
  });

  it('ac10ShouldRequireAndPassModelConfigVersionIdForAiSummaryReport', async () => {
    vi.mocked(analyticsApi.listModelConfigVersions).mockResolvedValue([
      {
        modelConfigVersionId: '30',
        capabilityCode: 'REPORT_SUMMARY',
        capabilityName: '报告AI摘要',
        modelKey: 'qwen-report',
        versionKey: 'v1.0',
        endpoint: null,
        model: null,
        readTimeoutMs: null,
        builtinRef: null,
        stateCode: 'ACTIVE',
        hasApiKey: false,
        apiKeyMasked: null
      }
    ]);
    vi.mocked(forecastsApi.listReports).mockResolvedValue({
      items: [],
      nextCursor: null,
      total: 0
    });
    vi.mocked(forecastsApi.createReport).mockResolvedValue({
      status: 202,
      data: {
        reportId: '99',
        forecastRunId: '101',
        authorId: '6',
        reportKind: 'ANNUAL',
        reportYear: 2026,
        title: 'AI摘要报告',
        basis: {},
        reportContent: null,
        stateCode: 'QUEUED',
        failureReason: null
      }
    });

    const wrapper = mount(ReportsView, { global: { plugins: [ElementPlus] } });
    await flushPromises();

    const vm = wrapper.vm as unknown as {
      createForm: {
        title: string;
        forecastRunId: string;
        enableAiSummary: boolean;
        modelConfigVersionId: string;
      };
      submitCreateReport: () => Promise<void>;
    };

    expect(vm.createForm.forecastRunId).toBe('');
    expect(analyticsApi.listModelConfigVersions).toHaveBeenCalledWith('REPORT_SUMMARY');
    expect(vm.createForm.modelConfigVersionId).toBe('30');

    vm.createForm.title = '2026 AI摘要年报';
    vm.createForm.enableAiSummary = true;
    vm.createForm.modelConfigVersionId = '';
    await vm.submitCreateReport();
    await flushPromises();
    expect(wrapper.get('[data-testid="reports-error"]').text()).toContain('REPORT_SUMMARY');
    expect(forecastsApi.createReport).not.toHaveBeenCalled();

    vm.createForm.modelConfigVersionId = '30';
    await vm.submitCreateReport();
    await flushPromises();
    expect(forecastsApi.createReport).toHaveBeenCalledWith(
      expect.objectContaining({
        title: '2026 AI摘要年报',
        enableAiSummary: true,
        modelConfigVersionId: '30'
      })
    );
  });

  it('ac05ShouldAutoLoadForecastResultsWhenRouteQueryHasRunId', async () => {
    vi.mocked(forecastsApi.getForecastRunStatus).mockResolvedValue({
      jobId: '205',
      status: 'SUCCEEDED',
      progress: { totalCount: 1, processedCount: 1, failedCount: 0 },
      acceptedAt: '2026-12-01T10:00:00+08:00',
      startedAt: '2026-12-01T10:00:01+08:00',
      finishedAt: '2026-12-01T10:00:02+08:00',
      failureCode: null,
      message: '完成',
      requestId: 'req-fc-205'
    });
    vi.mocked(forecastsApi.getForecastRunResults).mockResolvedValue({
      runId: '205',
      modelConfigVersionId: '20',
      inputScope: { dateFrom: '2024-05-09', dateTo: '2024-09-28', observedMonths: 5 },
      results: [],
      nextCursor: null
    });

    mount(ForecastsView, {
      global: {
        plugins: [ElementPlus],
        provide: { [routeLocationKey as symbol]: { query: { runId: '205' } } }
      }
    });
    await flushPromises();

    expect(forecastsApi.getForecastRunStatus).toHaveBeenCalledWith('205');
    expect(forecastsApi.getForecastRunResults).toHaveBeenCalledWith('205', { limit: 100 });
  });
});
