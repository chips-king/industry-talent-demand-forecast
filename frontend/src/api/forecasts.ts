import { apiClient } from '@/api/client';
import type { JobView, PageView } from '@/api/types/common';

export interface ForecastRunCommand {
  modelConfigVersionId?: string;
  groupBy?: 'STANDARD_JOB' | 'SKILL' | 'REGION' | string;
  standardJobId?: string;
  regionId?: string;
  dateFrom?: string;
  dateTo?: string;
  horizonMonths?: number;
}

export interface ForecastResultItemView {
  resultId: string;
  standardJobId: string | null;
  standardJobName: string | null;
  skillId: string | null;
  skillName: string | null;
  regionId: string | null;
  regionName: string | null;
  periodStart: string;
  periodEnd: string;
  metricCode: string;
  metricValue: number;
  rankNo: number | null;
  alertCode: string | null;
  alertBasis: Record<string, unknown>;
}

export interface ForecastResultsView {
  runId: string;
  modelConfigVersionId: string;
  inputScope: Record<string, unknown>;
  results: ForecastResultItemView[];
  nextCursor: string | null;
}

export interface ForecastEvaluationCommand {
  cutoffMonth: string;
  holdoutMonth: string;
}

export interface ForecastEvaluationView {
  evaluationId: string;
  runId: string;
  metricCode: string;
  metricValue: number | null;
  basis: Record<string, unknown>;
  evaluatedAt: string;
}

export interface CreateReportCommand {
  title: string;
  reportKind?: string;
  reportYear?: number;
  forecastRunId?: string;
  scope?: Record<string, unknown>;
  dateFrom?: string;
  dateTo?: string;
  enableAiSummary?: boolean;
  modelConfigVersionId?: string;
}

export interface ReportView {
  reportId: string;
  forecastRunId: string | null;
  authorId: string;
  reportKind: string;
  reportYear: number | null;
  title: string;
  basis: Record<string, unknown>;
  reportContent: string | null;
  stateCode: string;
  failureReason: string | null;
}

export async function submitForecastRun(
  payload: ForecastRunCommand,
  idempotencyKey?: string
): Promise<JobView> {
  const headers: Record<string, string> = {};
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  const { data } = await apiClient.post<JobView>('/forecast-runs', payload, { headers });
  return data;
}

export async function getForecastRunStatus(runId: string): Promise<JobView> {
  const { data } = await apiClient.get<JobView>(`/forecast-runs/${runId}`);
  return data;
}

export async function getForecastRunResults(
  runId: string,
  params?: { range?: string; cursor?: string; limit?: number }
): Promise<ForecastResultsView> {
  const { data } = await apiClient.get<ForecastResultsView>(`/forecast-runs/${runId}/results`, {
    params
  });
  return data;
}

export async function evaluateForecastRun(
  runId: string,
  payload: ForecastEvaluationCommand
): Promise<ForecastEvaluationView> {
  const { data } = await apiClient.post<ForecastEvaluationView>(
    `/forecast-runs/${runId}/evaluations`,
    payload
  );
  return data;
}

export async function listReports(params?: {
  reportKind?: string;
  reportYear?: number;
  cursor?: string;
  limit?: number;
}): Promise<PageView<ReportView>> {
  const { data } = await apiClient.get<PageView<ReportView>>('/reports', { params });
  return data;
}

export async function createReport(
  payload: CreateReportCommand,
  idempotencyKey?: string
): Promise<{ status: number; data: ReportView }> {
  const headers: Record<string, string> = {};
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  const resp = await apiClient.post<ReportView>('/reports', payload, { headers });
  return { status: resp.status, data: resp.data };
}

export async function getReport(reportId: string): Promise<ReportView> {
  const { data } = await apiClient.get<ReportView>(`/reports/${reportId}`);
  return data;
}

export async function exportReport(
  reportId: string,
  format: 'docx' | 'pdf' | 'xlsx' = 'docx'
): Promise<Blob> {
  const { data } = await apiClient.get<Blob>(`/reports/${reportId}/export`, {
    params: { format },
    responseType: 'blob'
  });
  return data;
}
