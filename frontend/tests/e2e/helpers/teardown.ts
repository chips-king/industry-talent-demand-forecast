import { execFileSync } from 'node:child_process';

export type MysqlTarget =
  | { mode: 'docker'; container: string; user: string; password: string }
  | { mode: 'tcp'; host: string; port: string; user: string; password: string; mysqlBin: string };

function escapeSql(value: string): string {
  return value.replace(/\\/g, '\\\\').replace(/'/g, "\\'");
}

function sqlInList(values: string[]): string {
  return values.map((v) => `'${escapeSql(v)}'`).join(', ');
}

function isLocalHost(hostname: string): boolean {
  const normalized = hostname.trim().replace(/^\[|\]$/g, '').toLowerCase();
  return normalized === '127.0.0.1' || normalized === 'localhost' || normalized === '::1';
}

export function resolveMysqlTarget(env: NodeJS.ProcessEnv = process.env): MysqlTarget {
  const baseUrlRaw = env.E2E_BASE_URL?.trim() || 'http://127.0.0.1:5173';
  let baseHost: string;
  try {
    baseHost = new URL(baseUrlRaw).hostname;
  } catch {
    throw new Error(`Invalid E2E_BASE_URL "${baseUrlRaw}". Cannot verify DB cleanup target alignment.`);
  }
  const localAppTarget = isLocalHost(baseHost);

  const container = env.E2E_MYSQL_CONTAINER?.trim() || '';
  const host = env.E2E_MYSQL_HOST?.trim() || env.MYSQL_HOST?.trim() || '';
  const port = env.E2E_MYSQL_PORT?.trim() || env.MYSQL_PORT?.trim() || '';
  const user = env.E2E_MYSQL_USER?.trim() || env.MYSQL_USER?.trim() || 'root';
  const password = env.E2E_MYSQL_PASSWORD ?? env.MYSQL_PASSWORD ?? '';
  const mysqlBin = env.E2E_MYSQL_BIN?.trim() || 'mysql';

  if (container && (host || port)) {
    throw new Error(
      'Conflicting DB cleanup configuration: both E2E_MYSQL_CONTAINER and TCP host/port (E2E_MYSQL_HOST/MYSQL_HOST/E2E_MYSQL_PORT/MYSQL_PORT) are set.'
    );
  }

  if (!container && !host && !port) {
    throw new Error(
      'E2E DB cleanup target is not configured. Set E2E_MYSQL_CONTAINER (for Docker MySQL) or E2E_MYSQL_HOST/MYSQL_HOST & port (for TCP MySQL), or set E2E_SKIP_DB_CLEANUP=1.'
    );
  }

  if (container) {
    if (!localAppTarget) {
      throw new Error(
        `Refusing local Docker DB cleanup (E2E_MYSQL_CONTAINER=${container}) when E2E_BASE_URL (${baseUrlRaw}) points to a remote host.`
      );
    }
    if (!/^[a-zA-Z0-9][a-zA-Z0-9_.-]*$/.test(container)) {
      throw new Error(`Invalid E2E_MYSQL_CONTAINER name: "${container}".`);
    }
    return { mode: 'docker', container, user, password };
  }

  const effectiveHost = host || '127.0.0.1';
  const effectivePort = port || '3306';

  if (!localAppTarget && isLocalHost(effectiveHost)) {
    throw new Error(
      `Refusing local MySQL cleanup (${effectiveHost}:${effectivePort}) when E2E_BASE_URL (${baseUrlRaw}) points to a remote host.`
    );
  }

  if (!/^[1-9]\d*$/.test(effectivePort) || Number(effectivePort) > 65535) {
    throw new Error(`Invalid MySQL TCP port: "${effectivePort}".`);
  }

  return { mode: 'tcp', host: effectiveHost, port: effectivePort, user, password, mysqlBin };
}

export function runMysql(sql: string): string {
  if (process.env.E2E_SKIP_DB_CLEANUP === '1') {
    return '';
  }

  const target = resolveMysqlTarget(process.env);
  const childEnv: NodeJS.ProcessEnv = { ...process.env };
  if (target.password) {
    childEnv.MYSQL_PWD = target.password;
  } else {
    delete childEnv.MYSQL_PWD;
  }

  if (target.mode === 'docker') {
    const dockerArgs = ['exec', '-i'];
    if (target.password) {
      dockerArgs.push('-e', 'MYSQL_PWD');
    }
    dockerArgs.push(target.container, 'mysql', '-u', target.user, '--default-character-set=utf8mb4', '-N');
    return execFileSync('docker', dockerArgs, { input: sql, encoding: 'utf8', env: childEnv });
  }

  return execFileSync(
    target.mysqlBin,
    ['--protocol=TCP', '-h', target.host, '-P', target.port, '-u', target.user, '--default-character-set=utf8mb4', '-N'],
    { input: sql, encoding: 'utf8', env: childEnv }
  );
}

export function cleanupDataSourcesAndPostings(sourceKeys: string[]): void {
  if (sourceKeys.length === 0) return;
  const inClause = sqlInList(sourceKeys);
  const sql = `
    USE data_db;
    CREATE TEMPORARY TABLE tmp_e2e_sources AS
      SELECT id FROM data_source WHERE source_key IN (${inClause});
    CREATE TEMPORARY TABLE tmp_e2e_tasks AS
      SELECT id FROM ingestion_task WHERE source_id IN (SELECT id FROM tmp_e2e_sources);
    CREATE TEMPORARY TABLE tmp_e2e_batches AS
      SELECT id FROM ingestion_batch WHERE task_id IN (SELECT id FROM tmp_e2e_tasks);
    CREATE TEMPORARY TABLE tmp_e2e_records AS
      SELECT id FROM source_record WHERE source_id IN (SELECT id FROM tmp_e2e_sources);
    CREATE TEMPORARY TABLE tmp_e2e_postings AS
      SELECT DISTINCT posting_id AS id FROM posting_source WHERE source_record_id IN (SELECT id FROM tmp_e2e_records);

    DELETE FROM posting_merge_review
      WHERE candidate_posting_id IN (SELECT id FROM tmp_e2e_postings);
    DELETE FROM posting_merge_review
      WHERE target_posting_id IN (SELECT id FROM tmp_e2e_postings);

    UPDATE quality_event
      SET preceding_event_id = NULL
      WHERE posting_id IN (SELECT id FROM tmp_e2e_postings);
    UPDATE quality_event
      SET preceding_event_id = NULL
      WHERE source_record_id IN (SELECT id FROM tmp_e2e_records);
    DELETE FROM quality_event
      WHERE posting_id IN (SELECT id FROM tmp_e2e_postings);
    DELETE FROM quality_event
      WHERE source_record_id IN (SELECT id FROM tmp_e2e_records);

    DELETE FROM posting_skill
      WHERE posting_id IN (SELECT id FROM tmp_e2e_postings);
    DELETE FROM posting_skill
      WHERE source_record_id IN (SELECT id FROM tmp_e2e_records);
    DELETE FROM posting_source
      WHERE posting_id IN (SELECT id FROM tmp_e2e_postings);
    DELETE FROM posting_source
      WHERE source_record_id IN (SELECT id FROM tmp_e2e_records);
    DELETE FROM posting_region WHERE posting_id IN (SELECT id FROM tmp_e2e_postings);
    UPDATE recruitment_posting SET merged_into_id = NULL WHERE id IN (SELECT id FROM tmp_e2e_postings);
    DELETE FROM recruitment_posting WHERE id IN (SELECT id FROM tmp_e2e_postings);

    DELETE FROM source_record WHERE id IN (SELECT id FROM tmp_e2e_records);
    DELETE FROM ingestion_batch WHERE id IN (SELECT id FROM tmp_e2e_batches);
    DELETE FROM ingestion_task WHERE id IN (SELECT id FROM tmp_e2e_tasks);
    DELETE FROM data_source WHERE id IN (SELECT id FROM tmp_e2e_sources);
  `;
  runMysql(sql);
}

export function cleanupSkillTags(skillCodes: string[]): void {
  if (skillCodes.length === 0) return;
  const inClause = sqlInList(skillCodes);
  const sql = `
    USE data_db;
    CREATE TEMPORARY TABLE tmp_e2e_skills AS
      SELECT id FROM skill_tag WHERE skill_code IN (${inClause});
    DELETE FROM posting_skill WHERE skill_id IN (SELECT id FROM tmp_e2e_skills);
    DELETE FROM forecast_result WHERE skill_id IN (SELECT id FROM tmp_e2e_skills);
    DELETE FROM skill_tag WHERE id IN (SELECT id FROM tmp_e2e_skills);
  `;
  runMysql(sql);
}

export function cleanupAiModelConfigs(modelKeys: string[]): void {
  if (modelKeys.length === 0) return;
  const inClause = sqlInList(modelKeys);
  const sql = `
    USE ai_db;
    DELETE FROM model_config_version WHERE model_key IN (${inClause});
  `;
  runMysql(sql);
}

function parsePositiveIntIds(ids: string[]): string {
  const unique = new Set<string>();
  for (const raw of ids) {
    const trimmed = String(raw).trim();
    if (/^[1-9]\d*$/.test(trimmed)) {
      unique.add(trimmed);
    }
  }
  return Array.from(unique).join(', ');
}

export function cleanupForecastRunsByIds(runIds: string[]): void {
  const idIn = parsePositiveIntIds(runIds);
  if (!idIn) return;
  const sql = `
    USE data_db;
    DELETE FROM forecast_evaluation WHERE forecast_run_id IN (${idIn});
    DELETE FROM forecast_result WHERE forecast_run_id IN (${idIn});
    UPDATE analysis_report SET forecast_run_id = NULL WHERE forecast_run_id IN (${idIn});
    DELETE FROM forecast_run WHERE id IN (${idIn});
  `;
  runMysql(sql);
}

export function cleanupForecastEvaluationsByIds(evaluationIds: string[]): void {
  const idIn = parsePositiveIntIds(evaluationIds);
  if (!idIn) return;
  const sql = `
    USE data_db;
    DELETE FROM forecast_evaluation WHERE id IN (${idIn});
  `;
  runMysql(sql);
}

export function cleanupReportsByTitlePrefix(prefix: string): void {
  const escaped = escapeSql(prefix);
  const sql = `
    USE data_db;
    DELETE FROM analysis_report WHERE title LIKE '${escaped}%';
  `;
  runMysql(sql);
}

export function cleanupTeachingArtifacts(opts: {
  deliveryYear?: number;
  adjustmentSuggestionPrefix?: string;
  projectNamePrefix?: string;
  submissionPrefix?: string;
  courseId?: string;
  createdRevisionIds?: string[];
  revisionContentMarker?: string;
}): void {
  const statements: string[] = [];

  const courseIdClean = opts.courseId ? parsePositiveIntIds([opts.courseId]) : '';
  const revIdIn = opts.createdRevisionIds ? parsePositiveIntIds(opts.createdRevisionIds) : '';
  if (courseIdClean && revIdIn) {
    const revMarkerCond = opts.revisionContentMarker
      ? ` AND content LIKE '%${escapeSql(opts.revisionContentMarker)}%'`
      : '';
    statements.push(`
      SET @fallback_rev_id = (
        SELECT id FROM course_revision
        WHERE course_id = ${courseIdClean}
          AND id NOT IN (
            SELECT id FROM (
              SELECT id FROM course_revision
              WHERE course_id = ${courseIdClean} AND id IN (${revIdIn})${revMarkerCond}
            ) matched_revs
          )
        ORDER BY revision_no DESC, id DESC
        LIMIT 1
      );
      UPDATE course
      SET current_revision_id = @fallback_rev_id
      WHERE id = ${courseIdClean}
        AND current_revision_id IN (
          SELECT id FROM course_revision
          WHERE course_id = ${courseIdClean} AND id IN (${revIdIn})${revMarkerCond}
        );
      DELETE FROM knowledge_skill_point
      WHERE course_revision_id IN (
        SELECT id FROM course_revision
        WHERE course_id = ${courseIdClean} AND id IN (${revIdIn})${revMarkerCond}
      );
      DELETE FROM course_revision
      WHERE course_id = ${courseIdClean}
        AND id IN (${revIdIn})${revMarkerCond};
    `);
  }

  if (opts.submissionPrefix) {
    const subLike = escapeSql(opts.submissionPrefix);
    statements.push(`
      CREATE TEMPORARY TABLE tmp_e2e_subs AS
        SELECT id FROM course_update_submission WHERE proposal_content LIKE '${subLike}%';
      DELETE FROM course_update_review WHERE submission_id IN (SELECT id FROM tmp_e2e_subs);
      UPDATE course_update_submission SET previous_submission_id = NULL WHERE id IN (SELECT id FROM tmp_e2e_subs);
      DELETE FROM course_update_submission WHERE id IN (SELECT id FROM tmp_e2e_subs);
    `);
  }

  if (opts.deliveryYear) {
    const suggestionCond = opts.adjustmentSuggestionPrefix
      ? ` AND suggestion LIKE '${escapeSql(opts.adjustmentSuggestionPrefix)}%'`
      : '';
    statements.push(`
      CREATE TEMPORARY TABLE tmp_e2e_adjs AS
        SELECT id FROM program_adjustment WHERE delivery_year = ${Math.floor(opts.deliveryYear)}${suggestionCond};
      DELETE FROM adjustment_project WHERE adjustment_id IN (SELECT id FROM tmp_e2e_adjs);
      DELETE FROM program_adjustment WHERE id IN (SELECT id FROM tmp_e2e_adjs);
    `);
  }

  if (opts.projectNamePrefix) {
    const projLike = escapeSql(opts.projectNamePrefix);
    statements.push(`
      CREATE TEMPORARY TABLE tmp_e2e_projs AS
        SELECT id FROM practice_project WHERE project_name LIKE '${projLike}%';
      DELETE FROM adjustment_project WHERE project_id IN (SELECT id FROM tmp_e2e_projs);
      DELETE FROM practice_resource WHERE project_id IN (SELECT id FROM tmp_e2e_projs);
      DELETE FROM project_stage WHERE project_id IN (SELECT id FROM tmp_e2e_projs);
      DELETE FROM practice_project WHERE id IN (SELECT id FROM tmp_e2e_projs);
    `);
  }

  if (statements.length === 0) return;
  runMysql(['USE curriculum_db;', ...statements].join('\n'));
}

export function cleanupSyntheticUsers(accountKeys: string[], operationIds: string[]): void {
  const statements: string[] = [];
  const opIn = parsePositiveIntIds(operationIds);

  if (opIn && accountKeys.length > 0) {
    const acctIn = sqlInList(accountKeys);
    statements.push(`
      DELETE FROM critical_review
      WHERE operation_id IN (
        SELECT id FROM critical_operation
        WHERE id IN (${opIn})
          AND (
            initiator_id IN (SELECT id FROM user_account WHERE account_key IN (${acctIn}))
            OR (
              JSON_VALID(target_ref)
              AND JSON_UNQUOTE(JSON_EXTRACT(target_ref, '$.targetType')) = 'USER'
              AND JSON_UNQUOTE(JSON_EXTRACT(target_ref, '$.targetId')) IN (
                SELECT CAST(id AS CHAR) FROM user_account WHERE account_key IN (${acctIn})
              )
            )
          )
      );
      DELETE FROM critical_operation
      WHERE id IN (${opIn})
        AND (
          initiator_id IN (SELECT id FROM user_account WHERE account_key IN (${acctIn}))
          OR (
            JSON_VALID(target_ref)
            AND JSON_UNQUOTE(JSON_EXTRACT(target_ref, '$.targetType')) = 'USER'
            AND JSON_UNQUOTE(JSON_EXTRACT(target_ref, '$.targetId')) IN (
              SELECT CAST(id AS CHAR) FROM user_account WHERE account_key IN (${acctIn})
            )
          )
        );
    `);
  } else if (opIn) {
    statements.push(`
      DELETE FROM critical_review WHERE operation_id IN (${opIn});
      DELETE FROM critical_operation WHERE id IN (${opIn});
    `);
  }

  if (accountKeys.length > 0) {
    const acctIn = sqlInList(accountKeys);
    statements.push(`
      CREATE TEMPORARY TABLE tmp_e2e_users AS
        SELECT id FROM user_account WHERE account_key IN (${acctIn});
      DELETE FROM critical_review WHERE reviewer_id IN (SELECT id FROM tmp_e2e_users);
      DELETE FROM critical_operation WHERE initiator_id IN (SELECT id FROM tmp_e2e_users);
      DELETE FROM audit_event WHERE actor_id IN (SELECT id FROM tmp_e2e_users);
      DELETE FROM user_role WHERE user_id IN (SELECT id FROM tmp_e2e_users);
      DELETE FROM user_account WHERE id IN (SELECT id FROM tmp_e2e_users);
    `);
  }

  if (statements.length === 0) return;
  runMysql(['USE user_db;', ...statements].join('\n'));
}
