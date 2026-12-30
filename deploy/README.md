# Hosting Dawnrise

This folder runs the whole platform with Docker Compose on one server, and the
same images work on any host that runs containers. No provider is chosen and
nothing here deploys by itself.

```text
HTTPS proxy ─┬─ website     (dawnrise-web)      ─┬─ identity-service ─┐
             └─ school-app  (dawnrise-frontend) ─┼─ school-service   ─┼─ PostgreSQL
                                                 └─ academic-service ─┘
```

Only the two web apps are published, on `127.0.0.1:8088` and `127.0.0.1:8089`.
They forward `/api`, `/school-api/api` and `/academic-api/api`; the services'
`/internal` endpoints are not reachable from outside.

## First start

Check out the three repositories next to each other, then in this folder:

```bash
cp .env.example .env          # fill in every value
mkdir -p secrets
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out secrets/jwt-private.pem
openssl pkey -in secrets/jwt-private.pem -pubout -out secrets/jwt-public.pem
sudo chown 10001 secrets/jwt-private.pem && sudo chmod 400 secrets/jwt-private.pem
docker compose --profile web up -d --build --wait
```

The containers run as user `10001`, which must be able to read the private key.
Set `PLATFORM_BOOTSTRAP_ENABLED=true` with the bootstrap details for the first
start to receive the super admin's activation email, then set it back to `false`.

## Hands-free voice mode

Vini works without any set-up: the app itself knows each role's tasks and the names
on the screen. For freely spoken sentences, add the platform's own language model:

```bash
# in .env: VOICE_MODEL_URL=http://voice-model:11434
docker compose --profile web --profile voice up -d
docker compose exec voice-model ollama pull qwen2.5:7b
```

- The model needs about 6 GB of memory for itself. On a graphics card an answer takes
  about a second; on a processor alone several seconds, which can pass the 8-second
  limit (`VOICE_MODEL_TIMEOUT`). Vini then says it did not understand.
- school-service sends it the sentence and the names on the person's screen, which can
  include pupils' names. An address outside your own network is refused at start-up,
  and sentences are never logged or stored.
- The same model answers general knowledge questions, worded for children. It gets the
  question alone and has no internet, so Vini adds a note to answers that can change,
  such as a population, and gives no news, weather or scores. Switch this off
  with `VOICE_GENERAL_QUESTIONS=false`.
- Who holds an office now comes from a short list in school-service's
  `application.yaml`, checked on 30 December 2026. For any other office Vini says it is
  not sure. After an election, set the new list with `VOICE_OFFICE_HOLDERS`.
- Dawnrise never receives sound. The browser turns speech into words: on the device in
  current desktop Chrome and Edge, at Apple or Google in Safari and on phones. For
  those, `VOICE_ONLINE_SPEECH` allows listening never (`OFF`), after a tap (`TAP`) or
  always (`ALWAYS`). Ask your schools before choosing `ALWAYS`.

## Before real schools use it

- Put an HTTPS proxy or load balancer in front of both web apps and set
  `TRUSTED_PROXY_CIDR`. Sign-in cookies are HTTPS-only, so sign-in does not work
  over plain HTTP on a public address.
- Use a managed PostgreSQL, or schedule and test backups of the
  `postgres-data` volume. For a managed database set the `*_DB_URL` and
  `*_DB_USERNAME` values.
- Keep `.env` and `secrets/` in the host's secret store. Losing the private key
  signs everyone out; leaking it lets someone else sign in as anyone.
- Migrations run when a service starts, so take a backup before each release.
