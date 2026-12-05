import axios from 'axios';
import { describe, expect, it, vi } from 'vitest';
import { createApiClient } from '@/api/client';
import { ApiError } from '@/api/types/common';

describe('API client contract (AC-11 / ErrorView)', () => {
  it('ac11ShouldInjectBearerTokenWhenSessionExists', async () => {
    const adapter = vi.fn(async (config) => ({
      data: { ok: true },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    }));

    const client = createApiClient({
      getToken: () => 'jwt-token-xyz',
      adapter
    });

    await client.get('/auth/me');
    expect(adapter).toHaveBeenCalledTimes(1);
    const reqConfig = adapter.mock.calls[0][0];
    expect(reqConfig.headers?.Authorization).toBe('Bearer jwt-token-xyz');

    const anonClient = createApiClient({
      getToken: () => null,
      adapter
    });
    await anonClient.get('/health');
    expect(adapter.mock.calls[1][0].headers?.Authorization).toBeUndefined();
  });

  it('ac11ShouldRejectWithStructuredApiErrorOnBackendErrorView', async () => {
    const adapter = vi.fn(async (config) => {
      throw new axios.AxiosError(
        'Request failed with status code 422',
        'ERR_BAD_REQUEST',
        config,
        {},
        {
          status: 422,
          statusText: 'Unprocessable Entity',
          headers: { 'x-request-id': 'req-hdr-422' },
          config,
          data: {
            errorCode: 'INSUFFICIENT_PERIODS',
            message: '预测至少需要 3 个有效观测月',
            requestId: 'req-body-422',
            details: { minPeriods: 3, actualPeriods: 2 }
          }
        }
      );
    });

    const client = createApiClient({ adapter });

    await expect(client.post('/forecast-runs', {})).rejects.toMatchObject({
      name: 'ApiError',
      status: 422,
      errorCode: 'INSUFFICIENT_PERIODS',
      message: '预测至少需要 3 个有效观测月',
      requestId: 'req-body-422',
      details: { minPeriods: 3, actualPeriods: 2 }
    });
  });

  it('ac11ShouldInvokeUnauthorizedHookOn401AndStillRejectApiError', async () => {
    const onUnauthorized = vi.fn();
    const adapter = vi.fn(async (config) => {
      throw new axios.AxiosError(
        'Unauthorized',
        'ERR_BAD_REQUEST',
        config,
        {},
        {
          status: 401,
          statusText: 'Unauthorized',
          headers: {},
          config,
          data: {
            errorCode: 'SESSION_REVOKED',
            message: '会话已失效，请重新登录',
            requestId: 'req-401',
            details: {}
          }
        }
      );
    });

    const client = createApiClient({ adapter, onUnauthorized });

    let caught: unknown;
    try {
      await client.get('/users');
    } catch (err) {
      caught = err;
    }

    expect(onUnauthorized).toHaveBeenCalledTimes(1);
    expect(caught).toBeInstanceOf(ApiError);
    expect((caught as ApiError).status).toBe(401);
    expect((caught as ApiError).errorCode).toBe('SESSION_REVOKED');
  });

  it('ac11ShouldFailFastWithTimeoutOrNetworkError', async () => {
    const timeoutAdapter = vi.fn(async (config) => {
      throw new axios.AxiosError('timeout of 15000ms exceeded', 'ECONNABORTED', config);
    });
    const timeoutClient = createApiClient({ adapter: timeoutAdapter });

    await expect(timeoutClient.get('/dashboard/overview')).rejects.toMatchObject({
      name: 'ApiError',
      errorCode: 'REQUEST_TIMEOUT'
    });

    const networkAdapter = vi.fn(async (config) => {
      throw new axios.AxiosError('Network Error', 'ERR_NETWORK', config);
    });
    const networkClient = createApiClient({ adapter: networkAdapter });

    await expect(networkClient.get('/dashboard/overview')).rejects.toMatchObject({
      name: 'ApiError',
      errorCode: 'NETWORK_ERROR'
    });
  });
});
