<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import {
  createDataSource,
  createIngestionTask,
  getBatchStatus,
  listDataSources,
  listIngestionTasks,
  submitJsonBatch,
  updateIngestionTask,
  uploadBatchFile,
  type DataSourceView,
  type IngestionTaskView
} from '@/api/dataSources';
import { ApiError, type JobView } from '@/api/types/common';
import { formatChannel, formatIngestionMethod, formatStateCode } from '@/utils/labels';

const dataSources = ref<DataSourceView[]>([]);
const tasks = ref<IngestionTaskView[]>([]);
const selectedTaskId = ref('');
const selectedFile = ref<File | null>(null);
const currentJob = ref<JobView | null>(null);
const errorText = ref('');
const loading = ref(false);
const submitting = ref(false);

const sourceDialogVisible = ref(false);
const sourceForm = reactive({
  sourceKey: '',
  sourceName: '',
  channel: 'TEMPLATE',
  originRef: '',
  complianceBasis: ''
});

const taskDialogVisible = ref(false);
const taskForm = reactive({
  sourceId: '',
  methodCode: 'TEMPLATE_IMPORT',
  scheduleRef: '',
  stateCode: 'ACTIVE'
});

const apiConnectorForm = reactive({
  endpointUrl: '',
  mode: 'API_CONNECTOR' as 'API_CONNECTOR' | 'INCREMENTAL'
});

const manualForm = reactive({
  enterpriseName: '',
  originalJobName: '',
  cityName: '',
  industryName: 'IT服务',
  publishedDate: '',
  education: '',
  experience: '',
  salaryText: '',
  jobDescription: '',
  originRef: ''
});

let pollTimer: ReturnType<typeof setTimeout> | null = null;

function formatErr(err: unknown): string {
  if (err instanceof ApiError) {
    return err.requestId ? `${err.message} (requestId: ${err.requestId})` : err.message;
  }
  return err instanceof Error ? err.message : '操作失败';
}

function generateIdempotencyKey(): string {
  return `ui-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

async function loadAll(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    const [srcs, taskList] = await Promise.all([listDataSources(), listIngestionTasks()]);
    dataSources.value = srcs;
    tasks.value = taskList;
    if (!selectedTaskId.value && taskList.length > 0) {
      selectedTaskId.value = taskList[0].taskId;
    }
    if (!sourceForm.sourceKey && srcs.length > 0 && !taskForm.sourceId) {
      taskForm.sourceId = srcs[0].sourceId;
    }
  } catch (err) {
    errorText.value = formatErr(err);
  } finally {
    loading.value = false;
  }
}

async function handleCreateSource(): Promise<void> {
  errorText.value = '';
  try {
    await createDataSource({ ...sourceForm });
    sourceDialogVisible.value = false;
    Object.assign(sourceForm, {
      sourceKey: '',
      sourceName: '',
      channel: 'TEMPLATE',
      originRef: '',
      complianceBasis: ''
    });
    await loadAll();
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

async function handleCreateTask(): Promise<void> {
  errorText.value = '';
  try {
    await createIngestionTask({
      sourceId: taskForm.sourceId,
      methodCode: taskForm.methodCode,
      scheduleRef: taskForm.scheduleRef || undefined,
      stateCode: taskForm.stateCode
    });
    taskDialogVisible.value = false;
    await loadAll();
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

async function toggleTaskState(task: IngestionTaskView): Promise<void> {
  errorText.value = '';
  try {
    const nextState = task.stateCode === 'ACTIVE' ? 'PAUSED' : 'ACTIVE';
    await updateIngestionTask(task.taskId, { stateCode: nextState });
    await loadAll();
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

function handleFileInputChange(event: Event): void {
  const target = event.target as HTMLInputElement;
  selectedFile.value = target.files && target.files.length > 0 ? target.files[0] : null;
}

function schedulePoll(batchId: string): void {
  clearPollTimer();
  pollTimer = setTimeout(async () => {
    try {
      const latest = await getBatchStatus(batchId);
      currentJob.value = latest;
      if (latest.status === 'QUEUED' || latest.status === 'RUNNING') {
        schedulePoll(batchId);
      }
    } catch (err) {
      errorText.value = formatErr(err);
    }
  }, 1500);
}

function clearPollTimer(): void {
  if (pollTimer !== null) {
    clearTimeout(pollTimer);
    pollTimer = null;
  }
}

async function handleUploadSubmit(): Promise<void> {
  errorText.value = '';
  if (!selectedTaskId.value) {
    errorText.value = '请先选择采集任务';
    return;
  }
  if (!selectedFile.value) {
    errorText.value = '请选择要上传的 .xlsx 或 .csv 文件';
    return;
  }
  submitting.value = true;
  try {
    const job = await uploadBatchFile(selectedTaskId.value, selectedFile.value, generateIdempotencyKey());
    currentJob.value = job;
    if (job.status === 'QUEUED' || job.status === 'RUNNING') {
      schedulePoll(job.jobId);
    }
  } catch (err) {
    errorText.value = formatErr(err);
  } finally {
    submitting.value = false;
  }
}

async function handleApiConnectorSubmit(): Promise<void> {
  errorText.value = '';
  if (!selectedTaskId.value || !apiConnectorForm.endpointUrl.trim()) {
    errorText.value = '请选择任务并填写上游接口地址';
    return;
  }
  submitting.value = true;
  try {
    const job = await submitJsonBatch(
      selectedTaskId.value,
      {
        mode: apiConnectorForm.mode,
        endpointUrl: apiConnectorForm.endpointUrl.trim()
      },
      generateIdempotencyKey()
    );
    currentJob.value = job;
    if (job.status === 'QUEUED' || job.status === 'RUNNING') {
      schedulePoll(job.jobId);
    }
  } catch (err) {
    errorText.value = formatErr(err);
  } finally {
    submitting.value = false;
  }
}

async function handleManualSubmit(): Promise<void> {
  errorText.value = '';
  if (!manualForm.originalJobName.trim() || !manualForm.originRef.trim()) {
    errorText.value = '手工补录必须填写岗位名称与可核对原始出处';
    return;
  }
  if (!selectedTaskId.value) {
    errorText.value = '请先选择采集任务';
    return;
  }
  submitting.value = true;
  try {
    const job = await submitJsonBatch(
      selectedTaskId.value,
      {
        mode: 'MANUAL_ENTRY',
        record: { ...manualForm }
      },
      generateIdempotencyKey()
    );
    currentJob.value = job;
    if (job.status === 'QUEUED' || job.status === 'RUNNING') {
      schedulePoll(job.jobId);
    }
  } catch (err) {
    errorText.value = formatErr(err);
  } finally {
    submitting.value = false;
  }
}

onMounted(() => {
  void loadAll();
});

onBeforeUnmount(() => {
  clearPollTimer();
});

defineExpose({
  selectedFile,
  manualForm,
  handleUploadSubmit,
  handleManualSubmit
});
</script>

<template>
  <div class="sources-page">
    <el-alert
      v-if="errorText"
      data-testid="sources-error"
      :title="errorText"
      type="error"
      show-icon
      :closable="false"
      class="mb-16"
    />

    <div class="sources-grid mb-16">
      <el-card shadow="never">
        <template #header>
          <div class="card-header">
            <span>合法数据来源与合规依据</span>
            <el-button type="primary" size="small" data-testid="open-create-source-btn" @click="sourceDialogVisible = true">登记来源</el-button>
          </div>
        </template>
        <el-table :data="dataSources" v-loading="loading" size="small" stripe>
          <el-table-column prop="sourceKey" label="编码" width="110" show-overflow-tooltip />
          <el-table-column prop="sourceName" label="来源名称" min-width="110" show-overflow-tooltip />
          <el-table-column label="渠道" width="84">
            <template #default="{ row }">
              <span :title="row.channel">{{ formatChannel(row.channel) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="originRef" label="原始出处" min-width="110" show-overflow-tooltip />
          <el-table-column prop="complianceBasis" label="合规依据" min-width="110" show-overflow-tooltip />
        </el-table>
      </el-card>

      <el-card shadow="never">
        <template #header>
          <div class="card-header">
            <span>采集与导入任务</span>
            <el-button type="primary" size="small" data-testid="open-create-task-btn" @click="taskDialogVisible = true">新建任务</el-button>
          </div>
        </template>
        <el-table :data="tasks" v-loading="loading" size="small" stripe>
          <el-table-column prop="taskId" label="ID" width="48" />
          <el-table-column label="采集方式" min-width="115" show-overflow-tooltip>
            <template #default="{ row }">
              <span :title="row.methodCode">{{ formatIngestionMethod(row.methodCode) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="incrementalCursor" label="游标" min-width="70" show-overflow-tooltip />
          <el-table-column label="状态" width="78">
            <template #default="{ row }">
              <el-tag :type="row.stateCode === 'ACTIVE' ? 'success' : 'info'" size="small" :title="row.stateCode">
                {{ formatStateCode(row.stateCode) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="104">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="selectedTaskId = row.taskId">
                选中
              </el-button>
              <el-button link type="warning" size="small" @click="toggleTaskState(row)">
                {{ row.stateCode === 'ACTIVE' ? '停用' : '启用' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </div>

    <el-row :gutter="16">
      <el-col :span="14">
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span>批次受理工作台（当前任务 ID：{{ selectedTaskId || '未选择' }}）</span>
            </div>
          </template>
          <el-tabs>
            <el-tab-pane label="模板文件导入 (.xlsx / .csv)">
              <div class="upload-box">
                <input
                  data-testid="batch-file-input"
                  type="file"
                  accept=".xlsx,.csv"
                  @change="handleFileInputChange"
                />
                <el-button
                  data-testid="upload-submit-btn"
                  type="primary"
                  :loading="submitting"
                  @click="handleUploadSubmit"
                >
                  上传并提交异步批次
                </el-button>
              </div>
            </el-tab-pane>

            <el-tab-pane label="手工补录（长三角+IT服务业）">
              <el-form label-width="95px" size="small">
                <el-row :gutter="12">
                  <el-col :span="12">
                    <el-form-item label="企业名称">
                      <el-input v-model="manualForm.enterpriseName" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="岗位名称" required>
                      <el-input v-model="manualForm.originalJobName" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="工作城市">
                      <el-input v-model="manualForm.cityName" placeholder="如：南京、杭州、上海、合肥" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="发布日期">
                      <el-input v-model="manualForm.publishedDate" placeholder="YYYY-MM-DD" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="行业类别">
                      <el-input v-model="manualForm.industryName" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="12">
                    <el-form-item label="薪资文本">
                      <el-input v-model="manualForm.salaryText" placeholder="如：12-18K" />
                    </el-form-item>
                  </el-col>
                  <el-col :span="24">
                    <el-form-item label="原始出处" required>
                      <el-input v-model="manualForm.originRef" placeholder="必须提供可核对原始出处" />
                    </el-form-item>
                  </el-col>
                </el-row>
                <el-button type="primary" data-testid="manual-submit-btn" :loading="submitting" @click="handleManualSubmit">提交补录</el-button>
              </el-form>
            </el-tab-pane>

            <el-tab-pane label="上游 API 增量接入">
              <el-form label-width="95px" size="small">
                <el-form-item label="接入模式">
                  <el-select v-model="apiConnectorForm.mode">
                    <el-option label="API 全量接入" value="API_CONNECTOR" />
                    <el-option label="游标增量采集" value="INCREMENTAL" />
                  </el-select>
                </el-form-item>
                <el-form-item label="接口 URL">
                  <el-input v-model="apiConnectorForm.endpointUrl" placeholder="http://..." />
                </el-form-item>
                <el-button type="primary" :loading="submitting" @click="handleApiConnectorSubmit">
                  触发接口批次
                </el-button>
              </el-form>
            </el-tab-pane>
          </el-tabs>
        </el-card>
      </el-col>

      <el-col :span="10">
        <el-card shadow="never" data-testid="job-status-card">
          <template #header>
            <span>异步批次进度（实时轮询）</span>
          </template>
          <div v-if="currentJob" class="job-meta">
            <div><strong>批次 ID：</strong>{{ currentJob.jobId }}</div>
            <div>
              <strong>状态：</strong>
              <el-tag :type="currentJob.status === 'SUCCEEDED' ? 'success' : currentJob.status === 'FAILED' ? 'danger' : 'info'" :title="currentJob.status">
                {{ formatStateCode(currentJob.status) }}
              </el-tag>
            </div>
            <div>
              <strong>进度：</strong>
              {{ currentJob.progress.processedCount }} / {{ currentJob.progress.totalCount }}
              （失败：{{ currentJob.progress.failedCount }}）
            </div>
            <div><strong>说明：</strong>{{ currentJob.message || '-' }}</div>
            <div v-if="currentJob.failureCode"><strong>失败码：</strong>{{ currentJob.failureCode }}</div>
          </div>
          <el-empty v-else description="尚未提交批次" :image-size="60" />
        </el-card>
      </el-col>
    </el-row>

    <el-dialog v-model="sourceDialogVisible" title="登记合法数据来源" width="460px">
      <el-form label-width="85px" size="small">
        <el-form-item label="来源编码"><el-input v-model="sourceForm.sourceKey" /></el-form-item>
        <el-form-item label="来源名称"><el-input v-model="sourceForm.sourceName" /></el-form-item>
        <el-form-item label="渠道">
          <el-select v-model="sourceForm.channel">
            <el-option label="模板导入" value="TEMPLATE" />
            <el-option label="接口接入" value="API" />
            <el-option label="手工补录" value="MANUAL" />
            <el-option label="合规采集" value="CRAWLER" />
          </el-select>
        </el-form-item>
        <el-form-item label="原始出处"><el-input v-model="sourceForm.originRef" /></el-form-item>
        <el-form-item label="合规依据"><el-input v-model="sourceForm.complianceBasis" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sourceDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleCreateSource">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="taskDialogVisible" title="新建采集任务" width="420px">
      <el-form label-width="85px" size="small">
        <el-form-item label="来源 ID">
          <el-select v-model="taskForm.sourceId">
            <el-option v-for="s in dataSources" :key="s.sourceId" :label="s.sourceName" :value="s.sourceId" />
          </el-select>
        </el-form-item>
        <el-form-item label="方式">
          <el-select v-model="taskForm.methodCode">
            <el-option label="模板文件导入" value="TEMPLATE_IMPORT" />
            <el-option label="上游接口接入" value="API_CONNECTOR" />
            <el-option label="定时调度采集" value="SCHEDULED" />
            <el-option label="手工补录" value="MANUAL_ENTRY" />
          </el-select>
        </el-form-item>
        <el-form-item label="调度规则"><el-input v-model="taskForm.scheduleRef" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="taskDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleCreateTask">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-16 {
  margin-bottom: 16px;
}

.sources-grid {
  display: grid;
  grid-template-columns: minmax(0, 13fr) minmax(0, 11fr);
  gap: 16px;
}

.sources-grid > * {
  min-width: 0;
}

@media (max-width: 1360px) {
  .sources-grid {
    grid-template-columns: 1fr;
  }
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.upload-box {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
}

.job-meta {
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 13px;
}
</style>
