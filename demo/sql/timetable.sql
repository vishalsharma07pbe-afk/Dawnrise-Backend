-- Included by academic.sql: a published timetable, the next one waiting for approval, and today's absent teacher.
INSERT INTO timetable_wings(id, organization_id, code, name, display_order) SELECT b + 1, org, 'MAIN', 'Main Building', 1 FROM demo_schools;
INSERT INTO timetable_grade_wings(organization_id, academic_year_id, grade_level_id, wing_id)
SELECT org, year_id, b + g, b + 1 FROM demo_years, generate_series(1, 2) g;
INSERT INTO timetable_rooms(id, organization_id, wing_id, code, name, capacity, exclusive_use)
SELECT b + r.n, org, b + 1, r.code, r.name, r.capacity, true FROM demo_schools, (VALUES (11, 'R101', 'Room 101', 30), (12, 'R102', 'Room 102', 30),
    (13, 'R201', 'Room 201', 30), (14, 'LIB', 'Library', 40)) AS r(n, code, name, capacity);
INSERT INTO timetable_section_home_rooms(organization_id, academic_year_id, section_id, room_id)
SELECT org, year_id, section_id, section_id FROM demo_sections JOIN demo_years USING (org);
INSERT INTO timetable_bell_schedules(id, organization_id, name, description) SELECT b + 1, org, 'Regular school day', 'Monday to Saturday' FROM demo_schools;
INSERT INTO timetable_bell_schedule_days(id, organization_id, bell_schedule_id, day_of_week, working_day, day_start_time, day_end_time)
SELECT b + d, org, b + 1, d, d < 7, CASE WHEN d < 7 THEN time '08:00' END, CASE WHEN d < 7 THEN time '14:30' END FROM demo_schools, generate_series(1, 7) d;
CREATE TEMP TABLE demo_bells(n int, kind text, name text, starts time, ends time, period int) ON COMMIT DROP;
INSERT INTO demo_bells VALUES (1, 'ASSEMBLY', 'Assembly', '08:00', '08:20', NULL), (2, 'TEACHING', 'Period 1', '08:20', '09:10', 0),
    (3, 'TEACHING', 'Period 2', '09:10', '10:00', 1), (4, 'TEACHING', 'Period 3', '10:00', '10:50', 2), (5, 'RECESS', 'Lunch break', '10:50', '11:20', NULL),
    (6, 'TEACHING', 'Period 4', '11:20', '12:10', 3), (7, 'TEACHING', 'Period 5', '12:10', '13:00', 4), (8, 'TEACHING', 'Period 6', '13:00', '13:50', 5),
    (9, 'SUPERVISED_ACTIVITY', 'Activity time', '13:50', '14:30', NULL);
INSERT INTO timetable_bell_intervals(id, organization_id, bell_schedule_day_id, interval_type, name, start_time, end_time, display_order,
                                     coverage_mode, assignee_requirement, schedulable)
SELECT b + 10 * d + n, org, b + d, kind, name, starts, ends, n,
       CASE kind WHEN 'ASSEMBLY' THEN 'WHOLE_WING' WHEN 'RECESS' THEN 'NONE' ELSE 'SECTION' END,
       CASE kind WHEN 'TEACHING' THEN 'QUALIFIED_SUBJECT_TEACHER' WHEN 'RECESS' THEN 'NONE' ELSE 'TEACHER_OR_APPROVED_SUPERVISOR' END, kind <> 'RECESS'
FROM (SELECT b, org FROM demo_schools) s, generate_series(1, 6) d, demo_bells;
INSERT INTO timetable_bell_schedule_assignments(organization_id, academic_year_id, wing_id, bell_schedule_id) SELECT org, year_id, b + 1, b + 1 FROM demo_years;
INSERT INTO timetable_section_subject_requirements(organization_id, academic_year_id, grade_level_id, section_id, grade_level_subject_id, periods_per_week)
SELECT org, year_id, grade_id, section_id, gls_id, 6 FROM demo_lessons;
INSERT INTO timetable_teacher_policies(organization_id, academic_year_id, teacher_user_id, maximum_periods_per_day, maximum_periods_per_week, maximum_consecutive_periods)
SELECT org, year_id, u + 20 + t, 6, 30, 4 FROM demo_years, generate_series(1, 6) t;
INSERT INTO timetable_substitute_roster(organization_id, academic_year_id, teacher_user_id, valid_from, approved_by_user_id)
SELECT org, year_id, u + 20 + t, starts, u + 2 FROM demo_years, generate_series(1, 6) t;

CREATE TEMP TABLE demo_slots ON COMMIT DROP AS
SELECT c.org, c.b, c.u, y.year_id, c.grade_id, c.grade_name, c.section_id, c.section_name, d AS day, i.n, i.kind, i.starts, i.ends,
       c.b + 10 * d + i.n AS interval_id, l.gls_id, l.subject,
       CASE WHEN i.kind = 'SUPERVISED_ACTIVITY' THEN c.class_teacher ELSE l.teacher END AS teacher, coalesce(l.subject, i.name) AS activity
FROM demo_sections c JOIN demo_years y USING (org) CROSS JOIN generate_series(1, 6) d CROSS JOIN demo_bells i
LEFT JOIN demo_lessons l ON l.section_id = c.section_id AND i.kind = 'TEACHING' AND i.period = (l.period + d - 1) % 6;

INSERT INTO timetable_drafts(id, organization_id, academic_year_id, name, created_by_user_id, updated_by_user_id, workflow_status, effective_from_intent)
SELECT b + 1, org, year_id, 'This year''s timetable', u + 1, u + 1, 'PUBLISHED', starts FROM demo_years
UNION ALL SELECT b + 2, org, year_id, 'New timetable for next month', u + 1, u + 1, 'IN_REVIEW', current_date + 30 FROM demo_years;
INSERT INTO timetable_draft_section_slots(organization_id, academic_year_id, draft_id, grade_level_id, section_id, wing_id, bell_schedule_interval_id,
    day_of_week, start_time, end_time, activity_type, activity_name, grade_level_subject_id, teacher_user_id, room_id, room_exclusive)
SELECT org, year_id, b + v, grade_id, section_id, b + 1, interval_id, day, starts, ends, kind, activity, gls_id, teacher, section_id, true
FROM demo_slots, generate_series(1, 2) v WHERE kind IN ('TEACHING', 'SUPERVISED_ACTIVITY');
INSERT INTO timetable_workflow_events(organization_id, academic_year_id, draft_id, from_status, to_status, actor_user_id, occurred_at)
SELECT org, year_id, b + e.draft, e.was, e.became, u + e.actor, now() - e.age FROM demo_years, (VALUES
    (1, 'DRAFT', 'IN_REVIEW', 1, interval '5 days'), (1, 'IN_REVIEW', 'APPROVED', 2, interval '4 days'), (1, 'APPROVED', 'PUBLISHED', 2, interval '3 days'),
    (2, 'DRAFT', 'IN_REVIEW', 1, interval '6 hours')) AS e(draft, was, became, actor, age);
INSERT INTO timetable_publications(id, organization_id, academic_year_id, source_draft_id, publication_number, effective_from, published_by_user_id, published_at, school_name)
SELECT b + 1, org, year_id, b + 1, 1, starts, u + 2, now() - interval '3 days', school_name FROM demo_years;
INSERT INTO timetable_publication_entries(organization_id, academic_year_id, publication_id, grade_level_id, grade_name, section_id, section_name,
    wing_id, wing_name, bell_schedule_interval_id, day_of_week, start_time, end_time, interval_type, activity_name, grade_level_subject_id,
    subject_name, teacher_user_id, teacher_display_name, room_id, room_name)
SELECT org, year_id, b + 1, grade_id, grade_name, section_id, section_name, b + 1, 'Main Building', interval_id, day, starts, ends, kind, activity,
       gls_id, subject, teacher, pg_temp.called(teacher),
       CASE WHEN kind IN ('TEACHING', 'SUPERVISED_ACTIVITY') THEN section_id END,
       CASE WHEN kind IN ('TEACHING', 'SUPERVISED_ACTIVITY') THEN (SELECT r.name FROM timetable_rooms r WHERE r.id = section_id) END
FROM demo_slots;

-- Teacher 5 is away today: the first class is covered, the others still need someone.
INSERT INTO timetable_teacher_absences(id, organization_id, academic_year_id, teacher_user_id, teacher_display_name, absence_date, absence_type,
                                       reason, source, idempotency_key, request_fingerprint, recorded_by_user_id)
SELECT b + 1, org, year_id, u + 25, pg_temp.called(u + 25), current_date, 'UNEXPECTED_ABSENCE', 'Called in sick this morning', 'EXPLICIT_CONFIRMED',
       'demo-absence', repeat('0', 64), u + 1 FROM demo_years;
INSERT INTO timetable_daily_cover_cases(organization_id, academic_year_id, cover_date, publication_id, publication_entry_id, absence_id, section_id,
    section_name, wing_id, wing_name, start_time, end_time, interval_type, original_activity_name, original_grade_level_subject_id,
    original_subject_name, original_teacher_user_id, original_teacher_display_name, original_room_id, original_room_name, status)
SELECT e.organization_id, e.academic_year_id, current_date, e.publication_id, e.id, s.b + 1, e.section_id, e.grade_name || ' ' || e.section_name, e.wing_id,
       e.wing_name, e.start_time, e.end_time, e.interval_type, e.activity_name, e.grade_level_subject_id, e.subject_name, e.teacher_user_id,
       e.teacher_display_name, e.room_id, e.room_name,
       CASE WHEN row_number() OVER (PARTITION BY s.org ORDER BY e.start_time) = 1 THEN 'COVERED' ELSE 'COVER_NEEDED' END
FROM timetable_publication_entries e JOIN demo_schools s ON s.org = e.organization_id
WHERE e.teacher_user_id = s.u + 25 AND e.day_of_week = extract(isodow FROM current_date);
INSERT INTO timetable_daily_cover_proposals(organization_id, academic_year_id, case_id, cover_date, section_id, start_time, end_time, mode,
    arrangement_type, status, cover_teacher_user_id, cover_teacher_display_name, room_id, room_name, room_exclusive, rank, reason, request_key,
    proposed_by_user_id, approved_by_user_id, approved_at)
SELECT k.organization_id, k.academic_year_id, k.id, k.cover_date, k.section_id, k.start_time, k.end_time, 'MANUAL', 'TEACHER_COVER', 'APPROVED',
       free.teacher, pg_temp.called(free.teacher), k.original_room_id, k.original_room_name, true, 1, 'Free in this period', 'demo-cover-' || k.id,
       s.u + 3, s.u + 2, now()
FROM timetable_daily_cover_cases k JOIN demo_schools s ON s.org = k.organization_id,
LATERAL (SELECT s.u + 20 + t AS teacher FROM generate_series(1, 6) t WHERE NOT EXISTS (
    SELECT 1 FROM demo_slots x WHERE x.org = s.org AND x.teacher = s.u + 20 + t AND x.day = extract(isodow FROM current_date) AND x.starts = k.start_time)
    ORDER BY t LIMIT 1) free
WHERE k.status = 'COVERED';
