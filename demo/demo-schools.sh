#!/bin/sh
# Loads or removes two invented schools in the local development databases.
# See demo/README.md for the sign-ins.
set -eu

here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
root=$(dirname -- "$here")
settings="$root/.env.shared.local"
# Password for every demo account: Demo-School-1234
password_hash='$2a$10$5doXitJXq5D2auB/qKx6heWBgDrmwnQpzHxpC72a.XnncoiNHjYMq'

stop() { printf '%s\n' "$1" >&2; exit 1; }

action=${1:-}
case "$action" in
    load|remove) ;;
    *) stop 'Usage: demo/demo-schools.sh load   (load or refresh the two demo schools)
       demo/demo-schools.sh remove (take them out again)' ;;
esac

command -v psql >/dev/null 2>&1 || stop 'psql is missing. Install the PostgreSQL client first (macOS: brew install libpq, then follow its PATH note).'
[ -f "$settings" ] || stop "This only runs on a development computer: $settings was not found.
Create it as described under \"Local Development\" in README.md."

# Connection details may only come from the local settings file.
unset IDENTITY_DB_URL SCHOOL_SERVICE_DB_URL ACADEMIC_SERVICE_DB_URL PGHOST PGHOSTADDR PGPORT PGSERVICE PGSERVICEFILE PGOPTIONS PGDATABASE PGUSER SPRING_PROFILES_ACTIVE
set -a
# shellcheck disable=SC1090
. "$settings"
set +a
unset PGHOST PGHOSTADDR PGPORT PGSERVICE PGSERVICEFILE PGOPTIONS PGDATABASE PGUSER

case "${SPRING_PROFILES_ACTIVE:-}" in *prod*|*live*|*stag*) stop 'Refused: the settings file is for a live system.' ;; esac

# connection <url> <default database>: prints "port database", or refuses.
connection() {
    url=${1:-jdbc:postgresql://localhost:5432/$2}
    case "$url" in
        jdbc:postgresql://localhost[:/]*|jdbc:postgresql://127.0.0.1[:/]*) ;;
        *) stop "Refused: demo data can only go into a database on this computer, not $url" ;;
    esac
    rest=${url#jdbc:postgresql://}
    address=${rest%%/*}
    database=${rest#*/}
    port=5432
    case "$address" in *:*) port=${address#*:} ;; esac
    printf '%s %s\n' "$port" "${database%%\?*}"
}

identity=$(connection "${IDENTITY_DB_URL:-}" identity_service_db)
school=$(connection "${SCHOOL_SERVICE_DB_URL:-}" school_service_db)
academic=$(connection "${ACADEMIC_SERVICE_DB_URL:-}" academic_service_db)

# run <service> <psql arguments...>
run() {
    service=$1; shift
    case "$service" in
        identity) target=$identity; user=${IDENTITY_DB_USERNAME:-identity_service_user}; PGPASSWORD=${IDENTITY_DB_PASSWORD:-} ;;
        school) target=$school; user=${SCHOOL_SERVICE_DB_USERNAME:-school_service_user}; PGPASSWORD=${SCHOOL_SERVICE_DB_PASSWORD:-} ;;
        academic) target=$academic; user=${ACADEMIC_SERVICE_DB_USERNAME:-academic_service_user}; PGPASSWORD=${ACADEMIC_SERVICE_DB_PASSWORD:-} ;;
    esac
    export PGPASSWORD
    psql -X -q -w -v ON_ERROR_STOP=1 -h localhost -p "${target% *}" -U "$user" -d "${target#* }" "$@"
}

for service in identity school academic; do
    run "$service" -Atc 'SELECT 1' >/dev/null || stop "Could not open the local $service database. Start PostgreSQL and check $settings."
done
ready=$(run identity -Atc "SELECT to_regclass('organizations') IS NOT NULL")$(run school -Atc "SELECT to_regclass('visitors') IS NOT NULL")$(run academic -Atc "SELECT to_regclass('learning_posts') IS NOT NULL")
[ "$ready" = ttt ] || stop 'The tables are not there yet. Start all three services once, then run this again.'

# A database that real schools use has more in it than a development one.
others=$(run identity -Atc "SELECT (SELECT count(*) FROM organizations WHERE id NOT IN (9001,9002)) > 5 OR (SELECT count(*) FROM users WHERE organization_id NOT IN (9001,9002)) > 200")
[ "$others" = f ] || stop 'Refused: this database looks like it is in real use (more than 5 other schools or 200 other accounts).'
taken=$(run school -Atc "SELECT count(*) FROM schools WHERE (id IN (9001,9002)) <> (school_code IN ('DEMO1','DEMO2'))")
[ "$taken" = 0 ] || stop 'Refused: another school already uses the ids 9001 or 9002, or the codes DEMO1 or DEMO2.'

if [ "${DEMO_CONFIRM:-}" != "$action" ]; then
    printf 'This will %s the demo schools DEMO1 and DEMO2 on this computer.\nTheir accounts share a password that is public, so never do this on a live system.\nType %s to continue: ' "$action" "$action"
    read -r answer || answer=
    [ "$answer" = "$action" ] || stop 'Nothing was changed.'
fi

for service in academic school identity; do
    run "$service" -v demo_loader=1 -f "$here/sql/remove.sql"
done
if [ "$action" = remove ]; then
    echo 'The demo schools are gone. Everything else is untouched.'
    exit 0
fi
for service in school academic identity; do
    run "$service" -v demo_loader=1 -v password_hash="$password_hash" -f "$here/sql/$service.sql"
done
echo 'Two demo schools are ready.
School codes: DEMO1 (Demo Maple Valley School) and DEMO2 (Demo Riverside Academy)
Password for everyone: Demo-School-1234
User names: admin, principal, teacher1, student1, parent1 and more. The full list is in demo/README.md.'
