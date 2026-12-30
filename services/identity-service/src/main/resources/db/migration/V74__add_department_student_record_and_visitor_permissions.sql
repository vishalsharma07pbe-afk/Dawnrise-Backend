INSERT INTO permissions(code, description, owning_service, sensitive, active) VALUES
('SPORTS_DEPARTMENT_MANAGE', 'Run the sports department: requests, sessions and stock alerts', 'school-service', FALSE, TRUE),
('SCIENCE_LAB_DEPARTMENT_MANAGE', 'Run the science labs: requests, sessions and stock alerts', 'school-service', FALSE, TRUE),
('COMPUTER_LAB_DEPARTMENT_MANAGE', 'Run the computer labs: requests, sessions and stock alerts', 'school-service', FALSE, TRUE),
('MUSIC_DEPARTMENT_MANAGE', 'Run the music department: requests, sessions and stock alerts', 'school-service', FALSE, TRUE),
('MAINTENANCE_DEPARTMENT_MANAGE', 'Run maintenance: requests, planned work and stock alerts', 'school-service', FALSE, TRUE),
('HOUSEKEEPING_DEPARTMENT_MANAGE', 'Run housekeeping: requests, rounds and stock alerts', 'school-service', FALSE, TRUE),
('DEPARTMENT_REQUEST_CREATE', 'Ask a department for help and follow own requests', 'school-service', FALSE, TRUE),
('STUDENT_RECORD_CREATE', 'Record behaviour and achievements of taught students', 'school-service', FALSE, TRUE),
('STUDENT_RECORD_MANAGE', 'View and manage behaviour, discipline and achievement records', 'school-service', TRUE, TRUE),
('STUDENT_RECORD_VIEW_SELF', 'View shared records of oneself or an actively linked student', 'school-service', FALSE, TRUE),
('FAMILY_CONCERN_CREATE', 'Send the school a complaint, question or suggestion', 'school-service', FALSE, TRUE),
('FAMILY_CONCERN_MANAGE', 'Read and answer complaints, questions and suggestions', 'school-service', TRUE, TRUE),
('VISITOR_VIEW', 'View the visitor log', 'school-service', FALSE, TRUE),
('VISITOR_MANAGE', 'Sign visitors in and out', 'school-service', FALSE, TRUE),
('PEOPLE_DIRECTORY_VIEW', 'Find any student or teacher and view class lists', 'school-service', FALSE, TRUE),
('CLASS_DIRECTORY_VIEW', 'View the class lists of taught sections', 'school-service', FALSE, TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions(role, permission_id)
SELECT grants.role_name, p.id
FROM (VALUES
    ('SPORTS_STAFF','SPORTS_DEPARTMENT_MANAGE'),('SCIENCE_LAB_STAFF','SCIENCE_LAB_DEPARTMENT_MANAGE'),
    ('COMPUTER_LAB_STAFF','COMPUTER_LAB_DEPARTMENT_MANAGE'),('MUSIC_STAFF','MUSIC_DEPARTMENT_MANAGE'),
    ('MAINTENANCE_STAFF','MAINTENANCE_DEPARTMENT_MANAGE'),('HOUSEKEEPING_STAFF','HOUSEKEEPING_DEPARTMENT_MANAGE'),

    ('TEACHER','STUDENT_RECORD_CREATE'),
    ('ADMIN','STUDENT_RECORD_MANAGE'),('PRINCIPAL','STUDENT_RECORD_MANAGE'),('VICE_PRINCIPAL','STUDENT_RECORD_MANAGE'),
    ('STUDENT','STUDENT_RECORD_VIEW_SELF'),('PARENT','STUDENT_RECORD_VIEW_SELF'),
    ('STUDENT','FAMILY_CONCERN_CREATE'),('PARENT','FAMILY_CONCERN_CREATE'),
    ('ADMIN','FAMILY_CONCERN_MANAGE'),('PRINCIPAL','FAMILY_CONCERN_MANAGE'),('VICE_PRINCIPAL','FAMILY_CONCERN_MANAGE'),

    ('ADMIN','VISITOR_VIEW'),('PRINCIPAL','VISITOR_VIEW'),('VICE_PRINCIPAL','VISITOR_VIEW'),
    ('ADMISSIONS_OFFICER','VISITOR_VIEW'),
    ('ADMIN','VISITOR_MANAGE'),('ADMISSIONS_OFFICER','VISITOR_MANAGE'),

    ('ADMIN','PEOPLE_DIRECTORY_VIEW'),('PRINCIPAL','PEOPLE_DIRECTORY_VIEW'),('VICE_PRINCIPAL','PEOPLE_DIRECTORY_VIEW'),
    ('ADMISSIONS_OFFICER','PEOPLE_DIRECTORY_VIEW'),('EXAMINATION_CONTROLLER','PEOPLE_DIRECTORY_VIEW'),
    ('TEACHER','CLASS_DIRECTORY_VIEW')
) grants(role_name, permission_code)
JOIN permissions p ON p.code = grants.permission_code
ON CONFLICT DO NOTHING;

-- School leaders oversee every department.
INSERT INTO role_permissions(role, permission_id)
SELECT leaders.role_name, p.id
FROM (VALUES ('ADMIN'),('PRINCIPAL'),('VICE_PRINCIPAL')) leaders(role_name)
JOIN permissions p ON p.code IN ('SPORTS_DEPARTMENT_MANAGE','SCIENCE_LAB_DEPARTMENT_MANAGE','COMPUTER_LAB_DEPARTMENT_MANAGE',
    'MUSIC_DEPARTMENT_MANAGE','MAINTENANCE_DEPARTMENT_MANAGE','HOUSEKEEPING_DEPARTMENT_MANAGE')
ON CONFLICT DO NOTHING;

-- Any member of staff can report a problem to a department.
INSERT INTO role_permissions(role, permission_id)
SELECT staff.role_name, p.id
FROM (VALUES
    ('ADMIN'),('PRINCIPAL'),('VICE_PRINCIPAL'),('TEACHER'),('ADMISSIONS_OFFICER'),('EXAMINATION_CONTROLLER'),
    ('LIBRARIAN'),('HR'),('ACCOUNTANT'),('TRANSPORT_MANAGER'),('HOSTEL_STAFF'),('INVENTORY_MANAGER'),
    ('SPORTS_STAFF'),('SCIENCE_LAB_STAFF'),('COMPUTER_LAB_STAFF'),('MUSIC_STAFF'),
    ('MAINTENANCE_STAFF'),('HOUSEKEEPING_STAFF')
) staff(role_name)
JOIN permissions p ON p.code = 'DEPARTMENT_REQUEST_CREATE'
ON CONFLICT DO NOTHING;
