import { apiClient } from '@/api/client';
import type { JobView } from '@/api/types/common';

export interface RegionView {
  regionId: string;
  parentId: string | null;
  regionCode: string;
  regionName: string;
  regionLevel: string;
}

export interface DataSourceView {
  sourceId: string;
  sourceKey: string;
  sourceName: string;
  channel: string;
  originRef: string;
  complianceBasis: string;
  stateCode: string;
}

export interface IngestionTaskView {
  taskId: string;
  sourceId: string;
  methodCode: string;
  scheduleRef: string | null;
  incrementalCursor: string | null;
  stateCode: string;
}

export interface ManualRecordPayload {
  enterpriseName?: string;
  originalJobName: string;
  jobDescription?: string;
  cityName?: string;
  publishedDate?: string;
  industryName?: string;
  education?: string;
  experience?: string;
  salaryMin?: number | null;
  salaryMax?: number | null;
  salaryText?: string;
  sourceRecordKey?: string;
  originRef: string;
}

export interface IngestionStartCommand {
  mode: 'MANUAL_ENTRY' | 'API_CONNECTOR' | 'INCREMENTAL' | 'COLLECT';
  endpointUrl?: string;
  record?: ManualRecordPayload;
}

export async function listRegions(): Promise<RegionView[]> {
  const { data } = await apiClient.get<RegionView[]>('/regions');
  return data;
}

export async function listDataSources(): Promise<DataSourceView[]> {
  const { data } = await apiClient.get<DataSourceView[]>('/data-sources');
  return data;
}

export async function createDataSource(payload: {
  sourceKey: string;
  sourceName: string;
  channel: string;
  originRef: string;
  complianceBasis: string;
}): Promise<DataSourceView> {
  const { data } = await apiClient.post<DataSourceView>('/data-sources', payload);
  return data;
}

export async function listIngestionTasks(): Promise<IngestionTaskView[]> {
  const { data } = await apiClient.get<IngestionTaskView[]>('/ingestion-tasks');
  return data;
}

export async function createIngestionTask(payload: {
  sourceId: string;
  methodCode: string;
  scheduleRef?: string;
  incrementalCursor?: string;
  stateCode?: string;
}): Promise<IngestionTaskView> {
  const { data } = await apiClient.post<IngestionTaskView>('/ingestion-tasks', payload);
  return data;
}

export async function updateIngestionTask(
  taskId: string,
  payload: {
    sourceId?: string;
    methodCode?: string;
    scheduleRef?: string;
    incrementalCursor?: string;
    stateCode?: string;
  }
): Promise<IngestionTaskView> {
  const { data } = await apiClient.put<IngestionTaskView>(`/ingestion-tasks/${taskId}`, payload);
  return data;
}

export async function uploadBatchFile(
  taskId: string,
  file: File,
  idempotencyKey?: string
): Promise<JobView> {
  const formData = new FormData();
  formData.append('file', file);
  const headers: Record<string, string> = {};
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  const { data } = await apiClient.post<JobView>(`/ingestion-tasks/${taskId}/batches`, formData, {
    headers
  });
  return data;
}

export async function submitJsonBatch(
  taskId: string,
  command: IngestionStartCommand,
  idempotencyKey?: string
): Promise<JobView> {
  const headers: Record<string, string> = {};
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  const { data } = await apiClient.post<JobView>(`/ingestion-tasks/${taskId}/batches`, command, {
    headers
  });
  return data;
}

export async function getBatchStatus(batchId: string): Promise<JobView> {
  const { data } = await apiClient.get<JobView>(`/ingestion-batches/${batchId}`);
  return data;
}
