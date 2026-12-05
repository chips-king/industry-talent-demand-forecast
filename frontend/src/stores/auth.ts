import { computed, ref } from 'vue';
import { defineStore } from 'pinia';
import type { SessionView } from '@/api/types/common';

const SESSION_STORAGE_KEY = 'talent_forecast_session';

function readStoredSession(): SessionView | null {
  try {
    const raw = sessionStorage.getItem(SESSION_STORAGE_KEY);
    if (!raw) {
      return null;
    }
    return JSON.parse(raw) as SessionView;
  } catch {
    return null;
  }
}

export const useAuthStore = defineStore('auth', () => {
  const session = ref<SessionView | null>(readStoredSession());

  const accessToken = computed(() => session.value?.accessToken ?? null);
  const isAuthenticated = computed(() => Boolean(session.value?.accessToken));

  function hasRole(roleCode: string): boolean {
    return session.value?.roleCodes.includes(roleCode) ?? false;
  }

  function hasPermission(permissionCode: string): boolean {
    return session.value?.permissionCodes.includes(permissionCode) ?? false;
  }

  function hasAnyPermission(...permissionCodes: string[]): boolean {
    return permissionCodes.some((code) => hasPermission(code));
  }

  const defaultRoute = computed(() => {
    if (hasPermission('dashboard:read')) return '/dashboard';
    if (hasAnyPermission('user:read', 'role:read', 'critical_operation:read')) return '/settings/users';
    if (hasPermission('audit:read')) return '/settings/audit';
    if (hasPermission('system_config:read')) return '/settings/params';
    if (hasPermission('model_config:read')) return '/settings/models';
    if (hasAnyPermission('data_source:read', 'ingestion:read')) return '/data/sources';
    if (hasPermission('quality:read')) return '/data/quality';
    if (hasPermission('posting:read')) return '/analysis/postings';
    if (hasPermission('skill:read')) return '/analysis/skills';
    if (hasPermission('forecast:read')) return '/analysis/forecasts';
    if (hasPermission('program_adjustment:read')) return '/teaching/programs';
    if (hasAnyPermission('curriculum:read', 'course:read', 'course_submission:read')) return '/teaching/courses';
    if (hasPermission('practice_project:read')) return '/teaching/projects';
    if (hasPermission('report:read')) return '/reports';
    return '/dashboard';
  });

  function setSession(nextSession: SessionView): void {
    session.value = nextSession;
    try {
      sessionStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(nextSession));
    } catch {
      // ignore storage quota failures in restricted environments
    }
  }

  function clearSession(): void {
    session.value = null;
    try {
      sessionStorage.removeItem(SESSION_STORAGE_KEY);
    } catch {
      // ignore
    }
  }

  return {
    session,
    accessToken,
    isAuthenticated,
    defaultRoute,
    hasRole,
    hasPermission,
    hasAnyPermission,
    setSession,
    clearSession
  };
});
