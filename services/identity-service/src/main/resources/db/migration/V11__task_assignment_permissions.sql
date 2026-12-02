-- V11: Task assignment permission and baseline system role mappings

INSERT INTO permissions (id, resource, action, code, description)
VALUES (gen_random_uuid(), 'TASK', 'ASSIGN', 'TASK_ASSIGN', 'Assign, reassign, and unassign project tasks')
ON CONFLICT (code) DO NOTHING;

-- OWNER and ADMIN include TASK_ASSIGN (ADMIN omits ORGANIZATION_DELETE per V5)
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r, permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('OWNER', 'ADMIN')
  AND p.code = 'TASK_ASSIGN'
ON CONFLICT DO NOTHING;

-- PROJECT_MANAGER: assign work and manage/receive project tasks within organization & project scope
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r, permissions p
WHERE r.organization_id IS NULL
  AND r.name = 'PROJECT_MANAGER'
  AND p.code IN (
      'PROJECT_READ',
      'PROJECT_CREATE',
      'PROJECT_UPDATE',
      'TEAM_UPDATE',
      'TEAM_MEMBER_ADD',
      'TEAM_MEMBER_REMOVE',
      'TASK_ASSIGN'
  )
ON CONFLICT DO NOTHING;

-- DEVELOPER and TESTER: active contributors eligible to create unassigned tasks and receive tasks
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r, permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('DEVELOPER', 'TESTER')
  AND p.code IN ('PROJECT_READ', 'PROJECT_UPDATE')
ON CONFLICT DO NOTHING;

-- VIEWER: strictly read-only (neither assign nor receive tasks)
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r, permissions p
WHERE r.organization_id IS NULL
  AND r.name = 'VIEWER'
  AND p.code = 'PROJECT_READ'
ON CONFLICT DO NOTHING;

-- TEAM_LEAD: team-scoped task assignment authority (applies only within matching project team_id)
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r, permissions p
WHERE r.organization_id IS NULL
  AND r.name = 'TEAM_LEAD'
  AND p.code = 'TASK_ASSIGN'
ON CONFLICT DO NOTHING;
