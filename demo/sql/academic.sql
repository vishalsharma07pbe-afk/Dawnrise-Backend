\if :{?demo_loader}
\else
  \warn 'These files only run through demo/demo-schools.sh, against a local database.'
  \quit
\endif
\ir common.sql

-- The school year started eight months ago, whenever this is loaded.
CREATE TEMP TABLE demo_years ON COMMIT DROP AS
SELECT s.org, s.u, s.b, s.name AS school_name, s.b + 1 AS year_id, d.starts, (d.starts + interval '1 year')::date - 1 AS ends,
       to_char(d.starts, 'YYYY') || '-' || to_char(d.starts + interval '1 year' - interval '1 day', 'YY') AS year_name
FROM demo_schools s, (SELECT date_trunc('month', current_date - interval '8 months')::date AS starts) d;

INSERT INTO academic_years(id, organization_id, name, start_date, end_date, status)
SELECT year_id, org, year_name, starts, ends, 'ACTIVE' FROM demo_years;
INSERT INTO academic_years(id, organization_id, name, start_date, end_date, status)
SELECT year_id + 1, org, 'Next year ' || to_char(ends + 1, 'YYYY'), ends + 1, (ends + 1 + interval '1 year')::date - 1, 'PLANNED' FROM demo_years;

INSERT INTO grade_levels(id, organization_id, academic_year_id, code, name, display_order)
SELECT b + g, org, year_id, 'G' || (5 + g), 'Grade ' || (5 + g), g FROM demo_years, generate_series(1, 2) g;
INSERT INTO sections(id, organization_id, academic_year_id, grade_level_id, code, name, display_order)
SELECT section_id, org, year_id, grade_id, right(section_name, 1), section_name, CASE section_no WHEN 2 THEN 2 ELSE 1 END
FROM demo_sections JOIN demo_years USING (org);

CREATE TEMP TABLE demo_subjects ON COMMIT DROP AS
SELECT * FROM (VALUES
    (1, 'ENG', 'English', 'The Lost Kite', 'Reading and comprehension', 'Read chapter 7 aloud once', 'Write six sentences about a trip you enjoyed'),
    (2, 'MAT', 'Mathematics', 'Fractions', 'Adding fractions with different denominators', 'Solve questions 1 to 8 on page 64', 'Draw one fraction as a shaded shape'),
    (3, 'SCI', 'Science', 'Plants', 'How a plant makes its food', 'Label the parts of a leaf', 'Answer questions 1 to 4 on page 51'),
    (4, 'SOC', 'Social Studies', 'Rivers of India', 'Where the main rivers begin and end', 'Mark five rivers on the outline map', 'Write two uses of river water'),
    (5, 'HIN', 'Hindi', 'Kahani lekhan', 'Writing a short story', 'Read the story on page 38', 'Write ten new words with meanings'),
    (6, 'COM', 'Computer Science', 'Flowcharts', 'Steps, decisions and loops', 'Draw a flowchart for brushing teeth', 'Find one mistake in the sample flowchart')
) AS t(n, code, name, topic, recap, task1, task2);
INSERT INTO subjects(id, organization_id, academic_year_id, code, name)
SELECT b + 20 + n, org, year_id, code, demo_subjects.name FROM demo_years, demo_subjects;
INSERT INTO grade_level_subjects(id, organization_id, academic_year_id, grade_level_id, subject_id, mandatory, display_order)
SELECT b + 20 + 10 * g + n, org, year_id, b + g, b + 20 + n, true, n FROM demo_years, demo_subjects, generate_series(1, 2) g;

-- Teachers 1, 2 and 3 are class teachers and work in one class only.
-- period: the lesson on Monday; later days move every lesson one period along.
CREATE TEMP TABLE demo_lessons ON COMMIT DROP AS
SELECT c.*, y.year_id, y.starts, y.ends, j.code, j.name AS subject, j.topic, j.recap, j.task1, j.task2, j.n AS subject_no,
       c.b + 20 + 10 * c.grade_no + j.n AS gls_id, c.u + 20 + p.teacher AS teacher, p.period
FROM (VALUES
    (1, 'ENG', 1, 0), (1, 'MAT', 6, 1), (1, 'SCI', 4, 2), (1, 'SOC', 1, 3), (1, 'HIN', 5, 4), (1, 'COM', 4, 5),
    (2, 'SCI', 4, 0), (2, 'ENG', 2, 1), (2, 'SOC', 6, 2), (2, 'COM', 6, 3), (2, 'MAT', 2, 4), (2, 'HIN', 5, 5),
    (3, 'SCI', 6, 0), (3, 'SOC', 5, 1), (3, 'HIN', 5, 2), (3, 'ENG', 3, 3), (3, 'MAT', 3, 4), (3, 'COM', 3, 5)
) AS p(section_no, code, teacher, period)
JOIN demo_sections c USING (section_no) JOIN demo_years y USING (org) JOIN demo_subjects j USING (code);

INSERT INTO teacher_assignments(organization_id, academic_year_id, grade_level_id, section_id, teacher_user_id, assignment_type)
SELECT org, year_id, grade_id, section_id, class_teacher, 'CLASS_TEACHER' FROM demo_sections JOIN demo_years USING (org);
INSERT INTO teacher_assignments(organization_id, academic_year_id, grade_level_id, section_id, grade_level_subject_id, teacher_user_id, assignment_type)
SELECT org, year_id, grade_id, section_id, gls_id, teacher, 'SUBJECT_TEACHER' FROM demo_lessons;

INSERT INTO student_enrollments(id, organization_id, academic_year_id, grade_level_id, section_id, student_user_id, roll_number, status, enrolled_on)
SELECT p.uid, p.org, y.year_id, c.grade_id, c.section_id, p.uid, p.roll_no::text, 'ENROLLED', y.starts
FROM demo_people p JOIN demo_years y USING (org) JOIN demo_sections c USING (org, section_no) WHERE p.role = 'STUDENT';

INSERT INTO academic_calendar_days(organization_id, academic_year_id, calendar_date, day_type, name, attendance_requirement,
                                   counts_toward_percentage, day_weight, created_by_user_id, updated_by_user_id)
SELECT org, year_id, d::date, k.kind, n.name,
       CASE WHEN k.kind IN ('WORKING_DAY', 'SPECIAL_FUNCTION') THEN 'REQUIRED' ELSE 'NOT_APPLICABLE' END, k.kind IN ('WORKING_DAY', 'SPECIAL_FUNCTION'),
       CASE WHEN k.kind IN ('WORKING_DAY', 'SPECIAL_FUNCTION') THEN 1 ELSE 0 END, u + 2, u + 2
FROM demo_years CROSS JOIN generate_series(starts, ends, interval '1 day') d
-- A named day that would fall on a Sunday moves to Monday.
LEFT JOIN (SELECT day + CASE WHEN extract(isodow FROM day) = 7 THEN 1 ELSE 0 END AS day, kind, name FROM (VALUES
    (current_date - 45, 'HOLIDAY', 'Harvest holiday'), (current_date - 17, 'HOLIDAY', 'Local holiday'), (current_date + 4, 'SPECIAL_FUNCTION', 'Parent and teacher meeting'),
    (current_date + 15, 'SPECIAL_FUNCTION', 'Annual day'), (current_date + 23, 'HOLIDAY', 'School foundation day')) AS v(day, kind, name)) n ON n.day = d::date,
LATERAL (SELECT CASE WHEN n.kind IS NOT NULL THEN n.kind WHEN extract(isodow FROM d) = 7 THEN 'WEEKLY_OFF' ELSE 'WORKING_DAY' END AS kind) k;

-- Attendance: twelve weeks of finished registers. Today is taken for the first two classes and still open for the third.
INSERT INTO student_attendance_policies(organization_id, attendance_mode, week_start_day, draft_warning_minutes,
    automatic_submission_minutes, created_by_user_id, updated_by_user_id, late_penalty_enabled, late_occurrences_threshold,
    late_penalty_outcome, late_counting_period, deferred_entry_enabled, teacher_back_entry_days, leadership_back_entry_days,
    automatic_submission_enabled)
SELECT org, 'DAILY', 'MONDAY', 30, 60, u + 1, u + 1, false, 3, 'HALF_DAY', 'MONTHLY', true, 3, 30, false FROM demo_schools;
CREATE TEMP TABLE demo_credit(status text, earned numeric, possible numeric) ON COMMIT DROP;
INSERT INTO demo_credit VALUES ('PRESENT', 1, 1), ('LATE', 1, 1), ('HALF_DAY', 0.5, 1), ('ABSENT', 0, 1), ('EXCUSED', 0, 0);
INSERT INTO student_attendance_status_policies(organization_id, attendance_status, earned_credit, possible_credit)
SELECT org, status, earned, possible FROM demo_schools, demo_credit;

INSERT INTO student_attendance_sessions(organization_id, academic_year_id, grade_level_id, section_id, academic_calendar_day_id,
    attendance_date, lifecycle_status, submission_type, created_by_user_id, updated_by_user_id, submitted_by_user_id, submitted_at, created_at)
SELECT c.org, d.academic_year_id, c.grade_id, c.section_id, d.id, d.calendar_date, 'SUBMITTED', 'MANUAL', c.class_teacher,
       c.class_teacher, c.class_teacher, least(d.calendar_date + time '08:15', now()::timestamp), least(d.calendar_date + time '08:10', now()::timestamp)
FROM demo_sections c JOIN academic_calendar_days d ON d.organization_id = c.org AND d.day_type = 'WORKING_DAY'
WHERE d.calendar_date BETWEEN current_date - 84 AND current_date AND NOT (c.section_no = 3 AND d.calendar_date = current_date);
INSERT INTO student_attendance_records(organization_id, academic_year_id, grade_level_id, section_id, attendance_session_id,
    student_enrollment_id, student_user_id, recorded_status, effective_status, earned_credit, possible_credit, remarks,
    marked_by_user_id, updated_by_user_id, created_at)
SELECT a.organization_id, a.academic_year_id, a.grade_level_id, a.section_id, a.id, e.id, e.student_user_id, k.status, k.status,
       k.earned, k.possible, CASE k.status WHEN 'EXCUSED' THEN 'Leave approved' WHEN 'LATE' THEN 'Came after assembly' END,
       a.submitted_by_user_id, a.submitted_by_user_id, a.created_at
FROM student_attendance_sessions a JOIN student_enrollments e ON e.section_id = a.section_id AND e.organization_id = a.organization_id,
LATERAL (SELECT (e.student_user_id * 37 + (a.attendance_date - date '2020-01-01') * 53) % 100 AS dice) r
JOIN demo_credit k ON k.status = CASE WHEN r.dice < 5 THEN 'ABSENT' WHEN r.dice < 9 THEN 'LATE' WHEN r.dice < 11 THEN 'HALF_DAY'
                                      WHEN r.dice < 13 THEN 'EXCUSED' ELSE 'PRESENT' END
WHERE a.organization_id IN (SELECT org FROM demo_schools);

-- One correction waits for approval in each class.
WITH picked AS (
    SELECT DISTINCT ON (r.section_id) r.* FROM student_attendance_records r JOIN student_attendance_sessions a ON a.id = r.attendance_session_id
    WHERE r.organization_id IN (SELECT org FROM demo_schools) AND r.recorded_status = 'ABSENT' AND a.attendance_date < current_date
    ORDER BY r.section_id, a.attendance_date DESC, r.id
), requested AS (
    INSERT INTO student_attendance_correction_requests(organization_id, academic_year_id, grade_level_id, section_id,
        attendance_session_id, reason, status, requested_by_user_id, requested_at)
    SELECT organization_id, academic_year_id, grade_level_id, section_id, attendance_session_id,
           'The student was in the science lab during roll call', 'PENDING', marked_by_user_id, now() - interval '3 hours' FROM picked
    RETURNING id, attendance_session_id
)
INSERT INTO student_attendance_correction_items(organization_id, correction_request_id, attendance_session_id, attendance_record_id,
    student_enrollment_id, student_user_id, expected_attendance_record_version, previous_recorded_status, previous_effective_status,
    previous_earned_credit, previous_possible_credit, previous_late_penalty_applied, proposed_recorded_status, proposed_effective_status,
    proposed_earned_credit, proposed_possible_credit, proposed_late_penalty_applied)
SELECT p.organization_id, r.id, p.attendance_session_id, p.id, p.student_enrollment_id, p.student_user_id, p.version, 'ABSENT', 'ABSENT',
       0, 1, false, 'PRESENT', 'PRESENT', 1, 1, false
FROM requested r JOIN picked p USING (attendance_session_id);

-- Classwork and homework: post ids are b + 100 * section + subject (classwork), + 20 (due soon), + 40 (already due).
INSERT INTO learning_reward_settings(organization_id, academic_year_id, verified_homework_points, updated_by_user_id)
SELECT org, year_id, 10, u + 2 FROM demo_years;
INSERT INTO learning_posts(id, organization_id, academic_year_id, grade_level_id, section_id, grade_level_subject_id, teacher_user_id,
    post_type, status, title, instructions, lesson_date, topics, pages_exercises, recap, due_at, points, published_at, created_at)
SELECT b + 100 * section_no + subject_no + k.shift, org, year_id, grade_id, section_id, gls_id, teacher, k.kind, k.status,
       topic || k.suffix, CASE WHEN k.kind = 'HOMEWORK' THEN 'Do this in your notebook and tick each part when it is done.' END,
       CASE WHEN k.kind = 'CLASSWORK' THEN current_date - (subject_no % 3) END, topic,
       'Textbook chapter ' || (subject_no + 3), CASE WHEN k.kind = 'CLASSWORK' THEN recap END,
       CASE k.shift WHEN 20 THEN current_date + 1 + subject_no % 3 + time '18:00' WHEN 40 THEN current_date - 2 - subject_no % 3 + time '18:00'
                    WHEN 60 THEN current_date + 6 + time '18:00' END,
       CASE WHEN k.kind = 'HOMEWORK' THEN 10 ELSE 0 END,
       CASE WHEN k.status = 'PUBLISHED' THEN now() - k.age END, now() - k.age
FROM demo_lessons, (VALUES (0, 'CLASSWORK', 'PUBLISHED', '', interval '4 hours'), (20, 'HOMEWORK', 'PUBLISHED', ' practice', interval '1 day'),
                           (40, 'HOMEWORK', 'PUBLISHED', ' worksheet', interval '6 days'),
                           (60, 'HOMEWORK', 'DRAFT', ' project', interval '2 hours')) AS k(shift, kind, status, suffix, age);
INSERT INTO learning_tasks(id, organization_id, post_id, display_order, description)
SELECT gen_random_uuid(), org, b + 100 * section_no + subject_no + k, o, CASE o WHEN 1 THEN task1 ELSE task2 END
FROM demo_lessons, unnest(ARRAY[20, 40, 60]) k, generate_series(1, 2) o;
CREATE TEMP TABLE demo_homework ON COMMIT DROP AS
SELECT l.org, l.year_id, l.teacher, l.subject, l.b + 100 * l.section_no + l.subject_no + k AS post_id, p.uid AS student, k,
       CASE WHEN k = 40 THEN CASE (p.roll_no + l.subject_no) % 8 WHEN 0 THEN 'CHANGES_REQUESTED' WHEN 1 THEN 'READY_FOR_REVIEW'
                                                                WHEN 2 THEN 'READY_FOR_REVIEW' WHEN 3 THEN 'IN_PROGRESS' ELSE 'VERIFIED' END
            ELSE CASE (p.roll_no + l.subject_no) % 4 WHEN 0 THEN 'READY_FOR_REVIEW' WHEN 1 THEN 'IN_PROGRESS' END END AS state
FROM demo_lessons l JOIN demo_people p USING (org, section_no), unnest(ARRAY[20, 40]) k;
INSERT INTO learning_student_progress(organization_id, post_id, student_user_id, task_id, task_revision, completed, completed_at)
SELECT h.org, h.post_id, h.student, t.id, t.content_revision, true, now() - interval '10 hours'
FROM demo_homework h JOIN learning_tasks t USING (post_id) WHERE h.state IS NOT NULL AND (h.state <> 'IN_PROGRESS' OR t.display_order = 1);
INSERT INTO learning_reviews(organization_id, post_id, student_user_id, status, submitted_at, reviewed_by_user_id, reviewed_at, feedback)
SELECT org, post_id, student, state, CASE WHEN state <> 'IN_PROGRESS' THEN now() - interval '9 hours' END,
       CASE WHEN state IN ('VERIFIED', 'CHANGES_REQUESTED') THEN teacher END,
       CASE WHEN state IN ('VERIFIED', 'CHANGES_REQUESTED') THEN now() - interval '3 hours' END,
       CASE state WHEN 'VERIFIED' THEN 'Neat work. Well done.' WHEN 'CHANGES_REQUESTED' THEN 'Please redo the second part and show your steps.' END
FROM demo_homework WHERE state IS NOT NULL;
INSERT INTO student_points_ledger(organization_id, academic_year_id, recipient_user_id, source_type, source_id, amount, issuer_user_id, reason, created_at)
SELECT org, year_id, student, 'HOMEWORK', post_id::text, 10, teacher, 'Homework verified', now() - interval '3 hours'
FROM demo_homework WHERE state = 'VERIFIED';

-- Exams: one finished with report cards, one being marked, one coming up, one still a draft.
CREATE TEMP TABLE demo_exams ON COMMIT DROP AS
SELECT y.*, x.n, y.b + x.n AS exam_id, x.name AS exam, x.status, x.first_day, x.maximum
FROM demo_years y, (VALUES (1, 'Half Yearly Exam', 'PUBLISHED', -50, 100), (2, 'Unit Test 2', 'PUBLISHED', -10, 50),
                           (3, 'Unit Test 3', 'PUBLISHED', 6, 50), (4, 'Final Exam', 'DRAFT', 60, 100)) AS x(n, name, status, first_day, maximum);
INSERT INTO examinations(id, organization_id, academic_year_id, name, status, published_at, created_at)
SELECT exam_id, org, year_id, exam, status, CASE WHEN status = 'PUBLISHED' THEN now() + (first_day - 14) * interval '1 day' END,
       now() + (first_day - 20) * interval '1 day' FROM demo_exams WHERE n <> 3 AND n <> 4
UNION ALL
SELECT exam_id, org, year_id, exam, status, CASE WHEN status = 'PUBLISHED' THEN now() - interval '2 hours' END, now() - interval '2 days'
FROM demo_exams WHERE n IN (3, 4);
CREATE TEMP TABLE demo_papers ON COMMIT DROP AS
SELECT x.*, g.grade_no, j.n AS subject_no, j.code, j.name AS subject, x.b + 100 * x.n + 10 * g.grade_no + j.n AS paper_id,
       x.b + g.grade_no AS grade_id, x.b + 20 + 10 * g.grade_no + j.n AS gls_id, d.day
FROM demo_exams x, generate_series(1, 2) AS g(grade_no), demo_subjects j,
LATERAL (SELECT calendar_date AS day FROM academic_calendar_days WHERE organization_id = x.org AND day_type = 'WORKING_DAY'
         AND calendar_date >= current_date + x.first_day ORDER BY calendar_date OFFSET j.n - 1 LIMIT 1) d;
INSERT INTO scheduled_assessments(id, organization_id, academic_year_id, examination_id, grade_level_id, grade_level_subject_id,
                                  assessment_date, start_time, end_time, maximum_marks)
SELECT paper_id, org, year_id, exam_id, grade_id, gls_id, day, '09:00', CASE WHEN maximum = 100 THEN time '11:00' ELSE time '10:00' END, maximum
FROM demo_papers;

INSERT INTO grading_policies(id, organization_id, academic_year_id, grade_level_id, name, notes, status, subject_pass_percentage,
    overall_pass_percentage, absent_counts_as_failure, require_every_subject_to_pass, decimal_scale, rounding_mode, policy_version,
    created_by_user_id, updated_by_user_id)
SELECT b + g, org, year_id, b + g, 'Grade ' || (5 + g) || ' grading', 'Used for every exam this year', 'ACTIVE', 35, 40, true, true, 2, 'HALF_UP', 1, u + 5, u + 5
FROM demo_years, generate_series(1, 2) g;
CREATE TEMP TABLE demo_bands(label text, low numeric, high numeric, n int, note text) ON COMMIT DROP;
INSERT INTO demo_bands VALUES ('A+', 90, 100, 1, 'Outstanding'), ('A', 80, 89.99, 2, 'Excellent'), ('B', 65, 79.99, 3, 'Good'),
                              ('C', 50, 64.99, 4, 'Fair'), ('D', 35, 49.99, 5, 'Needs practice'), ('E', 0, 34.99, 6, 'Needs support');
INSERT INTO grading_policy_bands(organization_id, policy_id, label, minimum_percentage, maximum_percentage, display_order, description)
SELECT org, b + g, label, low, high, n, note FROM demo_schools, generate_series(1, 2) g, demo_bands;

-- Mark sheets: all approved for the finished exam. For Unit Test 2 some are with the
-- teacher, some wait for review, one was returned and the rest are approved.
CREATE TEMP TABLE demo_sheets ON COMMIT DROP AS
SELECT l.org, l.u, l.year_id, l.grade_id, l.section_id, l.section_no, l.teacher, l.gls_id, l.subject_no, p.n, p.exam_id, p.paper_id,
       p.maximum, l.b + 1000 * 0 + 100 * p.n + 10 * l.section_no + l.subject_no AS sheet_id,
       CASE WHEN p.n = 1 THEN 'APPROVED' ELSE (ARRAY['DRAFT', 'SUBMITTED', 'SUBMITTED', 'RETURNED', 'APPROVED', 'DRAFT'])[(l.subject_no + l.section_no) % 6 + 1] END AS state
FROM demo_lessons l JOIN demo_papers p ON p.org = l.org AND p.gls_id = l.gls_id AND p.n IN (1, 2);
INSERT INTO result_subject_sheets(id, organization_id, academic_year_id, examination_id, scheduled_assessment_id, grade_level_id, section_id,
    grade_level_subject_id, status, submitted_by_user_id, submitted_at, reviewed_by_user_id, reviewed_at, review_note)
SELECT sheet_id, org, year_id, exam_id, paper_id, grade_id, section_id, gls_id, state,
       CASE WHEN state IN ('SUBMITTED', 'APPROVED') THEN teacher END,
       CASE WHEN state IN ('SUBMITTED', 'APPROVED') THEN now() - CASE n WHEN 1 THEN interval '35 days' ELSE interval '1 day' END END,
       CASE WHEN state IN ('RETURNED', 'APPROVED') THEN u + 5 END,
       CASE WHEN state IN ('RETURNED', 'APPROVED') THEN now() - CASE n WHEN 1 THEN interval '34 days' ELSE interval '5 hours' END END,
       CASE WHEN state = 'RETURNED' THEN 'Please check the marks of roll number 4 again' END
FROM demo_sheets;
INSERT INTO result_subject_marks(organization_id, academic_year_id, grade_level_id, section_id, subject_sheet_id, student_enrollment_id,
                                 student_user_id, roll_number_snapshot, absent, marks_obtained)
SELECT h.org, h.year_id, h.grade_id, h.section_id, h.sheet_id, p.uid, p.uid, p.roll_no::text, a.away,
       CASE WHEN a.away OR (h.state = 'DRAFT' AND p.roll_no > 4) THEN NULL
            ELSE round(h.maximum * (45 + (p.uid * 17 + h.subject_no * 29 + h.n * 13) % 54) / 100.0) END
FROM demo_sheets h JOIN demo_people p USING (org, section_no),
LATERAL (SELECT p.roll_no = 7 AND h.subject_no = 4 AS away) a;

INSERT INTO result_publications(id, organization_id, academic_year_id, examination_id, grade_level_id, section_id, status, published_by_user_id, published_at)
SELECT c.section_id, c.org, y.year_id, c.b + 1, c.grade_id, c.section_id, 'PUBLISHED', c.u + 2, now() - interval '32 days'
FROM demo_sections c JOIN demo_years y USING (org);

-- Report cards: published for the first two classes, waiting for the principal in the third.
CREATE TEMP TABLE demo_marks ON COMMIT DROP AS
SELECT m.*, h.section_no, h.subject_no, h.maximum, round(100.0 * m.marks_obtained / h.maximum, 2) AS percent
FROM result_subject_marks m JOIN demo_sheets h ON h.sheet_id = m.subject_sheet_id WHERE h.n = 1;
INSERT INTO report_cards(id, organization_id, publication_id, academic_year_id, examination_id, grade_level_id, section_id, student_user_id,
    enrollment_id, grading_policy_id, status, academic_year_name, examination_name, grade_name, section_name, roll_number,
    result_published_at, policy_name, policy_version, subject_pass_percentage, overall_pass_percentage, absent_counts_as_failure,
    require_every_subject_to_pass, decimal_scale, rounding_mode, total_maximum_marks, total_obtained_marks, aggregate_percentage,
    overall_grade, passed, absent_subject_count, partial, created_by_user_id, reviewed_by_user_id, published_by_user_id, published_at,
    created_at, updated_at)
SELECT p.uid, p.org, c.section_id, y.year_id, c.b + 1, c.grade_id, c.section_id, p.uid, p.uid, c.grade_id,
       CASE c.section_no WHEN 3 THEN 'IN_REVIEW' ELSE 'PUBLISHED' END, y.year_name, 'Half Yearly Exam', c.grade_name, c.section_name,
       p.roll_no::text, now() - interval '32 days', c.grade_name || ' grading', 1, 35, 40, true, true, 2, 'HALF_UP', t.maximum, t.obtained,
       t.percent, (SELECT label FROM demo_bands WHERE t.percent BETWEEN low AND high), t.absent = 0 AND t.lowest >= 35 AND t.percent >= 40,
       t.absent, false, c.u + 5, CASE WHEN c.section_no < 3 THEN c.u + 2 END, CASE WHEN c.section_no < 3 THEN c.u + 2 END,
       CASE WHEN c.section_no < 3 THEN now() - interval '28 days' END, now() - interval '30 days', now() - interval '28 days'
FROM demo_people p JOIN demo_sections c USING (org, section_no) JOIN demo_years y USING (org)
JOIN (SELECT student_user_id, sum(maximum) AS maximum, sum(coalesce(marks_obtained, 0)) AS obtained,
             round(100.0 * sum(coalesce(marks_obtained, 0)) / sum(maximum), 2) AS percent, min(coalesce(percent, 100)) AS lowest,
             count(*) FILTER (WHERE absent) AS absent FROM demo_marks GROUP BY 1) t ON t.student_user_id = p.uid;
INSERT INTO report_card_subjects(organization_id, report_card_id, subject_id, subject_code, subject_name, maximum_marks, obtained_marks,
                                 absent, percentage, grade_label, passed, display_order)
SELECT m.organization_id, m.student_user_id, s.b + 20 + j.n, j.code, j.name, m.maximum, m.marks_obtained, m.absent, m.percent,
       (SELECT label FROM demo_bands WHERE m.percent BETWEEN low AND high), NOT m.absent AND m.percent >= 35, j.n
FROM demo_marks m JOIN demo_subjects j ON j.n = m.subject_no JOIN demo_schools s ON s.org = m.organization_id;

\ir timetable.sql

-- Student leave: one waiting for the class teacher, one waiting for the parent, one approved and one long one waiting for the principal.
INSERT INTO student_leave_policies(organization_id, long_leave_threshold_days, partial_day_enabled) SELECT org, 5, true FROM demo_schools;
INSERT INTO student_leave_approver_mappings(organization_id, stage, approver_user_id) SELECT org, 'PRINCIPAL', u + 2 FROM demo_schools;
CREATE TEMP TABLE demo_leave ON COMMIT DROP AS
SELECT c.*, y.year_id, l.n, c.b + 10 * c.section_no + l.n AS id, c.u + 60 + 8 * (c.section_no - 1) + l.roll AS student,
       c.u + 40 + (8 * (c.section_no - 1) + l.roll - 1) % 16 + 1 AS parent, l.by_student, l.first_day, l.days, l.status, l.stage, l.reason
FROM demo_sections c JOIN demo_years y USING (org), (VALUES
    (1, 2, false, 2, 1, 'PENDING_APPROVAL', 'CLASS_TEACHER', 'Cousin''s wedding'),
    (2, 1, true, 5, 1, 'PENDING_APPROVAL', 'GUARDIAN', 'Dentist appointment'),
    (3, 1, false, -20, 2, 'APPROVED', NULL, 'Fever'),
    (4, 3, false, 12, 8, 'PENDING_APPROVAL', 'PRINCIPAL', 'Family travel')
) AS l(n, roll, by_student, first_day, days, status, stage, reason);
INSERT INTO student_leave_requests(id, organization_id, student_user_id, initiator_user_id, initiator_type, academic_year_id, grade_level_id,
    section_id, status, current_stage, working_days, submitted_at, decided_at, created_at)
SELECT id, org, student, CASE WHEN by_student THEN student ELSE parent END, CASE WHEN by_student THEN 'STUDENT' ELSE 'GUARDIAN' END,
       year_id, grade_id, section_id, status, stage, days, now() - interval '1 day' + least(first_day, 0) * interval '1 day',
       CASE WHEN status = 'APPROVED' THEN now() + first_day * interval '1 day' END, now() - interval '1 day' + least(first_day, 0) * interval '1 day'
FROM demo_leave;
INSERT INTO student_leave_revisions(organization_id, request_id, revision_number, start_date, end_date, reason, working_days, created_by_user_id)
SELECT org, id, 1, current_date + first_day, current_date + first_day + days - 1, reason, days, CASE WHEN by_student THEN student ELSE parent END FROM demo_leave;
INSERT INTO student_leave_approvals(organization_id, request_id, revision_number, step_number, stage, approver_user_id, status, decision_reason, decided_at)
SELECT org, id, 1, s.step, s.stage, CASE s.stage WHEN 'GUARDIAN' THEN NULL WHEN 'CLASS_TEACHER' THEN class_teacher ELSE u + 2 END, s.state,
       CASE s.state WHEN 'APPROVED' THEN 'Approved. Please finish the missed work.' END, CASE s.state WHEN 'APPROVED' THEN now() - interval '6 hours' END
FROM demo_leave JOIN (VALUES (1, 1, 'CLASS_TEACHER', 'PENDING'), (2, 1, 'GUARDIAN', 'PENDING'), (2, 2, 'CLASS_TEACHER', 'WAITING'),
    (3, 1, 'CLASS_TEACHER', 'APPROVED'), (4, 1, 'CLASS_TEACHER', 'APPROVED'), (4, 2, 'PRINCIPAL', 'PENDING')) AS s(n, step, stage, state) USING (n);
COMMIT;
