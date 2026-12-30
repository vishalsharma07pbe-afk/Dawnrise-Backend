# Dawnrise Backend

Dawnrise Backend is the service layer for a multi-tenant school-management platform. It is being built as a set of Spring Boot services with a security-first identity foundation: organization-scoped users, role and permission governance, token-based authentication, approval workflows for sensitive access, and an append-only security audit trail.

## What This Repository Contains

```text
Dawnrise-Backend/
  services/
    identity-service/   Authentication, users, permissions, role governance, audit trail
    school-service/     School-domain service scaffold
  docs/
    authorization.md    Authorization contract for future services
```

The most complete service today is `identity-service`. It owns identity-scoped security decisions and issues JWT access tokens containing:

- `organizationId` for tenant isolation;
- `roles` for coarse application identity;
- `permissions` for exact API authorization.

## Identity Service Highlights

The identity service currently supports:

- username/password login with lockout escalation;
- short-lived JWT access tokens;
- refresh-token rotation and session revocation;
- account activation and password reset token flows;
- organization-scoped user administration;
- role-to-permission mapping seeded by Flyway;
- routine role assignment/removal with explicit permissions;
- sensitive role-assignment approval workflow;
- sensitive role-removal approval workflow;
- protected governance-role safeguards;
- append-only security audit events.

## Security Model

Dawnrise separates three security questions:

- **Who are you?** JWT subject and user record.
- **What can you do?** `PermissionCode` authorities.
- **Where can you do it?** organization and resource-scope checks.

Every organization-scoped controller preserves tenant authorization through `TenantSecurity`. Permissions are exact action names such as `USER_CREATE`, `ROLE_REMOVE_ROUTINE`, `ROLE_REMOVAL_APPROVE`, and `SECURITY_AUDIT_VIEW`.

See [docs/authorization.md](docs/authorization.md) for the broader authorization contract.

## Sensitive Role Governance

Routine roles can be changed directly when the caller has the correct routine role permission.

Sensitive roles are different. They cannot be casually added or removed through ordinary role replacement:

- sensitive additions create role-assignment approval requests;
- sensitive removals create role-removal approval requests;
- approval eligibility is decided by policy, not permission alone;
- final sensitive role removal revokes the target user’s refresh-token sessions;
- short-lived access tokens may retain old claims until expiry.

The workflow protects critical accounts such as the last active `ADMIN` and `GOVERNING_AUTHORITY` in an organization.

## Security Audit Trail

The audit trail is append-only from application services. It records security-sensitive outcomes without storing secrets.

Audited actions include:

- login success and failure;
- password changes;
- user creation;
- user status changes;
- routine role assignment and removal;
- sensitive assignment request, cancellation, decision, and final assignment;
- sensitive removal request, cancellation, decision, and final removal.

Audit read access is tenant-isolated and protected by `SECURITY_AUDIT_VIEW`.

## Key Identity Endpoints

```text
POST /api/v1/auth/login
POST /api/v1/auth/refresh
POST /api/v1/auth/logout
POST /api/v1/auth/password/change

GET  /api/v1/organizations/{organizationId}/users
POST /api/v1/organizations/{organizationId}/users
PUT  /api/v1/organizations/{organizationId}/users/{userId}/roles
PUT  /api/v1/organizations/{organizationId}/users/{userId}/status

POST /api/v1/organizations/{organizationId}/role-requests
GET  /api/v1/organizations/{organizationId}/role-requests/actionable
POST /api/v1/organizations/{organizationId}/role-requests/{requestId}/decisions
POST /api/v1/organizations/{organizationId}/role-requests/{requestId}/cancel

POST /api/v1/organizations/{organizationId}/role-removal-requests
GET  /api/v1/organizations/{organizationId}/role-removal-requests/actionable
POST /api/v1/organizations/{organizationId}/role-removal-requests/{requestId}/decisions
POST /api/v1/organizations/{organizationId}/role-removal-requests/{requestId}/cancel

GET  /api/v1/organizations/{organizationId}/security-audit-events
```

## Local Development

### Start everything with one command

Keep `dawnrise-backend`, `dawnrise-web` and `dawnrise-frontend` in the same folder.
Run this once per computer, from the backend folder:

```bash
./scripts/dawnrise install
```

After that, from any folder:

```bash
dawnrise start     # database, the three services, the website and the school app
dawnrise stop      # stop them again; your data is kept
dawnrise status    # what is running
dawnrise logs school-app
dawnrise demo      # load the demo schools, so there is something to sign in to
```

The school app opens at http://localhost:5174 and the website at http://localhost:5173.
The first start takes a few minutes: it creates `.env.shared.local`, the sign-in keys and
the databases if they are missing, builds the services and installs the web packages. It
never replaces settings, keys or databases that already exist, and leaves alone any
service you started yourself.

It needs Java 21, Node.js 24 (or 22.13 and later) and PostgreSQL. If one is missing it
prints the Homebrew command that installs it. With `mailpit` installed, activation and
password emails are caught at http://localhost:8025 instead of being lost.

If the apps are kept elsewhere, set `DAWNRISE_WEBSITE_DIR` and `DAWNRISE_SCHOOL_APP_DIR`
(the folder with `package.json`). To add a new service to the command, follow the note at
the top of `scripts/dawnrise`.

### Run one service at a time

Requirements:

- Java 21;
- PostgreSQL for service startup and Flyway validation;
- Maven wrapper included per service.

Run identity-service tests:

```bash
cd services/identity-service
./mvnw clean test
```

Start identity-service locally:

```bash
/Users/vishalsharma/Developer/Dawnrise-Backend/scripts/run-service.sh identity-service
```

The default service port is `8081`.

### Consistent local service startup

Use the repository launcher for identity, school, and academic services. It can
be invoked from any working directory and exports the root `.env.shared.local`
before Maven starts:

```bash
/Users/vishalsharma/Developer/Dawnrise-Backend/scripts/run-service.sh identity-service
/Users/vishalsharma/Developer/Dawnrise-Backend/scripts/run-service.sh school-service
/Users/vishalsharma/Developer/Dawnrise-Backend/scripts/run-service.sh academic-service
```

Create the ignored local file once from the committed placeholder template:

```bash
cd /Users/vishalsharma/Developer/Dawnrise-Backend
cp .env.shared.local.example .env.shared.local
```

The launcher loads only the root shared file, making its internal API
credentials authoritative across services. It validates required variables,
reports only their names when values are missing, and refuses to launch when
the service port is already occupied. It reports the listener PID but never
kills it. Check configuration and port availability without starting a service
or invoking Maven:

```bash
./scripts/run-service.sh identity-service --check
./scripts/run-service.sh school-service --check
./scripts/run-service.sh academic-service --check
```

`.env.shared.local` uses shell assignment syntax because the launcher sources
and exports it; Spring does not import this file directly. Keep values quoted
when they contain shell-special characters.

For IntelliJ, create a **Shell Script** run configuration with:

- Script path: `$ProjectFileDir$/scripts/run-local-service`
- Script options: `school-service` (or `identity-service` / `academic-service`)
- Working directory: `$ProjectFileDir$`

If a Spring Boot run configuration must be used instead, copy the variables
from `.env.shared.local` into that configuration's **Environment variables**
field. IntelliJ does not automatically inherit variables loaded in an unrelated
terminal. Do not add `.env.shared.local` as a Spring property source; its
contents are environment assignments, not Spring property keys. The shell
launcher is preferred because it validates the variables and supplies the same
shared credentials to every service.

### Demo schools

`./demo/demo-schools.sh load` fills the local databases with two invented schools that
have data in every module and a sign-in for every role. See [demo/README.md](demo/README.md).

## Automated checks and hosting

Every pull request tests the three services, including the PostgreSQL tests, and starts
the container stack. [deploy/README.md](deploy/README.md) describes hosting.

## Database Migrations

Identity-service uses Flyway. Applied migrations must not be edited after release. New schema work should use the next versioned migration.

Current identity-service migration line includes:

- `V18__create_role_removal_approval_tables.sql`
- `V19__create_security_audit_events.sql`

## Verification Status

Latest local verification:

```text
./mvnw clean test
Tests run: 212, Failures: 0, Errors: 0, Skipped: 0
```

Startup verification also confirmed Flyway validation, V19 migration application, Hibernate schema validation, and clean service shutdown.

## Project Direction

Dawnrise is moving toward a modular school platform where the identity service acts as the authorization authority and domain services enforce their own resource scopes. The current backend emphasizes correctness in tenant isolation, permission checks, approval workflows, token lifecycle, and auditability before broad feature expansion.
