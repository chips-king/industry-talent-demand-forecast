<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import {
  createQualityEvent,
  getPostingSources,
  queryQualityEvents,
  submitPostingMergeReview,
  type PostingEvidenceView,
  type QualityEventView
} from '@/api/governance';
import { ApiError } from '@/api/types/common';
import { formatChannel, formatQualityEventType, formatQualityRuleCode, formatStateCode } from '@/utils/labels';

const events = ref<QualityEventView[]>([]);
const nextCursor = ref<string | null>(null);
const total = ref(0);
const loading = ref(false);
const errorText = ref('');
const noticeText = ref('');

const filter = reactive({
  postingId: '',
  ruleCode: '',
  eventType: ''
});

const evalForm = reactive({
  postingId: '',
  sourceRecordId: '',
  precedingEventId: '',
  eventType: 'QUALITY_CHECK',
  ruleCode: 'SCORE_EVALUATION',
  basis: ''
});

const mergeForm = reactive({
  candidatePostingId: '',
  targetPostingId: '',
  decisionCode: 'MERGE' as 'MERGE' | 'KEEP_SEPARATE',
  reason: ''
});

const provenanceVisible = ref(false);
const provenanceData = ref<PostingEvidenceView | null>(null);

function formatErr(err: unknown): string {
  if (err instanceof ApiError) {
    return err.requestId ? `${err.message} (requestId: ${err.requestId})` : err.message;
  }
  return err instanceof Error ? err.message : '操作失败';
}

async function loadEvents(cursor?: string): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    const page = await queryQualityEvents({
      postingId: filter.postingId || undefined,
      ruleCode: filter.ruleCode || undefined,
      eventType: filter.eventType || undefined,
      cursor,
      limit: 20
    });
    events.value = page.items;
    nextCursor.value = page.nextCursor;
    total.value = page.total;
  } catch (err) {
    errorText.value = formatErr(err);
  } finally {
    loading.value = false;
  }
}

async function submitQualityAction(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const res = await createQualityEvent({
      postingId: evalForm.postingId || undefined,
      sourceRecordId: evalForm.sourceRecordId || undefined,
      precedingEventId: evalForm.precedingEventId || undefined,
      eventType: evalForm.eventType,
      ruleCode: evalForm.ruleCode || undefined,
      basis: evalForm.basis || undefined
    });
    noticeText.value = `质量事件已记录（eventId=${res.eventId}, score=${res.score ?? 'NULL'}）`;
    await loadEvents();
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

async function submitMerge(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const res = await submitPostingMergeReview({
      candidatePostingId: mergeForm.candidatePostingId,
      targetPostingId: mergeForm.targetPostingId,
      decisionCode: mergeForm.decisionCode,
      evidence: { reason: mergeForm.reason || '人工复核归并裁决' }
    });
    noticeText.value = `归并复核已记录（reviewId=${res.reviewId}, decision=${res.decisionCode}）`;
    await loadEvents();
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

async function inspectSources(postingId: string | null): Promise<void> {
  if (!postingId) return;
  errorText.value = '';
  try {
    provenanceData.value = await getPostingSources(postingId);
    provenanceVisible.value = true;
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

onMounted(() => {
  void loadEvents();
});

defineExpose({
  mergeForm,
  submitMerge
});
</script>

<template>
  <div>
    <el-alert
      v-if="errorText"
      data-testid="quality-error"
      :title="errorText"
      type="error"
      show-icon
      :closable="false"
      class="mb-16"
    />
    <el-alert
      v-if="noticeText"
      data-testid="quality-notice"
      :title="noticeText"
      type="success"
      show-icon
      :closable="false"
      class="mb-16"
    />

    <el-row :gutter="16" class="mb-16">
      <el-col :span="12">
        <el-card shadow="never">
          <template #header><span>质量评分检测 / 处理事件串联</span></template>
          <el-form label-width="95px" size="small">
            <el-row :gutter="8">
              <el-col :span="12"><el-form-item label="发布 ID"><el-input v-model="evalForm.postingId" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="来源记录 ID"><el-input v-model="evalForm.sourceRecordId" /></el-form-item></el-col>
              <el-col :span="12">
                <el-form-item label="动作类型">
                  <el-select v-model="evalForm.eventType" style="width: 100%">
                    <el-option label="执行规则评分" value="QUALITY_CHECK" />
                    <el-option label="人工标记已解决" value="RESOLVED" />
                    <el-option label="人工标记忽略" value="IGNORED" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="12"><el-form-item label="前置事件 ID"><el-input v-model="evalForm.precedingEventId" /></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="依据说明"><el-input v-model="evalForm.basis" placeholder="人工处置必填依据" /></el-form-item></el-col>
            </el-row>
            <el-button type="primary" size="small" data-testid="quality-submit-btn" @click="submitQualityAction">提交质量事件</el-button>
          </el-form>
        </el-card>
      </el-col>

      <el-col :span="12">
        <el-card shadow="never">
          <template #header><span>跨来源岗位归并复核（防并发冲突）</span></template>
          <el-form label-width="95px" size="small">
            <el-row :gutter="8">
              <el-col :span="12"><el-form-item label="候选发布 ID"><el-input v-model="mergeForm.candidatePostingId" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="目标发布 ID"><el-input v-model="mergeForm.targetPostingId" /></el-form-item></el-col>
              <el-col :span="12">
                <el-form-item label="归并裁决">
                  <el-select v-model="mergeForm.decisionCode" style="width: 100%">
                    <el-option label="确认归并" value="MERGE" />
                    <el-option label="保持独立" value="KEEP_SEPARATE" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="12"><el-form-item label="复核依据"><el-input v-model="mergeForm.reason" /></el-form-item></el-col>
            </el-row>
            <el-button type="primary" size="small" data-testid="merge-submit-btn" @click="submitMerge">提交归并复核</el-button>
          </el-form>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never">
      <template #header>
        <div class="toolbar">
          <el-input v-model="filter.postingId" placeholder="发布 ID" size="small" style="width: 120px" />
          <el-input v-model="filter.ruleCode" placeholder="规则编码" size="small" style="width: 160px" />
          <el-button type="primary" size="small" data-testid="quality-filter-btn" @click="loadEvents()">筛选台账</el-button>
          <span class="total-hint">共 {{ total }} 条</span>
        </div>
      </template>

      <el-table :data="events" v-loading="loading" size="small" stripe>
        <el-table-column prop="eventId" label="事件ID" width="80" />
        <el-table-column prop="postingId" label="发布ID" width="80" />
        <el-table-column prop="precedingEventId" label="前置事件" width="85" />
        <el-table-column label="质量规则" width="140" show-overflow-tooltip>
          <template #default="{ row }">
            <span :title="row.ruleCode">{{ formatQualityRuleCode(row.ruleCode) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="120" show-overflow-tooltip>
          <template #default="{ row }">
            <span :title="row.eventType">{{ formatQualityEventType(row.eventType) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="质量分" width="120">
          <template #default="{ row }">
            <el-tag v-if="row.score === null" type="info" size="small">留空（缺依据）</el-tag>
            <span v-else>{{ row.score }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="basis" label="评分/隔离依据" min-width="220" show-overflow-tooltip />
        <el-table-column label="溯源" width="90">
          <template #default="{ row }">
            <el-button v-if="row.postingId" link type="primary" size="small" @click="inspectSources(row.postingId)">
              查看来源
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="provenanceVisible" title="招聘发布来源溯源证据链" width="680px">
      <div v-if="provenanceData">
        <p><strong>岗位：</strong>{{ provenanceData.originalJobName }}（状态：<span :title="provenanceData.recordState">{{ formatStateCode(provenanceData.recordState) }}</span>）</p>
        <p v-if="provenanceData.mergedFromPostingIds.length">
          <strong>已归并候选发布：</strong>{{ provenanceData.mergedFromPostingIds.join(', ') }}
        </p>
        <el-table :data="provenanceData.sources" size="small" stripe>
          <el-table-column prop="sourceName" label="来源名称" width="150" />
          <el-table-column label="渠道" width="90">
            <template #default="{ row }">
              <span :title="row.channel">{{ formatChannel(row.channel) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="originRef" label="原始出处" min-width="180" show-overflow-tooltip />
          <el-table-column prop="complianceBasis" label="合规依据" min-width="140" show-overflow-tooltip />
        </el-table>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-16 { margin-bottom: 16px; }
.toolbar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.total-hint { margin-left: auto; font-size: 12px; color: #6b7280; }
</style>
