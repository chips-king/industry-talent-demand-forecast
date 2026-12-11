<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { exportAuditEvents, queryAuditEvents, type AuditEventView } from '@/api/users';
import { ApiError } from '@/api/types/common';
import { formatAuditEventType, formatResultCode, formatServiceName } from '@/utils/labels';

const events = ref<AuditEventView[]>([]);
const nextCursor = ref<string | null>(null);
const total = ref(0);
const loading = ref(false);
const errorText = ref('');

const query = reactive({
  actorId: '',
  eventType: ''
});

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
    const page = await queryAuditEvents({
      actorId: query.actorId || undefined,
      eventType: query.eventType || undefined,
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

async function handleExport(): Promise<void> {
  errorText.value = '';
  try {
    const blob = await exportAuditEvents({
      actorId: query.actorId || undefined,
      eventType: query.eventType || undefined,
      format: 'csv'
    });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'audit-events.csv';
    link.click();
    URL.revokeObjectURL(url);
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

onMounted(() => {
  void loadEvents();
});
</script>

<template>
  <div>
    <el-alert v-if="errorText" :title="errorText" type="error" show-icon :closable="false" class="mb-16" />

    <el-card shadow="never">
      <template #header>
        <div class="toolbar">
          <el-input v-model="query.actorId" placeholder="操作人 ID" size="small" style="width: 140px" />
          <el-input v-model="query.eventType" placeholder="事件编码（如 LOGIN）" size="small" style="width: 200px" />
          <el-button type="primary" size="small" data-testid="audit-query-btn" @click="loadEvents()">查询</el-button>
          <el-button data-testid="audit-export-btn" size="small" @click="handleExport">导出 CSV</el-button>
          <span class="total-hint">共 {{ total }} 条</span>
        </div>
      </template>

      <el-table :data="events" v-loading="loading" size="small" stripe>
        <el-table-column prop="eventId" label="事件 ID" width="70" />
        <el-table-column label="归属服务" width="118" show-overflow-tooltip>
          <template #default="{ row }">
            <span :title="row.sourceService">{{ formatServiceName(row.sourceService) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="actorId" label="操作者" width="66" />
        <el-table-column label="事件类型" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">
            <span :title="row.eventType">{{ formatAuditEventType(row.eventType) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="targetRef" label="目标引用" min-width="110" show-overflow-tooltip />
        <el-table-column label="结果" width="78">
          <template #default="{ row }">
            <el-tag :type="row.resultCode === 'SUCCESS' ? 'success' : row.resultCode === 'FAILURE' || row.resultCode === 'FAILED' ? 'danger' : 'info'" size="small" :title="row.resultCode">
              {{ formatResultCode(row.resultCode) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="occurredAt" label="发生时刻" width="162" show-overflow-tooltip />
        <el-table-column prop="detail" label="详情" min-width="120" show-overflow-tooltip />
      </el-table>

      <div v-if="nextCursor" class="pager">
        <el-button size="small" @click="loadEvents(nextCursor ?? undefined)">下一页</el-button>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.mb-16 {
  margin-bottom: 16px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.total-hint {
  margin-left: auto;
  font-size: 12px;
  color: #6b7280;
}

.pager {
  margin-top: 12px;
  text-align: right;
}
</style>
