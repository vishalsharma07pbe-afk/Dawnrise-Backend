INSERT INTO permissions(code, description, owning_service, sensitive, active) VALUES
('FEE_VIEW', 'View fee structures, invoices, receipts and collection reports', 'school-service', TRUE, TRUE),
('FEE_MANAGE', 'Manage fee structures, issue invoices and record payments', 'school-service', TRUE, TRUE),
('FEE_VIEW_SELF', 'View own fees or the fees of an actively linked student', 'school-service', FALSE, TRUE),
('ADMISSION_VIEW', 'View admission enquiries and applications', 'school-service', FALSE, TRUE),
('ADMISSION_MANAGE', 'Record and decide admission applications', 'school-service', TRUE, TRUE),
('PAYROLL_VIEW', 'View salaries and payroll runs', 'school-service', TRUE, TRUE),
('PAYROLL_MANAGE', 'Maintain salaries and prepare payroll runs', 'school-service', TRUE, TRUE),
('PAYROLL_APPROVE', 'Approve payroll runs prepared by another person', 'school-service', TRUE, TRUE),
('PAYSLIP_VIEW_SELF', 'View own payslips', 'school-service', FALSE, TRUE),
('TRANSPORT_VIEW', 'View vehicles, routes and transport assignments', 'school-service', FALSE, TRUE),
('TRANSPORT_MANAGE', 'Manage vehicles, routes, trips and transport assignments', 'school-service', FALSE, TRUE),
('TRANSPORT_VIEW_SELF', 'View own transport or that of an actively linked student', 'school-service', FALSE, TRUE),
('HOSTEL_VIEW', 'View hostel rooms, residents and outings', 'school-service', FALSE, TRUE),
('HOSTEL_MANAGE', 'Manage hostel rooms, residents and outings', 'school-service', FALSE, TRUE),
('HOSTEL_VIEW_SELF', 'View own hostel stay or that of an actively linked student', 'school-service', FALSE, TRUE),
('LIBRARY_VIEW', 'View the library catalogue, loans and fines', 'school-service', FALSE, TRUE),
('LIBRARY_MANAGE', 'Manage the library catalogue, loans and fines', 'school-service', FALSE, TRUE),
('LIBRARY_VIEW_SELF', 'Search the catalogue and view own or linked-student loans', 'school-service', FALSE, TRUE),
('INVENTORY_VIEW', 'View stock, movements and purchase requests', 'school-service', FALSE, TRUE),
('INVENTORY_MANAGE', 'Manage stock and raise purchase requests', 'school-service', FALSE, TRUE),
('INVENTORY_APPROVE', 'Decide purchase requests raised by another person', 'school-service', TRUE, TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions(role, permission_id)
SELECT grants.role_name, p.id
FROM (VALUES
    ('ADMIN','FEE_VIEW'),('PRINCIPAL','FEE_VIEW'),('GOVERNING_AUTHORITY','FEE_VIEW'),('ACCOUNTANT','FEE_VIEW'),
    ('ADMIN','FEE_MANAGE'),('ACCOUNTANT','FEE_MANAGE'),
    ('STUDENT','FEE_VIEW_SELF'),('PARENT','FEE_VIEW_SELF'),

    ('ADMIN','ADMISSION_VIEW'),('PRINCIPAL','ADMISSION_VIEW'),('VICE_PRINCIPAL','ADMISSION_VIEW'),
    ('ADMISSIONS_OFFICER','ADMISSION_VIEW'),
    ('ADMIN','ADMISSION_MANAGE'),('ADMISSIONS_OFFICER','ADMISSION_MANAGE'),

    ('ADMIN','PAYROLL_VIEW'),('PRINCIPAL','PAYROLL_VIEW'),('HR','PAYROLL_VIEW'),('ACCOUNTANT','PAYROLL_VIEW'),
    ('ADMIN','PAYROLL_MANAGE'),('HR','PAYROLL_MANAGE'),('ACCOUNTANT','PAYROLL_MANAGE'),
    ('ADMIN','PAYROLL_APPROVE'),('PRINCIPAL','PAYROLL_APPROVE'),

    ('ADMIN','TRANSPORT_VIEW'),('PRINCIPAL','TRANSPORT_VIEW'),('VICE_PRINCIPAL','TRANSPORT_VIEW'),
    ('TRANSPORT_MANAGER','TRANSPORT_VIEW'),
    ('ADMIN','TRANSPORT_MANAGE'),('TRANSPORT_MANAGER','TRANSPORT_MANAGE'),
    ('STUDENT','TRANSPORT_VIEW_SELF'),('PARENT','TRANSPORT_VIEW_SELF'),

    ('ADMIN','HOSTEL_VIEW'),('PRINCIPAL','HOSTEL_VIEW'),('VICE_PRINCIPAL','HOSTEL_VIEW'),('HOSTEL_STAFF','HOSTEL_VIEW'),
    ('ADMIN','HOSTEL_MANAGE'),('HOSTEL_STAFF','HOSTEL_MANAGE'),
    ('STUDENT','HOSTEL_VIEW_SELF'),('PARENT','HOSTEL_VIEW_SELF'),

    ('ADMIN','LIBRARY_VIEW'),('PRINCIPAL','LIBRARY_VIEW'),('VICE_PRINCIPAL','LIBRARY_VIEW'),('LIBRARIAN','LIBRARY_VIEW'),
    ('ADMIN','LIBRARY_MANAGE'),('LIBRARIAN','LIBRARY_MANAGE'),
    ('STUDENT','LIBRARY_VIEW_SELF'),('PARENT','LIBRARY_VIEW_SELF'),('TEACHER','LIBRARY_VIEW_SELF'),

    ('ADMIN','INVENTORY_VIEW'),('PRINCIPAL','INVENTORY_VIEW'),('INVENTORY_MANAGER','INVENTORY_VIEW'),
    ('ADMIN','INVENTORY_MANAGE'),('INVENTORY_MANAGER','INVENTORY_MANAGE'),
    ('ADMIN','INVENTORY_APPROVE'),('PRINCIPAL','INVENTORY_APPROVE')
) grants(role_name, permission_code)
JOIN permissions p ON p.code = grants.permission_code
ON CONFLICT DO NOTHING;

-- Every member of staff can read their own payslips.
INSERT INTO role_permissions(role, permission_id)
SELECT staff.role_name, p.id
FROM (VALUES
    ('ADMIN'),('PRINCIPAL'),('VICE_PRINCIPAL'),('TEACHER'),('ADMISSIONS_OFFICER'),('EXAMINATION_CONTROLLER'),
    ('LIBRARIAN'),('HR'),('ACCOUNTANT'),('TRANSPORT_MANAGER'),('HOSTEL_STAFF'),('INVENTORY_MANAGER'),
    ('SPORTS_STAFF'),('SCIENCE_LAB_STAFF'),('COMPUTER_LAB_STAFF'),('MUSIC_STAFF'),
    ('MAINTENANCE_STAFF'),('HOUSEKEEPING_STAFF')
) staff(role_name)
CROSS JOIN permissions p
WHERE p.code = 'PAYSLIP_VIEW_SELF'
ON CONFLICT DO NOTHING;
