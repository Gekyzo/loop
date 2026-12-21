# Deploy Loop from GitHub to Hetzner

**Status — initial release live on 2026-12-21.** See the [runbook](../deploy/RUNBOOK.md)
for the deployed SHA, verification and outstanding operational checks.
GitHub Pages hosts the web shell behind Caddy. The container also includes
a matching copy for local testing and recovery.

## Target architecture

Publish Loop from `Gekyzo/loop`. Use a single HTTPS origin,
`https://loop.polarisworks.duckdns.org`, for both the installable PWA and the sync API.
Keep Android and the PWA usable offline. Connecting a device remains opt-in.

```text
GitHub Actions → tested Docker image → protected deployment to Hetzner

Browser ──┐
          ├── HTTPS → Caddy → Loop container on edge
Android ──┘                     ├── web/ and Python API
                                ├── private db network → PostgreSQL → loop
                                └── persistent volume → screenshots
```

Reuse the PostgreSQL instance and Caddy installation. Give Loop its own database,
credentials, storage and release lifecycle. Only the API connects to PostgreSQL.
Keep the existing single-user model. Anyone with the Loop key can read and modify
the entire library. Multi-user accounts and web push are outside this release.

## 1. Verify the infrastructure

Bodega's `deploy/RUNBOOK.md`, `deploy/DB-MOVE.md` and `deploy/compose.prod.yml`
describe a shared `db` service and external Docker networks named `db` and `edge`.
The local `pwa-server` checkout at `a87717d` lacks those definitions and
`scripts/db/create-app.sh`. Its Caddyfile still references the legacy Bodega route.

- [ ] Compare the deployed and current upstream `pwa-server` revisions. Inspect
  running services, Caddy mounts, network membership, PostgreSQL version,
  free storage, connection budget and backup coverage. Record findings without secrets.
- [x] Confirm the DNS zone, available Loop hostname, deployment user and approved
  artifact transfer method. Record baseline health for Bodega and other hosted apps.
- [x] If shared PostgreSQL exists, use its actual service name and provisioning
  procedure. If absent, track shared database provisioning separately in
  `pwa-server`. Continue implementation against disposable PostgreSQL locally.
  Leave Bodega and the existing Archivo database untouched.

**Exit condition** — identify a working private database endpoint and routing
path before provisioning production Loop resources.

## 2. Implement the PostgreSQL API in Loop

- [x] Separate HTTP handling, validation, storage and image operations in
  [server.py](../server.py). Use a production Python HTTP server, pinned dependencies
  and a bounded PostgreSQL connection pool. Retain the SQLite reader for import.
  Supply local Compose configuration with disposable PostgreSQL for development.
- [x] Add versioned migrations under `database/migrations/`. Create
  `items(id text primary key, stamp bigint not null, body jsonb not null)`.
  Preserve the full Android JSON contract, including category indexes, millisecond
  timestamps, local review times, image filenames and deletion markers.
- [x] Preserve authenticated `POST /sync`, `PUT /images/{uuid}.img` and
  `GET /images/{uuid}.img`. Keep the current response shape, 32 MiB request
  limit and full-library exchange. Measure the serialized library before cutover.
  If it approaches the limit, implement pagination or incremental sync first.
- [x] Replace SQLite's write lock with a transaction-scoped PostgreSQL advisory
  lock for the single library. Validate and merge the complete batch atomically.
  Newer edits win, the stored record wins ties, and deletion always wins.
  Keep tombstones so a device returning from offline use cannot restore deleted items.
- [x] Store images in a persistent volume. Validate names, size and image format.
  Stream to a temporary file and publish atomically. Accept repeat uploads of
  identical bytes. Reject conflicting content under an existing name. Remove
  unreferenced images after commit with a grace period for in-flight uploads.
  Support retrying missing images after a restore even if a client cached an upload flag.
- [ ] Add liveness and readiness checks. Readiness verifies schema, database
  connectivity and volume access. Keep diagnostics private. Exclude credentials,
  shared text, query strings and item bodies from logs.

**Exit condition** — run [the sync regression cases](../tests/test_sync.py)
against real PostgreSQL, including simultaneous writers, failed batch rollback,
stale edits, deletion, missing files, duplicate uploads, unauthorized requests
and oversized bodies. Verify persistence across container recreation.

## 3. Package and provision the service

- [x] In Loop, add `Dockerfile`, `.dockerignore`, `deploy/compose.prod.yml`,
  `deploy/caddy/loop.caddy`, a configuration example and a runbook. Build a
  non-root image containing only the API, web assets and migrations. Exclude
  Android signing material, APKs, local databases, screenshots and secrets.
- [ ] In the verified server project, use its provisioning helper for `loop`
  if available. Create `loop_owner` for migrations and `loop_app` for runtime
  operations. Grant only required schema and table privileges, including defaults
  for future migrations. Verify the runtime role cannot alter schema or read
  Bodega data. Run migrations as a separate one-shot job.
- [ ] Mount the runtime database credential and a randomly generated Loop access
  key from protected server files. Pass the owner credential only to the migration
  job. Document key rotation and reconnecting clients. Keep secrets out of Git,
  images, browser bundles and the APK.
- [x] Attach the API to the verified private networks. Bind to the container
  interface with no published host port. Mount the image volume at a fixed path.
  Set restart policy, resource limits, timeouts and health checks.
- [x] Add a dedicated Caddy site for Loop, proxying the entire origin to the
  container. Preserve root paths for the manifest, share target and service worker.
  Configure HTTPS, upload limits and abuse protection. Validate before reloading
  Caddy. Check existing sites immediately afterwards.

## 4. Automate releases with GitHub Actions

- [x] Add a pull request workflow for Java assertions, PostgreSQL integration
  tests, browser tests and an image smoke test. Use ephemeral credentials.
- [x] On main or a release tag, build once and export the tested image as a
  commit-SHA artifact with a checksum, following Bodega's `images.yml` pattern.
  Pin actions by commit and keep build jobs independent of production secrets.
- [x] Add a manually triggered, protected production job with serialized releases.
  Verify the artifact and pinned SSH host key, transfer the image through a
  restricted deployment account, run compatible migrations, replace only Loop,
  then check readiness and the public origin. Record the deployed SHA and
  previous known-good SHA. Stop on failure and follow the rollback procedure.
- [ ] Rehearse deployment, failed migrations and rollback in an isolated stack
  before using the production job.

## 5. Prepare both clients and migrate existing data

- [x] Keep same-origin requests in [web/app.js](../web/app.js). Version the
  [service worker cache](../web/sw.js) with each release. Cache only static
  resources. Test updates with an older installed PWA and unsynced browser edits.
- [x] In [Main.java](../src/Main.java), prefill the verified HTTPS origin for
  new connections and preserve custom servers. Keep explicit confirmation before
  uploading data. In [Sync.java](../src/Sync.java), scope upload state to the
  server and ignore responses from disconnected sessions. Bump Android version
  fields and build with the existing signing key.
- [ ] Inventory each existing library. A new browser origin cannot read localhost
  IndexedDB. Sync pending browser changes to the old server before migration.
  If there is browser-only data, provide and test an export/import path including
  image bytes before switching origins. Preserve old browser storage until verified.
- [ ] If SQLite holds data, pause old writes and back up the database and image
  directory together. Build a repeatable import command with dry-run support.
  Validate records, copy images, import rows including tombstones, then compare
  IDs, timestamps, active/completed/deleted counts and image checksums. Rehearse
  against a copy. If only Android has data, seed the empty service from the
  updated app after backing up available data. Avoid uninstalling Android.
- [ ] Connect one device first, inspect the merged library, then connect the
  second. Keep local data until the first verified production backup.

## 6. Verify and operate

| Check | Expected result |
|---|---|
| Fresh browser install | HTTPS, manifest, icons, offline reload and share target work |
| Android → PWA | Share a link and screenshot on a device and see each item once in the browser |
| PWA → Android | Edit, snooze, complete and reopen items, then resume Android and verify reminder scheduling |
| Disconnected clients | Offline edits converge after reconnect and deleted records stay deleted |
| Access control | Missing or invalid keys fail for metadata and images. No public database port |
| Recovery | Restore a matched database dump and image snapshot to an isolated stack and verify counts and hashes |
| Other services | Bodega and other hosted apps retain baseline connectivity and health |

Android fetches changes on resume and after saves. Web edits affect notifications
after the next Android sync. Document this behavior in [the README](../readme.md).

Schedule daily encrypted off-host backups of the Loop database and image volume
using a consistent snapshot or brief write pause. Back up configuration and keys
separately. Monitor API errors, readiness, disk usage, connection usage and backup
age. Rehearse restoration before cutover and after storage changes.

## Rollback

1. On failed readiness, unexpected data differences or impact to other apps,
   pause Loop writes and preserve the failed state for diagnosis.
2. For a compatible schema, redeploy the previous image and verify sync. Revert
   only the Loop Caddy route if routing caused the failure. Keep the database
   and volume intact. Ship a new cache version if an installed PWA needs correction.
3. For an incompatible migration, restore the matched backup into an isolated
   database and volume. Reconcile writes accepted after the backup before
   switching clients. Never restore the whole shared PostgreSQL instance for Loop.
4. On first deployment, keep the old SQLite service and device copies available
   until parity is confirmed. Resume the old service only after accounting for
   any changes already accepted by PostgreSQL.

**Release complete** — both clients pass the device checks, a restore drill
succeeds, existing apps remain healthy and the runbook records the live origin,
release SHA, backup location and recovery procedure without credentials.
