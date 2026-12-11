<script setup lang="ts">
import { inject, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { routeLocationKey } from 'vue-router';
import * as echarts from 'echarts';
import { listModelConfigVersions, type ModelConfigVersionView } from '@/api/analytics';
import {
  evaluateForecastRun,
  getForecastRunResults,
  getForecastRunStatus,
  submitForecastRun,
  type ForecastEvaluationView,
  type ForecastResultsView
} from '@/api/forecasts';
import type { JobView } from '@/api/types/common';
import { useAuthStore } from '@/stores/auth';
import { formatForecastAlertCode, formatStateCode } from '@/utils/labels';
import { formatApiError } from '@/utils/ui';

const route = inject(routeLocationKey, null);
const authStore = useAuthStore();
const models = ref<ModelConfigVersionView[]>([]);
const currentJob = ref<JobView | null>(null);
const resultsView = ref<ForecastResultsView | null>(null);
const evaluation = ref<ForecastEvaluationView | null>(null);
const loading = ref(false);
const errorText = ref('');
const noticeText = ref('');
const lookupRunId = ref('');

const runForm = reactive({
  modelConfigVersionId: '',
  groupBy: 'STANDARD_JOB' as 'STANDARD_JOB' | 'SKILL' | 'REGION',
  dateFrom: '2024-05-01',
  dateTo: '2024-09-28',
  horizonMonths: 3
});

const evalForm = reactive({
  cutoffMonth: '2024-08',
  holdoutMonth: '2024-09'
});

const chartRef = ref<HTMLElement | null>(null);
let chart: echarts.ECharts | null = null;
let pollTimer: ReturnType<typeof setTimeout> | null = null;

function stopPolling(): void {
  if (pollTimer) {
    clearTimeout(pollTimer);
    pollTimer = null;
  }
}

function renderChart(): void {
  if (!chartRef.value || !resultsView.value) return;
  chart = chart ?? echarts.init(chartRef.value);
  const items = resultsView.value.results;
  chart.setOption({
    tooltip: { trigger: 'axis' },
    xAxis: {
      type: 'category',
      data: items.map(
        (i) => `${i.standardJobName || i.skillName || i.regionName || i.resultId} (${i.periodStart.slice(0, 7)})`
      )
    },
    yAxis: { type: 'value', name: '需求预测值' },
    series: [
      {
        type: 'line',
        smooth: true,
        data: items.map((i) => i.metricValue),
        itemStyle: { color: '#1d4e89' }
      }
    ]
  });
}

async function loadResults(targetRunId?: string): Promise<void> {
  const id = (targetRunId ?? lookupRunId.value).trim();
  if (!id) {
    errorText.value = '请输入预测任务 ID（runId）';
    return;
  }
  loading.value = true;
  errorText.value = '';
  try {
    const [job, res] = await Promise.all([
      getForecastRunStatus(id),
      getForecastRunResults(id, { limit: 100 })
    ]);
    currentJob.value = job;
    resultsView.value = res;
    lookupRunId.value = id;
    await nextTick();
    renderChart();
  } catch (err) {
    errorText.value = formatApiError(err);
  } finally {
    loading.value = false;
  }
}

async function pollJob(runId: string): Promise<void> {
  stopPolling();
  try {
    const job = await getForecastRunStatus(runId);
    currentJob.value = job;
    if (job.status === 'QUEUED' || job.status === 'RUNNING') {
      pollTimer = setTimeout(() => void pollJob(runId), 1500);
      return;
    }
    if (job.status === 'SUCCEEDED') {
      await loadResults(runId);
    } else if (job.status === 'FAILED') {
      errorText.value = job.message || '预测任务执行失败';
    }
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function submitRun(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  evaluation.value = null;
  try {
    const job = await submitForecastRun({
      modelConfigVersionId: runForm.modelConfigVersionId || undefined,
      groupBy: runForm.groupBy,
      dateFrom: runForm.dateFrom || undefined,
      dateTo: runForm.dateTo || undefined,
      horizonMonths: runForm.horizonMonths
    });
    currentJob.value = job;
    lookupRunId.value = job.jobId;
    noticeText.value = `预测任务已受理（任务 #${job.jobId}，状态：${formatStateCode(job.status)}）`;
    if (job.status === 'SUCCEEDED') {
      await loadResults(job.jobId);
    } else if (job.status === 'QUEUED' || job.status === 'RUNNING') {
      pollTimer = setTimeout(() => void pollJob(job.jobId), 1500);
    } else {
      errorText.value = job.message || '预测任务失败';
    }
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function submitEvaluation(): Promise<void> {
  const id = lookupRunId.value.trim();
  if (!id) {
    errorText.value = '请先加载或发起一个预测任务';
    return;
  }
  errorText.value = '';
  noticeText.value = '';
  try {
    evaluation.value = await evaluateForecastRun(id, { ...evalForm });
    noticeText.value =
      evaluation.value.metricValue === null
        ? '评估完成：留出期无有效配对，平均绝对误差（MAE）保持空值并已记录说明'
        : `留出法评估完成（平均绝对误差 MAE=${evaluation.value.metricValue}）`;
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

onMounted(async () => {
  if (!authStore.session || authStore.hasPermission('model_config:read')) {
    try {
      models.value = await listModelConfigVersions('DEMAND_FORECAST');
      if (models.value.length > 0 && !runForm.modelConfigVersionId) {
        runForm.modelConfigVersionId = models.value[0].modelConfigVersionId;
      }
    } catch {
      // non-fatal model list lookup
    }
  }
  const qRunId = typeof route?.query?.runId === 'string' ? route.query.runId.trim() : '';
  if (qRunId) {
    lookupRunId.value = qRunId;
  }
  if (lookupRunId.value) {
    await loadResults(lookupRunId.value);
  }
});

onBeforeUnmount(() => {
  stopPolling();
  chart?.dispose();
});

defineExpose({
  runForm,
  evalForm,
  lookupRunId,
  submitRun,
  loadResults,
  submitEvaluation
});
</script>

<template>
  <div>
    <el-alert
      v-if="errorText"
      data-testid="forecast-error"
      :title="errorText"
      type="error"
      show-icon
      :closable="false"
      class="mb-16"
    />
    <el-alert
      v-if="noticeText"
      data-testid="forecast-notice"
      :title="noticeText"
      type="success"
      show-icon
      :closable="false"
      class="mb-16"
    />

    <el-card shadow="never" class="mb-16">
      <template #header>
        <div class="card-header">
          <span>发起人才需求预测与查询已有任务</span>
          <el-tag v-if="currentJob" :type="currentJob.status === 'FAILED' ? 'danger' : 'info'" size="small" :title="currentJob.status">
            任务 #{{ currentJob.jobId }} · {{ formatStateCode(currentJob.status) }}
          </el-tag>
        </div>
      </template>
      <div class="toolbar mb-12">
        <el-select v-model="runForm.groupBy" size="small" style="width: 145px">
          <el-option label="按标准岗位" value="STANDARD_JOB" />
          <el-option label="按技能标签" value="SKILL" />
          <el-option label="按长三角城市" value="REGION" />
        </el-select>
        <el-select v-model="runForm.modelConfigVersionId" clearable placeholder="默认预测模型" size="small" style="width: 170px">
          <el-option
            v-for="m in models"
            :key="m.modelConfigVersionId"
            :label="`${m.modelKey} (${m.versionKey})`"
            :value="m.modelConfigVersionId"
          />
        </el-select>
        <el-input v-model="runForm.dateFrom" placeholder="训练起 YYYY-MM-DD" size="small" style="width: 135px" />
        <el-input v-model="runForm.dateTo" placeholder="训练止 YYYY-MM-DD" size="small" style="width: 135px" />
        <el-input-number v-model="runForm.horizonMonths" :min="1" :max="12" size="small" style="width: 110px" />
        <el-button
          type="primary"
          size="small"
          data-testid="forecast-submit-btn"
          :disabled="authStore.session ? !authStore.hasPermission('forecast:write') : false"
          @click="submitRun"
        >发起预测</el-button>
      </div>
      <div class="toolbar">
        <el-input v-model="lookupRunId" data-testid="forecast-lookup-input" placeholder="已有预测 runId（如 101 / 102）" size="small" style="width: 220px" />
        <el-button size="small" data-testid="forecast-load-btn" @click="loadResults()">加载预测结果</el-button>
      </div>
    </el-card>

    <el-card v-if="resultsView" shadow="never" class="mb-16">
      <template #header>
        <div class="card-header">
          <span>预测趋势与异常波动预警（runId={{ resultsView.runId }}）</span>
          <span class="scope-note">
            实际观测范围：{{ resultsView.inputScope.dateFrom || '-' }} ~ {{ resultsView.inputScope.dateTo || '-' }}
            （有效月：{{ resultsView.inputScope.observedMonths ?? '-' }}）
          </span>
        </div>
      </template>
      <div ref="chartRef" class="chart-box mb-16" />
      <el-table :data="resultsView.results" v-loading="loading" size="small" stripe>
        <el-table-column prop="rankNo" label="排名" width="65" />
        <el-table-column label="预测维度对象" min-width="170">
          <template #default="{ row }">
            {{ row.standardJobName || row.skillName || row.regionName || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="预测区间" width="190">
          <template #default="{ row }">{{ row.periodStart }} ~ {{ row.periodEnd }}</template>
        </el-table-column>
        <el-table-column prop="metricValue" label="预测需求量" width="110" />
        <el-table-column label="预警信号" width="150">
          <template #default="{ row }">
            <el-tag v-if="row.alertCode" type="warning" size="small" :title="row.alertCode">{{ formatForecastAlertCode(row.alertCode) }}</el-tag>
            <span v-else class="muted">正常波动</span>
          </template>
        </el-table-column>
        <el-table-column label="预警依据" min-width="200">
          <template #default="{ row }">
            {{ row.alertBasis?.reason || row.alertBasis?.momChangeRate || '-' }}
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never">
      <template #header><span>留出法（Holdout MAE）评估</span></template>
      <div class="toolbar mb-12">
        <el-input v-model="evalForm.cutoffMonth" placeholder="截止训练月 YYYY-MM" size="small" style="width: 150px" />
        <el-input v-model="evalForm.holdoutMonth" placeholder="留出验证月 YYYY-MM" size="small" style="width: 150px" />
        <el-button
          type="primary"
          size="small"
          data-testid="forecast-eval-btn"
          :disabled="authStore.session ? !authStore.hasPermission('forecast:write') : false"
          @click="submitEvaluation"
        >登记留出评估</el-button>
      </div>
      <div v-if="evaluation" data-testid="forecast-eval-result" class="eval-box">
        <div>
          评估指标：<strong :title="evaluation.metricCode">{{
            evaluation.metricCode === 'MAE' || evaluation.metricCode === 'HOLDOUT_MAE'
              ? '留出法平均绝对误差 (MAE)'
              : evaluation.metricCode
          }}</strong> =
          <strong :title="evaluation.metricValue === null ? 'NULL' : String(evaluation.metricValue)">
            {{ evaluation.metricValue ?? '暂无（留出期缺有效配对）' }}
          </strong>
        </div>
        <div class="muted">依据说明：{{ JSON.stringify(evaluation.basis) }}</div>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mb-16 { margin-bottom: 16px; }
.card-header { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.toolbar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.scope-note { font-size: 12px; color: #6b7280; }
.chart-box { height: 240px; width: 100%; }
.muted { font-size: 12px; color: #6b7280; }
.eval-box { padding: 10px 12px; background: #f8fafc; border-radius: 6px; font-size: 13px; }
</style>
