INSERT INTO permissions(code, description, owning_service, sensitive, active)
VALUES ('STUDENT_ATTENDANCE_VIEW_SELF', 'View own submitted attendance', 'academic-service', FALSE, TRUE)
ON CONFLICT(code) DO NOTHING;

INSERT INTO role_permissions(role, permission_id)
SELECT 'STUDENT', p.id FROM permissions p
WHERE p.code = 'STUDENT_ATTENDANCE_VIEW_SELF'
ON CONFLICT DO NOTHING;
