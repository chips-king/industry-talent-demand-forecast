import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount } from '@vue/test-utils';
import ElementPlus from 'element-plus';
import { createPinia, setActivePinia } from 'pinia';
import SourcesView from '@/views/data/SourcesView.vue';
import * as dataSourcesApi from '@/api/dataSources';

vi.mock('@/api/dataSources', () => ({
  listRegions: vi.fn(),
  listDataSources: vi.fn(),
  createDataSource: vi.fn(),
  listIngestionTasks: vi.fn(),
  createIngestionTask: vi.fn(),
  updateIngestionTask: vi.fn(),
  uploadBatchFile: vi.fn(),
  submitJsonBatch: vi.fn(),
  getBatchStatus: vi.fn()
}));

describe('SourcesView ingestion & JobView polling contract (AC-01)', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    setActivePinia(createPinia());
    vi.clearAllMocks();

    vi.mocked(dataSourcesApi.listDataSources).mockResolvedValue([
      {
        sourceId: '1',
        sourceKey: 'zhaopin_2024',
        sourceName: '智联招聘2024样本',
        channel: 'TEMPLATE',
        originRef: 'docs/samples/zhaopin-2024.xlsx',
        complianceBasis: '学校科研授权样本',
        stateCode: 'ACTIVE'
      }
    ]);
    vi.mocked(dataSourcesApi.listIngestionTasks).mockResolvedValue([
      {
        taskId: '10',
        sourceId: '1',
        methodCode: 'TEMPLATE_IMPORT',
        scheduleRef: null,
        incrementalCursor: null,
        stateCode: 'ACTIVE'
      }
    ]);
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('ac01ShouldUploadTemplateAndPollJobViewUntilSucceeded', async () => {
    vi.mocked(dataSourcesApi.uploadBatchFile).mockResolvedValue({
      jobId: '8801',
      status: 'QUEUED',
      progress: { totalCount: 0, processedCount: 0, failedCount: 0 },
      acceptedAt: '2026-12-01T13:00:00+08:00',
      startedAt: null,
      finishedAt: null,
      failureCode: null,
      message: '批次已受理',
      requestId: 'req-batch-1'
    });
    vi.mocked(dataSourcesApi.getBatchStatus)
      .mockResolvedValueOnce({
        jobId: '8801',
        status: 'RUNNING',
        progress: { totalCount: 500, processedCount: 250, failedCount: 0 },
        acceptedAt: '2026-12-01T13:00:00+08:00',
        startedAt: '2026-12-01T13:00:01+08:00',
        finishedAt: null,
        failureCode: null,
        message: '处理中',
        requestId: 'req-batch-1'
      })
      .mockResolvedValueOnce({
        jobId: '8801',
        status: 'SUCCEEDED',
        progress: { totalCount: 500, processedCount: 500, failedCount: 0 },
        acceptedAt: '2026-12-01T13:00:00+08:00',
        startedAt: '2026-12-01T13:00:01+08:00',
        finishedAt: '2026-12-01T13:00:03+08:00',
        failureCode: null,
        message: '批次导入完成',
        requestId: 'req-batch-1'
      });

    const wrapper = mount(SourcesView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    const file = new File(['dummy xlsx content'], 'sample.xlsx', {
      type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
    });
    const vm = wrapper.vm as unknown as {
      selectedFile: File | null;
      handleUploadSubmit: () => Promise<void>;
    };
    vm.selectedFile = file;
    await vm.handleUploadSubmit();
    await flushPromises();

    expect(dataSourcesApi.uploadBatchFile).toHaveBeenCalledTimes(1);
    expect(wrapper.get('[data-testid="job-status-card"]').text()).toContain('QUEUED');

    await vi.advanceTimersByTimeAsync(1500);
    await flushPromises();
    expect(wrapper.get('[data-testid="job-status-card"]').text()).toContain('RUNNING');
    expect(wrapper.get('[data-testid="job-status-card"]').text()).toContain('250 / 500');

    await vi.advanceTimersByTimeAsync(1500);
    await flushPromises();
    expect(wrapper.get('[data-testid="job-status-card"]').text()).toContain('SUCCEEDED');
    expect(wrapper.get('[data-testid="job-status-card"]').text()).toContain('500 / 500');
  });

  it('ac01ShouldRequireOriginRefAndJobNameForManualEntry', async () => {
    const wrapper = mount(SourcesView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    const vm = wrapper.vm as unknown as {
      manualForm: { originalJobName: string; originRef: string };
      handleManualSubmit: () => Promise<void>;
    };
    vm.manualForm.originalJobName = '';
    vm.manualForm.originRef = '';
    await vm.handleManualSubmit();
    await flushPromises();

    expect(dataSourcesApi.submitJsonBatch).not.toHaveBeenCalled();
    expect(wrapper.get('[data-testid="sources-error"]').text()).toContain('originRef');
  });
});
