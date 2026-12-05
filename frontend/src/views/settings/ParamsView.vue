<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { listSystemConfigs, updateSystemConfig, type SystemConfigView } from '@/api/users';
import { ApiError } from '@/api/types/common';

const configs = ref<SystemConfigView[]>([]);
const loading = ref(false);
const errorText = ref('');
const dialogVisible = ref(false);
const editForm = reactive({
  configKey: '',
  configValue: '',
  description: ''
});

function formatErr(err: unknown): string {
  if (err instanceof ApiError) {
    return err.requestId ? `${err.message} (requestId: ${err.requestId})` : err.message;
  }
  return err instanceof Error ? err.message : '操作失败';
}

async function loadConfigs(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    configs.value = await listSystemConfigs();
  } catch (err) {
    errorText.value = formatErr(err);
  } finally {
    loading.value = false;
  }
}

function openEditDialog(row: SystemConfigView): void {
  editForm.configKey = row.configKey;
  editForm.configValue = row.configValue;
  editForm.description = row.description ?? '';
  dialogVisible.value = true;
}

async function submitEdit(): Promise<void> {
  errorText.value = '';
  try {
    await updateSystemConfig(editForm.configKey, {
      configValue: editForm.configValue,
      description: editForm.description
    });
    dialogVisible.value = false;
    await loadConfigs();
  } catch (err) {
    errorText.value = formatErr(err);
  }
}

onMounted(() => {
  void loadConfigs();
});

defineExpose({
  openEditDialog,
  editForm,
  submitEdit
});
</script>

<template>
  <div>
    <el-alert v-if="errorText" :title="errorText" type="error" show-icon :closable="false" class="mb-16" />

    <el-card shadow="never">
      <template #header>
        <span>系统可配置参数（system_config）</span>
      </template>
      <el-table :data="configs" v-loading="loading" size="small" stripe>
        <el-table-column prop="configKey" label="参数键" min-width="220" />
        <el-table-column prop="configValue" label="参数值" min-width="200" show-overflow-tooltip />
        <el-table-column prop="description" label="说明" min-width="220" show-overflow-tooltip />
        <el-table-column prop="updatedAt" label="更新时间" width="200" />
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEditDialog(row)">修改</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" :title="`修改参数：${editForm.configKey}`" width="480px">
      <el-form label-width="80px" size="small">
        <el-form-item label="参数取值">
          <el-input v-model="editForm.configValue" type="textarea" :rows="3" />
        </el-form-item>
        <el-form-item label="参数说明">
          <el-input v-model="editForm.description" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-16 {
  margin-bottom: 16px;
}
</style>
