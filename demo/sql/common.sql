-- Shared by the three demo files. Never run directly: use ../demo-schools.sh.
SET client_min_messages = warning;
SET TIME ZONE 'Asia/Kolkata';
BEGIN;

-- u: first user id of the school, minus one. b: first id for everything else, minus one.
CREATE TEMP TABLE demo_schools ON COMMIT DROP AS
SELECT * FROM (VALUES
    (9001::bigint, 'DEMO1', 'Demo Maple Valley School', 'maple'),
    (9002::bigint, 'DEMO2', 'Demo Riverside Academy', 'river')
) AS s(org, code, name, slug),
LATERAL (SELECT org * 100 AS u, org * 1000 AS b) ids;

-- Every person here is invented. The phone numbers cannot exist and .test
-- addresses cannot receive email.
CREATE TEMP TABLE demo_people ON COMMIT DROP AS
WITH names AS (
    SELECT 9001 AS org,
           ARRAY['Aanya','Kabir','Diya','Rohan','Ishita','Arnav','Tara','Vihaan','Mira','Reyansh','Anika','Dhruv',
                 'Saanvi','Neel','Pihu','Yuvan','Zoya','Aarush','Kiara','Laksh','Navya','Ojas','Riya','Samar'] AS kids,
           ARRAY['Bansal','Chawla','Desai','Fernandes','Gokhale','Hegde','Iyengar','Joshi',
                 'Kulkarni','Lobo','Mathur','Nambiar','Oberoi','Pillai','Qureshi','Rastogi'] AS families,
           ARRAY['Meenal','Suresh','Farida','Joseph','Lata','Girish','Usha','Prakash',
                 'Vaishali','Anthony','Rekha','Sreedhar','Jasleen','Mohan','Nasreen','Alok'] AS parents,
           ARRAY['Asha Kelkar','Devendra Rao','Nalini Bose','Harish Wadhwa','Pooja Sethi','Imran Shaikh','Sheela Thomas',
                 'Kavita Menon','Balbir Gill','Shobha Naik','Vinod Tiwari','Rupa Das','Aditya Rawat','Sunita Verghese',
                 'Karan Lamba','Leela Mohan','Ganesh Patil','Savita More'] AS staff,
           ARRAY['Neha Kapse','Amit Bhide','Ritu Saxena','George Mathai','Farah Ansari','Tarun Bakshi'] AS teachers
    UNION ALL
    SELECT 9002,
           ARRAY['Advik','Bhavya','Charvi','Devansh','Esha','Fahad','Gauri','Hriday','Inaya','Jai','Krisha','Lavanya',
                 'Manav','Nitya','Om','Prisha','Qasim','Rudra','Siya','Tejas','Uma','Veer','Wamika','Yash'],
           ARRAY['Agnihotri','Bhat','Chauhan','Dalal','Engineer','Farooqui','Ganguly','Hinduja',
                 'Islam','Jadhav','Kamath','Limaye','Malik','Nagpal','Ojha','Paranjape'],
           ARRAY['Swati','Ramesh','Kiran','Bharat','Perin','Salma','Indrani','Deepak',
                 'Rehana','Sachin','Vidya','Makarand','Tehmina','Rajat','Manju','Shirish'],
           ARRAY['Madhuri Apte','Cyrus Daruwala','Ranjana Sinha','Omkar Salvi','Bindu Nair','Lokesh Goyal','Jyoti Kaur',
                 'Naveen Reddy','Dilip Yadav','Mary Pinto','Sudha Raman','Ashok Mane','Preeti Hooda','Nikhil Barve',
                 'Tanvi Shetty','Ustad Karim','Raju Kadam','Champa Devi'],
           ARRAY['Sameer Joglekar','Anita Deshmukh','Vivek Chopra','Lina DCosta','Hemant Pandit','Gayatri Rajan']
), staff_roles AS (
    SELECT * FROM unnest(
        ARRAY['admin','principal','viceprincipal','governing','exams','accounts','admissions','hr','transport','hostel',
              'library','inventory','sports','sciencelab','computerlab','music','maintenance','housekeeping'],
        ARRAY['ADMIN','PRINCIPAL','VICE_PRINCIPAL','GOVERNING_AUTHORITY','EXAMINATION_CONTROLLER','ACCOUNTANT',
              'ADMISSIONS_OFFICER','HR','TRANSPORT_MANAGER','HOSTEL_STAFF','LIBRARIAN','INVENTORY_MANAGER','SPORTS_STAFF',
              'SCIENCE_LAB_STAFF','COMPUTER_LAB_STAFF','MUSIC_STAFF','MAINTENANCE_STAFF','HOUSEKEEPING_STAFF'],
        ARRAY['School Administrator','Principal','Vice Principal','Trustee','Examination Controller','Accountant',
              'Admissions Officer','HR Manager','Transport Manager','Hostel Warden','Librarian','Store Manager',
              'Sports Coach','Science Lab Assistant','Computer Lab Assistant','Music Teacher','Maintenance Supervisor',
              'Housekeeping Supervisor']
    ) WITH ORDINALITY AS r(username, role, job, n)
), listed AS (
    SELECT org, n::int AS n, username, staff[n] AS full_name, role, job FROM names, staff_roles
    UNION ALL
    SELECT org, 20 + i, 'teacher' || i, teachers[i], 'TEACHER', 'Teacher' FROM names, generate_series(1, 6) i
    UNION ALL
    SELECT org, 40 + i, 'parent' || i, parents[i] || ' ' || families[i], 'PARENT', NULL FROM names, generate_series(1, 16) i
    UNION ALL
    -- Students 17 to 24 are younger or older siblings of students 1 to 8.
    SELECT org, 60 + i, 'student' || i, kids[i] || ' ' || families[(i - 1) % 16 + 1], 'STUDENT', NULL
    FROM names, generate_series(1, 24) i
)
SELECT l.org, l.n, s.u + l.n AS uid, l.username, l.full_name,
       split_part(l.full_name, ' ', 1) AS first_name, split_part(l.full_name, ' ', 2) AS last_name,
       l.role, l.job, l.username || '@' || s.slug || '.demo.test' AS email,
       '+91000' || lpad((s.u + l.n)::text, 7, '0') AS phone,
       CASE WHEN l.role = 'STUDENT' THEN (l.n - 61) / 8 + 1 END AS section_no,
       CASE WHEN l.role = 'STUDENT' THEN (l.n - 61) % 8 + 1 END AS roll_no
FROM listed l JOIN demo_schools s USING (org);

CREATE TEMP TABLE demo_sections ON COMMIT DROP AS
SELECT s.org, s.b, s.u, s.b + 10 + c.n AS section_id, c.n AS section_no, s.b + c.grade AS grade_id, c.grade AS grade_no,
       c.grade_name, c.section_name, c.grade_name || ' · ' || c.section_name AS label, s.u + 20 + c.n AS class_teacher
FROM demo_schools s, (VALUES (1, 1, 'Grade 6', 'Section A'), (2, 1, 'Grade 6', 'Section B'), (3, 2, 'Grade 7', 'Section A'))
     AS c(n, grade, grade_name, section_name);

CREATE FUNCTION pg_temp.person(school bigint, name text) RETURNS bigint LANGUAGE sql STABLE AS
$$ SELECT uid FROM demo_people WHERE org = school AND username = name $$;
CREATE FUNCTION pg_temp.called(id bigint) RETURNS text LANGUAGE sql STABLE AS
$$ SELECT full_name FROM demo_people WHERE uid = id $$;
