\if :{?demo_loader}
\else
  \warn 'These files only run through demo/demo-schools.sh, against a local database.'
  \quit
\endif
\ir common.sql

INSERT INTO schools(id, school_code, name, email, phone, address, status, motto, tagline)
SELECT org, code, name, 'office@' || slug || '.demo.test', '+91000' || lpad(org::text, 7, '0'), 'Demo data, not a real address', 'ACTIVE',
       CASE org WHEN 9001 THEN 'Learn with joy' ELSE 'Think, make, share' END, 'Invented school for trying Dawnrise' FROM demo_schools;
INSERT INTO school_provisioning(school_id, authority_username, authority_email, authority_phone, status, attempt_count, authority_first_name, authority_last_name)
SELECT org, username, email, phone, 'SUCCEEDED', 1, first_name, last_name FROM demo_people WHERE username = 'governing';

CREATE TEMP TABLE demo_students ON COMMIT DROP AS
SELECT p.org, p.uid, p.full_name, p.n - 60 AS i, p.section_no, p.roll_no, s.u, s.b, c.label
FROM demo_people p JOIN demo_schools s USING (org) JOIN demo_sections c USING (org, section_no) WHERE p.role = 'STUDENT';
CREATE TEMP TABLE demo_staff ON COMMIT DROP AS
SELECT p.org, p.uid, p.n, p.full_name, p.role, p.job, s.u, s.b FROM demo_people p JOIN demo_schools s USING (org) WHERE p.n <= 30;

-- Fees. Invoices of the first term are mostly paid, the second term is partly paid and some are overdue.
INSERT INTO fee_structures(id, organization_id, name, description, created_by_user_id)
SELECT b + f.n, org, f.name, f.note, u + 6 FROM demo_schools, (VALUES (1, 'Tuition fee', 'Charged every term'), (2, 'Transport fee', 'For students who use the school bus')) AS f(n, name, note);
CREATE TEMP TABLE demo_fee_items(n int, position int, name text, amount numeric) ON COMMIT DROP;
INSERT INTO demo_fee_items VALUES (1, 1, 'Tuition', 18000), (1, 2, 'Library and labs', 1500), (1, 3, 'Activities', 1000), (2, 1, 'Bus service', 4500);
INSERT INTO fee_structure_items(organization_id, structure_id, position, name, amount) SELECT org, b + n, position, i.name, amount FROM demo_schools, demo_fee_items i;
CREATE TEMP TABLE demo_invoices ON COMMIT DROP AS
SELECT s.*, t.n, t.term, t.issued, t.due, f.total, s.b + 100 * t.n + s.i AS id, row_number() OVER (PARTITION BY s.org ORDER BY t.n, s.i) AS number,
       CASE WHEN t.n = 1 AND s.i % 9 = 0 THEN 2000 ELSE 0 END AS concession,
       CASE WHEN t.n = 1 THEN CASE WHEN s.i % 12 = 5 THEN 0 ELSE 1 END WHEN t.n = 2 THEN CASE s.i % 4 WHEN 0 THEN 1 WHEN 1 THEN 0.5 ELSE 0 END
            ELSE CASE WHEN s.i % 3 = 0 THEN 1 ELSE 0 END END AS share
FROM demo_students s, (VALUES (1, 1, 'Term 1', current_date - 150, current_date - 120), (2, 1, 'Term 2', current_date - 30, current_date - 5),
                              (3, 2, 'Term 2', current_date - 20, current_date + 10)) AS t(n, structure, term, issued, due)
JOIN (SELECT n, sum(amount) AS total FROM demo_fee_items GROUP BY n) f ON f.n = t.structure
WHERE t.n < 3 OR s.i % 3 <> 2;
INSERT INTO fee_invoices(id, organization_id, invoice_number, structure_id, student_user_id, student_name, class_label, billing_period, issued_on,
                         due_on, subtotal, concession, concession_reason, paid, created_by_user_id, created_at)
SELECT id, org, 'INV-' || to_char(issued, 'YYYY') || '-' || lpad(number::text, 5, '0'), b + CASE n WHEN 3 THEN 2 ELSE 1 END, uid, full_name, label, term,
       issued, due, total, concession, CASE WHEN concession > 0 THEN 'Sibling concession' END, round((total - concession) * share), u + 6, issued + time '10:00'
FROM demo_invoices;
INSERT INTO fee_invoice_lines(organization_id, invoice_id, position, name, amount)
SELECT i.org, i.id, f.position, f.name, f.amount FROM demo_invoices i JOIN demo_fee_items f ON f.n = CASE i.n WHEN 3 THEN 2 ELSE 1 END;
CREATE TEMP TABLE demo_payments ON COMMIT DROP AS
SELECT *, row_number() OVER (PARTITION BY org ORDER BY paid_on, id) AS receipt FROM (
    SELECT *, round((total - concession) * share) AS amount, CASE WHEN n = 1 THEN issued + 3 + i ELSE current_date - i % 9 END AS paid_on FROM demo_invoices WHERE share > 0) x;
INSERT INTO fee_payments(organization_id, invoice_id, receipt_number, idempotency_key, amount, method, reference, paid_on, received_by_user_id, created_at)
SELECT org, id, 'RCT-' || to_char(paid_on, 'YYYY') || '-' || lpad(receipt::text, 5, '0'), gen_random_uuid(), amount,
       (ARRAY['UPI', 'CASH', 'CHEQUE', 'CARD', 'BANK_TRANSFER'])[i % 5 + 1], CASE WHEN i % 5 <> 1 THEN 'DEMO-' || id END, paid_on, u + 6,
       least(paid_on + time '08:30', now()::timestamp) FROM demo_payments;
INSERT INTO operations_document_counters(organization_id, document_type, document_year, last_value)
SELECT org, k, y, 1000 FROM demo_schools, unnest(ARRAY['INV', 'RCT', 'ADM']) k, generate_series(extract(year FROM current_date)::int - 1, extract(year FROM current_date)::int + 1) y;

INSERT INTO admission_applications(id, organization_id, application_number, applicant_name, date_of_birth, gender, grade_applied, admission_session,
    guardian_name, guardian_phone, previous_school, source, status, follow_up_on, notes, confirmed_on, created_by_user_id, created_at)
SELECT b + a.n, org, 'ADM-' || to_char(current_date, 'YYYY') || '-' || lpad(a.n::text, 5, '0'), a.child, current_date - 365 * 11 - a.n * 20, a.gender,
       'Grade ' || (6 + a.n % 2), to_char(current_date + 120, 'YYYY') || '-' || to_char(current_date + 485, 'YY'), a.guardian, '+91000800' || lpad(a.n::text, 4, '0'),
       'Little Steps Demo School', a.source, a.status, CASE WHEN a.status NOT IN ('CONFIRMED', 'REJECTED', 'WITHDRAWN') THEN current_date + a.n - 2 END,
       a.note, CASE a.status WHEN 'CONFIRMED' THEN current_date - 2 END, u + 7, now() - a.n * interval '2 days'
FROM demo_schools, (VALUES (1, 'Ira Sample', 'FEMALE', 'Leena Sample', 'WALK_IN', 'ENQUIRY', 'Wants to see the science lab'), (2, 'Veda Sample', 'FEMALE', 'Mahesh Sample', 'PHONE', 'ENQUIRY', NULL),
    (3, 'Kian Example', 'MALE', 'Ruhi Example', 'WEBSITE', 'APPLIED', 'Transfer certificate awaited'), (4, 'Myra Example', 'FEMALE', 'Paul Example', 'REFERRAL', 'UNDER_REVIEW', 'Assessment on Monday'),
    (5, 'Zain Specimen', 'MALE', 'Hina Specimen', 'EVENT', 'OFFERED', 'Offer letter sent'), (6, 'Anvi Specimen', 'FEMALE', 'Raghu Specimen', 'WEBSITE', 'CONFIRMED', NULL),
    (7, 'Ayan Placeholder', 'MALE', 'Sana Placeholder', 'WALK_IN', 'REJECTED', 'No seat in this grade'), (8, 'Tia Placeholder', 'FEMALE', 'Nitin Placeholder', 'PHONE', 'WITHDRAWN', 'Moving to another city'))
    AS a(n, child, gender, guardian, source, status, note);

-- Payroll: last month paid, this month waiting for approval.
CREATE TEMP TABLE demo_pay ON COMMIT DROP AS
SELECT *, CASE WHEN role = 'PRINCIPAL' THEN 90000 WHEN role = 'VICE_PRINCIPAL' THEN 72000 WHEN role = 'TEACHER' THEN 42000 + n * 100 ELSE 30000 + n * 200 END AS basic
FROM demo_staff WHERE role <> 'GOVERNING_AUTHORITY';
INSERT INTO payroll_salaries(id, organization_id, staff_user_id, staff_name, designation, effective_from, created_by_user_id)
SELECT b + n, org, uid, full_name, job, current_date - 240, u + 8 FROM demo_pay;
CREATE TEMP TABLE demo_parts(position int, kind text, name text, share numeric) ON COMMIT DROP;
INSERT INTO demo_parts VALUES (1, 'EARNING', 'Basic pay', 1), (2, 'EARNING', 'House rent allowance', 0.2), (3, 'DEDUCTION', 'Staff welfare fund', 0.02);
INSERT INTO payroll_salary_components(organization_id, salary_id, position, kind, name, amount) SELECT org, b + n, position, kind, name, basic * share FROM demo_pay, demo_parts;
INSERT INTO payroll_runs(id, organization_id, period_month, status, prepared_by_user_id, approved_by_user_id, approved_at, paid_on, payment_reference, created_at)
SELECT b + r, org, (date_trunc('month', current_date) - (3 - r) * interval '1 month')::date, CASE r WHEN 3 THEN 'SUBMITTED' ELSE 'PAID' END, u + 8,
       CASE WHEN r < 3 THEN u + 2 END, CASE WHEN r < 3 THEN date_trunc('month', now()) - (2 - r) * interval '1 month' - interval '3 days' END,
       CASE WHEN r < 3 THEN (date_trunc('month', current_date) - (2 - r) * interval '1 month')::date - 1 END, CASE WHEN r < 3 THEN 'DEMO-BANK-' || r END,
       date_trunc('month', now()) - (3 - r) * interval '1 month' FROM demo_schools, generate_series(1, 3) r;
INSERT INTO payroll_payslips(id, organization_id, run_id, staff_user_id, staff_name, designation, gross, deductions)
SELECT b + 100 * r + n, org, b + r, uid, full_name, job, basic * 1.2, basic * 0.02 FROM demo_pay, generate_series(1, 3) r;
INSERT INTO payroll_payslip_lines(organization_id, payslip_id, position, kind, source, name, amount)
SELECT org, b + 100 * r + n, position, kind, 'SALARY', name, basic * share FROM demo_pay, demo_parts, generate_series(1, 3) r;

-- Transport: this morning's pickup is done on one route and running on the other.
INSERT INTO transport_vehicles(id, organization_id, registration_number, description, capacity, status, insurance_expires_on, fitness_expires_on)
SELECT b + v, org, 'DEMO ' || org || ' ' || v, CASE v WHEN 3 THEN 'Spare van' ELSE 'School bus' END, CASE v WHEN 3 THEN 12 ELSE 40 END,
       CASE v WHEN 3 THEN 'MAINTENANCE' ELSE 'ACTIVE' END, current_date + 15 + v * 60, current_date + 200 FROM demo_schools, generate_series(1, 3) v;
INSERT INTO transport_routes(id, organization_id, code, name, vehicle_id, driver_name, driver_phone, attendant_name)
SELECT b + r, org, 'R' || r, CASE r WHEN 1 THEN 'Lake side' ELSE 'Hill road' END, b + r, 'Demo Driver ' || r, '+910008100' || lpad((org % 10 * 10 + r)::text, 3, '0'), 'Demo Attendant ' || r
FROM demo_schools, generate_series(1, 2) r;
INSERT INTO transport_stops(id, organization_id, route_id, position, name, pickup_time, drop_time)
SELECT b + 10 * r + p, org, b + r, p, (ARRAY['Clock tower', 'Lake gate', 'Post office', 'Hill school corner', 'Water tank', 'Old market'])[3 * (r - 1) + p],
       time '07:00' + p * interval '12 minutes', time '15:30' - p * interval '12 minutes' FROM demo_schools, generate_series(1, 2) r, generate_series(1, 3) p;
INSERT INTO transport_assignments(organization_id, route_id, stop_id, student_user_id, student_name, starts_on, created_by_user_id)
SELECT org, b + i % 2 + 1, b + 10 * (i % 2 + 1) + i % 3 + 1, uid, full_name, current_date - 100, u + 9 FROM demo_students WHERE i % 3 <> 2;
INSERT INTO transport_trips(organization_id, route_id, trip_date, direction, status, completed_stops, delay_minutes, note, updated_by_user_id)
SELECT org, b + r, current_date - d, k, CASE WHEN d = 0 AND r = 2 THEN 'RUNNING' ELSE 'COMPLETED' END, CASE WHEN d = 0 AND r = 2 THEN 2 ELSE 3 END,
       CASE WHEN r = 2 THEN 10 ELSE 0 END, CASE WHEN r = 2 THEN 'Slow traffic near the market' END, u + 9
FROM demo_schools, generate_series(1, 2) r, generate_series(0, 6) d, unnest(ARRAY['PICKUP', 'DROP']) k WHERE d > 0 OR k = 'PICKUP';

INSERT INTO hostel_blocks(id, organization_id, name, residents, warden_name, warden_phone)
SELECT b + h, org, CASE h WHEN 1 THEN 'Banyan House' ELSE 'Neem House' END, CASE h WHEN 1 THEN 'BOYS' ELSE 'GIRLS' END,
       pg_temp.called(u + 10), (SELECT phone FROM demo_people WHERE uid = u + 10) FROM demo_schools, generate_series(1, 2) h;
INSERT INTO hostel_rooms(id, organization_id, block_id, room_number, floor, beds, status)
SELECT b + 10 * h + r, org, b + h, (100 + r)::text, 'Ground floor', 3, CASE WHEN r = 3 THEN 'CLOSED' ELSE 'AVAILABLE' END FROM demo_schools, generate_series(1, 2) h, generate_series(1, 3) r;
INSERT INTO hostel_allocations(id, organization_id, room_id, student_user_id, student_name, allocated_on, created_by_user_id)
SELECT b + i, org, b + 10 * (2 - i % 2) + (i - 1) / 4 % 2 + 1, uid, full_name, current_date - 90, u + 10 FROM demo_students WHERE i <= 8;
INSERT INTO hostel_outings(organization_id, allocation_id, reason, left_at, expected_return_at, returned_at, recorded_by_user_id)
SELECT s.org, s.b + o.i, o.reason, now() - o.gone * interval '1 hour', now() - o.gone * interval '1 hour' + interval '6 hours', now() - o.back * interval '1 hour', s.u + 10
FROM demo_schools s, (VALUES (1, 'Doctor visit', 2, NULL), (3, 'Visiting family', 9, NULL), (2, 'Weekend at home', 80, 75)) AS o(i, reason, gone, back);

INSERT INTO library_settings(organization_id, loan_days, max_loans, max_renewals, fine_per_day) SELECT org, 14, 3, 2, 2 FROM demo_schools;
INSERT INTO library_books(id, organization_id, title, author, isbn, category, shelf, copies)
SELECT b + k.n, org, k.title, k.author, 'DEMO-' || k.n, k.category, k.shelf, k.copies FROM demo_schools, (VALUES
    (1, 'The Clockmaker''s Garden', 'A. Sample', 'Story', 'A1', 8), (2, 'Stars for Beginners', 'B. Example', 'Science', 'B2', 8), (3, 'Numbers at Play', 'C. Specimen', 'Mathematics', 'B4', 7),
    (4, 'Rivers and People', 'D. Sample', 'Geography', 'C1', 7), (5, 'First Steps in Code', 'E. Example', 'Computers', 'C3', 7), (6, 'A Book of Riddles', 'F. Specimen', 'Fun', 'A3', 1)) AS k(n, title, author, category, shelf, copies);
INSERT INTO library_loans(organization_id, book_id, borrower_user_id, borrower_name, issued_on, due_on, returned_on, renewals, fine_per_day, fine_amount, fine_settled_as, issued_by_user_id, created_at)
SELECT org, b + i % 5 + 1, uid, full_name, current_date - l.age, current_date - l.age + 14, current_date - l.back, 0, 2, coalesce(greatest(l.age - 14 - l.back, 0) * 2, 0),
       CASE WHEN l.age - 14 - l.back > 0 AND i % 8 = 2 THEN 'PAID' END, u + 11, now() - l.age * interval '1 day'
FROM demo_students, LATERAL (SELECT CASE i % 4 WHEN 0 THEN 6 WHEN 1 THEN 13 WHEN 2 THEN 40 ELSE 19 END AS age, CASE i % 4 WHEN 2 THEN 20 END AS back) l WHERE i <= 16;
INSERT INTO library_loans(organization_id, book_id, borrower_user_id, borrower_name, issued_on, due_on, renewals, fine_per_day, issued_by_user_id)
SELECT org, b + n % 5 + 1, uid, full_name, current_date - 3, current_date + 11, 0, 2, u + 11 FROM demo_staff WHERE role = 'TEACHER';

CREATE TEMP TABLE demo_items(n int, name text, category text, place text, unit text, stock int, minimum int) ON COMMIT DROP;
INSERT INTO demo_items VALUES (1, 'Whiteboard markers', 'STATIONERY', 'Main store', 'boxes', 6, 10), (2, 'A4 paper', 'STATIONERY', 'Main store', 'packs', 42, 20), (3, 'Test tubes', 'LABORATORY', 'Science lab', 'pieces', 85, 40),
    (4, 'Footballs', 'SPORTS', 'Sports room', 'pieces', 4, 6), (5, 'Keyboards', 'IT', 'Computer lab', 'pieces', 18, 5), (6, 'Floor cleaner', 'CLEANING', 'Housekeeping store', 'bottles', 9, 8),
    (7, 'Tabla set', 'MUSIC', 'Music room', 'sets', 2, 1), (8, 'LED tube lights', 'MAINTENANCE', 'Main store', 'pieces', 0, 5);
INSERT INTO inventory_items(id, organization_id, name, category, location, unit, quantity, damaged, minimum_quantity)
SELECT b + n, org, i.name, category, place, unit, stock, CASE n WHEN 5 THEN 1 ELSE 0 END, minimum FROM demo_schools, demo_items i;
INSERT INTO inventory_movements(organization_id, item_id, kind, quantity, quantity_after, damaged_after, note, actor_user_id, created_at)
SELECT org, b + n, m.kind, m.quantity, m.after, 0, m.note, u + 12, now() - m.age * interval '1 day' FROM demo_schools, demo_items,
LATERAL (VALUES ('RECEIVED', stock + 5, stock + 5, 'Opening stock', 30), ('ISSUED', 5, stock, 'Given to classrooms', n)) AS m(kind, quantity, after, note, age);
INSERT INTO inventory_purchase_requests(organization_id, item_id, quantity, reason, status, requested_by_user_id, decided_by_user_id, decision_note, created_at)
SELECT org, b + r.item, r.quantity, r.reason, r.status, u + 12, CASE WHEN r.status <> 'REQUESTED' THEN u + 2 END, r.note, now() - r.item * interval '8 hours'
FROM demo_schools, (VALUES (8, 20, 'Corridor lights are out', 'REQUESTED', NULL), (4, 6, 'Sports day next month', 'REQUESTED', NULL), (1, 20, 'Running low', 'APPROVED', 'Fine to order'),
                           (7, 1, 'Second set for the choir', 'REJECTED', 'Wait for next year''s budget')) AS r(item, quantity, reason, status, note);

-- The six departments: sessions they run and requests from other staff.
CREATE TEMP TABLE demo_departments(n int, department text, staff int, place text, session text, request text) ON COMMIT DROP;
INSERT INTO demo_departments VALUES (1, 'SPORTS', 13, 'Playground', 'Football practice', 'Mark the running track'), (2, 'SCIENCE_LAB', 14, 'Science lab', 'Leaf experiment', 'Prepare microscopes for Grade 6'),
    (3, 'COMPUTER_LAB', 15, 'Computer lab', 'Flowchart practice', 'Two computers do not start'), (4, 'MUSIC', 16, 'Music room', 'Choir practice', 'Tune the harmonium before annual day'),
    (5, 'MAINTENANCE', 17, 'Main building', 'Electrical check', 'Fan in Room 101 is noisy'), (6, 'HOUSEKEEPING', 18, 'All floors', 'Deep cleaning', 'Clean the hall before assembly');
INSERT INTO department_sessions(organization_id, department, title, place, led_by, session_date, starts_at, ends_at, status, note, created_by_user_id)
SELECT org, department, session, place, pg_temp.called(u + staff), current_date + d, '14:00', '15:00', CASE WHEN d < 0 THEN 'COMPLETED' ELSE 'PLANNED' END,
       CASE WHEN d < 0 THEN 'Went well' END, u + staff FROM demo_schools, demo_departments, unnest(ARRAY[-3, 0, 2, 5]) d;
INSERT INTO department_requests(organization_id, department, title, details, location, priority, status, assigned_to, outcome, raised_by_user_id, closed_at, created_at)
SELECT org, department, CASE q.n WHEN 1 THEN request WHEN 2 THEN 'Extra supplies needed' ELSE 'Weekly check' END, 'Please do this when you can.', place, q.priority, q.status,
       CASE WHEN q.n > 1 THEN pg_temp.called(u + staff) END, CASE q.n WHEN 3 THEN 'Done and checked' END, u + 20 + d.n, CASE q.n WHEN 3 THEN now() - interval '1 day' END, now() - q.n * interval '1 day'
FROM demo_schools, demo_departments d, (VALUES (1, 'HIGH', 'OPEN'), (2, 'NORMAL', 'IN_PROGRESS'), (3, 'NORMAL', 'RESOLVED')) AS q(n, priority, status);

INSERT INTO department_requests(organization_id, department, title, details, location, priority, status, raised_by_user_id, created_at)
SELECT org, CASE n % 2 WHEN 0 THEN 'MAINTENANCE' ELSE 'HOUSEKEEPING' END, CASE n % 2 WHEN 0 THEN 'Door lock is stiff' ELSE 'Please empty the paper bins' END,
       'No hurry.', job || '''s desk', 'NORMAL', 'OPEN', uid, now() - n * interval '3 hours' FROM demo_staff WHERE n BETWEEN 5 AND 16 OR role = 'TEACHER';

INSERT INTO visitors(organization_id, visitor_name, phone, purpose, meeting_with, badge_number, arrived_at, left_at, recorded_by_user_id)
SELECT org, v.who, '+91000820' || lpad(v.n::text, 4, '0'), v.purpose, v.meets, 'V' || v.n, now() - v.came * interval '1 minute', now() - v.gone * interval '1 minute', u + 1
FROM demo_schools, (VALUES (1, 'Demo Courier', 'Parcel delivery', 'School office', 15, NULL), (2, 'Demo Publisher', 'Book samples', 'Librarian', 40, NULL), (3, 'Demo Electrician', 'Repair work', 'Maintenance', 1500, 1400),
                           (4, 'Leena Sample', 'Admission enquiry', 'Admissions office', 2900, 2850)) AS v(n, who, purpose, meets, came, gone);

INSERT INTO student_records(organization_id, student_user_id, student_name, kind, title, details, occurred_on, shared_with_family, status, outcome, recorded_by_user_id, created_at)
SELECT org, uid, full_name, r.kind, r.title, r.details, current_date - i % 12, r.shared, r.status, r.outcome, u + 20 + section_no, now() - i % 12 * interval '1 day'
FROM demo_students, LATERAL (SELECT * FROM (VALUES (0, 'APPRECIATION', 'Helped a classmate', 'Explained the maths homework patiently.', true, 'RECORDED', NULL),
    (1, 'ACHIEVEMENT', 'Won the story contest', 'First place in the class.', true, 'RECORDED', NULL), (2, 'CONCERN', 'Often tired in the first period', 'Spoke with the student.', false, 'RECORDED', NULL),
    (3, 'DISCIPLINE', 'Phone used in class', 'First time.', i % 8 = 3, CASE WHEN i % 8 = 3 THEN 'CLOSED' ELSE 'OPEN' END, CASE WHEN i % 8 = 3 THEN 'Spoke with the family; settled.' END)) AS x(k, kind, title, details, shared, status, outcome) WHERE k = i % 4) r;
INSERT INTO student_records(organization_id, student_user_id, student_name, kind, title, details, occurred_on, shared_with_family, status, recorded_by_user_id)
SELECT org, uid, full_name, 'ACHIEVEMENT', 'Full attendance this month', 'Keep it up.', current_date - 1, true, 'RECORDED', u + 20 + section_no FROM demo_students WHERE roll_no IN (1, 2, 5);

INSERT INTO student_records(organization_id, student_user_id, student_name, kind, title, details, occurred_on, shared_with_family, status, recorded_by_user_id)
SELECT org, uid, full_name, 'APPRECIATION', 'Kind and helpful in class', 'Shared books with a new classmate.', current_date - 4, true, 'RECORDED', u + 25 FROM demo_students WHERE i % 4 <> 0;

INSERT INTO family_concerns(organization_id, kind, subject, message, raised_by_user_id, raised_by_name, status, reply, replied_by_user_id, replied_at, created_at)
SELECT org, c.kind, c.subject, c.message, p.uid, p.full_name, CASE WHEN c.reply IS NULL THEN 'OPEN' ELSE 'ANSWERED' END, c.reply,
       CASE WHEN c.reply IS NOT NULL THEN pg_temp.person(org, 'viceprincipal') END, CASE WHEN c.reply IS NOT NULL THEN now() - interval '1 hour' END, now() - c.age * interval '1 day'
FROM (VALUES ('parent1', 'QUESTION', 'Annual day dress', 'What should the children wear?', NULL, 1), ('parent2', 'COMPLAINT', 'Bus was late', 'The bus came 20 minutes late twice this week.', NULL, 2),
             ('parent1', 'FEEDBACK', 'Thank you', 'The reading hour is lovely.', 'Thank you for telling us.', 8), ('student1', 'QUESTION', 'Library time', 'Can the library stay open after school?', 'Yes, until 4 pm on Fridays.', 5),
             ('student9', 'QUESTION', 'Lost water bottle', 'Where can I ask about lost things?', NULL, 1)) AS c(username, kind, subject, message, reply, age) JOIN demo_people p USING (username);

-- Announcements and the notice board.
INSERT INTO school_announcements(id, organization_id, title, body, severity, status, published_at, scheduled_at, expires_at, created_by_user_id, created_at)
SELECT b + a.n, org, a.title, a.body, a.severity, a.status, CASE a.status WHEN 'PUBLISHED' THEN now() - a.age * interval '1 day' END,
       CASE a.status WHEN 'SCHEDULED' THEN now() + interval '3 days' END, now() + interval '30 days', u + 2, now() - a.age * interval '1 day' FROM demo_schools, (VALUES
    (1, 'Annual day practice starts this week', 'Practice is in the hall after the last period. Please collect your child by 3.30 pm.', 'NORMAL', 'PUBLISHED', 1),
    (2, 'Unit Test 3 dates', 'The dates are in the exam schedule. Please revise chapters 5 and 6.', 'IMPORTANT', 'PUBLISHED', 2), (3, 'Staff meeting on Friday', 'All staff meet in the library at 2.30 pm.', 'NORMAL', 'PUBLISHED', 3),
    (4, 'Sports day', 'Details of the sports day events.', 'NORMAL', 'SCHEDULED', 0), (5, 'Summer reading list', 'Draft list for the library team.', 'NORMAL', 'DRAFT', 0)) AS a(n, title, body, severity, status, age);
INSERT INTO school_announcement_audiences(organization_id, announcement_id, audience_type)
SELECT org, b + n, CASE n WHEN 3 THEN 'STAFF' ELSE 'WHOLE_SCHOOL' END FROM demo_schools, generate_series(1, 5) n;
INSERT INTO school_announcement_audit(organization_id, announcement_id, actor_user_id, action) SELECT org, b + n, u + 2, 'CREATED' FROM demo_schools, generate_series(1, 5) n;

-- Conversations between families and class teachers, and between staff.
INSERT INTO parent_communication_policies(organization_id, updated_by_user_id) SELECT org, u + 2 FROM demo_schools;
INSERT INTO parent_communication_contacts(organization_id, user_id, category, contact_type, display_label, created_by_user_id)
SELECT org, u + c.n, c.category, c.kind, c.label, u + 1 FROM demo_schools, (VALUES (6, 'FEES', 'PARENT_FACING', 'Fees office'), (9, 'TRANSPORT', 'PARENT_FACING', 'Transport office'), (3, 'ACADEMIC', 'ACADEMIC_HEAD', 'Academic head')) AS c(n, category, kind, label);
CREATE TEMP TABLE demo_threads ON COMMIT DROP AS
SELECT s.org, s.b + 10 * c.n + t.n AS id, s.u + 40 + 8 * ((c.n - 1) % 2) + t.n AS parent, s.u + 60 + 8 * (c.n - 1) + t.n AS student, s.u + 20 + c.n AS teacher, t.*
FROM demo_schools s, generate_series(1, 3) AS c(n), (VALUES (1, 'Homework help', 'OPEN', 'My child found the fractions homework hard. Can you help?', 'Of course. I will go over it again tomorrow in class.', 'Thank you so much.'),
    (2, 'Reading at home', 'RESOLVED', 'Which book should we read at home?', 'Any story book from the library. Ten minutes a day is enough.', NULL)) AS t(n, subject, status, first, second, third);
CREATE TEMP TABLE demo_talks ON COMMIT DROP AS
SELECT *, b + 100 + n AS id, CASE role WHEN 'TEACHER' THEN 'Annual day plan' ELSE 'Plan for next week' END AS subject,
       CASE role WHEN 'TEACHER' THEN 'Could your class open the annual day with a song?' ELSE 'Please send me your plan for next week by Friday.' END AS body
FROM demo_staff WHERE role <> 'PRINCIPAL';
INSERT INTO parent_communication_threads(id, organization_id, guardian_user_id, student_user_id, contact_user_id, contact_kind, category, subject, status, head_eligible_at, last_message_at, thread_kind)
SELECT id, org, parent, student, teacher, 'ASSIGNED_TEACHER', 'ACADEMIC', subject, status, now() + interval '3 days', now() - interval '2 hours', 'PARENT' FROM demo_threads
UNION ALL SELECT id, org, u + 2, u + 2, uid, 'DIRECT_STAFF', 'DIRECT', subject, 'OPEN', now() + interval '3 days', now() - interval '1 hour', 'STAFF_DIRECT' FROM demo_talks;
INSERT INTO parent_communication_participants(organization_id, thread_id, user_id, participant_role)
SELECT org, id, parent, 'GUARDIAN' FROM demo_threads UNION ALL SELECT org, id, teacher, 'CONTACT' FROM demo_threads
UNION ALL SELECT org, id, u + 2, 'INITIATOR' FROM demo_talks UNION ALL SELECT org, id, uid, 'RECIPIENT' FROM demo_talks;
INSERT INTO parent_communication_messages(organization_id, thread_id, sender_user_id, body, idempotency_key, created_at)
SELECT t.org, t.id, m.sender, m.body, 'demo-' || t.id || '-' || m.k, now() - (6 - m.k) * interval '2 hours' FROM demo_threads t,
LATERAL (VALUES (1, t.parent, t.first), (2, t.teacher, t.second), (3, t.parent, t.third)) AS m(k, sender, body) WHERE m.body IS NOT NULL ORDER BY t.id, m.k;
INSERT INTO parent_communication_messages(organization_id, thread_id, sender_user_id, body, idempotency_key, created_at)
SELECT org, id, u + 2, body, 'demo-' || id, now() - interval '1 hour' FROM demo_talks;

-- Staff leave: policies, balances for everyone, and requests in every state.
INSERT INTO staff_leave_types(id, organization_id, code, name, active_from, yearly_allowance, applicable_roles, created_by_user_id)
SELECT b + t.n, org, t.code, t.name, date_trunc('year', current_date)::date - 365, t.days, (SELECT array_agg(DISTINCT role)::varchar[] FROM demo_people WHERE n <= 30), u + 8
FROM demo_schools, (VALUES (1, 'CASUAL', 'Casual leave', 12), (2, 'SICK', 'Sick leave', 10), (3, 'EARNED', 'Earned leave', 15)) AS t(n, code, name, days);
INSERT INTO staff_leave_approver_mappings(organization_id, staff_category, stage, approver_user_id)
SELECT org, m.category, m.stage, u + m.n FROM demo_schools, (VALUES ('TEACHING', 'ACADEMIC_HEAD', 3), ('TEACHING', 'PRINCIPAL', 2), ('NON_TEACHING', 'HR', 8), ('NON_TEACHING', 'PRINCIPAL', 2)) AS m(category, stage, n);
INSERT INTO staff_leave_approver_mappings(organization_id, staff_category, stage, approver_user_id, subject_user_id)
SELECT org, 'NON_TEACHING', 'ADMINISTRATIVE_AUTHORITY', u + 1, u + 8 FROM demo_schools;
CREATE TEMP TABLE demo_leave ON COMMIT DROP AS
SELECT s.*, l.*, s.b + l.k AS id, s.u + l.staff AS person FROM demo_schools s, (VALUES
    (1, 21, 1, 7, 2, 'PENDING', 'Family function', 3, 'PENDING', 2, 'WAITING'), (2, 22, 2, -12, 2, 'APPROVED', 'Fever', 3, 'APPROVED', 2, 'APPROVED'), (3, 23, 1, 14, 1, 'PENDING', 'Personal work', 3, 'APPROVED', 2, 'PENDING'),
    (4, 24, 3, -30, 3, 'REJECTED', 'Travel', 3, 'APPROVED', 2, 'REJECTED'), (5, 9, 1, 5, 1, 'PENDING', 'Bank work', 8, 'PENDING', 2, 'WAITING'), (6, 11, 2, -8, 1, 'APPROVED', 'Unwell', 8, 'APPROVED', 2, 'APPROVED'),
    (7, 17, 1, 9, 2, 'PENDING', 'Village visit', 8, 'APPROVED', 2, 'PENDING'),
    (8, 8, 1, 6, 1, 'PENDING', 'Personal work', 1, 'PENDING', 2, 'WAITING')) AS l(k, staff, kind, first_day, days, status, reason, step1, state1, step2, state2)
UNION ALL
SELECT s.*, 20 + p.n, p.n, 3, -60 - p.n, 1, 'APPROVED', 'Family matter', CASE WHEN p.n IN (2, 3, 8) THEN 1 WHEN p.role = 'TEACHER' THEN 3 ELSE 8 END, 'APPROVED',
       CASE p.n WHEN 2 THEN 4 ELSE 2 END, 'APPROVED', s.b + 20 + p.n, p.uid
FROM demo_schools s JOIN demo_people p USING (org) WHERE p.n <= 30 AND p.role <> 'GOVERNING_AUTHORITY';
INSERT INTO staff_leave_balances(organization_id, staff_user_id, leave_type_id, leave_year, accrued, used, pending)
SELECT f.org, f.uid, f.b + t.n, y, t.days, coalesce(sum(l.days) FILTER (WHERE l.status = 'APPROVED'), 0), coalesce(sum(l.days) FILTER (WHERE l.status = 'PENDING'), 0)
FROM demo_staff f CROSS JOIN (VALUES (1, 12), (2, 10), (3, 15)) AS t(n, days) CROSS JOIN generate_series(extract(year FROM current_date)::int, extract(year FROM current_date)::int + 1) y
LEFT JOIN demo_leave l ON l.person = f.uid AND l.kind = t.n AND extract(year FROM current_date + l.first_day) = y GROUP BY f.org, f.uid, f.b, t.n, y, t.days;
INSERT INTO staff_leave_requests(id, organization_id, requester_user_id, leave_type_id, request_kind, start_date, end_date, units, reason, status, current_approval_step, submitted_at, decided_at, created_at)
SELECT id, org, person, b + kind, CASE days WHEN 1 THEN 'FULL_DAY' ELSE 'DATE_RANGE' END, current_date + first_day, current_date + first_day + days - 1, days, reason, status,
       CASE WHEN status <> 'PENDING' OR state1 = 'APPROVED' THEN 2 ELSE 1 END, now() + least(first_day - 3, -1) * interval '1 day', CASE WHEN status <> 'PENDING' THEN now() + (first_day - 1) * interval '1 day' END,
       now() + least(first_day - 3, -1) * interval '1 day' FROM demo_leave;
INSERT INTO staff_leave_revisions(organization_id, leave_request_id, revision_number, leave_type_id, request_kind, start_date, end_date, units, reason, created_by_user_id)
SELECT organization_id, id, 1, leave_type_id, request_kind, start_date, end_date, units, reason, requester_user_id FROM staff_leave_requests WHERE organization_id IN (SELECT org FROM demo_schools);
INSERT INTO staff_leave_approvals(organization_id, leave_request_id, step_number, approver_role, approver_user_id, status, reason, decided_at, revision_number)
SELECT l.org, l.id, a.step, CASE a.who WHEN 2 THEN 'PRINCIPAL' WHEN 3 THEN 'ACADEMIC_HEAD' WHEN 8 THEN 'HR' ELSE 'ADMINISTRATIVE_AUTHORITY' END, l.u + a.who, a.state,
       CASE a.state WHEN 'APPROVED' THEN 'Approved' WHEN 'REJECTED' THEN 'Too many teachers are away that week' END, CASE WHEN a.state IN ('APPROVED', 'REJECTED') THEN now() - interval '4 hours' END, 1
FROM demo_leave l, LATERAL (VALUES (1, l.step1, l.state1), (2, l.step2, l.state2)) AS a(step, who, state);
INSERT INTO staff_leave_audit(organization_id, leave_request_id, actor_user_id, action) SELECT org, id, person, 'SUBMITTED' FROM demo_leave;

INSERT INTO operations_audit(organization_id, module, entity_type, entity_id, action, actor_user_id, detail)
SELECT org, 'DEMO', 'SCHOOL', org, 'LOADED', u + 1, 'Demo data' FROM demo_schools;
COMMIT;
