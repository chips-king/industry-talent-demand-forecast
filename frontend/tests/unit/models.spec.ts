import { beforeEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount } from '@vue/test-utils';
import ElementPlus from 'element-plus';
import { createPinia, setActivePinia } from 'pinia';
import ModelsView from '@/views/settings/ModelsView.vue';
import { useAuthStore } from '@/stores/auth';
import * as analyticsApi from '@/api/analytics';

vi.mock('@/api/analytics', () => ({
  listModelConfigVersions: vi.fn(),
  createModelConfigVersion: vi.fn(),
  updateModelConfigVersion: vi.fn()
}));

function setWriteSession(): void {
  const auth = useAuthStore();
  auth.setSession({
    userId: '1',
    accountKey: 'admin',
    displayName: '系统管理员',
    roleCodes: ['SYSTEM_ADMIN'],
    permissionCodes: ['model_config:read', 'model_config:write'],
    dataScopes: [{ scopeType: 'SYSTEM_SCOPE', scopeKey: 'ALL' }],
    accessToken: 'jwt-admin',
    expiresAt: '2026-12-05T12:00:00+08:00'
  });
}

describe('ModelsView encrypted API key config contract (AC-04)', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    sessionStorage.clear();
    vi.clearAllMocks();
  });

  it('ac04ShouldDisplayMaskedApiKeyAndSubmitEncryptedCreateRequest', async () => {
    setWriteSession();
    vi.mocked(analyticsApi.listModelConfigVersions).mockResolvedValue([
      {
        modelConfigVersionId: '10',
        capabilityCode: 'SKILL_EXTRACTION',
        capabilityName: '岗位技能抽取',
        modelKey: 'qwen-plus',
        versionKey: 'v1',
        endpoint: 'https://dashscope.aliyuncs.com/compatible-mode',
        model: 'qwen-plus',
        readTimeoutMs: 15000,
        builtinRef: null,
        stateCode: 'ACTIVE',
        hasApiKey: true,
        apiKeyMasked: 'sk-****4321'
      }
    ]);
    vi.mocked(analyticsApi.createModelConfigVersion).mockResolvedValue({
      modelConfigVersionId: '11',
      capabilityCode: 'REPORT_SUMMARY',
      capabilityName: '分析与年度报告摘要生成',
      modelKey: 'deepseek-chat',
      versionKey: 'v1',
      endpoint: 'https://api.deepseek.com',
      model: 'deepseek-chat',
      readTimeoutMs: 15000,
      builtinRef: null,
      stateCode: 'ACTIVE',
      hasApiKey: true,
      apiKeyMasked: 'sk-****8899'
    });

    const wrapper = mount(ModelsView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    expect(wrapper.text()).toContain('sk-****4321');
    expect(wrapper.text()).toContain('qwen-plus');
    expect(wrapper.html()).not.toContain('环境变量兜底名');
    expect(wrapper.html()).not.toContain('apiKeyEnv');

    const vm = wrapper.vm as unknown as {
      openCreateDialog: () => void;
      form: {
        capabilityCode: string;
        modelKey: string;
        versionKey: string;
        endpoint: string;
        model: string;
        readTimeoutMs: number;
        apiKey: string;
        stateCode: 'ACTIVE' | 'DISABLED';
      };
      submitForm: () => Promise<void>;
    };

    vm.openCreateDialog();
    vm.form.capabilityCode = 'REPORT_SUMMARY';
    vm.form.modelKey = 'deepseek-chat';
    vm.form.versionKey = 'v1';
    vm.form.endpoint = 'https://api.deepseek.com';
    vm.form.model = 'deepseek-chat';
    vm.form.readTimeoutMs = 15000;
    vm.form.apiKey = 'sk-test-secret-8899';
    vm.form.stateCode = 'ACTIVE';

    await vm.submitForm();
    await flushPromises();

    expect(analyticsApi.createModelConfigVersion).toHaveBeenCalledTimes(1);
    const callArg = vi.mocked(analyticsApi.createModelConfigVersion).mock.calls[0][0];
    expect(callArg.apiKey).toBe('sk-test-secret-8899');
    expect(callArg.configRef).not.toContain('sk-test-secret-8899');
    expect(JSON.parse(callArg.configRef)).toEqual({
      endpoint: 'https://api.deepseek.com',
      model: 'deepseek-chat',
      readTimeoutMs: 15000
    });
    expect(vm.form.apiKey).toBe('');
  });

  it('ac04ShouldPreserveKeyWhenBlankOnEditAndSupportClearApiKey', async () => {
    setWriteSession();
    const existingRow: analyticsApi.ModelConfigVersionView = {
      modelConfigVersionId: '10',
      capabilityCode: 'SKILL_EXTRACTION',
      capabilityName: '岗位技能抽取',
      modelKey: 'qwen-plus',
      versionKey: 'v1',
      endpoint: 'https://dashscope.aliyuncs.com/compatible-mode',
      model: 'qwen-plus',
      readTimeoutMs: 15000,
      builtinRef: null,
      stateCode: 'ACTIVE',
      hasApiKey: true,
      apiKeyMasked: 'sk-****4321'
    };
    vi.mocked(analyticsApi.listModelConfigVersions).mockResolvedValue([existingRow]);
    vi.mocked(analyticsApi.updateModelConfigVersion).mockResolvedValue(existingRow);

    const wrapper = mount(ModelsView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    const vm = wrapper.vm as unknown as {
      openEditDialog: (row: analyticsApi.ModelConfigVersionView) => void;
      form: {
        readTimeoutMs: number;
        apiKey: string;
        clearApiKey: boolean;
      };
      submitForm: () => Promise<void>;
    };

    // Blank apiKey preserves existing key
    vm.openEditDialog(existingRow);
    vm.form.readTimeoutMs = 20000;
    vm.form.apiKey = '';
    vm.form.clearApiKey = false;
    await vm.submitForm();
    await flushPromises();

    const updatePreserveCall = vi.mocked(analyticsApi.updateModelConfigVersion).mock.calls[0];
    expect(updatePreserveCall[0]).toBe('10');
    expect(updatePreserveCall[1].apiKey).toBeUndefined();
    expect(updatePreserveCall[1].clearApiKey).toBeUndefined();
    expect(JSON.parse(updatePreserveCall[1].configRef || '{}').readTimeoutMs).toBe(20000);

    // Clear apiKey sends clearApiKey: true
    vm.openEditDialog(existingRow);
    vm.form.clearApiKey = true;
    await vm.submitForm();
    await flushPromises();

    const updateClearCall = vi.mocked(analyticsApi.updateModelConfigVersion).mock.calls[1];
    expect(updateClearCall[0]).toBe('10');
    expect(updateClearCall[1].clearApiKey).toBe(true);
    expect(updateClearCall[1].apiKey).toBeUndefined();
  });

  it('ac11ShouldDisableWriteControlsWithoutModelConfigWritePermission', async () => {
    const auth = useAuthStore();
    auth.setSession({
      userId: '1',
      accountKey: 'readonly',
      displayName: '只读用户',
      roleCodes: ['SYSTEM_ADMIN'],
      permissionCodes: ['model_config:read'],
      dataScopes: [],
      accessToken: 'jwt-readonly',
      expiresAt: '2026-12-05T12:00:00+08:00'
    });
    vi.mocked(analyticsApi.listModelConfigVersions).mockResolvedValue([]);

    const wrapper = mount(ModelsView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    const addBtn = wrapper.get('[data-testid="add-model-config-btn"]');
    expect((addBtn.element as HTMLButtonElement).disabled).toBe(true);
  });

  it('p2ShouldRejectEmbeddedCredentialUrlInModelsViewForm', async () => {
    setWriteSession();
    vi.mocked(analyticsApi.listModelConfigVersions).mockResolvedValue([]);

    const wrapper = mount(ModelsView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    const vm = wrapper.vm as unknown as {
      openCreateDialog: () => void;
      form: {
        capabilityCode: string;
        modelKey: string;
        versionKey: string;
        endpoint: string;
        model: string;
      };
      submitForm: () => Promise<void>;
    };

    vm.openCreateDialog();
    vm.form.modelKey = 'bad-model';
    vm.form.versionKey = 'v1';
    vm.form.endpoint = 'https://user:pass@api.example.com';
    await vm.submitForm();
    await flushPromises();

    expect(analyticsApi.createModelConfigVersion).not.toHaveBeenCalled();
    expect(wrapper.text()).toContain('内嵌用户名或密码');

    vm.form.endpoint = 'https://api.example.com?key=abc';
    await vm.submitForm();
    await flushPromises();

    expect(analyticsApi.createModelConfigVersion).not.toHaveBeenCalled();
    expect(wrapper.text()).toContain('查询参数或片段');
  });

  it('p1ShouldBlockBlankApiKeyOnCrossOriginEditAndAllowNewKeyOrClear', async () => {
    setWriteSession();
    const rowWithKey: analyticsApi.ModelConfigVersionView = {
      modelConfigVersionId: '20',
      capabilityCode: 'SKILL_EXTRACTION',
      capabilityName: '岗位技能抽取',
      modelKey: 'qwen-plus',
      versionKey: 'v1',
      endpoint: 'https://dashscope.aliyuncs.com/compatible-mode',
      model: 'qwen-plus',
      readTimeoutMs: 15000,
      builtinRef: null,
      stateCode: 'ACTIVE',
      hasApiKey: true,
      apiKeyMasked: 'sk-****4321'
    };
    const rowWithoutKey: analyticsApi.ModelConfigVersionView = {
      modelConfigVersionId: '21',
      capabilityCode: 'SKILL_EXTRACTION',
      capabilityName: '岗位技能抽取',
      modelKey: 'ollama-local',
      versionKey: 'v1',
      endpoint: 'http://127.0.0.1:11434',
      model: 'qwen2.5',
      readTimeoutMs: 15000,
      builtinRef: null,
      stateCode: 'ACTIVE',
      hasApiKey: false,
      apiKeyMasked: null
    };
    vi.mocked(analyticsApi.listModelConfigVersions).mockResolvedValue([rowWithKey, rowWithoutKey]);
    vi.mocked(analyticsApi.updateModelConfigVersion).mockResolvedValue(rowWithKey);

    const wrapper = mount(ModelsView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    const vm = wrapper.vm as unknown as {
      openEditDialog: (row: analyticsApi.ModelConfigVersionView) => void;
      form: {
        endpoint: string;
        apiKey: string;
        clearApiKey: boolean;
      };
      submitForm: () => Promise<void>;
    };

    // 1. Same-origin path update with blank apiKey -> allowed
    vm.openEditDialog(rowWithKey);
    vm.form.endpoint = 'https://dashscope.aliyuncs.com/compatible-mode/v2';
    vm.form.apiKey = '';
    vm.form.clearApiKey = false;
    await vm.submitForm();
    await flushPromises();
    expect(analyticsApi.updateModelConfigVersion).toHaveBeenCalledTimes(1);
    expect(analyticsApi.updateModelConfigVersion).toHaveBeenLastCalledWith('20', {
      configRef: JSON.stringify({
        endpoint: 'https://dashscope.aliyuncs.com/compatible-mode/v2',
        model: 'qwen-plus',
        readTimeoutMs: 15000
      }),
      stateCode: 'ACTIVE'
    });

    // 2. Cross-domain change with blank apiKey & clearApiKey=false -> blocked
    vm.openEditDialog(rowWithKey);
    vm.form.endpoint = 'https://api.deepseek.com';
    vm.form.apiKey = '';
    vm.form.clearApiKey = false;
    await vm.submitForm();
    await flushPromises();
    expect(analyticsApi.updateModelConfigVersion).toHaveBeenCalledTimes(1);
    expect(wrapper.text()).toContain('跨源');

    // 3. Cross-domain change with explicit new apiKey -> allowed
    vm.form.apiKey = 'sk-deepseek-new-9999';
    await vm.submitForm();
    await flushPromises();
    expect(analyticsApi.updateModelConfigVersion).toHaveBeenCalledTimes(2);
    expect(analyticsApi.updateModelConfigVersion).toHaveBeenLastCalledWith('20', {
      configRef: JSON.stringify({
        endpoint: 'https://api.deepseek.com',
        model: 'qwen-plus',
        readTimeoutMs: 15000
      }),
      stateCode: 'ACTIVE',
      apiKey: 'sk-deepseek-new-9999'
    });

    // 4. Cross-scheme change with clearApiKey=true -> allowed
    vm.openEditDialog(rowWithKey);
    vm.form.endpoint = 'http://dashscope.aliyuncs.com/compatible-mode';
    vm.form.apiKey = '';
    vm.form.clearApiKey = true;
    await vm.submitForm();
    await flushPromises();
    expect(analyticsApi.updateModelConfigVersion).toHaveBeenCalledTimes(3);
    expect(analyticsApi.updateModelConfigVersion).toHaveBeenLastCalledWith('20', {
      configRef: JSON.stringify({
        endpoint: 'http://dashscope.aliyuncs.com/compatible-mode',
        model: 'qwen-plus',
        readTimeoutMs: 15000
      }),
      stateCode: 'ACTIVE',
      clearApiKey: true
    });

    // 5. Record without stored apiKey allows cross-origin edit with blank apiKey
    vm.openEditDialog(rowWithoutKey);
    vm.form.endpoint = 'http://127.0.0.1:18080';
    vm.form.apiKey = '';
    vm.form.clearApiKey = false;
    await vm.submitForm();
    await flushPromises();
    expect(analyticsApi.updateModelConfigVersion).toHaveBeenCalledTimes(4);
  });
});
