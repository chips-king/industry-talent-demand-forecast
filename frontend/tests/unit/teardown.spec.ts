import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const { execFileSyncMock } = vi.hoisted(() => ({
  execFileSyncMock: vi.fn()
}));

vi.mock('node:child_process', () => ({
  execFileSync: execFileSyncMock,
  default: { execFileSync: execFileSyncMock }
}));

import * as teardown from '../e2e/helpers/teardown';

const ENV_KEYS = [
  'E2E_SKIP_DB_CLEANUP',
  'E2E_BASE_URL',
  'E2E_MYSQL_CONTAINER',
  'E2E_MYSQL_HOST',
  'E2E_MYSQL_PORT',
  'E2E_MYSQL_USER',
  'E2E_MYSQL_PASSWORD',
  'E2E_MYSQL_BIN',
  'MYSQL_HOST',
  'MYSQL_PORT',
  'MYSQL_USER',
  'MYSQL_PASSWORD'
] as const;

describe('E2E teardown helpers', () => {
  let savedEnv: Record<string, string | undefined>;

  beforeEach(() => {
    savedEnv = {};
    for (const k of ENV_KEYS) {
      savedEnv[k] = process.env[k];
      delete process.env[k];
    }
    execFileSyncMock.mockReset();
    process.env.E2E_BASE_URL = 'http://127.0.0.1:5173';
    process.env.E2E_MYSQL_CONTAINER = 'talent-mysql';
  });

  afterEach(() => {
    for (const k of ENV_KEYS) {
      if (savedEnv[k] === undefined) {
        delete process.env[k];
      } else {
        process.env[k] = savedEnv[k];
      }
    }
  });

  it('runMysql fails fast when no DB cleanup target is configured', () => {
    delete process.env.E2E_MYSQL_CONTAINER;
    expect(() => teardown.runMysql('SELECT 1;')).toThrow(/MYSQL|cleanup/i);
    expect(execFileSyncMock).not.toHaveBeenCalled();
  });

  it('runMysql fails fast when both container and TCP host/port targets are configured', () => {
    process.env.E2E_MYSQL_CONTAINER = 'talent-mysql';
    process.env.MYSQL_HOST = '127.0.0.1';
    expect(() => teardown.runMysql('SELECT 1;')).toThrow(/both|conflict|container/i);
    expect(execFileSyncMock).not.toHaveBeenCalled();
  });

  it('runMysql refuses local container or localhost DB cleanup when E2E_BASE_URL is remote', () => {
    process.env.E2E_BASE_URL = 'https://staging.example.com';
    process.env.E2E_MYSQL_CONTAINER = 'talent-mysql';
    expect(() => teardown.runMysql('SELECT 1;')).toThrow(/remote|E2E_BASE_URL/i);

    delete process.env.E2E_MYSQL_CONTAINER;
    process.env.E2E_MYSQL_HOST = '127.0.0.1';
    expect(() => teardown.runMysql('SELECT 1;')).toThrow(/remote|E2E_BASE_URL|local/i);
    expect(execFileSyncMock).not.toHaveBeenCalled();
  });

  it('runMysql supports TCP MySQL env vars matching backend config and passes password via MYSQL_PWD', () => {
    delete process.env.E2E_MYSQL_CONTAINER;
    process.env.E2E_BASE_URL = 'http://127.0.0.1:5173';
    process.env.MYSQL_HOST = '127.0.0.1';
    process.env.MYSQL_PORT = '3306';
    process.env.MYSQL_USER = 'app';
    process.env.MYSQL_PASSWORD = 'secret';

    teardown.runMysql('SELECT 1;');

    expect(execFileSyncMock).toHaveBeenCalledTimes(1);
    const [cmd, args, opts] = execFileSyncMock.mock.calls[0] as [
      string,
      string[],
      { input: string; env: NodeJS.ProcessEnv }
    ];
    expect(cmd).toBe('mysql');
    expect(args).toEqual(['--protocol=TCP', '-h', '127.0.0.1', '-P', '3306', '-u', 'app', '--default-character-set=utf8mb4', '-N']);
    expect(args.join(' ')).not.toContain('-psecret');
    expect(opts.env.MYSQL_PWD).toBe('secret');

    execFileSyncMock.mockClear();
    process.env.E2E_BASE_URL = 'https://staging.example.com';
    process.env.E2E_MYSQL_HOST = '10.0.0.12';
    process.env.E2E_MYSQL_PORT = '3307';

    teardown.runMysql('SELECT 1;');
    const [remoteCmd, remoteArgs] = execFileSyncMock.mock.calls[0] as [string, string[]];
    expect(remoteCmd).toBe('mysql');
    expect(remoteArgs).toContain('10.0.0.12');
    expect(remoteArgs).toContain('3307');
  });

  it('runMysql invokes docker exec with MYSQL_PWD env instead of CLI -p password', () => {
    process.env.E2E_MYSQL_CONTAINER = 'talent-mysql';
    process.env.E2E_MYSQL_PASSWORD = 'secret';

    teardown.runMysql('SELECT 1;');

    expect(execFileSyncMock).toHaveBeenCalledTimes(1);
    const [cmd, args, opts] = execFileSyncMock.mock.calls[0] as [
      string,
      string[],
      { input: string; env: NodeJS.ProcessEnv }
    ];
    expect(cmd).toBe('docker');
    expect(args).toEqual(['exec', '-i', '-e', 'MYSQL_PWD', 'talent-mysql', 'mysql', '-u', 'root', '--default-character-set=utf8mb4', '-N']);
    expect(args.join(' ')).not.toContain('-psecret');
    expect(opts.env.MYSQL_PWD).toBe('secret');
  });

  it('runMysql skips cleanly when E2E_SKIP_DB_CLEANUP=1 even with remote URL or missing DB target', () => {
    delete process.env.E2E_MYSQL_CONTAINER;
    process.env.E2E_BASE_URL = 'https://staging.example.com';
    process.env.E2E_SKIP_DB_CLEANUP = '1';

    expect(teardown.runMysql('SELECT 1;')).toBe('');
    expect(execFileSyncMock).not.toHaveBeenCalled();
  });

  it('cleanupForecastRunsByIds scopes deletes to exact IDs and preserves analysis_report rows', () => {
    teardown.cleanupForecastRunsByIds(['12', '34']);

    expect(execFileSyncMock).toHaveBeenCalledTimes(1);
    const [, , options] = execFileSyncMock.mock.calls[0] as [string, string[], { input: string }];
    const sql = options.input;

    expect(sql).toContain('DELETE FROM forecast_evaluation WHERE forecast_run_id IN (12, 34);');
    expect(sql).toContain('DELETE FROM forecast_result WHERE forecast_run_id IN (12, 34);');
    expect(sql).toContain('UPDATE analysis_report SET forecast_run_id = NULL WHERE forecast_run_id IN (12, 34);');
    expect(sql).toContain('DELETE FROM forecast_run WHERE id IN (12, 34);');
    expect(sql).not.toContain('DELETE FROM analysis_report');
    expect(sql).not.toMatch(/\bid\s*>\s*\d+/i);
    expect(sql).not.toMatch(/\bforecast_run_id\s*>\s*\d+/i);
  });

  it('cleanupForecastRunsByIds ignores empty and invalid/non-positive IDs without running SQL', () => {
    teardown.cleanupForecastRunsByIds([]);
    teardown.cleanupForecastRunsByIds(['0', '-1', 'abc', '1; DROP TABLE forecast_run']);

    expect(execFileSyncMock).not.toHaveBeenCalled();
  });

  it('cleanupForecastEvaluationsByIds deletes only exact evaluation IDs and ignores invalid inputs', () => {
    teardown.cleanupForecastEvaluationsByIds(['99', '100', '99']);

    expect(execFileSyncMock).toHaveBeenCalledTimes(1);
    const [, , options] = execFileSyncMock.mock.calls[0] as [string, string[], { input: string }];
    const sql = options.input;

    expect(sql).toContain('DELETE FROM forecast_evaluation WHERE id IN (99, 100);');
    expect(sql).not.toContain('LIMIT');

    execFileSyncMock.mockClear();
    teardown.cleanupForecastEvaluationsByIds([]);
    teardown.cleanupForecastEvaluationsByIds(['0', '-5', 'bad']);
    expect(execFileSyncMock).not.toHaveBeenCalled();
  });

  it('cleanupTeachingArtifacts uses CAS rollback, exact revision IDs, and revisionContentMarker guard', () => {
    (teardown.cleanupTeachingArtifacts as (opts: Record<string, unknown>) => void)({
      courseId: '10',
      createdRevisionIds: ['42', '43'],
      revisionContentMarker: 'e2e_123'
    });

    expect(execFileSyncMock).toHaveBeenCalledTimes(1);
    const [, , options] = execFileSyncMock.mock.calls[0] as [string, string[], { input: string }];
    const sql = options.input;

    expect(sql).toContain('WHERE course_id = 10');
    expect(sql).toContain("AND id IN (42, 43) AND content LIKE '%e2e_123%'");
    expect(sql).toContain('ORDER BY revision_no DESC, id DESC');
    expect(sql).toContain('SET current_revision_id = @fallback_rev_id');
    expect(sql).not.toMatch(/\bid\s*>\s*\d+/i);
  });

  it('cleanupTeachingArtifacts skips course/revision SQL when createdRevisionIds is empty or invalid', () => {
    teardown.cleanupTeachingArtifacts({ courseId: '10', createdRevisionIds: [] });
    teardown.cleanupTeachingArtifacts({ courseId: '10', createdRevisionIds: ['0', '-1', 'bad'] });

    expect(execFileSyncMock).not.toHaveBeenCalled();
  });

  it('cleanupTeachingArtifacts filters program_adjustment by both deliveryYear and adjustmentSuggestionPrefix', () => {
    teardown.cleanupTeachingArtifacts({
      deliveryYear: 2033,
      adjustmentSuggestionPrefix: 'e2e_123_建议_'
    });

    expect(execFileSyncMock).toHaveBeenCalledTimes(1);
    const [, , options] = execFileSyncMock.mock.calls[0] as [string, string[], { input: string }];
    const sql = options.input;

    expect(sql).toContain("WHERE delivery_year = 2033 AND suggestion LIKE 'e2e_123_建议_%'");
  });

  it('cleanupSyntheticUsers scopes operationIds to synthetic accountKeys and skips empty inputs', () => {
    teardown.cleanupSyntheticUsers([], []);
    expect(execFileSyncMock).not.toHaveBeenCalled();

    teardown.cleanupSyntheticUsers(['e2e_123_u'], ['77']);
    expect(execFileSyncMock).toHaveBeenCalledTimes(1);
    const [, , options] = execFileSyncMock.mock.calls[0] as [string, string[], { input: string }];
    const sql = options.input;

    expect(sql).toContain("account_key IN ('e2e_123_u')");
    expect(sql).toContain('id IN (77)');
    expect(sql).toContain("JSON_EXTRACT(target_ref, '$.targetId')");
  });
});
