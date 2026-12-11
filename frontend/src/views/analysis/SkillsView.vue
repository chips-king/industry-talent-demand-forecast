<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { routeLocationKey, routerKey } from 'vue-router';
import * as echarts from 'echarts';
import {
  correctPostingSkill,
  createSkillTag,
  extractPostingSkills,
  getSkillAnalytics,
  getSkillExtractionJob,
  listModelConfigVersions,
  listSkillTags,
  submitSkillExtractionJob,
  type MappingSuggestion,
  type ModelConfigVersionView,
  type PostingSkillsView,
  type SkillAnalyticsView,
  type SkillTagView
} from '@/api/analytics';
import { ApiError, type JobView } from '@/api/types/common';
import { useAuthStore } from '@/stores/auth';
import { formatSkillKindCode, formatStateCode } from '@/utils/labels';

const authStore = useAuthStore();
const route = inject(routeLocationKey, null);
const router = inject(routerKey, null);
const focusedSkillId = ref('');
const tags = ref<SkillTagView[]>([]);
const displayedTags = computed(() =>
  focusedSkillId.value
    ? tags.value.filter((t) => t.skillId === focusedSkillId.value)
    : tags.value
);
const skillAnalytics = ref<SkillAnalyticsView | null>(null);
const models = ref<ModelConfigVersionView[]>([]);
const extractionResult = ref<PostingSkillsView | null>(null);
const batchJob = ref<JobView | null>(null);
const errorText = ref('');
const noticeText = ref('');
const loading = ref(false);

const newTag = reactive({
  skillCode: '',
  skillName: '',
  kindCode: 'PROFESSIONAL_SKILL'
});

const extractForm = reactive({
  postingId: '',
  modelConfigVersionId: '',
  useModel: true
});

const trendChartRef = ref<HTMLElement | null>(null);
let trendChart: echarts.ECharts | null = null;
let pollTimer: ReturnType<typeof setTimeout> | null = null;

function formatErr(err: unknown): string {
  if (err instanceof ApiError) {
    return err.requestId ? `${err.message} (requestId: ${err.requestId})` : err.message;
  }
  return err instanceof Error ? err.message : '操作失败';
}

function resizeTrendChart(): void {
  trendChart?.resize();
}

function renderTrendChart(): void {
  const trends = skillAnalytics.value?.monthlySkillTrends ?? [];
  if (!trendChartRef.value || trends.length === 0) {
    trendChart?.dispose();
    trendChart = null;
    return;
  }

  const months = Array.from(new Set(trends.map((item) => item.month))).sort();
  const totalsBySkill = new Map<string, { skillName: string; total: number }>();
  for (const item of trends) {
    const cur = totalsBySkill.get(item.skillId) ?? { skillName: item.skillName, total: 0 };
    cur.total += item.postingCount;
    totalsBySkill.set(item.skillId, cur);
  }
  const topSkillIds = Array.from(totalsBySkill.entries())
    .sort((a, b) => b[1].total - a[1].total)
    .slice(0, 5)
    .map(([skillId]) => skillId);

  const series = topSkillIds.map((skillId) => {
    const skillName = totalsBySkill.get(skillId)?.skillName ?? skillId;
    const byMonth = new Map(
      trends.filter((t) => t.skillId === skillId).map((t) => [t.month, t.postingCount])
    );
    return {
      name: skillName,
      type: 'line',
      smooth: true,
      data: months.map((m) => byMonth.get(m) ?? 0)
    };
  });

  trendChart = trendChart ?? echarts.init(trendChartRef.value);
  trendChart.setOption(
    {
      tooltip: { trigger: 'axis' },
      legend: { top: 0, type: 'scroll' },
      grid: { left: 16, right: 16, top: 36, bottom: 24, containLabel: true },
      xAxis: { type: 'category', data: months },
      yAxis: { type: 'value', name: '岗位数' },
      series
    },
    true
  );
  requestAnimationFrame(() => resizeTrendChart());
}

async function loadAll(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    const analyticsParams = focusedSkillId.value ? { skillId: focusedSkillId.value } : undefined;
    const [tagList, analytics, modelList] = await Promise.all([
      listSkillTags(),
      getSkillAnalytics(analyticsParams),
      !authStore.session || authStore.hasPermission('model_config:read')
        ? listModelConfigVersions('SKILL_EXTRACTION').catch(() => [])
        : Promise.resolve([] as ModelConfigVersionView[])
    ]);
    tags.value = tagList;
    skillAnalytics.value = analytics;
    models.value = modelList;
    if (!extractForm.modelConfigVersionId && modelList.length > 0) {
      extractForm.modelConfigVersionId = modelList[0].modelConfigVersionId;
    }
    await nextTick();
    renderTrendChart();
  } catch (err) {
    errorText.value = formatErr(err);
  } finally {
    loading.value = false;
  }
}

async function clearFocusedSkill(): Promise<void> {
  focusedSkillId.value = '';
  await loadAll();
}

function goToModelSettings(): void {
  void router?.push('/settings/models');
}

async function handleCreateTag(): Promise<void> {
  errorText.value = '';
  try {
    await createSkillTag({ ...newTag });
    Object.assign(newTag, { skillCode: '', skillName: '', kindCode: 'PROFESSIONAL_SKILL' });
    await loadAll();
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

async function runSingleExtraction(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  if (!extractForm.postingId.trim()) {
    errorText.value = '请输入岗位发布 ID';
    return;
  }
  try {
    extractionResult.value = await extractPostingSkills(extractForm.postingId.trim(), {
      modelConfigVersionId: extractForm.useModel ? extractForm.modelConfigVersionId || undefined : undefined,
      useModel: extractForm.useModel
    });
    noticeText.value = `抽取完成（有效正式标签：${extractionResult.value.skills.length}，待人工核对建议：${extractionResult.value.mappingSuggestions.length}）`;
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

async function adoptSuggestion(suggestion: MappingSuggestion): Promise<void> {
  if (!extractionResult.value || !suggestion.suggestedSkillId) return;
  errorText.value = '';
  try {
    extractionResult.value = await correctPostingSkill(
      extractionResult.value.postingId,
      suggestion.suggestedSkillId,
      { desiredState: 'MANUAL_CONFIRMED', evidence: suggestion.evidence }
    );
    noticeText.value = `已采纳推荐标签 ${suggestion.suggestedSkillId}`;
    await loadAll();
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

async function startBatchJob(): Promise<void> {
  errorText.value = '';
  if (!extractForm.modelConfigVersionId) {
    errorText.value = '请先配置并选择已登记的模型配置版本';
    return;
  }
  try {
    const job = await submitSkillExtractionJob(
      { modelConfigVersionId: extractForm.modelConfigVersionId, useModel: extractForm.useModel, limit: 100 },
      `skill-job-${Date.now()}`
    );
    batchJob.value = job;
    schedulePoll(job.jobId);
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

function schedulePoll(jobId: string): void {
  if (pollTimer) clearTimeout(pollTimer);
  pollTimer = setTimeout(async () => {
    try {
      const latest = await getSkillExtractionJob(jobId);
      batchJob.value = latest;
      if (latest.status === 'QUEUED' || latest.status === 'RUNNING') {
        schedulePoll(jobId);
      }
    } catch {
      // keep last known job status
    }
  }, 1500);
}

onMounted(() => {
  window.addEventListener('resize', resizeTrendChart);
  const qSkillId = typeof route?.query?.skillId === 'string' ? route.query.skillId.trim() : '';
  if (qSkillId) {
    focusedSkillId.value = qSkillId;
  }
  void loadAll();
});

onBeforeUnmount(() => {
  window.removeEventListener('resize', resizeTrendChart);
  if (pollTimer) clearTimeout(pollTimer);
  trendChart?.dispose();
});

defineExpose({
  extractForm,
  runSingleExtraction,
  adoptSuggestion
});
</script>

<template>
  <div>
    <el-alert v-if="errorText" :title="errorText" type="error" show-icon :closable="false" class="mb-16" />
    <el-alert v-if="noticeText" :title="noticeText" type="success" show-icon :closable="false" class="mb-16" />
    <el-alert
      v-if="focusedSkillId"
      data-testid="focused-skill-banner"
      :title="`当前已定位关联技能标签 #${focusedSkillId}`"
      type="info"
      show-icon
      :closable="false"
      class="mb-16"
    >
      <template #default>
        <el-button link type="primary" size="small" @click="clearFocusedSkill">查看全部技能标签</el-button>
      </template>
    </el-alert>

    <el-row :gutter="16" class="mb-16">
      <el-col :span="12">
        <el-card shadow="never">
          <template #header><span>单条技能抽取与批量异步任务</span></template>
          <el-form label-width="105px" size="small">
            <el-form-item label="岗位发布 ID"><el-input v-model="extractForm.postingId" placeholder="单条抽取必填" /></el-form-item>
            <el-form-item label="模型配置版本">
              <div class="model-select-row">
                <el-select v-model="extractForm.modelConfigVersionId" clearable placeholder="未选择时走零模型词典匹配" style="flex: 1">
                  <el-option v-for="m in models" :key="m.modelConfigVersionId" :label="`${m.modelKey} (${m.versionKey})`" :value="m.modelConfigVersionId" />
                </el-select>
                <el-button
                  v-if="!authStore.session || authStore.hasPermission('model_config:read')"
                  link
                  type="primary"
                  size="small"
                  data-testid="skills-goto-model-settings"
                  @click="goToModelSettings"
                >配置模型与 API Key</el-button>
              </div>
            </el-form-item>
            <el-form-item label="调用 LLM 模型"><el-switch v-model="extractForm.useModel" /></el-form-item>
            <el-button type="primary" size="small" data-testid="skill-extract-single-btn" @click="runSingleExtraction">单条技能抽取</el-button>
            <el-button size="small" @click="startBatchJob">启动批量异步抽取</el-button>
          </el-form>
          <div v-if="batchJob" class="job-box" :title="batchJob.status">
            批量任务 #{{ batchJob.jobId }}：{{ formatStateCode(batchJob.status) }}（{{ batchJob.progress.processedCount }} / {{ batchJob.progress.totalCount }}）
          </div>
        </el-card>
      </el-col>

      <el-col :span="12">
        <el-card shadow="never">
          <template #header><span>标准化技能标签库</span></template>
          <div class="inline-form mb-12">
            <el-input v-model="newTag.skillCode" placeholder="编码" size="small" style="width: 100px" />
            <el-input v-model="newTag.skillName" placeholder="技能名称" size="small" style="width: 130px" />
            <el-select v-model="newTag.kindCode" size="small" style="width: 120px">
              <el-option label="专业技能" value="PROFESSIONAL_SKILL" />
              <el-option label="开发工具" value="DEV_TOOL" />
              <el-option label="工程能力" value="ENGINEERING_ABILITY" />
            </el-select>
            <el-button type="primary" size="small" data-testid="skill-tag-create-btn" @click="handleCreateTag">新增</el-button>
          </div>
          <el-table :data="displayedTags" v-loading="loading" size="small" max-height="200">
            <el-table-column prop="skillId" label="ID" width="60" />
            <el-table-column prop="skillName" label="技能名称" />
            <el-table-column label="类别" width="120">
              <template #default="{ row }">
                <span :title="row.kindCode">{{ formatSkillKindCode(row.kindCode) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag :type="row.stateCode === 'ACTIVE' ? 'success' : 'info'" size="small" :title="row.stateCode">
                  {{ formatStateCode(row.stateCode) }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>
    </el-row>

    <el-card v-if="extractionResult" shadow="never" class="mb-16">
      <template #header><span>抽取结果与待人工核对建议（发布 #{{ extractionResult.postingId }}）</span></template>
      <el-table :data="extractionResult.skills" size="small" class="mb-12">
        <el-table-column prop="skillName" label="正式标签" width="140" />
        <el-table-column label="类别" width="110">
          <template #default="{ row }">
            <span :title="row.category">{{ formatSkillKindCode(row.category) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="115">
          <template #default="{ row }">
            <el-tag :type="row.stateCode === 'MANUAL_CONFIRMED' ? 'success' : row.stateCode === 'MANUAL_REJECTED' ? 'danger' : 'info'" size="small" :title="row.stateCode">
              {{ formatStateCode(row.stateCode) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="evidence" label="逐字原文证据" />
      </el-table>
      <el-table v-if="extractionResult.mappingSuggestions.length" :data="extractionResult.mappingSuggestions" size="small">
        <el-table-column prop="rawSkillName" label="待核对原词" width="140" />
        <el-table-column prop="suggestedSkillId" label="推荐标签 ID" width="110" />
        <el-table-column prop="evidence" label="原文引文" min-width="160" />
        <el-table-column prop="reason" label="推荐/未匹配原因" min-width="180" />
        <el-table-column label="采纳" width="90">
          <template #default="{ row }">
            <el-button v-if="row.suggestedSkillId" link type="primary" size="small" @click="adoptSuggestion(row)">
              采纳确认
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <template v-if="skillAnalytics">
      <el-row :gutter="16" class="mb-16">
        <el-col :span="14">
          <el-card shadow="never">
            <template #header><span>技能月度热度趋势（前 5 技能）</span></template>
            <div v-if="skillAnalytics.monthlySkillTrends.length" ref="trendChartRef" data-testid="skill-trend-chart" class="chart-box" />
            <el-empty v-else data-testid="skill-trend-empty" description="暂无月度技能趋势数据" :image-size="60" />
          </el-card>
        </el-col>
        <el-col :span="10">
          <el-card shadow="never">
            <template #header><span>技能共现关联分析</span></template>
            <el-table
              v-if="skillAnalytics.coOccurrences.length"
              :data="skillAnalytics.coOccurrences"
              data-testid="skill-cooccurrence-table"
              size="small"
              max-height="240"
              stripe
            >
              <el-table-column prop="skillNameA" label="技能 A" min-width="110" show-overflow-tooltip />
              <el-table-column prop="skillNameB" label="技能 B" min-width="110" show-overflow-tooltip />
              <el-table-column prop="coCount" label="共现岗位数" width="95" />
            </el-table>
            <el-empty v-else data-testid="skill-cooccurrence-empty" description="暂无技能共现记录" :image-size="60" />
          </el-card>
        </el-col>
      </el-row>

      <el-card shadow="never">
        <template #header>
          <div class="card-header">
            <span>技能热度排行（已标定岗位：{{ skillAnalytics.totalTaggedPostings }}）</span>
            <span class="scope-note">{{ skillAnalytics.scopeNote }}</span>
          </div>
        </template>
        <el-table :data="skillAnalytics.topSkills" data-testid="skill-top-table" size="small" stripe>
          <el-table-column prop="skillName" label="技能标签" />
          <el-table-column label="类别" width="130">
            <template #default="{ row }">
              <span :title="row.kindCode">{{ formatSkillKindCode(row.kindCode) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="postingCount" label="去重岗位数" width="120" />
        </el-table>
      </el-card>
    </template>
  </div>
</template>

<style scoped>
.mb-16 { margin-bottom: 16px; }
.mb-12 { margin-bottom: 12px; }
.inline-form { display: flex; gap: 8px; flex-wrap: wrap; }
.card-header { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.scope-note { font-size: 12px; color: #6b7280; }
.model-select-row { display: flex; align-items: center; gap: 8px; width: 100%; }
.job-box { margin-top: 10px; font-size: 13px; color: #1d4e89; }
.chart-box { height: 240px; width: 100%; }
</style>
