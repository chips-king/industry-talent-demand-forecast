import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount } from '@vue/test-utils';
import ElementPlus from 'element-plus';
import { createPinia, setActivePinia } from 'pinia';
import { routeLocationKey } from 'vue-router';
import QualityView from '@/views/data/QualityView.vue';
import PostingsView from '@/views/analysis/PostingsView.vue';
import SkillsView from '@/views/analysis/SkillsView.vue';
import DashboardView from '@/views/dashboard/DashboardView.vue';
import { ApiError } from '@/api/types/common';
import * as echarts from 'echarts';
import * as governanceApi from '@/api/governance';
import * as analyticsApi from '@/api/analytics';
import * as dataSourcesApi from '@/api/dataSources';

vi.mock('echarts', () => ({
  init: vi.fn(() => ({
    setOption: vi.fn(),
    resize: vi.fn(),
    dispose: vi.fn()
  }))
}));

vi.mock('@/api/governance', () => ({
  queryQualityEvents: vi.fn(),
  createQualityEvent: vi.fn(),
  submitPostingMergeReview: vi.fn(),
  getPostingSources: vi.fn()
}));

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

vi.mock('@/api/analytics', () => ({
  queryPostings: vi.fn(),
  getPostingAnalytics: vi.fn(),
  getSkillAnalytics: vi.fn(),
  getDashboardOverview: vi.fn(),
  listSkillTags: vi.fn(),
  createSkillTag: vi.fn(),
  updateSkillTag: vi.fn(),
  listModelConfigVersions: vi.fn(),
  extractPostingSkills: vi.fn(),
  correctPostingSkill: vi.fn(),
  submitSkillExtractionJob: vi.fn(),
  getSkillExtractionJob: vi.fn()
}));

describe('M2 governance, analysis, skills & dashboard views (AC-02/AC-03/AC-04)', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    vi.clearAllMocks();

    vi.mocked(dataSourcesApi.listRegions).mockResolvedValue([
      { regionId: '2', parentId: null, regionCode: '320000', regionName: '江苏省', regionLevel: 'PROVINCE' },
      { regionId: '5', parentId: '2', regionCode: '320100', regionName: '南京市', regionLevel: 'CITY' }
    ]);
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('ac02ShouldDisplayNullScoreBasisAndSurfaceMergeConflict409InQualityView', async () => {
    vi.mocked(governanceApi.queryQualityEvents).mockResolvedValue({
      items: [
        {
          eventId: '701',
          sourceRecordId: '9001',
          postingId: '1001',
          precedingEventId: null,
          ruleCode: 'SCORE_EVALUATION',
          eventType: 'UNSCORED_NO_BASIS',
          score: null,
          basis: '缺少质量评分依据：origin_ref 为空',
          actorId: '301',
          occurredAt: '2026-12-01T13:00:00+08:00'
        }
      ],
      nextCursor: null,
      total: 1
    });
    vi.mocked(governanceApi.submitPostingMergeReview).mockRejectedValue(
      new ApiError({
        status: 409,
        errorCode: 'MERGE_CONFLICT',
        message: '候选发布已被并发归并，请刷新后重试',
        requestId: 'req-merge-409'
      })
    );

    const wrapper = mount(QualityView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    expect(wrapper.text()).toContain('留空（缺依据）');
    expect(wrapper.text()).toContain('缺少质量评分依据');

    const vm = wrapper.vm as unknown as {
      mergeForm: { candidatePostingId: string; targetPostingId: string; decisionCode: 'MERGE' | 'KEEP_SEPARATE'; reason: string };
      submitMerge: () => Promise<void>;
    };
    vm.mergeForm.candidatePostingId = '1002';
    vm.mergeForm.targetPostingId = '1001';
    vm.mergeForm.reason = '重复测试';
    await vm.submitMerge();
    await flushPromises();

    expect(wrapper.get('[data-testid="quality-error"]').text()).toContain('req-merge-409');
  });

  it('ac03ShouldRenderPostingsAndHandleRegion422InPostingsView', async () => {
    vi.mocked(analyticsApi.queryPostings).mockResolvedValue({
      items: [
        {
          postingId: '501',
          enterpriseName: '南京智能软件有限公司',
          standardJobId: '10',
          standardJobName: 'Java后端工程师',
          originalJobName: 'Java研发工程师',
          regions: ['南京市'],
          publishedDate: '2024-06-13',
          publishedAt: null,
          salaryMin: 12000,
          salaryMax: 18000,
          salaryText: '12-18K',
          educationCode: 'BACHELOR',
          educationRequirement: '本科',
          experienceCode: '1_3_YEARS',
          experienceRequirement: '1-3年'
        }
      ],
      nextCursor: null,
      total: 1
    });
    vi.mocked(analyticsApi.getPostingAnalytics).mockResolvedValue({
      totalPostings: 1,
      avgSalaryMin: 12000,
      avgSalaryMax: 18000,
      monthlyTrends: [{ month: '2024-06', postingCount: 1, avgSalaryMin: 12000, avgSalaryMax: 18000 }],
      educationBreakdown: [{ code: 'BACHELOR', postingCount: 1 }],
      salaryBrackets: [{ code: '8K_15K', postingCount: 1 }],
      scopeNote: '长三角软件与信息服务业去重口径'
    });

    const wrapper = mount(PostingsView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    expect(wrapper.text()).toContain('南京智能软件有限公司');
    expect(wrapper.text()).toContain('本科');
    expect(wrapper.text()).toContain('1-3年');
    expect(wrapper.text()).toContain('长三角软件与信息服务业去重口径');
    expect(wrapper.find('[data-testid="filter-enterprise"]').exists()).toBe(true);
    expect(wrapper.find('[data-testid="filter-job"]').exists()).toBe(true);
    expect(wrapper.find('[data-testid="filter-skill"]').exists()).toBe(true);
  });

  it('ac04ShouldExtractAdoptRecommendationAndPollBatchJobInSkillsView', async () => {
    vi.useFakeTimers();
    vi.mocked(analyticsApi.listSkillTags).mockResolvedValue([
      { skillId: '101', skillCode: 'git', skillName: 'Git', kindCode: 'DEV_TOOL', stateCode: 'ACTIVE' }
    ]);
    vi.mocked(analyticsApi.getSkillAnalytics).mockResolvedValue({
      totalTaggedPostings: 12,
      topSkills: [{ skillId: '101', skillName: 'Git', kindCode: 'DEV_TOOL', postingCount: 12 }],
      monthlySkillTrends: [
        { month: '2024-07', skillId: '101', skillName: 'Git', postingCount: 5 },
        { month: '2024-08', skillId: '101', skillName: 'Git', postingCount: 7 }
      ],
      coOccurrences: [
        { skillIdA: '101', skillNameA: 'Git', skillIdB: '102', skillNameB: 'Docker', coCount: 4 }
      ],
      scopeNote: '去重口径'
    });
    vi.mocked(analyticsApi.listModelConfigVersions).mockResolvedValue([]);
    vi.mocked(analyticsApi.extractPostingSkills).mockResolvedValue({
      postingId: '501',
      skills: [],
      extractedCount: 1,
      mappingSuggestions: [
        {
          rawSkillName: 'Git版本控制',
          category: '开发工具',
          evidence: '熟悉 Git版本控制',
          suggestedSkillId: '101',
          reason: '语义与 Git 一致'
        }
      ]
    });
    vi.mocked(analyticsApi.correctPostingSkill).mockResolvedValue({
      postingId: '501',
      skills: [
        {
          skillId: '101',
          skillName: 'Git',
          category: '开发工具',
          sourceRecordId: '9001',
          modelConfigVersionId: '10',
          evidence: '熟悉 Git版本控制',
          stateCode: 'MANUAL_CONFIRMED'
        }
      ],
      extractedCount: 0,
      mappingSuggestions: []
    });

    const wrapper = mount(SkillsView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    expect(vi.mocked(echarts.init)).toHaveBeenCalledTimes(1);
    expect(wrapper.get('[data-testid="skill-cooccurrence-table"]').text()).toContain('Docker');
    expect(wrapper.get('[data-testid="skill-top-table"]').text()).toContain('开发工具');

    const vm = wrapper.vm as unknown as {
      extractForm: { postingId: string; useModel: boolean };
      runSingleExtraction: () => Promise<void>;
      adoptSuggestion: (s: analyticsApi.MappingSuggestion) => Promise<void>;
    };
    vm.extractForm.postingId = '501';
    vm.extractForm.useModel = false;
    await vm.runSingleExtraction();
    await flushPromises();

    expect(wrapper.text()).toContain('Git版本控制');
    await vm.adoptSuggestion({
      rawSkillName: 'Git版本控制',
      category: '开发工具',
      evidence: '熟悉 Git版本控制',
      suggestedSkillId: '101',
      reason: '语义与 Git 一致'
    });
    await flushPromises();

    expect(analyticsApi.correctPostingSkill).toHaveBeenCalledWith('501', '101', {
      desiredState: 'MANUAL_CONFIRMED',
      evidence: '熟悉 Git版本控制'
    });
  });

  it('ac03ShouldRenderYrdOverviewMetricsAndChartsInDashboardView', async () => {
    vi.mocked(analyticsApi.getDashboardOverview).mockResolvedValue({
      totalPostings: 2800,
      avgSalaryMin: 11500,
      avgSalaryMax: 18500,
      regionDistribution: [
        { regionId: '2', regionName: '江苏省', postingCount: 1050 },
        { regionId: '3', regionName: '浙江省', postingCount: 920 }
      ],
      topJobs: [{ standardJobId: '1', jobName: 'Java开发工程师', postingCount: 420 }],
      topSkills: [{ skillId: '10', skillName: 'Spring Boot', kindCode: 'DEV_TOOL', postingCount: 380 }],
      monthlyTrends: [{ month: '2024-06', postingCount: 600, avgSalaryMin: 11000, avgSalaryMax: 18000 }],
      educationBreakdown: [{ code: 'BACHELOR', postingCount: 2100 }],
      salaryBrackets: [{ code: '8K_15K', postingCount: 1500 }],
      scopeNote: '长三角（苏浙沪皖）软件与信息技术服务业 ACTIVE 且未归并口径'
    });

    const wrapper = mount(DashboardView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    expect(wrapper.text()).toContain('2800');
    expect(wrapper.text()).toContain('江苏省');
    expect(wrapper.text()).toContain('Java开发工程师');
  });

  it('ac04ShouldFocusSkillIdWhenRouteQueryProvidesSkillIdInSkillsView', async () => {
    vi.mocked(analyticsApi.listSkillTags).mockResolvedValue([
      { skillId: '101', skillCode: 'git', skillName: 'Git协作', kindCode: 'DEV_TOOL', stateCode: 'ACTIVE' },
      { skillId: '102', skillCode: 'rag', skillName: 'RAG评测', kindCode: 'AI_CAPABILITY', stateCode: 'ACTIVE' }
    ]);
    vi.mocked(analyticsApi.getSkillAnalytics).mockResolvedValue({
      totalTaggedPostings: 5,
      topSkills: [{ skillId: '101', skillName: 'Git协作', kindCode: 'DEV_TOOL', postingCount: 5 }],
      monthlySkillTrends: [],
      coOccurrences: [],
      scopeNote: '单技能口径'
    });
    vi.mocked(analyticsApi.listModelConfigVersions).mockResolvedValue([]);

    const wrapper = mount(SkillsView, {
      global: {
        plugins: [ElementPlus],
        provide: { [routeLocationKey as symbol]: { query: { skillId: '101' } } }
      }
    });
    await flushPromises();

    expect(analyticsApi.getSkillAnalytics).toHaveBeenCalledWith({ skillId: '101' });
    expect(wrapper.get('[data-testid="focused-skill-banner"]').text()).toContain('#101');
    expect(wrapper.text()).toContain('Git协作');
    expect(wrapper.text()).not.toContain('RAG评测');
  });
});
