<script setup lang="ts">
import { inject, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { routerKey } from 'vue-router';
import { listModelConfigVersions, type ModelConfigVersionView } from '@/api/analytics';
import {
  createReport,
  exportReport,
  getReport,
  listReports,
  type ReportView
} from '@/api/forecasts';
import { useAuthStore } from '@/stores/auth';
import { formatReportKind, formatStateCode } from '@/utils/labels';
import { formatApiError, triggerBlobDownload } from '@/utils/ui';

const authStore = useAuthStore();
const router = inject(routerKey, null);
const reports = ref<ReportView[]>([]);
const summaryModels = ref<ModelConfigVersionView[]>([]);
const selectedReport = ref<ReportView | null>(null);
const loading = ref(false);
const errorText = ref('');
const noticeText = ref('');

const createForm = reactive({
  title: '',
  reportKind: 'ANNUAL' as 'REGULAR' | 'ANNUAL',
  reportYear: 2026,
  forecastRunId: '',
  enableAiSummary: false,
  modelConfigVersionId: ''
});

let pollTimer: ReturnType<typeof setTimeout> | null = null;

function stopPolling(): void {
  if (pollTimer) {
    clearTimeout(pollTimer);
    pollTimer = null;
  }
}

function goToModelSettings(): void {
  void router?.push('/settings/models');
}

async function loadReports(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    const page = await listReports({ limit: 20 });
    reports.value = page.items;
    if (selectedReport.value) {
      const updated = page.items.find((r) => r.reportId === selectedReport.value?.reportId);
      if (updated) selectedReport.value = updated;
    } else if (page.items.length > 0) {
      selectedReport.value = page.items[0];
    }
  } catch (err) {
    errorText.value = formatApiError(err);
  } finally {
    loading.value = false;
  }
}

async function pollReportStatus(reportId: string): Promise<void> {
  stopPolling();
  try {
    const latest = await getReport(reportId);
    selectedReport.value = latest;
    await loadReports();
    if (latest.stateCode !== 'SUCCEEDED' && latest.stateCode !== 'FAILED') {
      pollTimer = setTimeout(() => void pollReportStatus(reportId), 1500);
    }
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function submitCreateReport(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  if (!createForm.title.trim()) {
    errorText.value = '请输入报告标题';
    return;
  }
  if (createForm.enableAiSummary && !createForm.modelConfigVersionId.trim()) {
    errorText.value = '启用 AI 摘要必须选择或指定已登记的分析与年度报告摘要模型配置版本';
    return;
  }
  try {
    const res = await createReport({
      title: createForm.title.trim(),
      reportKind: createForm.reportKind,
      reportYear: createForm.reportYear,
      forecastRunId: createForm.forecastRunId.trim() || undefined,
      enableAiSummary: createForm.enableAiSummary,
      modelConfigVersionId: createForm.enableAiSummary
        ? createForm.modelConfigVersionId.trim()
        : undefined
    });
    selectedReport.value = res.data;
    createForm.title = '';
    if (res.status === 202) {
      noticeText.value = `AI 摘要报告已异步受理（报告 #${res.data.reportId}）`;
      pollTimer = setTimeout(() => void pollReportStatus(res.data.reportId), 1500);
    } else {
      noticeText.value = `常规报告已生成（报告 #${res.data.reportId}，状态：${formatStateCode(res.data.stateCode)}）`;
    }
    await loadReports();
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function inspectReport(reportId: string): Promise<void> {
  errorText.value = '';
  try {
    selectedReport.value = await getReport(reportId);
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function handleExport(report: ReportView, format: 'docx' | 'pdf' | 'xlsx'): Promise<void> {
  if (report.stateCode !== 'SUCCEEDED') {
    errorText.value = `报告状态为${formatStateCode(report.stateCode)}，仅已成功状态允许导出`;
    return;
  }
  errorText.value = '';
  noticeText.value = '';
  try {
    const blob = await exportReport(report.reportId, format);
    triggerBlobDownload(blob, `report-${report.reportId}.${format}`);
    noticeText.value = `已导出报告 #${report.reportId} (${format.toUpperCase()})`;
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

onMounted(async () => {
  const modelPromise =
    !authStore.session || authStore.hasPermission('model_config:read')
      ? listModelConfigVersions('REPORT_SUMMARY')
          .then((list) => {
            summaryModels.value = list.filter((m) => m.stateCode === 'ACTIVE');
            if (summaryModels.value.length > 0 && !createForm.modelConfigVersionId) {
              createForm.modelConfigVersionId = summaryModels.value[0].modelConfigVersionId;
            }
          })
          .catch(() => {
            // regular report creation works without model_config:read
          })
      : Promise.resolve();
  await Promise.all([loadReports(), modelPromise]);
});

onBeforeUnmount(() => {
  stopPolling();
});

defineExpose({
  createForm,
  submitCreateReport,
  handleExport
});
</script>

<template>
  <div>
    <el-alert
      v-if="errorText"
      data-testid="reports-error"
      :title="errorText"
      type="error"
      show-icon
      :closable="false"
      class="mb-16"
    />
    <el-alert
      v-if="noticeText"
      data-testid="reports-notice"
      :title="noticeText"
      type="success"
      show-icon
      :closable="false"
      class="mb-16"
    />

    <el-card shadow="never" class="mb-16">
      <template #header><span>编制分析报告与年度报告（常规同步 / AI 摘要异步）</span></template>
      <div class="toolbar">
        <el-input v-model="createForm.title" data-testid="report-title-input" placeholder="输入报告标题" size="small" style="width: 240px" />
        <el-select v-model="createForm.reportKind" size="small" style="width: 120px">
          <el-option label="年度报告" value="ANNUAL" />
          <el-option label="常规分析" value="REGULAR" />
        </el-select>
        <el-input-number v-model="createForm.reportYear" :min="2020" :max="2035" size="small" style="width: 110px" />
        <el-input v-model="createForm.forecastRunId" placeholder="可选：关联预测 runId" size="small" style="width: 150px" />
        <el-switch v-model="createForm.enableAiSummary" active-text="启用AI摘要(异步)" inactive-text="常规同步" />
        <el-select
          v-if="createForm.enableAiSummary"
          v-model="createForm.modelConfigVersionId"
          data-testid="report-model-select"
          filterable
          allow-create
          clearable
          placeholder="选择或输入摘要模型ID"
          size="small"
          style="width: 210px"
        >
          <el-option
            v-for="m in summaryModels"
            :key="m.modelConfigVersionId"
            :label="`${m.modelKey} (${m.versionKey}) #${m.modelConfigVersionId}`"
            :value="m.modelConfigVersionId"
          />
        </el-select>
        <el-button
          v-if="!authStore.session || authStore.hasPermission('model_config:read')"
          link
          type="primary"
          size="small"
          data-testid="reports-goto-model-settings"
          @click="goToModelSettings"
        >配置模型与 API Key</el-button>
        <el-button
          type="primary"
          size="small"
          data-testid="report-create-btn"
          :disabled="authStore.session ? !authStore.hasPermission('report:write') : false"
          @click="submitCreateReport"
        >生成报告</el-button>
      </div>
    </el-card>

    <el-card shadow="never" class="mb-16">
      <template #header>
        <div class="card-header">
          <span>报告台账（仅已成功状态允许导出 Word / PDF / Excel）</span>
          <el-button size="small" @click="loadReports">刷新状态</el-button>
        </div>
      </template>
      <el-table :data="reports" v-loading="loading" size="small" stripe>
        <el-table-column prop="reportId" label="ID" width="75" />
        <el-table-column prop="title" label="报告标题" min-width="200" show-overflow-tooltip />
        <el-table-column label="类型" width="100">
          <template #default="{ row }">
            <span :title="row.reportKind">{{ formatReportKind(row.reportKind) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="reportYear" label="年度" width="80" />
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag
              :type="row.stateCode === 'SUCCEEDED' ? 'success' : row.stateCode === 'FAILED' ? 'danger' : 'warning'"
              size="small"
              :title="row.stateCode"
            >{{ formatStateCode(row.stateCode) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="failureReason" label="状态 / 失败说明" min-width="180" show-overflow-tooltip />
        <el-table-column label="操作与导出" width="290">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="inspectReport(row.reportId)">查看正文</el-button>
            <el-button
              link
              type="success"
              size="small"
              :data-testid="`export-docx-${row.reportId}`"
              :disabled="row.stateCode !== 'SUCCEEDED'"
              @click="handleExport(row, 'docx')"
            >Word</el-button>
            <el-button
              link
              type="success"
              size="small"
              :data-testid="`export-pdf-${row.reportId}`"
              :disabled="row.stateCode !== 'SUCCEEDED'"
              @click="handleExport(row, 'pdf')"
            >PDF</el-button>
            <el-button
              link
              type="success"
              size="small"
              :data-testid="`export-xlsx-${row.reportId}`"
              :disabled="row.stateCode !== 'SUCCEEDED'"
              @click="handleExport(row, 'xlsx')"
            >Excel</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card v-if="selectedReport" shadow="never" data-testid="report-detail-card">
      <template #header>
        <span>报告正文与统计依据：{{ selectedReport.title }}（#{{ selectedReport.reportId }}）</span>
      </template>
      <div class="basis-box mb-12">统计依据：{{ JSON.stringify(selectedReport.basis) }}</div>
      <pre class="content-pre">{{ selectedReport.reportContent || selectedReport.failureReason || '报告生成中，暂无正文。' }}</pre>
    </el-card>
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mb-16 { margin-bottom: 16px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
.toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.basis-box { font-size: 12px; color: #4b5563; background: #f8fafc; padding: 8px 12px; border-radius: 6px; }
.content-pre { margin: 0; white-space: pre-wrap; font-family: inherit; font-size: 13px; line-height: 1.6; color: #1f2937; }
</style>
