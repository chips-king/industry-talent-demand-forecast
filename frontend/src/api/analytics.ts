import { apiClient } from '@/api/client';
import type { JobView, PageView } from '@/api/types/common';

export interface PostingFilterParams {
  provinceId?: string;
  cityId?: string;
  enterpriseId?: string;
  standardJobId?: string;
  skillId?: string;
  dateFrom?: string;
  dateTo?: string;
}

export interface PostingView {
  postingId: string;
  enterpriseName: string | null;
  standardJobId: string | null;
  standardJobName: string | null;
  originalJobName: string;
  regions: string[];
  publishedDate: string | null;
  publishedAt: string | null;
  salaryMin: number | null;
  salaryMax: number | null;
  salaryText: string | null;
  educationCode: string | null;
  educationRequirement: string | null;
  experienceCode: string | null;
  experienceRequirement: string | null;
}

export interface MonthlyTrendItem {
  month: string;
  postingCount: number;
  avgSalaryMin: number | null;
  avgSalaryMax: number | null;
}

export interface BucketCountItem {
  code: string;
  postingCount: number;
}

export interface RegionCountItem {
  regionId: string;
  regionName: string;
  postingCount: number;
}

export interface JobRankItem {
  standardJobId: string;
  jobName: string;
  postingCount: number;
}

export interface SkillRankItem {
  skillId: string;
  skillName: string;
  kindCode: string;
  postingCount: number;
}

export interface PostingAnalyticsView {
  totalPostings: number;
  avgSalaryMin: number | null;
  avgSalaryMax: number | null;
  monthlyTrends: MonthlyTrendItem[];
  educationBreakdown: BucketCountItem[];
  salaryBrackets: BucketCountItem[];
  scopeNote: string;
}

export interface SkillCoOccurrenceItem {
  skillIdA: string;
  skillNameA: string;
  skillIdB: string;
  skillNameB: string;
  coCount: number;
}

export interface SkillAnalyticsView {
  totalTaggedPostings: number;
  topSkills: SkillRankItem[];
  monthlySkillTrends: Array<{ month: string; skillId: string; skillName: string; postingCount: number }>;
  coOccurrences: SkillCoOccurrenceItem[];
  scopeNote: string;
}

export interface DashboardOverviewView {
  totalPostings: number;
  avgSalaryMin: number | null;
  avgSalaryMax: number | null;
  regionDistribution: RegionCountItem[];
  topJobs: JobRankItem[];
  topSkills: SkillRankItem[];
  monthlyTrends: MonthlyTrendItem[];
  educationBreakdown: BucketCountItem[];
  salaryBrackets: BucketCountItem[];
  scopeNote: string;
}

export interface SkillTagView {
  skillId: string;
  skillCode: string;
  skillName: string;
  kindCode: string;
  stateCode: string;
}

export interface PostingSkillItemView {
  skillId: string;
  skillName: string;
  category: string;
  sourceRecordId: string | null;
  modelConfigVersionId: string | null;
  evidence: string;
  stateCode: string;
}

export interface MappingSuggestion {
  rawSkillName: string;
  category: string;
  evidence: string;
  suggestedSkillId: string | null;
  reason: string;
}

export interface PostingSkillsView {
  postingId: string;
  skills: PostingSkillItemView[];
  extractedCount: number;
  mappingSuggestions: MappingSuggestion[];
}

export interface ModelConfigVersionView {
  modelConfigVersionId: string;
  capabilityCode: string;
  capabilityName: string;
  modelKey: string;
  versionKey: string;
  endpoint: string | null;
  model: string | null;
  readTimeoutMs: number | null;
  builtinRef: string | null;
  stateCode: string;
  hasApiKey: boolean;
  apiKeyMasked: string | null;
}

export interface CreateModelConfigPayload {
  capabilityCode: string;
  modelKey: string;
  versionKey: string;
  configRef: string;
  stateCode?: 'ACTIVE' | 'DISABLED';
  apiKey?: string;
}

export interface UpdateModelConfigPayload {
  configRef?: string;
  stateCode?: 'ACTIVE' | 'DISABLED';
  apiKey?: string;
  clearApiKey?: boolean;
}

export async function queryPostings(
  params?: PostingFilterParams & { cursor?: string; limit?: number }
): Promise<PageView<PostingView>> {
  const { data } = await apiClient.get<PageView<PostingView>>('/postings', { params });
  return data;
}

export async function getPostingAnalytics(
  params?: PostingFilterParams
): Promise<PostingAnalyticsView> {
  const { data } = await apiClient.get<PostingAnalyticsView>('/posting-analytics', { params });
  return data;
}

export async function getSkillAnalytics(
  params?: PostingFilterParams
): Promise<SkillAnalyticsView> {
  const { data } = await apiClient.get<SkillAnalyticsView>('/skill-analytics', { params });
  return data;
}

export async function getDashboardOverview(
  params?: PostingFilterParams
): Promise<DashboardOverviewView> {
  const { data } = await apiClient.get<DashboardOverviewView>('/dashboard/overview', { params });
  return data;
}

export async function listSkillTags(params?: {
  kindCode?: string;
  stateCode?: string;
}): Promise<SkillTagView[]> {
  const { data } = await apiClient.get<SkillTagView[]>('/skill-tags', { params });
  return data;
}

export async function createSkillTag(payload: {
  skillCode: string;
  skillName: string;
  kindCode: string;
}): Promise<SkillTagView> {
  const { data } = await apiClient.post<SkillTagView>('/skill-tags', payload);
  return data;
}

export async function updateSkillTag(
  skillId: string,
  payload: { skillName?: string; kindCode?: string; stateCode?: string }
): Promise<SkillTagView> {
  const { data } = await apiClient.put<SkillTagView>(`/skill-tags/${skillId}`, payload);
  return data;
}

export async function listModelConfigVersions(capabilityCode?: string): Promise<ModelConfigVersionView[]> {
  const { data } = await apiClient.get<ModelConfigVersionView[]>('/model-config-versions', {
    params: capabilityCode ? { capabilityCode } : undefined
  });
  return data;
}

export async function createModelConfigVersion(
  payload: CreateModelConfigPayload
): Promise<ModelConfigVersionView> {
  const { data } = await apiClient.post<ModelConfigVersionView>('/model-config-versions', payload);
  return data;
}

export async function updateModelConfigVersion(
  id: string,
  payload: UpdateModelConfigPayload
): Promise<ModelConfigVersionView> {
  const { data } = await apiClient.put<ModelConfigVersionView>(`/model-config-versions/${id}`, payload);
  return data;
}

export async function extractPostingSkills(
  postingId: string,
  payload: { modelConfigVersionId?: string; mappingModelConfigVersionId?: string; useModel?: boolean }
): Promise<PostingSkillsView> {
  const { data } = await apiClient.post<PostingSkillsView>(
    `/postings/${postingId}/skill-extractions`,
    payload
  );
  return data;
}

export async function correctPostingSkill(
  postingId: string,
  skillId: string,
  payload: { desiredState: string; evidence: string; expectedCurrentState?: string }
): Promise<PostingSkillsView> {
  const { data } = await apiClient.put<PostingSkillsView>(
    `/postings/${postingId}/skills/${skillId}`,
    payload
  );
  return data;
}

export async function submitSkillExtractionJob(
  payload: {
    modelConfigVersionId: string;
    mappingModelConfigVersionId?: string;
    postingIds?: string[];
    useModel?: boolean;
    limit?: number;
  },
  idempotencyKey?: string
): Promise<JobView> {
  const headers: Record<string, string> = {};
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  const { data } = await apiClient.post<JobView>('/skill-extraction-jobs', payload, { headers });
  return data;
}

export async function getSkillExtractionJob(jobId: string): Promise<JobView> {
  const { data } = await apiClient.get<JobView>(`/skill-extraction-jobs/${jobId}`);
  return data;
}
