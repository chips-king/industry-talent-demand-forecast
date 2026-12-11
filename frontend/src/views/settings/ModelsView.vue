<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import {
  createModelConfigVersion,
  listModelConfigVersions,
  updateModelConfigVersion,
  type ModelConfigVersionView
} from '@/api/analytics';
import { useAuthStore } from '@/stores/auth';
import { formatCapabilityCode, formatStateCode } from '@/utils/labels';
import { formatApiError } from '@/utils/ui';

interface CapabilityOption {
  code: string;
  label: string;
}

const capabilityOptions: CapabilityOption[] = [
  { code: 'SKILL_EXTRACTION', label: '岗位技能抽取' },
  { code: 'SKILL_TAG_MAPPING', label: '技能标签归一化建议' },
  { code: 'FIELD_MAPPING', label: '异构样本字段映射建议' },
  { code: 'REPORT_SUMMARY', label: '分析与年度报告摘要' },
  { code: 'DEMAND_FORECAST', label: '人才需求基线预测' }
];

const authStore = useAuthStore();
const canWrite = computed(() => !authStore.session || authStore.hasPermission('model_config:write'));

const configs = ref<ModelConfigVersionView[]>([]);
const filterCapability = ref('');
const loading = ref(false);
const saving = ref(false);
const errorText = ref('');
const noticeText = ref('');
const dialogVisible = ref(false);
const dialogMode = ref<'create' | 'edit'>('create');
const editingId = ref('');
const originalEndpoint = ref('');
const originalHasApiKey = ref(false);

function isSameOrigin(urlA: string, urlB: string): boolean {
  if (!urlA.trim() || !urlB.trim()) {
    return false;
  }
  try {
    const a = new URL(urlA.trim());
    const b = new URL(urlB.trim());
    const validSchemeA = a.protocol === 'http:' || a.protocol === 'https:';
    const validSchemeB = b.protocol === 'http:' || b.protocol === 'https:';
    if (!validSchemeA || !validSchemeB) {
      return false;
    }
    return a.origin.toLowerCase() === b.origin.toLowerCase();
  } catch {
    return false;
  }
}

const requiresKeyActionOnOriginChange = computed(() => {
  if (dialogMode.value !== 'edit' || form.isBuiltin || !originalHasApiKey.value) {
    return false;
  }
  const ep = form.endpoint.trim();
  if (!ep) {
    return false;
  }
  return !isSameOrigin(originalEndpoint.value, ep);
});

const form = reactive({
  capabilityCode: 'SKILL_EXTRACTION',
  modelKey: '',
  versionKey: 'v1',
  endpoint: '',
  model: '',
  readTimeoutMs: 15000,
  apiKey: '',
  clearApiKey: false,
  stateCode: 'ACTIVE' as 'ACTIVE' | 'DISABLED',
  isBuiltin: false,
  rawBuiltinRef: ''
});

function resetForm(): void {
  Object.assign(form, {
    capabilityCode: filterCapability.value || 'SKILL_EXTRACTION',
    modelKey: '',
    versionKey: 'v1',
    endpoint: '',
    model: '',
    readTimeoutMs: 15000,
    apiKey: '',
    clearApiKey: false,
    stateCode: 'ACTIVE',
    isBuiltin: false,
    rawBuiltinRef: ''
  });
}

function summarizeConfig(row: ModelConfigVersionView): string {
  if (row.builtinRef) {
    return row.builtinRef;
  }
  const timeout = row.readTimeoutMs ? `${row.readTimeoutMs}ms` : '';
  return [row.endpoint, row.model, timeout].filter(Boolean).join(' · ') || '-';
}

async function loadConfigs(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    configs.value = await listModelConfigVersions(filterCapability.value || undefined);
  } catch (err) {
    errorText.value = formatApiError(err);
  } finally {
    loading.value = false;
  }
}

function openCreateDialog(): void {
  dialogMode.value = 'create';
  editingId.value = '';
  originalEndpoint.value = '';
  originalHasApiKey.value = false;
  resetForm();
  dialogVisible.value = true;
}

function openEditDialog(row: ModelConfigVersionView): void {
  dialogMode.value = 'edit';
  editingId.value = row.modelConfigVersionId;
  originalEndpoint.value = row.endpoint ?? '';
  originalHasApiKey.value = Boolean(row.hasApiKey);
  resetForm();
  form.capabilityCode = row.capabilityCode;
  form.modelKey = row.modelKey;
  form.versionKey = row.versionKey;
  form.stateCode = row.stateCode === 'DISABLED' ? 'DISABLED' : 'ACTIVE';

  if (row.builtinRef) {
    form.isBuiltin = true;
    form.rawBuiltinRef = row.builtinRef;
  } else {
    form.endpoint = row.endpoint ?? '';
    form.model = row.model ?? row.modelKey;
    form.readTimeoutMs = typeof row.readTimeoutMs === 'number' ? row.readTimeoutMs : 15000;
  }
  dialogVisible.value = true;
}

function handleDialogClose(): void {
  form.apiKey = '';
  form.clearApiKey = false;
  originalEndpoint.value = '';
  originalHasApiKey.value = false;
  dialogVisible.value = false;
}

function validateEndpointInput(rawEndpoint: string): string | null {
  const ep = rawEndpoint.trim();
  if (!ep || !(ep.startsWith('http://') || ep.startsWith('https://'))) {
    errorText.value = '模型接口地址需以 http:// 或 https:// 开头（OpenAI 兼容接口地址）';
    return null;
  }
  try {
    const parsed = new URL(ep);
    if (parsed.username || parsed.password || ep.includes('@')) {
      errorText.value = '模型接口地址禁止包含内嵌用户名或密码，请使用专用 API Key 字段';
      return null;
    }
    if (parsed.search || parsed.hash || ep.includes('?') || ep.includes('#')) {
      errorText.value = '模型接口地址禁止携带查询参数或片段';
      return null;
    }
  } catch {
    errorText.value = '模型接口地址格式不正确';
    return null;
  }
  return ep;
}

function buildConfigRef(): string | null {
  if (form.isBuiltin) {
    return form.rawBuiltinRef;
  }
  const ep = validateEndpointInput(form.endpoint);
  if (!ep) {
    return null;
  }
  return JSON.stringify({
    endpoint: ep,
    model: form.model.trim() || form.modelKey.trim(),
    readTimeoutMs: Math.max(500, Number(form.readTimeoutMs) || 15000)
  });
}

async function submitForm(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';

  if (dialogMode.value === 'create') {
    if (!form.modelKey.trim() || !form.versionKey.trim()) {
      errorText.value = '请填写模型标识与配置版本号';
      return;
    }
  }

  const configRef = buildConfigRef();
  if (!configRef) {
    return;
  }

  const trimmedKey = form.apiKey.trim();
  if (trimmedKey && form.clearApiKey) {
    errorText.value = '不能同时填写新 API Key 并勾选清空密钥';
    return;
  }
  if (requiresKeyActionOnOriginChange.value && !trimmedKey && !form.clearApiKey) {
    errorText.value = '更换模型接口地址来源（协议/主机/端口）时不能沿用旧密钥，请填写新的 API Key 或勾选清空已存密钥';
    return;
  }

  saving.value = true;
  try {
    if (dialogMode.value === 'create') {
      await createModelConfigVersion({
        capabilityCode: form.capabilityCode,
        modelKey: form.modelKey.trim(),
        versionKey: form.versionKey.trim(),
        configRef,
        stateCode: form.stateCode,
        ...(trimmedKey ? { apiKey: trimmedKey } : {})
      });
      noticeText.value = trimmedKey
        ? '模型配置已保存，API Key 已按 AES-256-GCM 加密写入数据库'
        : '模型配置已保存';
    } else {
      await updateModelConfigVersion(editingId.value, {
        configRef,
        stateCode: form.stateCode,
        ...(form.clearApiKey ? { clearApiKey: true } : trimmedKey ? { apiKey: trimmedKey } : {})
      });
      noticeText.value = trimmedKey
        ? '模型配置已更新，新 API Key 已按 AES-256-GCM 加密写入数据库'
        : form.clearApiKey
          ? '模型配置已更新，数据库加密密钥已清空'
          : '模型配置已更新（保留原加密密钥不变）';
    }
    form.apiKey = '';
    form.clearApiKey = false;
    dialogVisible.value = false;
    await loadConfigs();
  } catch (err) {
    errorText.value = formatApiError(err);
  } finally {
    saving.value = false;
  }
}

onMounted(() => {
  void loadConfigs();
});

defineExpose({
  form,
  openCreateDialog,
  openEditDialog,
  submitForm
});
</script>

<template>
  <div>
    <el-alert
      type="info"
      show-icon
      :closable="false"
      class="mb-16"
      title="加密存储策略：API Key 通过专用安全字段提交并在服务端以 AES-256-GCM 加密落库，主密钥由运行环境变量注入（不入库）。页面与接口仅显示脱敏摘要，永不回传明文或密文。"
    />
    <el-alert v-if="errorText" :title="errorText" type="error" show-icon :closable="false" class="mb-16" />
    <el-alert v-if="noticeText" :title="noticeText" type="success" show-icon :closable="false" class="mb-16" />

    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>AI 模型与密钥配置</span>
          <div class="toolbar">
            <el-select
              v-model="filterCapability"
              clearable
              placeholder="按 AI 能力筛选"
              size="small"
              style="width: 240px"
              @change="loadConfigs"
            >
              <el-option v-for="c in capabilityOptions" :key="c.code" :label="c.label" :value="c.code" />
            </el-select>
            <el-button size="small" @click="loadConfigs">刷新</el-button>
            <el-button
              type="primary"
              size="small"
              data-testid="add-model-config-btn"
              :disabled="!canWrite"
              @click="openCreateDialog"
            >新增模型配置</el-button>
          </div>
        </div>
      </template>

      <el-table :data="configs" v-loading="loading" size="small" stripe>
        <el-table-column prop="modelConfigVersionId" label="ID" width="52" />
        <el-table-column label="AI 能力" width="148" show-overflow-tooltip>
          <template #default="{ row }">
            <span :title="row.capabilityCode">{{ formatCapabilityCode(row.capabilityCode) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="modelKey" label="模型标识" width="126" show-overflow-tooltip />
        <el-table-column prop="versionKey" label="版本" width="64" show-overflow-tooltip />
        <el-table-column label="接口与参数配置" min-width="170" show-overflow-tooltip>
          <template #default="{ row }">
            {{ summarizeConfig(row) }}
          </template>
        </el-table-column>
        <el-table-column label="API Key 密钥状态" width="138">
          <template #default="{ row }">
            <el-tag v-if="row.hasApiKey" type="success" size="small">
              {{ row.apiKeyMasked || '已加密存储' }}
            </el-tag>
            <el-tag v-else type="info" size="small">
              {{ row.builtinRef ? '内置算法免密钥' : '未配置密钥' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="row.stateCode === 'ACTIVE' ? 'success' : 'warning'" size="small" :title="row.stateCode">
              {{ formatStateCode(row.stateCode) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="116">
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              size="small"
              :data-testid="`edit-model-${row.modelConfigVersionId}`"
              :disabled="!canWrite"
              @click="openEditDialog(row)"
            >编辑 / 配置密钥</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      data-testid="model-config-dialog"
      :title="dialogMode === 'create' ? '新增 AI 模型与加密密钥配置' : `编辑模型配置 #${editingId}`"
      width="560px"
      @close="handleDialogClose"
    >
      <el-alert
        v-if="requiresKeyActionOnOriginChange"
        data-testid="models-cross-origin-alert"
        type="warning"
        show-icon
        :closable="false"
        class="mb-16"
        title="检测到模型接口地址已跨源变更：为防止旧密钥外发至新地址，本次保存必须填写新的 API Key 或勾选清空已存密钥。"
      />
      <el-form label-width="115px" size="small">
        <el-form-item label="AI 能力">
          <el-select v-model="form.capabilityCode" :disabled="dialogMode === 'edit'" style="width: 100%">
            <el-option v-for="c in capabilityOptions" :key="c.code" :label="c.label" :value="c.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="模型标识">
          <el-input
            v-model="form.modelKey"
            :disabled="dialogMode === 'edit'"
            placeholder="例如 qwen-plus、deepseek-chat"
          />
        </el-form-item>
        <el-form-item label="配置版本号">
          <el-input v-model="form.versionKey" :disabled="dialogMode === 'edit'" placeholder="例如 v1" />
        </el-form-item>

        <template v-if="form.isBuiltin">
          <el-form-item label="内置模型引用">
            <el-input v-model="form.rawBuiltinRef" disabled />
          </el-form-item>
        </template>
        <template v-else>
          <el-form-item label="接口 Base URL">
            <el-input
              v-model="form.endpoint"
              placeholder="例如 https://dashscope.aliyuncs.com/compatible-mode"
            />
          </el-form-item>
          <el-form-item label="上游模型名">
            <el-input v-model="form.model" placeholder="默认与模型标识一致（如 qwen-plus）" />
          </el-form-item>
          <el-form-item label="读取超时 (ms)">
            <el-input-number v-model="form.readTimeoutMs" :min="500" :max="120000" :step="1000" />
          </el-form-item>
          <el-form-item label="API Key 密钥">
            <el-input
              v-model="form.apiKey"
              data-testid="model-api-key-input"
              type="password"
              show-password
              autocomplete="new-password"
              :placeholder="dialogMode === 'edit'
                ? (requiresKeyActionOnOriginChange
                  ? '地址已跨源变更：请填写新 API Key，或勾选下方“清空已存密钥”'
                  : '留空表示保持原有加密密钥不变；输入新值将轮换加密覆盖')
                : '输入大模型 API Key（服务端 AES-256-GCM 加密入库）'"
            />
          </el-form-item>
          <el-form-item v-if="dialogMode === 'edit'" label="清空已存密钥">
            <el-checkbox
              v-model="form.clearApiKey"
              data-testid="models-clear-key-checkbox"
              :disabled="Boolean(form.apiKey.trim())"
            >
              清除数据库中保存的加密 API Key
            </el-checkbox>
          </el-form-item>
        </template>

        <el-form-item label="启用状态">
          <el-radio-group v-model="form.stateCode">
            <el-radio value="ACTIVE">启用</el-radio>
            <el-radio value="DISABLED">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleDialogClose">取消</el-button>
        <el-button type="primary" :loading="saving" data-testid="model-config-submit-btn" @click="submitForm">
          加密保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-16 {
  margin-bottom: 16px;
}
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
</style>
