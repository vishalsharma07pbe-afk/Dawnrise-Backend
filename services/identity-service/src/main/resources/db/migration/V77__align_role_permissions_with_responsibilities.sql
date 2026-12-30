/* New permissions for removed records and permanent deletion. */
INSERT INTO permissions (code, description, owning_service, sensitive, active)
VALUES ('DELETED_RECORD_VIEW', 'View removed school records', 'academic-service', FALSE, TRUE),
       ('DELETED_RECORD_RESTORE', 'Put back removed school records', 'academic-service', FALSE, TRUE),
       ('PERMANENT_DELETION_REQUEST', 'Ask for a removed record to be deleted permanently', 'academic-service', TRUE, TRUE),
       ('PERMANENT_DELETION_APPROVE', 'Approve permanent deletion and account closing', 'identity-service', TRUE, TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role, permission_id)
SELECT grants.role, permissions.id
FROM (VALUES
    ('ADMIN', 'DELETED_RECORD_VIEW'),
    ('PRINCIPAL', 'DELETED_RECORD_VIEW'),
    ('VICE_PRINCIPAL', 'DELETED_RECORD_VIEW'),
    ('GOVERNING_AUTHORITY', 'DELETED_RECORD_VIEW'),
    ('ADMIN', 'DELETED_RECORD_RESTORE'),
    ('PRINCIPAL', 'DELETED_RECORD_RESTORE'),
    ('VICE_PRINCIPAL', 'DELETED_RECORD_RESTORE'),
    ('ADMIN', 'PERMANENT_DELETION_REQUEST'),
    ('PRINCIPAL', 'PERMANENT_DELETION_REQUEST'),
    ('VICE_PRINCIPAL', 'PERMANENT_DELETION_REQUEST'),
    ('ADMIN', 'PERMANENT_DELETION_APPROVE'),
    ('PRINCIPAL', 'PERMANENT_DELETION_APPROVE'),
    ('GOVERNING_AUTHORITY', 'PERMANENT_DELETION_APPROVE'),

    /* Removing a senior role needs an administrator's approval, but administrators could not give it. */
    ('ADMIN', 'ROLE_REMOVAL_APPROVE'),

    /* Someone above the administrator must be able to stop a senior account. */
    ('GOVERNING_AUTHORITY', 'USER_SUSPEND'),
    ('GOVERNING_AUTHORITY', 'USER_REACTIVATE'),
    ('GOVERNING_AUTHORITY', 'USER_DEACTIVATE'),

    /* These staff had no way to ask for their own leave. */
    ('INVENTORY_MANAGER', 'STAFF_LEAVE_SELF'),
    ('SPORTS_STAFF', 'STAFF_LEAVE_SELF'),
    ('SCIENCE_LAB_STAFF', 'STAFF_LEAVE_SELF'),
    ('COMPUTER_LAB_STAFF', 'STAFF_LEAVE_SELF'),
    ('MUSIC_STAFF', 'STAFF_LEAVE_SELF'),
    ('MAINTENANCE_STAFF', 'STAFF_LEAVE_SELF'),
    ('HOUSEKEEPING_STAFF', 'STAFF_LEAVE_SELF')
) AS grants(role, code)
JOIN permissions ON permissions.code = grants.code
ON CONFLICT DO NOTHING;

/* Each office does its own work. Everyone else keeps only what their work needs. */
DELETE
FROM role_permissions
USING permissions
WHERE permissions.id = role_permissions.permission_id
  AND (role_permissions.role, permissions.code) IN (
    /* Administrators oversee and approve. The office that owns the work records it. */
    ('ADMIN', 'FEE_MANAGE'),
    ('ADMIN', 'PAYROLL_MANAGE'),
    ('ADMIN', 'ADMISSION_MANAGE'),
    ('ADMIN', 'TRANSPORT_MANAGE'),
    ('ADMIN', 'HOSTEL_MANAGE'),
    ('ADMIN', 'LIBRARY_MANAGE'),
    ('ADMIN', 'INVENTORY_MANAGE'),

    /* Class lists are for the people who teach, enrol or examine those students. */
    ('ACCOUNTANT', 'STUDENT_ENROLLMENT_VIEW'),
    ('HR', 'STUDENT_ENROLLMENT_VIEW'),
    ('LIBRARIAN', 'STUDENT_ENROLLMENT_VIEW'),
    ('TRANSPORT_MANAGER', 'STUDENT_ENROLLMENT_VIEW'),
    ('HOSTEL_STAFF', 'STUDENT_ENROLLMENT_VIEW'),
    ('INVENTORY_MANAGER', 'STUDENT_ENROLLMENT_VIEW'),
    ('SPORTS_STAFF', 'STUDENT_ENROLLMENT_VIEW'),
    ('SCIENCE_LAB_STAFF', 'STUDENT_ENROLLMENT_VIEW'),
    ('COMPUTER_LAB_STAFF', 'STUDENT_ENROLLMENT_VIEW'),
    ('MUSIC_STAFF', 'STUDENT_ENROLLMENT_VIEW'),
    ('MAINTENANCE_STAFF', 'STUDENT_ENROLLMENT_VIEW'),
    ('HOUSEKEEPING_STAFF', 'STUDENT_ENROLLMENT_VIEW'),

    /* The school's full list of who teaches what is not for families or facilities staff. */
    ('STUDENT', 'TEACHER_ASSIGNMENT_VIEW'),
    ('PARENT', 'TEACHER_ASSIGNMENT_VIEW'),
    ('ACCOUNTANT', 'TEACHER_ASSIGNMENT_VIEW'),
    ('LIBRARIAN', 'TEACHER_ASSIGNMENT_VIEW'),
    ('TRANSPORT_MANAGER', 'TEACHER_ASSIGNMENT_VIEW'),
    ('HOSTEL_STAFF', 'TEACHER_ASSIGNMENT_VIEW'),
    ('INVENTORY_MANAGER', 'TEACHER_ASSIGNMENT_VIEW'),
    ('MAINTENANCE_STAFF', 'TEACHER_ASSIGNMENT_VIEW'),
    ('HOUSEKEEPING_STAFF', 'TEACHER_ASSIGNMENT_VIEW')
  );
