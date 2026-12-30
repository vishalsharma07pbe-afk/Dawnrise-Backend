\if :{?demo_loader}
\else
  \warn 'These files only run through demo/demo-schools.sh, against a local database.'
  \quit
\endif
\ir common.sql

INSERT INTO organizations(id, school_code, name, email, status)
SELECT org, code, name, 'office@' || slug || '.demo.test', 'ACTIVE' FROM demo_schools;

INSERT INTO users(id, organization_id, username, password_hash, first_name, last_name, email, phone, status, password_changed_at)
SELECT uid, org, username, :'password_hash', first_name, last_name, email, phone, 'ACTIVE', now() FROM demo_people;

INSERT INTO user_roles(user_id, role) SELECT uid, role FROM demo_people;

-- Parents 1 to 16 with students 1 to 16; parents 1 to 8 also have students 17 to 24.
INSERT INTO student_guardian_relationships(organization_id, student_user_id, guardian_user_id, relationship_type, status,
                                           primary_guardian, started_at, created_by_user_id)
SELECT s.org, s.u + 60 + i, s.u + 40 + (i - 1) % 16 + 1, CASE WHEN i % 2 = 1 THEN 'MOTHER' ELSE 'FATHER' END, 'ACTIVE', true,
       now() - interval '200 days', s.u + 1
FROM demo_schools s, generate_series(1, 24) i;

-- Waiting for approval: the first by the principal, the second by the administrator and the principal,
-- the third by the administrator and the governing authority.
INSERT INTO role_assignment_requests(organization_id, user_id, requested_role, requested_by_user_id, status, reason, version, created_at)
SELECT org, pg_temp.person(org, r.username), r.role, pg_temp.person(org, 'hr'), 'PENDING', r.reason, 0, now() - interval '1 day'
FROM demo_schools, (VALUES ('teacher4', 'EXAMINATION_CONTROLLER', 'Will help run the final exams'),
    ('inventory', 'ACCOUNTANT', 'Covers the fee counter during leave'), ('viceprincipal', 'ADMIN', 'Second administrator for the office')) AS r(username, role, reason);
INSERT INTO profile_change_requests(public_id, organization_id, target_user_id, requested_by_user_id, original_first_name,
    original_last_name, original_email, original_phone, proposed_first_name, proposed_last_name, proposed_email, proposed_phone,
    reason, status, expires_at)
SELECT gen_random_uuid(), p.org, p.uid, pg_temp.person(p.org, 'admin'), p.first_name, p.last_name, p.email, p.phone,
       p.first_name, p.last_name, 'new.' || p.email, p.phone, 'The parent changed their email address', 'PENDING', now() + interval '6 days'
FROM demo_people p WHERE username = 'parent2';

CREATE TEMP TABLE demo_notices ON COMMIT DROP AS
SELECT gen_random_uuid() AS id, s.org, n.* FROM demo_schools s, (VALUES
    ('school-service', 'SCHOOL_ANNOUNCEMENT', 'SCHOOL', 'NORMAL', 'Annual day practice starts this week',
     'Practice is in the hall after the last period.', interval '20 hours', NULL),
    ('school-service', 'SCHOOL_ANNOUNCEMENT', 'SCHOOL', 'IMPORTANT', 'Unit Test 3 dates',
     'The dates are in the exam schedule. Please revise chapters 5 and 6.', interval '45 hours', NULL),
    ('school-service', 'SCHOOL_ANNOUNCEMENT', 'SCHOOL', 'NORMAL', 'Library week',
     'Every class visits the library once this week.', interval '6 days', NULL),
    ('academic-service', 'TIMETABLE_PUBLISHED', 'TIMETABLE', 'NORMAL', 'The timetable is published',
     'Open the timetable to see each period.', interval '3 days', NULL),
    ('academic-service', 'EXAM_SCHEDULE_PUBLISHED', 'TIMETABLE', 'IMPORTANT', 'Unit Test 3 dates are out',
     'The exam schedule has the date and time of each paper.', interval '2 hours', NULL),
    ('school-service', 'LEAVE_APPROVAL_REQUIRED', 'LEAVE', 'IMPORTANT', 'A leave request needs your decision',
     'Open leave approvals to decide.', interval '5 hours', 'PRINCIPAL')
) AS n(source, event_type, category, importance, heading, context, age, only_role);
INSERT INTO notification_events(id, organization_id, source_service, source_event_id, event_type, category, importance, heading,
                                context, action_type, occurred_at)
SELECT id, org, source, 'demo:' || id, event_type, category, importance, heading, context, 'NONE', now() - age FROM demo_notices;
INSERT INTO notification_recipients(id, event_id, organization_id, user_id, read_at)
SELECT gen_random_uuid(), n.id, n.org, p.uid, CASE WHEN n.age > interval '2 days' THEN now() END
FROM demo_notices n JOIN demo_people p USING (org) WHERE n.only_role IS NULL OR n.only_role = p.role;
COMMIT;
