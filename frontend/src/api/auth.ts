import { apiClient } from '@/api/client';
import type { SessionView } from '@/api/types/common';

export async function login(accountKey: string, password: string): Promise<SessionView> {
  const { data } = await apiClient.post<SessionView>('/auth/login', {
    accountKey,
    password
  });
  return data;
}

export async function logout(): Promise<void> {
  await apiClient.post('/auth/logout');
}

export async function fetchMe(): Promise<SessionView> {
  const { data } = await apiClient.get<SessionView>('/auth/me');
  return data;
}

export async function changePassword(oldPassword: string, newPassword: string): Promise<void> {
  await apiClient.post('/auth/change-password', { oldPassword, newPassword });
}
