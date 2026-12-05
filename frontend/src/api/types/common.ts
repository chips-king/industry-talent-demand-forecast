export interface ErrorView {
  errorCode: string;
  message: string;
  requestId: string;
  details: Record<string, unknown>;
}

export class ApiError extends Error {
  readonly status: number;
  readonly errorCode: string;
  readonly requestId: string;
  readonly details: Record<string, unknown>;

  constructor(params: {
    status: number;
    errorCode: string;
    message: string;
    requestId?: string;
    details?: Record<string, unknown>;
  }) {
    super(params.message);
    this.name = 'ApiError';
    this.status = params.status;
    this.errorCode = params.errorCode;
    this.requestId = params.requestId ?? '';
    this.details = params.details ?? {};
  }
}

export interface PageView<T> {
  items: T[];
  nextCursor: string | null;
  total: number;
}

export type JobStatus = 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED';

export interface JobProgress {
  totalCount: number;
  processedCount: number;
  failedCount: number;
}

export interface JobView {
  jobId: string;
  status: JobStatus;
  progress: JobProgress;
  acceptedAt: string;
  startedAt: string | null;
  finishedAt: string | null;
  failureCode: string | null;
  message: string | null;
  requestId: string;
}

export interface DataScopeView {
  scopeType: string;
  scopeKey: string;
}

export interface SessionView {
  userId: string;
  accountKey: string;
  displayName: string;
  roleCodes: string[];
  permissionCodes: string[];
  dataScopes: DataScopeView[];
  accessToken: string;
  expiresAt: string;
}
