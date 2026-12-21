# Dedicated PostgreSQL authentication for Loop

## Start here in a fresh Codex session

Work in `/home/ciro/code/personal/android-tasks-dump` (GitHub `Gekyzo/loop`). Read
`AGENTS.md`, this entire plan, `deploy/RUNBOOK.md` and the current source before editing.
The user wants a dedicated PostgreSQL database named `auth` on their existing
Hetzner host and a usable username/password sign-in for Loop on the web and Android.
Deliver the implementation, tests, production provisioning and release when the user
asks to execute this plan. This document itself made no auth changes.

The immediate product goal is one private library accessible from the owner's
devices without retrieving a shared SSH-accessible key for every device. SSH
continues to administer the server. Never ask for a human password in chat.

**Scope** — Loop is the first consumer. Prepare for more applications with
separate grants and scoped sessions. Keep Bodega, Foodie, Archivo, Umami,
PocketBase and their credentials, schemas and login flows unchanged. SSO,
Google OAuth, password emails, public registration, independent libraries for
multiple users and migration of other apps are separate projects. A second
approved user must never implicitly gain access to this library.

## Verified baseline and caveats

Observed 2026-12-21. Recheck before making changes.

- Repository main was `b7d6f00`. Production image and worker were
  `08f3df2ec479877e73c244285d829c4ea419d7b3`, from [Actions run 50775887556](https://github.com/Gekyzo/loop/actions/runs/50775887556).
  The later commit contains live routing fixes and snapshot tooling. Preserve them.
  The unrelated untracked `whatsa/` contains private files. Never stage it or
  include it in any build. Stage an explicit allowlist. Preserve `.signing/`.
- [GitHub Pages](https://gekyzo.github.io/loop/) redirects to
  [Loop](https://loop.polarisworks.duckdns.org/). Caddy fetches allowlisted
  static assets from `/loop/site/` on Pages. Other paths go to `loop-api:8086`.
  Keep one public origin for the PWA and its API. Never forward cookies,
  authorization headers, login bodies or share queries to Pages.
- On the host, `~/loop` is the release directory for user `deploy`.
  `current`, `history`, `origin`, `compose.prod.yml`, `secrets/` and
  `snapshots/` are present. The Loop site block is appended to
  `/srv/pwa-server/Caddyfile` mounted as a file into `pwa-server-caddy-1`.
  The original pre-Loop backup is stale. Take a new backup before any reload.
  No Caddy change should be needed for same-origin API endpoints.
- Shared PostgreSQL 17 runs as `pwa-server-db-1`, reachable by Docker alias
  `db` on network `db`. At last check there were 13 client connections,
  40 total slots, 28 GiB free disk and no `auth` database or roles beginning
  with `auth`. Aggregate role limits already exceed capacity. Loop has
  `loop_owner` limit 1 and `loop_app` limit 2. Two Gunicorn workers each hold
  at most one connection. An extra runtime connection has failed in production.
  Use an admin connection for preflight checks. Keep migrations serial.
- The previous inventory found zero server items. Devices can have unsynced
  content. Treat all existing libraries as valuable. Do not truncate tables,
  clear browser data, reinstall Android destructively or seed production test items.
- The existing cron runs `~/loop/snapshot.sh` daily at 03:15 server time.
  It saves Loop data and images on the same host for seven days. It does not
  cover auth. Off-host restic was not configured. The protected Actions
  deployment runner was also not configured. The first release used verified
  GitHub artifacts and SSH. Do not assume the manual deploy workflow is usable.
- Bodega's existing Google identity and app grant contract is described in
  `../../polaris/bodega/contract/features/api/auth.feature` and its auth
  implementation under `api/src/main/kotlin/bodega/api/auth/`. Inspect
  `git -C ../pwa-server show origin/main:docs/architecture/core-concepts.md`,
  section C5. Reuse its separation of user identity, application access and
  app-specific sessions. Bodega currently owns its own identity data. This
  first phase creates a separate Loop login. Do not silently link identities
  by email, share signing secrets or claim existing apps already use auth.

## 1. Preflight and recovery point

1. Inspect `git status -sb`, `git log -3 --oneline`, `git ls-remote origin`,
   `gh auth status`, Pages settings, recent Actions and current server release.
   Use actual configured accounts and SSH host-key verification. The bare alias
   previously defaulted to the wrong user. This explicit invocation worked.

   ```bash
   ssh -o BatchMode=yes -o StrictHostKeyChecking=yes -o IdentitiesOnly=yes \
     -i ~/.ssh/pwa_server_ed25519 deploy@pwa-server-1
   ```

2. Check Tailscale, server identity, running containers, Docker networks,
   system memory, disk, PostgreSQL connection counts, role limits, database
   ownership, existing auth objects and backups. Query only metadata and
   library counts. Record status and response codes for Loop, Bodega, Foodie
   (spinach), Attire and PocketBase `/api/health`. Never dump environment
   variables, keys, password hashes, request bodies or item text to the transcript.
3. Record current image, Pages branch commit, public worker version, actual
   live Compose and Caddy files, cron and grants. Run the existing snapshot
   before cutover, verify SHA256SUMS and check the archive can be restored in
   isolation. Protect a rollback copy of the old configuration and shared key.
4. If an auth database or roles now exist, inspect their owner and schema.
   Do not overwrite credentials or repurpose an unrelated service. Stop the
   conflicting operation and surface the precise conflict. Continue independent
   implementation and tests. No shared PostgreSQL restart or global changes.

## 2. Architecture and data boundaries

```text
PWA and Android
      | HTTPS on loop.polarisworks.duckdns.org
    Caddy ---- static allowlist ---- GitHub Pages
      |
    Loop API ---- loop_app -------------------> loop.items and image volume
      |
      +---- private authenticated request ----> Auth API ---- auth_app ----> auth
```

- Implement the auth API as a separate process and Compose service with
  its own migrations, dependency manifest, tests and database credentials.
  A directory such as `auth/` in this repository is sufficient initially.
  Use a small Python WSGI service with pinned dependencies, matching the
  existing operational stack. Package it independently or use a reviewed
  multi-target Dockerfile. Keep the existing Docker context allowlist strict.
- Loop handles same-origin client endpoints and calls the internal service.
  Use a dedicated internal Docker network, plus the private database network
  for auth. No public host port, edge membership or public auth subdomain is
  needed. Authenticate internal requests with a distinct high-entropy client
  secret mounted only in the two services. Map that credential to app code
  `loop` on the auth side. Ignore client-supplied app names and identity
  headers. Check the service credential on every internal operation, including
  session verification. Use bounded timeouts, disabled redirects and no
  inherited HTTP proxies. No auth database password in Loop, and no Loop
  database password or image mount in auth.
- Resolve a session through auth before every protected sync or image request,
  including HEAD. Require active user, valid unexpired session, matching app,
  active grant and the configured Loop owner UUID. Pin that UUID in trusted
  server config before deployment. An unknown, revoked or cross-app identity
  must never reach storage. On auth outage return 503 without mutating data.
  Do not cache positive checks across requests initially.
- Keep Loop's JSON contract, tombstones, advisory locks, scheduling, image
  recovery, 32 MiB limit and local data intact. Keep the public health paths
  blocked by Caddy and include private auth dependency health in readiness.

## 3. PostgreSQL provisioning and versioned migrations

Develop against disposable PostgreSQL first. Apply the same migrations to
production only after the release candidate passes the tests below.

1. Review the current upstream `pwa-server/scripts/db/create-app.sh` using
   `git -C ../pwa-server show origin/main:scripts/db/create-app.sh`. The
   host's older helper hardcoded limits of 5 and 20. The verified upstream
   revision `5c37559` supported explicit limits. Recheck the script before
   using it. Avoid changing the shared checkout or relying on stale /tmp files.
2. Provision `auth`, `auth_owner` (one-shot migrations, limit 1) and
   `auth_app` (runtime, start with limit 2) with the reviewed helper and
   `OWNER_CONN_LIMIT=1 APP_CONN_LIMIT=2`. Supply `AUTH_OWNER_PASSWORD` and
   `AUTH_APP_PASSWORD` from separately generated protected files. Use umask
   077, 0700 directories and read-only mounts readable by the intended
   non-root UID. Never put credentials into Git, command-line literals,
   artifacts or browser bundles. Reuse existing files on a retry. The helper
   preserves existing passwords. Production Docker access is available to
   deploy but passwordless sudo was unavailable.
3. Revoke PUBLIC database access and schema creation. Restrict default grants
   as well as current grants. The helper's default DML grants are broader
   than needed. Runtime should only read necessary identity/grant fields,
   update credentials via the approved password flow and maintain sessions
   and throttling. Deny runtime DDL, modifying grants, creating users or
   writing migration history. Test both directions of database isolation
   with has_database_privilege and actual runtime connections. Preserve other
   applications' grants.
4. Add transactional, repeatable, ordered migrations under
   `auth/database/migrations/` with a migration history table and lock.
   Suggested minimum tables follow. Use foreign keys, constraints and
   indexes for all lookup and cleanup paths.

   | Table | Required fields and rules |
   |---|---|
   | users | Stable UUID primary key, normalized unique username, Argon2id hash, active flag, creation and password-change timestamps |
   | applications | Immutable application code primary key, enabled flag |
   | app_access | Unique user/application pair, explicit approved or revoked status, grant timestamp |
   | sessions | UUID, unique SHA-256 digest of a random opaque token, user and app references, created, expiry and revocation timestamps |
   | login_limits | Bounded shared counters or equivalent persisted rate limiter across workers |
   | migrations | Version and applied timestamp writable only by the owner |

   Seed only the application definition in a migration. Limit Loop to one
   approved principal with a partial unique index plus the API owner check.
   Keep general app access extensible. Never create an account from the first
   anonymous request. No migration of personal data from other databases.

## 4. Owner setup and credential lifecycle

- Suggested username `ciro`, configurable without changing source. Create the
  owner and grant through an explicit admin-only CLI inside the one-shot job.
  Generate a strong random initial password on the operator's machine under
  `~/.config/loop/` with mode 0600, outside the repo. Use exclusive creation
  and never overwrite on retry. Pipe it to the CLI over verified SSH on stdin
  with `docker compose run -T --rm`. Avoid shell tracing, command arguments,
  logs and chat. Report only the local file location and username. Support a
  password manager and a password change through the authenticated UI so the
  owner can replace the temporary password and remove the file. Do not ask
  the user to paste a password here. If user preferences specify another
  secure handoff, follow them.
- Make provisioning idempotent. Return only non-secret identifiers. A rerun
  must not change an existing password, create another owner or grant another
  user. Provide separate explicit admin reset and revoke-all commands. Generate
  a stable UUID once. Reset and password change revoke existing sessions
  atomically. Keep a documented SSH-based recovery procedure.
- Hash passwords using a maintained Argon2id library with generated salts.
  Benchmark settings inside memory limits, at least OWASP's current minimum.
  Use a dummy hash check for unknown accounts. Suggested policy is 15–128
  characters, permit long passphrases, paste and spaces, no silent trimming
  or truncation. Normalize usernames consistently. Reject malformed or large
  bodies before hashing. Never log passwords, tokens, cookies or secret files.
- Generate at least 32 random bytes for each session with the system CSPRNG.
  Store only the token digest in PostgreSQL. Start with a 30-day absolute
  expiry, independent sessions for each device, explicit logout, revocation
  and periodic expiry cleanup. Issue a new token after authentication.
  Serialize password changes and session issuance so a concurrent stale login
  cannot survive a password reset. Recheck grants on every validation.

## 5. Client-facing authentication contract

Implement in `server.py` and a dedicated auth client module. Validate method,
content type, length (e.g. 8 KiB maximum), field types and bounds. Return
no-store JSON, generic errors and no redirects. Require HTTPS in production.

| Endpoint | Behavior |
|---|---|
| POST /auth/login | Username and password. Browser receives a secure cookie and safe user metadata. Native client receives an opaque bearer token, expiration and safe user metadata. |
| GET /auth/session | Return the active username and expiry or 401. Never return the stored token. |
| POST /auth/logout | Revoke only the current session, clear the matching cookie and handle repeat calls safely. |
| POST /auth/password | Require current password and new password. Revoke all sessions on success, expire the browser cookie and require sign-in again. |
| POST /sync and GET, HEAD, PUT /images/{name} | Keep existing successful responses and enforce authorization before touching storage. |

- For browsers use a host-only `__Host-loop_session` cookie with Secure,
  HttpOnly, SameSite=Strict, Path=/ and bounded Max-Age. Never put credentials
  or bearer tokens in browser localStorage, IndexedDB, query strings or caches.
  Enforce exact trusted Origin and a non-simple custom header on browser
  state changes, including login and authenticated sync requests. Do not enable
  wildcard CORS. Account for sibling subdomains being same-site. Serve private
  images through authenticated fetch as today. Explicitly test cookie behavior
  on the local Chrome test origin and production HTTPS.
- Distinguish native requests explicitly, for example JSON plus a custom
  native header, no browser Origin, no cookie, and bearer authorization after
  login. Never let a browser choose a token response using a body field.
  Reject ambiguous mixed credentials. Use 401 for invalid credentials,
  403 for denied access, 429 with Retry-After for throttling, and 503 for
  transient auth failures. Rate-limit before expensive password work across
  workers by trusted client address and normalized username. Use a configured
  trusted proxy boundary. Prevent spoofed forwarded headers and unbounded
  limiter growth. Avoid permanently locking out the only owner.
- Remove the legacy static bearer check and key mount from the final runtime.
  No permanent bypass, automatic public registration or anonymous fallback.
  Old clients should receive 401 until updated and signed in again. Keep the
  old secret only in protected rollback storage during the rollback window.

## 6. Web and Android integration

**Web** — change `web/index.html`, `app.js`, `style.css` and worker assets as
needed. Replace the access key with username and password, password manager
autofill, submit progress, errors, signed-in identity, sign out and change
password. Make the decision to merge local items and screenshots explicit.
Keep private export/import available while disconnected. Remove legacy
`localStorage.loopKey` without touching IndexedDB, unsynced blobs or tombstones.
Use same-origin credentials, confirm the session on startup and distinguish
offline from expired access. Prevent overlapping sync and ignore old responses
after logout or account changes, including across tabs. For offline logout,
stop local sync immediately, persist a pending logout and revoke on reconnect
before any automatic sync. Do not silently resume with an old cookie.
Keep the service worker static-only. Stamp releases in both Docker and Pages.
Ensure a previously installed worker can update without losing local edits.

**Android** — adapt `src/Main.java` and `src/Sync.java`. Preserve the production
origin default, custom HTTPS servers, explicit merge confirmation, sync queue
and reminder rescheduling. Authenticate off the UI thread, never persist the
password and protect the bearer token with Android Keystore-backed storage.
Clear the old shared key and upload state safely. Bind sessions to the exact
origin, disallow redirects, and discard late results from disconnected devices.
Handle logout, expiry and network errors without deleting items or endlessly
retrying bad credentials. Maintain Java 8 and minSdk 26. Increment the current
version fields and build with the existing signing key. Never uninstall the
existing app to update it. Keep the Android client out of the web build.

## 7. Packaging, CI and verification gates

Update root `compose.yaml`, `deploy/compose.prod.yml`, Dockerfiles, ignore files,
`tests/stack.sh`, `tests/rehearse.sh`, `tests/test_sync.py`, `tests/browser.cjs`,
`.github/workflows/images.yml`, deploy workflow and `deploy/receiver.sh`.
Use disposable test credentials in CI. Replace the tests' current reads of
`/images/key` and TEST_KEY with real login. Package both tested services with
the same release SHA and checksum. Ensure deploy starts auth migrations,
auth readiness, Loop migrations and API readiness in order. Never run owner
credentials in a long-lived service. Verify neither image contains private
data. Keep API and auth connection pools within role limits, including
health checks and one-shot jobs. Ensure Compose profiles cannot unexpectedly
start migrations or reset passwords on restart.

Minimum test matrix before cutover

- Run repository Java assertions with `-ea`, `bash build.sh`, and the complete
  isolated Docker stack suite. Check the printed counts. Exercise a physical
  device if available with `adb devices`. Report a missing device explicitly.
- Real PostgreSQL with separate databases and roles. Apply migrations twice,
  simulate a failed migration, repeat owner setup, exercise least privilege,
  check hashed credentials and token digests, restart containers and verify
  persistence. Test legacy key rejection and that password reset, disabled
  account, revoked grant, wrong app, wrong owner, expired token and logout
  all deny access to metadata and every image method.
- Check browser versus native responses, cookie flags, origin enforcement,
  cross-site rejection, throttle behavior, parser limits and secret-free logs.
  Test two devices, independent logout, simultaneous login and password reset,
  offline sign-out, stale responses, invalid login and dependency outages.
  Verify unauthenticated or denied requests produce no metadata or image writes.
- Retain merge concurrency, stale edits, tie handling, tombstones, rollback,
  image retry, duplicate/conflict, oversized requests and importer tests.
  Confirm the new proxy auth check does not break HEAD, PUT or 32 MiB bodies.
- Chrome test a real prior installed shell with unsynced text and a screenshot,
  upgrade, sign in, sync, reload, sign out, sign in again, export/import and
  offline editor. Wait for worker activation and control before disconnecting.
  Inspect storage and Cache Storage for credentials. Capture sanitized UI screenshots.
- Extend `deploy/snapshot.sh` and `backup.sh` to cover auth separately with
  restricted permissions, verify checksums and rehearse isolated restore of
  both databases and images. Protect password hashes like credentials.
  Invalidate sessions after restore. Do not copy production data to CI.
  Record whether encrypted off-host storage is configured. Do not select an
  external storage provider or send backups elsewhere without authorization.

## 8. Production rollout

1. Update README, runbook, release scripts and recovery instructions. Review
   `git diff --cached --check` and the explicit file list for secrets and unrelated
   data. Push reviewed changes to GitHub when authorized to release. Require
   successful image CI for the exact commit. Verify checksums locally and on
   the server. Do not substitute an untested server build.
2. Provision auth roles and secrets as in section 3. Migrate auth and create
   the single owner with the private handoff in section 4. Verify the app
   grant, UUID pin and private login/session/revocation flow while the old
   Loop API remains available. Do not modify Bodega or turn off PocketBase.
3. Stage new Compose files and scripts under a separate protected directory.
   Compare the live config before switching. Preserve project name `loop`
   and volume `loop_pictures`. Check the first deployment's scripts for
   assumptions about a single image. Use the existing release lock. When
   running scripts over SSH, use explicit stdin redirection for unattended
   Compose commands so they cannot consume the remaining SSH script.
4. Take a fresh matched rollback snapshot. Coordinate the API and Pages
   change to minimize sign-in downtime. The Pages CDN and installed worker
   can retain the old shell. Prefer a staged server that supports new login
   before publishing the web UI, with a short, explicit retirement point for
   the old key. If the library is still empty and no old clients require
   coexistence, prefer a direct cutover with an announced need to sign in
   again. No shared key should work after completion.
5. Publish the exact tested web commit with `bash deploy/pages.sh SHA`.
   Confirm the worker SHA on both Pages and the public origin. Validate the
   whole Caddy configuration before any required reload. Recheck existing
   sites immediately. Never replace the shared Caddyfile with just Loop's block.
6. Verify public HTTPS from a clean browser and check the public API without
   exposing credentials in output. Login with an ephemeral test session of
   the real owner, verify an empty-batch read without printing content, revoke
   it, and confirm replay fails. Use a clean browser context with no local
   personal data. Avoid mutating the production library. Check 401 for the
   old key, 404 for diagnostics, database roles and connection use, service
   health and the first auth-inclusive backup. Verify Android on a device
   when available. Preserve and report any untested steps.
7. Record deployed image and Pages SHAs, previous known-good versions, backup
   checks, auth location, owner recovery process and migration status. Give
   the user the PWA URL, signed APK location, login name, secure location of
   the initial credential and password-change instructions. Never include a
   password, cookie, access key, hash or recovery token in the response.

## 9. Rollback and completion

If migration fails, leave the prior API serving and inspect the failed job.
If authorization isolation fails, immediately fail closed for sync and images.
Keep offline clients and static assets usable. Preserve the failed state and
any accepted writes. Revert the Loop API, client shell, Compose and worker
as a matched set using recorded SHAs. Do not re-enable a compromised key.
If restoring old key access is unsafe, leave sync paused until repaired.
Never drop the auth database, shared cluster or image volume as rollback.
Restore into isolated databases first, reconcile new writes, revoke sessions
and verify before switching. Repeat the neighboring app health checks.

Done means the dedicated database exists, only the auth runtime can access
its application data in normal operation, Loop checks its approved owner on
every protected request, both clients support username/password login, local
data survives the transition, the shared key no longer works, tests and
release evidence are recorded and the user can sign in without SSH. Clearly
distinguish any remaining operational or device verification gaps.

## Security references

- [OWASP password storage](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)
- [OWASP authentication](https://cheatsheetseries.owasp.org/cheatsheets/Authentication_Cheat_Sheet.html)
- [OWASP session management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)
- [OWASP CSRF prevention](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html)
