import { beforeEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount } from '@vue/test-utils';
import ElementPlus from 'element-plus';
import { createPinia, setActivePinia } from 'pinia';
import { createMemoryHistory } from 'vue-router';
import LoginView from '@/views/login/LoginView.vue';
import { createAppRouter } from '@/router';
import { useAuthStore } from '@/stores/auth';
import { ApiError } from '@/api/types/common';
import * as authApi from '@/api/auth';

vi.mock('@/api/auth', () => ({
  login: vi.fn(),
  logout: vi.fn(),
  fetchMe: vi.fn(),
  changePassword: vi.fn()
}));

describe('LoginView flow contract (AC-11)', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    sessionStorage.clear();
    vi.clearAllMocks();
  });

  it('ac11ShouldLoginStoreSessionAndRedirectToTargetRoute', async () => {
    vi.mocked(authApi.login).mockResolvedValue({
      userId: '101',
      accountKey: 'analyst01',
      displayName: '数据分析员',
      roleCodes: ['DATA_ANALYST'],
      permissionCodes: ['ingestion:read', 'ingestion:write'],
      dataScopes: [{ scopeType: 'REGION_GROUP', scopeKey: 'YRD_IT_SERVICE' }],
      accessToken: 'jwt-login-ok',
      expiresAt: '2026-12-02T12:00:00+08:00'
    });

    const router = createAppRouter(createMemoryHistory());
    await router.push('/login?redirect=%2Fdata%2Fsources');
    await router.isReady();

    const wrapper = mount(LoginView, {
      global: {
        plugins: [ElementPlus, router]
      }
    });

    await wrapper.get('[data-testid="login-account"]').setValue('analyst01');
    await wrapper.get('[data-testid="login-password"]').setValue('Secret#123');
    await wrapper.get('[data-testid="login-submit"]').trigger('click');
    await flushPromises();

    const authStore = useAuthStore();
    expect(authApi.login).toHaveBeenCalledWith('analyst01', 'Secret#123');
    expect(authStore.isAuthenticated).toBe(true);
    expect(authStore.session?.accountKey).toBe('analyst01');
    expect(router.currentRoute.value.path).toBe('/data/sources');
  });

  it('ac11ShouldDisplayErrorMessageAndRequestIdOnLoginFailure', async () => {
    vi.mocked(authApi.login).mockRejectedValue(
      new ApiError({
        status: 401,
        errorCode: 'INVALID_CREDENTIALS',
        message: '账号或密码错误',
        requestId: 'req-login-401'
      })
    );

    const router = createAppRouter(createMemoryHistory());
    await router.push('/login');
    await router.isReady();

    const wrapper = mount(LoginView, {
      global: {
        plugins: [ElementPlus, router]
      }
    });

    await wrapper.get('[data-testid="login-account"]').setValue('analyst01');
    await wrapper.get('[data-testid="login-password"]').setValue('wrongpass');
    await wrapper.get('[data-testid="login-submit"]').trigger('click');
    await flushPromises();

    expect(useAuthStore().isAuthenticated).toBe(false);
    const alertText = wrapper.get('[data-testid="login-error"]').text();
    expect(alertText).toContain('账号或密码错误');
    expect(alertText).toContain('req-login-401');
  });
});
