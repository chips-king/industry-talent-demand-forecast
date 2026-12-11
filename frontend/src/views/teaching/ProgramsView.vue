<script setup lang="ts">
import { inject, onMounted, reactive, ref } from 'vue';
import { routerKey } from 'vue-router';
import {
  createProgramAdjustment,
  listProgramAdjustments,
  reviewProgramAdjustment,
  type AnnualSummaryView,
  type ProgramAdjustmentView
} from '@/api/teaching';
import { useAuthStore } from '@/stores/auth';
import { formatStateCode } from '@/utils/labels';
import { formatApiError } from '@/utils/ui';

const router = inject(routerKey, null);
const authStore = useAuthStore();

const items = ref<ProgramAdjustmentView[]>([]);
const annualSummary = ref<AnnualSummaryView | null>(null);
const deliveryYear = ref<number>(2026);
const loading = ref(false);
const errorText = ref('');
const noticeText = ref('');

const createDialogVisible = ref(false);
const createForm = reactive({
  programId: '',
  reportId: '',
  deliveryYear: 2026,
  suggestion: '',
  projectIdsText: ''
});

function navigateTo(path: string): void {
  void router?.push(path);
}

async function loadAdjustments(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    const res = await listProgramAdjustments({ deliveryYear: deliveryYear.value, limit: 50 });
    items.value = res.items;
    annualSummary.value = res.annualSummary;
  } catch (err) {
    errorText.value = formatApiError(err);
  } finally {
    loading.value = false;
  }
}

async function submitCreate(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const projectIds = createForm.projectIdsText
      .split(/[,，\s]+/)
      .map((s) => s.trim())
      .filter(Boolean);
    await createProgramAdjustment({
      programId: createForm.programId.trim(),
      reportId: createForm.reportId.trim() || undefined,
      deliveryYear: createForm.deliveryYear,
      suggestion: createForm.suggestion.trim(),
      projectIds
    });
    createDialogVisible.value = false;
    createForm.suggestion = '';
    noticeText.value = '专业调整建议已提交至待审阅队列';
    await loadAdjustments();
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function handleReview(adjustmentId: string, decision: 'CONFIRMED' | 'REJECTED'): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const updated = await reviewProgramAdjustment(adjustmentId, {
      decision,
      comment: decision === 'CONFIRMED' ? '依据充分，准予纳入年度调整' : '产业依据不足，退回补充'
    });
    noticeText.value = `建议 #${updated.adjustmentId} 已更新为${formatStateCode(updated.reviewState)}`;
    await loadAdjustments();
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

onMounted(() => {
  void loadAdjustments();
});

defineExpose({
  createForm,
  submitCreate,
  handleReview
});
</script>

<template>
  <div>
    <el-alert v-if="errorText" data-testid="programs-error" :title="errorText" type="error" show-icon :closable="false" class="mb-16" />
    <el-alert v-if="noticeText" data-testid="programs-notice" :title="noticeText" type="success" show-icon :closable="false" class="mb-16" />

    <el-card shadow="never" class="mb-16" data-testid="annual-summary">
      <template #header>
        <div class="card-header">
          <span>专业动态调整年度交付核查（{{ deliveryYear }} 年度）</span>
          <div class="toolbar">
            <el-input-number v-model="deliveryYear" :min="2024" :max="2035" size="small" style="width: 110px" />
            <el-button size="small" @click="loadAdjustments">刷新核查</el-button>
            <el-button
              type="primary"
              size="small"
              data-testid="open-create-adjustment-btn"
              :disabled="authStore.session ? !authStore.hasPermission('program_adjustment:write') : false"
              @click="createDialogVisible = true"
            >新增调整建议</el-button>
          </div>
        </div>
      </template>

      <el-row v-if="annualSummary" :gutter="16" class="mb-12">
        <el-col :span="6"><div class="kpi-label">已确认建议数</div><div class="kpi-val">{{ annualSummary.confirmedAdjustmentCount }}</div></el-col>
        <el-col :span="6"><div class="kpi-label">关联配套项目数</div><div class="kpi-val">{{ annualSummary.confirmedLinkedProjectCount }}</div></el-col>
        <el-col :span="6"><div class="kpi-label">合计确认条目 / 年度阈值</div><div class="kpi-val">{{ annualSummary.totalConfirmedItems }} / {{ annualSummary.minRequiredItems }}</div></el-col>
        <el-col :span="6">
          <div class="kpi-label">年度交付核查结论</div>
          <div class="kpi-val">
            <el-tag :type="annualSummary.meetsAnnualTarget ? 'success' : 'danger'" size="large" data-testid="annual-target-tag">
              {{ annualSummary.meetsAnnualTarget ? '已达年度 ≥4 项要求' : '未达年度要求' }}
            </el-tag>
          </div>
        </el-col>
      </el-row>

      <div class="toolbar">
        <span class="scope-note">关联产业依据直达：</span>
        <el-button link type="primary" size="small" @click="navigateTo('/analysis/postings')">招聘多维分析</el-button>
        <el-button link type="primary" size="small" @click="navigateTo('/analysis/skills')">岗位技能分析</el-button>
        <el-button link type="primary" size="small" @click="navigateTo('/analysis/forecasts')">人才需求预测</el-button>
        <el-button link type="primary" size="small" @click="navigateTo('/reports')">年度报告</el-button>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header><span>专业调整建议审阅清单</span></template>
      <el-table :data="items" v-loading="loading" size="small" stripe>
        <el-table-column prop="adjustmentId" label="ID" width="70" />
        <el-table-column prop="programName" label="专业名称" width="160" />
        <el-table-column prop="suggestion" label="调整建议内容" min-width="240" show-overflow-tooltip />
        <el-table-column prop="reportId" label="依据报告ID" width="100" />
        <el-table-column label="配套项目ID" width="120">
          <template #default="{ row }">{{ row.projectIds.join(', ') || '-' }}</template>
        </el-table-column>
        <el-table-column label="审阅状态" width="110">
          <template #default="{ row }">
            <el-tag
              :type="row.reviewState === 'CONFIRMED' ? 'success' : row.reviewState === 'REJECTED' ? 'danger' : 'warning'"
              size="small"
              :title="row.reviewState"
            >
              {{ formatStateCode(row.reviewState) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="审阅操作" width="150">
          <template #default="{ row }">
            <template v-if="row.reviewState === 'PENDING'">
              <el-button
                link
                type="success"
                size="small"
                :data-testid="`confirm-adj-${row.adjustmentId}`"
                @click="handleReview(row.adjustmentId, 'CONFIRMED')"
              >确认</el-button>
              <el-button
                link
                type="danger"
                size="small"
                :data-testid="`reject-adj-${row.adjustmentId}`"
                @click="handleReview(row.adjustmentId, 'REJECTED')"
              >退回</el-button>
            </template>
            <span v-else>{{ row.reviewedAt || '已办结' }}</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="createDialogVisible" title="提交年度专业调整建议" width="480px">
      <el-form label-width="95px" size="small">
        <el-form-item label="专业标识"><el-input v-model="createForm.programId" placeholder="请输入目标专业 ID" /></el-form-item>
        <el-form-item label="依据报告ID"><el-input v-model="createForm.reportId" placeholder="可选：关联依据报告 ID" /></el-form-item>
        <el-form-item label="交付年度"><el-input-number v-model="createForm.deliveryYear" :min="2024" :max="2035" /></el-form-item>
        <el-form-item label="建议内容"><el-input v-model="createForm.suggestion" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="配套项目ID"><el-input v-model="createForm.projectIdsText" placeholder="可选：逗号分隔实践项目 ID" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreate">提交</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mb-16 { margin-bottom: 16px; }
.card-header { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.toolbar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.kpi-label { font-size: 12px; color: #6b7280; }
.kpi-val { margin-top: 6px; font-size: 20px; font-weight: 600; color: #0f2942; }
.scope-note { font-size: 12px; color: #6b7280; }
</style>
