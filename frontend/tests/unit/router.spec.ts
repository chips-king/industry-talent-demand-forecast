import { beforeEach, describe, expect, it } from 'vitest';
import { createMemoryHistory } from 'vue-router';
import { createPinia, setActivePinia } from 'pinia';
import { flushPromises, mount } from '@vue/test-utils';
import ElementPlus from 'element-plus';
import AppLayout from '@/layouts/AppLayout.vue';
import { createAppRouter } from '@/router';
import { useAuthStore } from '@/stores/auth';

describe('Router auth guard contract (AC-11)', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    sessionStorage.clear();
  });

  it('ac11ShouldRedirectUnauthenticatedUserToLoginWithRedirectQuery', async () => {
    const router = createAppRouter(createMemoryHistory());
    await router.push('/dashboard');
    await router.isReady();

    expect(router.currentRoute.value.path).toBe('/login');
    expect(router.currentRoute.value.query.redirect).toBe('/dashboard');
  });

  it('ac11ShouldAllowAuthenticatedUserToAccessPlannedRoutes', async () => {
    const auth = useAuthStore();
    auth.setSession({
      userId: '101',
      accountKey: 'analyst01',
      displayName: '数据分析员',
      roleCodes: ['DATA_ANALYST'],
      permissionCodes: ['data:read'],
      dataScopes: [{ scopeType: 'REGION_GROUP', scopeKey: 'YRD_IT_SERVICE' }],
      accessToken: 'jwt-valid',
      expiresAt: '2026-12-02T00:00:00+08:00'
    });

    const router = createAppRouter(createMemoryHistory());
    const routesToCheck = [
      '/dashboard',
      '/data/sources',
      '/data/quality',
      '/analysis/postings',
      '/analysis/skills',
      '/analysis/forecasts',
      '/teaching/programs',
      '/teaching/courses',
      '/teaching/projects',
      '/reports',
      '/settings/users',
      '/settings/params',
      '/settings/models',
      '/settings/audit'
    ];

    for (const target of routesToCheck) {
      await router.push(target);
      expect(router.currentRoute.value.path).toBe(target);
    }
  });

  it('ac11ShouldRedirectAuthenticatedUserAwayFromLoginPage', async () => {
    const auth = useAuthStore();
    auth.setSession({
      userId: '101',
      accountKey: 'analyst01',
      displayName: '数据分析员',
      roleCodes: ['DATA_ANALYST'],
      permissionCodes: ['data:read'],
      dataScopes: [],
      accessToken: 'jwt-valid',
      expiresAt: '2026-12-02T00:00:00+08:00'
    });

    const router = createAppRouter(createMemoryHistory());
    await router.push('/login');
    await router.isReady();

    expect(router.currentRoute.value.path).toBe('/dashboard');
  });

  it('ac11ShouldResolveDefaultRouteAndFilterSidebarMenusByRolePermissions', async () => {
    const auth = useAuthStore();
    auth.setSession({
      userId: '3',
      accountKey: 'auditor',
      displayName: '审计员',
      roleCodes: ['AUDITOR'],
      permissionCodes: ['audit:read', 'audit:export'],
      dataScopes: [{ scopeType: 'AUDIT_SCOPE', scopeKey: 'ALL' }],
      accessToken: 'jwt-auditor',
      expiresAt: '2026-12-05T12:00:00+08:00'
    });
    expect(auth.defaultRoute).toBe('/settings/audit');

    const router = createAppRouter(createMemoryHistory());
    await router.push('/settings/audit');
    await router.isReady();

    const auditorWrapper = mount(AppLayout, {
      global: { plugins: [ElementPlus, router] }
    });
    await flushPromises();
    expect(auditorWrapper.text()).toContain('安全操作审计');
    expect(auditorWrapper.text()).not.toContain('产业总览大屏');
    expect(auditorWrapper.text()).not.toContain('产业数据中心');
    expect(auditorWrapper.text()).not.toContain('用户权限与复核');
    expect(auditorWrapper.text()).not.toContain('AI 模型与密钥配置');

    auth.setSession({
      userId: '1',
      accountKey: 'admin',
      displayName: '系统管理员',
      roleCodes: ['SYSTEM_ADMIN'],
      permissionCodes: ['user:read', 'system_config:read', 'critical_operation:read', 'model_config:read'],
      dataScopes: [{ scopeType: 'SYSTEM_SCOPE', scopeKey: 'ALL' }],
      accessToken: 'jwt-admin',
      expiresAt: '2026-12-05T12:00:00+08:00'
    });
    expect(auth.defaultRoute).toBe('/settings/users');
    await flushPromises();
    expect(auditorWrapper.text()).toContain('AI 模型与密钥配置');

    auth.setSession({
      userId: '6',
      accountKey: 'analyst',
      displayName: '数据分析员',
      roleCodes: ['DATA_ANALYST'],
      permissionCodes: ['dashboard:read', 'posting:read', 'skill:read', 'model_config:read'],
      dataScopes: [{ scopeType: 'REGION_GROUP', scopeKey: 'YRD_IT_SERVICE' }],
      accessToken: 'jwt-analyst',
      expiresAt: '2026-12-05T12:00:00+08:00'
    });
    await flushPromises();
    expect(auditorWrapper.text()).toContain('AI 模型与密钥配置');

    auth.setSession({
      userId: '4',
      accountKey: 'director',
      displayName: '专业负责人',
      roleCodes: ['PROGRAM_DIRECTOR'],
      permissionCodes: ['dashboard:read', 'posting:read', 'curriculum:read'],
      dataScopes: [{ scopeType: 'REGION_GROUP', scopeKey: 'YRD_IT_SERVICE' }],
      accessToken: 'jwt-director',
      expiresAt: '2026-12-05T12:00:00+08:00'
    });
    expect(auth.defaultRoute).toBe('/dashboard');
    await flushPromises();
    expect(auditorWrapper.text()).toContain('产业总览大屏');
    expect(auditorWrapper.text()).not.toContain('产业数据中心');
    expect(auditorWrapper.text()).not.toContain('安全操作审计');
    expect(auditorWrapper.text()).not.toContain('AI 模型与密钥配置');
  });
});
