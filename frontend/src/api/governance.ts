import { apiClient } from '@/api/client';
import type { PageView } from '@/api/types/common';

export interface QualityEventView {
  eventId: string;
  sourceRecordId: string;
  postingId: string | null;
  precedingEventId: string | null;
  ruleCode: string;
  eventType: string;
  score: number | null;
  basis: string;
  actorId: string | null;
  occurredAt: string;
}

export interface PostingMergeReviewView {
  reviewId: string;
  candidatePostingId: string;
  targetPostingId: string;
  reviewerId: string;
  decisionCode: 'MERGE' | 'KEEP_SEPARATE';
  evidence: Record<string, unknown>;
  reviewedAt: string;
}

export interface SourceEvidenceItem {
  sourceRecordId: string;
  attachedPostingId: string;
  sourceId: string;
  sourceKey: string;
  sourceName: string;
  channel: string;
  complianceBasis: string;
  batchId: string;
  originRef: string;
  collectedAt: string;
}

export interface PostingEvidenceView {
  postingId: string;
  originalJobName: string;
  recordState: string;
  mergedIntoId: string | null;
  mergedFromPostingIds: string[];
  sources: SourceEvidenceItem[];
}

export async function queryQualityEvents(params?: {
  postingId?: string;
  sourceRecordId?: string;
  ruleCode?: string;
  eventType?: string;
  cursor?: string;
  limit?: number;
}): Promise<PageView<QualityEventView>> {
  const { data } = await apiClient.get<PageView<QualityEventView>>('/quality-events', { params });
  return data;
}

export async function createQualityEvent(payload: {
  sourceRecordId?: string;
  postingId?: string;
  precedingEventId?: string;
  ruleCode?: string;
  eventType: string;
  basis?: string;
}): Promise<QualityEventView> {
  const { data } = await apiClient.post<QualityEventView>('/quality-events', payload);
  return data;
}

export async function submitPostingMergeReview(payload: {
  candidatePostingId: string;
  targetPostingId: string;
  decisionCode: 'MERGE' | 'KEEP_SEPARATE';
  evidence?: Record<string, unknown>;
}): Promise<PostingMergeReviewView> {
  const { data } = await apiClient.post<PostingMergeReviewView>('/posting-merge-reviews', payload);
  return data;
}

export async function getPostingSources(postingId: string): Promise<PostingEvidenceView> {
  const { data } = await apiClient.get<PostingEvidenceView>(`/postings/${postingId}/sources`);
  return data;
}
