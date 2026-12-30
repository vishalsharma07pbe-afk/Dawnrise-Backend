#!/bin/sh
# Runs once, when the PostgreSQL volume is empty. Each service gets its own
# database and its own login, and cannot open the other databases.
set -eu

create() {
    psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres \
        -v db="$1" -v owner="$2" -v password="$3" <<'SQL'
CREATE ROLE :"owner" LOGIN PASSWORD :'password';
CREATE DATABASE :"db" OWNER :"owner";
REVOKE CONNECT ON DATABASE :"db" FROM PUBLIC;
SQL
}

create identity_service_db identity_service_user "$IDENTITY_DB_PASSWORD"
create school_service_db school_service_user "$SCHOOL_SERVICE_DB_PASSWORD"
create academic_service_db academic_service_user "$ACADEMIC_SERVICE_DB_PASSWORD"
