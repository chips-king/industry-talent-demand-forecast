INSERT IGNORE INTO role_permission (role_id, permission_code)
SELECT id, perm FROM role JOIN (
    SELECT 'SYSTEM_ADMIN' AS rc, 'model_config:read' AS perm UNION ALL
    SELECT 'SYSTEM_ADMIN', 'model_config:write'
) p ON role.role_code = p.rc;
