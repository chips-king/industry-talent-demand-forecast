import { apiClient } from '@/api/client';
import type { DataScopeView, PageView } from '@/api/types/common';

export interface UserView {
  userId: string;
  accountKey: string;
  displayName: string;
  stateCode: string;
  credentialVersion: number;
  roleCodes: string[];
}

export interface RoleAccessView {
  roleId: string;
  roleCode: string;
  roleName: string;
  permissionCodes: string[];
  dataScopes: DataScopeView[];
}

export interface CriticalOperationView {
  operationId: string;
  operationType: string;
  targetType: string;
  targetId: string;
  stateCode: string;
  requiredReviewers: number;
  approvedReviewers: number;
  initiatorId: string;
  createdAt: string;
  resolvedAt?: string | null;
}

export interface SystemConfigView {
  configKey: string;
  configValue: string;
  description: string | null;
  updatedBy: string | null;
  updatedAt: string;
}

export interface AuditEventView {
  eventId: string;
  actorId: string | null;
  eventType: string;
  targetRef: string | null;
  resultCode: string;
  occurredAt: string;
  detail: string | null;
  sourceService: string;
  sourceEventId: string | null;
}

export interface MutationResult<T> {
  status: number;
  data: T | CriticalOperationView;
}

export function isCriticalOperation(data: unknown): data is CriticalOperationView {
  return (
    typeof data === 'object' &&
    data !== null &&
    'operationId' in data &&
    'requiredReviewers' in data
  );
}

export async function listUsers(params?: {
  cursor?: string;
  limit?: number;
  stateCode?: string;
}): Promise<PageView<UserView>> {
  const { data } = await apiClient.get<PageView<UserView>>('/users', { params });
  return data;
}

export async function createUser(payload: {
  accountKey: string;
  displayName: string;
  password: string;
  roleIds: string[];
}): Promise<UserView> {
  const { data } = await apiClient.post<UserView>('/users', payload);
  return data;
}

export async function updateUser(
  userId: string,
  payload: { displayName?: string; stateCode?: string }
): Promise<MutationResult<UserView>> {
  const resp = await apiClient.put<UserView | CriticalOperationView>(`/users/${userId}`, payload);
  return { status: resp.status, data: resp.data };
}

export async function assignUserRoles(
  userId: string,
  roleIds: string[]
): Promise<MutationResult<UserView>> {
  const resp = await apiClient.put<UserView | CriticalOperationView>(`/users/${userId}/roles`, {
    roleIds
  });
  return { status: resp.status, data: resp.data };
}

export async function listRoles(): Promise<RoleAccessView[]> {
  const { data } = await apiClient.get<RoleAccessView[]>('/roles');
  return data;
}

export async function updateRoleAccessPolicy(
  roleId: string,
  payload: { permissionCodes: string[]; dataScopes?: DataScopeView[] }
): Promise<MutationResult<RoleAccessView>> {
  const resp = await apiClient.put<RoleAccessView | CriticalOperationView>(
    `/roles/${roleId}/access-policy`,
    payload
  );
  return { status: resp.status, data: resp.data };
}

export async function listSystemConfigs(): Promise<SystemConfigView[]> {
  const { data } = await apiClient.get<SystemConfigView[]>('/system-configs');
  return data;
}

export async function updateSystemConfig(
  configKey: string,
  payload: { configValue: string; description?: string }
): Promise<SystemConfigView> {
  const { data } = await apiClient.put<SystemConfigView>(
    `/system-configs/${encodeURIComponent(configKey)}`,
    payload
  );
  return data;
}

export async function queryAuditEvents(params?: {
  actorId?: string;
  eventType?: string;
  from?: string;
  to?: string;
  cursor?: string;
  limit?: number;
}): Promise<PageView<AuditEventView>> {
  const { data } = await apiClient.get<PageView<AuditEventView>>('/audit-events', { params });
  return data;
}

export async function exportAuditEvents(params?: {
  actorId?: string;
  eventType?: string;
  from?: string;
  to?: string;
  format?: string;
}): Promise<Blob> {
  const { data } = await apiClient.get<Blob>('/audit-events/export', {
    params: { format: 'csv', ...params },
    responseType: 'blob'
  });
  return data;
}

export async function listCriticalOperations(params?: {
  stateCode?: string;
  cursor?: string;
  limit?: number;
}): Promise<PageView<CriticalOperationView>> {
  const { data } = await apiClient.get<PageView<CriticalOperationView>>('/critical-operations', {
    params
  });
  return data;
}

export async function reviewCriticalOperation(
  operationId: string,
  payload: { decision: 'APPROVED' | 'REJECTED'; reason?: string }
): Promise<CriticalOperationView> {
  const { data } = await apiClient.post<CriticalOperationView>(
    `/critical-operations/${operationId}/reviews`,
    payload
  );
  return data;
}
