import { apiClient } from '@/api/client';
import type { PageView } from '@/api/types/common';

export interface ProgramAdjustmentView {
  adjustmentId: string;
  programId: string;
  programCode: string;
  programName: string;
  reportId: string | null;
  reviewerId: string | null;
  deliveryYear: number;
  suggestion: string;
  reviewState: string;
  reviewedAt: string | null;
  projectIds: string[];
}

export interface AnnualSummaryView {
  deliveryYear: number;
  minRequiredItems: number;
  confirmedAdjustmentCount: number;
  confirmedLinkedProjectCount: number;
  totalConfirmedItems: number;
  meetsAnnualTarget: boolean;
}

export interface ProgramAdjustmentListView {
  items: ProgramAdjustmentView[];
  nextCursor: string | null;
  total: number;
  annualSummary: AnnualSummaryView;
}

export interface CourseSummaryView {
  courseId: string;
  courseCode: string;
  courseName: string;
  stateCode: string;
  currentRevisionId: string | null;
}

export interface CurriculumView {
  schemeId: string;
  programId: string;
  programCode: string;
  programName: string;
  directionName: string;
  schemeName: string;
  schemeVersion: string;
  courses: CourseSummaryView[];
}

export interface ResourceMetaView {
  resourceKey: string;
  fileName: string;
  contentType: string;
}

export interface KnowledgePointView {
  pointId: string;
  pointName: string;
  content: string;
}

export interface RevisionView {
  revisionId: string;
  revisionNo: number;
  summary: string;
  syllabus: string;
  effectiveAt: string | null;
  resources: ResourceMetaView[];
  knowledgeSkillPoints: KnowledgePointView[];
}

export interface CourseView {
  courseId: string;
  courseCode: string;
  courseName: string;
  stateCode: string;
  currentRevision: RevisionView | null;
}

export interface SubmissionView {
  submissionId: string;
  courseId: string;
  courseCode: string;
  courseName: string;
  previousSubmissionId: string | null;
  submitterId: string;
  proposalContent: string;
  submittedAt: string;
  reviewStatus: string;
  reviewerId: string | null;
  reason: string | null;
  reviewedAt: string | null;
}

export interface PracticeResourceView {
  resourceId: string;
  resourceName: string;
  stateCode: string;
}

export interface PracticeProjectView {
  projectId: string;
  programId: string;
  programCode: string;
  programName: string;
  projectName: string;
  caseContent: string;
  referencedSkillIds: string[];
  referencedForecastRunId: string | null;
  stateCode: string;
  stageCodes: string[];
  resources: PracticeResourceView[];
}

export interface StageCoverageItem {
  stageCode: string;
  stageName: string;
  covered: boolean;
  projectCount: number;
}

export interface StageCoverageView {
  requiredStages: StageCoverageItem[];
  coveredStageCount: number;
  requiredStageCount: number;
  allStagesCovered: boolean;
}

export interface PracticeProjectListView {
  items: PracticeProjectView[];
  nextCursor: string | null;
  total: number;
  stageCoverage: StageCoverageView;
}

export async function listProgramAdjustments(params?: {
  programId?: string;
  deliveryYear?: number;
  reviewState?: string;
  cursor?: string;
  limit?: number;
}): Promise<ProgramAdjustmentListView> {
  const { data } = await apiClient.get<ProgramAdjustmentListView>('/program-adjustments', {
    params
  });
  return data;
}

export async function createProgramAdjustment(payload: {
  programId: string;
  reportId?: string;
  deliveryYear: number;
  suggestion: string;
  projectIds?: string[];
}): Promise<ProgramAdjustmentView> {
  const { data } = await apiClient.post<ProgramAdjustmentView>('/program-adjustments', payload);
  return data;
}

export async function reviewProgramAdjustment(
  adjustmentId: string,
  payload: { decision: 'CONFIRMED' | 'REJECTED'; comment?: string }
): Promise<ProgramAdjustmentView> {
  const { data } = await apiClient.put<ProgramAdjustmentView>(
    `/program-adjustments/${adjustmentId}/review`,
    payload
  );
  return data;
}

export async function listCurricula(params?: {
  programId?: string;
  programCode?: string;
}): Promise<CurriculumView[]> {
  const { data } = await apiClient.get<CurriculumView[]>('/curricula', { params });
  return data;
}

export async function registerCurriculum(payload: {
  programId: string;
  schemeName: string;
  schemeVersion: string;
  courseIds?: string[];
}): Promise<CurriculumView> {
  const { data } = await apiClient.post<CurriculumView>('/curricula', payload);
  return data;
}

export async function getCourse(courseId: string): Promise<CourseView> {
  const { data } = await apiClient.get<CourseView>(`/courses/${courseId}`);
  return data;
}

export async function publishCourseRevision(
  courseId: string,
  payload: {
    summary: string;
    syllabus?: string;
    sourceSubmissionId?: string;
    expectedCurrentRevisionId?: string;
    knowledgeSkillPoints?: Array<{ pointName: string; content: string }>;
    resources?: Array<{
      resourceKey: string;
      fileName: string;
      contentType?: string;
      base64Content?: string;
      inlineContent?: string;
    }>;
  }
): Promise<RevisionView> {
  const { data } = await apiClient.post<RevisionView>(`/courses/${courseId}/revisions`, payload);
  return data;
}

export async function downloadCourseResource(
  courseId: string,
  revisionId: string,
  resourceKey: string
): Promise<Blob> {
  const { data } = await apiClient.get<Blob>(
    `/courses/${courseId}/revisions/${revisionId}/resources/${encodeURIComponent(resourceKey)}/download`,
    { responseType: 'blob' }
  );
  return data;
}

export async function listCourseSubmissions(params?: {
  courseId?: string;
  cursor?: string;
  limit?: number;
}): Promise<PageView<SubmissionView>> {
  const { data } = await apiClient.get<PageView<SubmissionView>>('/course-update-submissions', {
    params
  });
  return data;
}

export async function submitCourseUpdate(
  payload: {
    courseId: string;
    previousSubmissionId?: string;
    proposalContent: string;
  },
  idempotencyKey?: string
): Promise<SubmissionView> {
  const headers: Record<string, string> = {};
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  const { data } = await apiClient.post<SubmissionView>('/course-update-submissions', payload, {
    headers
  });
  return data;
}

export async function reviewCourseSubmission(
  submissionId: string,
  payload: { decision: 'APPROVED' | 'REJECTED'; reason?: string }
): Promise<SubmissionView> {
  const { data } = await apiClient.put<SubmissionView>(
    `/course-update-submissions/${submissionId}/review`,
    payload
  );
  return data;
}

export async function listPracticeProjects(params?: {
  programId?: string;
  stageCode?: string;
  cursor?: string;
  limit?: number;
}): Promise<PracticeProjectListView> {
  const { data } = await apiClient.get<PracticeProjectListView>('/practice-projects', { params });
  return data;
}

export async function createPracticeProject(payload: {
  programId: string;
  projectName: string;
  caseContent: string;
  stageCodes?: string[];
  referencedSkillIds?: string[];
  referencedForecastRunId?: string;
  resources?: Array<{
    resourceName: string;
    fileName?: string;
    contentType?: string;
    base64Content?: string;
    inlineContent?: string;
  }>;
}): Promise<PracticeProjectView> {
  const { data } = await apiClient.post<PracticeProjectView>('/practice-projects', payload);
  return data;
}

export async function downloadPracticeResource(
  projectId: string,
  resourceId: string
): Promise<Blob> {
  const { data } = await apiClient.get<Blob>(
    `/practice-projects/${projectId}/resources/${resourceId}/download`,
    { responseType: 'blob' }
  );
  return data;
}
