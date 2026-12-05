import axios, {
  AxiosAdapter,
  AxiosError,
  AxiosInstance,
  InternalAxiosRequestConfig
} from 'axios';
import { ApiError, ErrorView } from '@/api/types/common';

export interface ApiClientOptions {
  baseURL?: string;
  timeout?: number;
  getToken?: () => string | null | undefined;
  onUnauthorized?: (error: ApiError) => void;
  adapter?: AxiosAdapter;
}

function isErrorViewPayload(data: unknown): data is Partial<ErrorView> {
  return typeof data === 'object' && data !== null;
}

export function normalizeAxiosError(error: unknown): ApiError {
  if (error instanceof ApiError) {
    return error;
  }

  if (axios.isAxiosError(error)) {
    const axiosErr = error as AxiosError<unknown>;
    const resp = axiosErr.response;
    if (resp) {
      const payload = isErrorViewPayload(resp.data) ? resp.data : {};
      const headerRequestId =
        typeof resp.headers?.['x-request-id'] === 'string'
          ? resp.headers['x-request-id']
          : '';
      return new ApiError({
        status: resp.status,
        errorCode:
          typeof payload.errorCode === 'string' && payload.errorCode.length > 0
            ? payload.errorCode
            : `HTTP_${resp.status}`,
        message:
          typeof payload.message === 'string' && payload.message.length > 0
            ? payload.message
            : axiosErr.message || '请求失败',
        requestId:
          typeof payload.requestId === 'string' && payload.requestId.length > 0
            ? payload.requestId
            : headerRequestId,
        details:
          typeof payload.details === 'object' && payload.details !== null
            ? (payload.details as Record<string, unknown>)
            : {}
      });
    }

    if (
      axiosErr.code === 'ECONNABORTED' ||
      axiosErr.message.toLowerCase().includes('timeout')
    ) {
      return new ApiError({
        status: 0,
        errorCode: 'REQUEST_TIMEOUT',
        message: '请求超时，请稍后重试'
      });
    }

    return new ApiError({
      status: 0,
      errorCode: 'NETWORK_ERROR',
      message: axiosErr.message || '网络连接异常'
    });
  }

  return new ApiError({
    status: 0,
    errorCode: 'UNKNOWN_ERROR',
    message: error instanceof Error ? error.message : '未知错误'
  });
}

let tokenProvider: () => string | null | undefined = () => null;
let unauthorizedHandler: ((error: ApiError) => void) | undefined;

export function configureApiClientAuth(config: {
  getToken: () => string | null | undefined;
  onUnauthorized?: (error: ApiError) => void;
}): void {
  tokenProvider = config.getToken;
  unauthorizedHandler = config.onUnauthorized;
}

export function createApiClient(options: ApiClientOptions = {}): AxiosInstance {
  const instance = axios.create({
    baseURL: options.baseURL ?? (import.meta.env.VITE_API_BASE_URL || '/api/v1'),
    timeout: options.timeout ?? 15000,
    adapter: options.adapter
  });

  instance.interceptors.request.use((config: InternalAxiosRequestConfig) => {
    const token = options.getToken ? options.getToken() : tokenProvider();
    if (token) {
      config.headers = config.headers ?? {};
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  });

  instance.interceptors.response.use(
    (response) => response,
    (error: unknown) => {
      const apiError = normalizeAxiosError(error);
      if (apiError.status === 401) {
        const handler = options.onUnauthorized ?? unauthorizedHandler;
        handler?.(apiError);
      }
      return Promise.reject(apiError);
    }
  );

  return instance;
}

export const apiClient = createApiClient();
