# Demo schools

Two invented schools for trying every screen of the school app. All names are
made up, the phone numbers cannot exist and the email addresses cannot receive mail.

## Load them

1. Set up `.env.shared.local` as described in the main [README](../README.md#consistent-local-service-startup)
   and start the three services once, so the tables exist.
2. In the backend folder run:

   ```bash
   ./demo/demo-schools.sh load
   ```

   Type `load` when it asks.
3. Open the school app and sign in with a school code, a user name and the password.

Run the same command again on another day to get fresh dates: today's attendance,
timetable, exams and homework follow the day you load. Reloading replaces the two demo
schools, including anything you changed in them. `./demo/demo-schools.sh remove`
takes them out. Your other schools are not touched.

## Sign in

Password for everyone: `Demo-School-1234`. Both schools have the same user names.

| School code | School |
| --- | --- |
| `DEMO1` | Demo Maple Valley School |
| `DEMO2` | Demo Riverside Academy |

| User name | Role | Good to know |
| --- | --- | --- |
| `admin` | School administrator | Everyday set-up and accounts |
| `principal` | Principal | Approvals are waiting: leave, purchases, payroll, timetable, a report card |
| `viceprincipal` | Vice principal | Academic head; first step for teachers' leave |
| `governing` | Governing authority | |
| `exams` | Examination controller | Mark sheets wait for review |
| `accounts` | Accountant | Paid, part-paid and overdue fees |
| `admissions` | Admissions officer | One application at every stage |
| `hr` | HR | Leave requests and payroll |
| `transport` | Transport manager | One bus is on its way |
| `hostel` | Hostel staff | Two students are out, one is late |
| `library` | Librarian | Books on loan and overdue |
| `inventory` | Inventory manager | Low stock and purchase requests |
| `sports`, `sciencelab`, `computerlab`, `music`, `maintenance`, `housekeeping` | Department staff | Requests and sessions |
| `teacher1` | Class teacher of Grade 6 A | Teaches only Grade 6 A |
| `teacher2` | Class teacher of Grade 6 B | Teaches only Grade 6 B |
| `teacher3` | Class teacher of Grade 7 A | Teaches only Grade 7 A; today's attendance is still to do |
| `teacher4`, `teacher6` | Subject teachers | Several classes, no class of their own |
| `teacher5` | Hindi and Social Studies | Marked absent today, so classes need cover |
| `student1` to `student8` | Grade 6 A | `student1` uses the bus, hostel and library |
| `student9` to `student16` | Grade 6 B | |
| `student17` to `student24` | Grade 7 A | Brothers and sisters of students 1 to 8 |
| `parent1` to `parent8` | Two children each | `parent1` has `student1` and `student17` |
| `parent9` to `parent16` | One child each | `parent9` has `student9` |

On a Sunday there are no lessons and no attendance, as in a real school.

## Checking that schools stay separate

Sign in as the same user in both schools, for example `principal` in `DEMO1` and in
`DEMO2`, in two different browsers. Neither may see anything of the other school.
Record ids are predictable: users of `DEMO1` start at 900101 and other records at
9001001; `DEMO2` uses 900201 and 9002001.

## Why this cannot reach a live system

- It is not a database migration and is not part of the service images, so starting
  or deploying a service never loads it.
- The script needs `.env.shared.local`, connects only to `localhost`, and asks you to
  confirm. The SQL files refuse to run on their own.
- It refuses a database that already has more than 5 other schools or 200 other accounts.

The password is public, so never load the demo schools where outsiders can sign in.
