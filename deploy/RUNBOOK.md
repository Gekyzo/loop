# Loop on Hetzner

## Deployment record

On 2026-12-21 the local pwa-server checkout was a87717d. Upstream main
5c37559 has the db service (PostgreSQL 17, max_connections 40), external db
and edge networks, scripts/db/create-app.sh and Caddy 2.11.7. Its Caddyfile
imports Bodega and Foodie. It has no Loop mount. SSH to the documented
deploy account rejected the available key. No live revision, service health,
DNS, backup destination, spare capacity or transfer account has been verified.
No Loop release has been deployed. The local ~/.loop/loop.sqlite contained zero
rows. Browser and Android libraries still need inventory.

Before cutover record the verified HTTPS origin, production and previous SHAs,
baseline and post-release health, off-host repository identifier, last restore
date and operator here. Never paste passwords or access keys.

## Preflight and provisioning

1. On the authenticated host compare /srv/pwa-server with the reviewed upstream
   files (use file hashes for rsync deployments). Check docker compose ps,
   docker network inspect db edge, Caddy mounts, df -h /srv, PostgreSQL version,
   pg_stat_activity, max_connections and role limits. Confirm backups and
   successful HTTPS checks for Bodega, Foodie, PocketBase and other apps.
   Verify the Loop hostname and DNS, including AAAA. Stop if the shared private
   service, routing, budget or backups are missing. Resolve those in pwa-server.
2. Install the reviewed deploy directory as /home/deploy/loop. Copy .env.example to
   .env and set DB_HOST to the verified network alias. Write the HTTPS URL
   without trailing slash to origin. Keep configuration and scripts managed
   by the host administrator. Allow the receiver to write release state.
3. With a budget of at least three spare connections, run once as an operator
   with Docker access. Keep the parent secrets directory mode 0700. Compose
   file secrets are bind mounts so UID 10001 must be able to read each file.

```bash
set -eu
cd /home/deploy/loop
umask 077
mkdir -m 700 secrets
for name in owner runtime key; do openssl rand -hex 32 > "secrets/$name"; done
LOOP_OWNER_PASSWORD=$(cat secrets/owner) LOOP_APP_PASSWORD=$(cat secrets/runtime) \
 OWNER_CONN_LIMIT=1 APP_CONN_LIMIT=2 bash /srv/pwa-server/scripts/db/create-app.sh loop
sudo chown 10001:10001 secrets/{owner,runtime,key}
```

The helper preserves existing passwords. For a retry reuse the existing files.
The migration narrows default grants and protects migration history. Confirm
loop_app has no CREATE on public, no UPDATE on migrations, no DELETE on items
and no CONNECT on other private app databases using has_database_privilege.
Stop on unexpected grants. Keep the owner password out of the API.
Rotate the shared key by replacing secrets/key with a new random file of the
same ownership and permissions and force-recreating loop-api. Reconnect every
device with the new key. For DB rotation pause Loop, change each role with
psql's interactive password command, replace its file and recreate the API.

## Route and release

Mount /home/deploy/loop/caddy read-only at /etc/caddy/loop in the shared Caddy service
and add `import /etc/caddy/loop/loop.caddy` to its Caddyfile. Keep access
logging off and redact request URIs and authorization from proxy error logs
and monitoring. Validate the complete candidate including its new mount with
`docker compose --profile prod run --rm --no-deps caddy caddy validate --config /etc/caddy/Caddyfile`
in pwa-server. Apply the mount with a coordinated Caddy-only recreation.
For subsequent edits validate then use `docker compose exec caddy caddy reload --config /etc/caddy/Caddyfile`.
Recheck all baseline sites immediately. Never expose the API or database port.

Use a dedicated ephemeral runner on the private network with gh, jq and SSH,
restricted to the reviewed deployment workflow. Configure GitHub's production
environment for main only with required reviewers. Protect main and release
tags. Set LOOP_HOST as an environment variable and LOOP_SSH_KEY and
LOOP_KNOWN_HOSTS as secrets. Verify the host key independently through the
provider console. Use a dedicated loop-deploy key with this authorized_keys prefix

```
restrict,command="/bin/bash /home/deploy/loop/receiver.sh"
```

The receiver needs Docker access, which is host privileged. Restrict its
account to this forced command and disable password access. Confirm the
transfer policy before enabling it. Rehearse on a staging host first.
Run the Loop image workflow on main or v* and supply its successful numeric
run ID to Deploy Loop from main. Only SHAs in main are eligible. The receiver
checks the checksum, loads the image, migrates, waits for readiness, checks
the public worker SHA and records current, previous and history. Only accept
backward-compatible transactional migrations. Keep both images available.
For manual commands in /home/deploy/loop use

```bash
export RELEASE=$(cat current)
compose() { docker compose -f compose.prod.yml "$@"; }
compose ps
```

## Cutover

Keep old clients and services available. Sync pending browser changes to the
old server first. For browser-only data serve the updated web assets on the
old origin, close older tabs, reopen and use Connect → Export private library.
The JSON includes private images and deletion markers. Store securely. Import
on the new origin before connecting. Check offline reload, old unsynced edits,
share target and screenshots. Keep the original browser storage intact.

Freeze old writes, stop SQLite and copy its entire directory including WAL
and images into protected staging. Give UID 10001 read access to that copy.
Rehearse on an isolated database. For actual cutover keep all clients
disconnected and stop the API before importing into an empty migrated database.

```bash
compose stop loop-api
compose run --rm --no-deps -v /srv/loop-import:/source:ro loop-api python import_loop.py /source --dry-run
compose run --rm --no-deps -v /srv/loop-import:/source:ro loop-api python import_loop.py /source
compose up -d --wait loop-api
```

The importer verifies IDs, timestamps, JSON and SHA-256 image digests, accepts
identical retries and stops near the 32 MiB metadata limit. Resolve differences
before continuing. For Android-only data preserve the installed app, update
with adb install -r Loop.apk and seed the empty service from that device.
Connect one device first, inspect counts and images, then connect the next.
Verify offline edits, deletion, Android capture, web snooze, complete and
reopen. Resume Android and verify reminders. Keep local copies through the
first verified production backup.

## Backups and rollback

Install restic on the host. Configure a separate encrypted off-host repository
and protected RESTIC_PASSWORD_FILE and RESTIC_REPOSITORY in the backup operator's
environment. Schedule `bash /home/deploy/loop/backup.sh` daily (e.g. 03:15 host time).
It pauses only Loop for a matched dump and archive, resumes before transfer,
then removes unreferenced images older than a day. Back up configuration,
credentials and recovery material separately. Monitor the job exit status,
snapshot age (alert after 26 hours), readiness, error rates, disk and connection
usage. Verify the API restarted even after an interrupted job.

Before cutover and after storage changes restore the Loop snapshot with
`restic restore latest --tag loop --target /protected/drill`. Load the recorded
image in an isolated stack, restore loop.dump with pg_restore --exit-on-error
--no-owner into a fresh database as its owner, and extract images.tar into a
new private volume owned by UID 10001. Reapply runtime grants, compare records
and SHA-256 hashes against the snapshot, and test sync without live devices.
Never restore the entire shared cluster.

A migration failure leaves the existing API in place. Failed readiness or
public SHA verification stops the replacement. On unexpected differences or
neighbor impact, stop Loop, preserve the failed state and inspect the cause.
For compatible schemas run the protected workflow again with the last good
run ID, verify the public SHA and sync. Revert only the Loop route for routing
issues. For incompatible schemas reconcile intervening writes in an isolated
restore before switching. On first release reconcile new writes before
resuming SQLite. Publish a new SHA for any installed worker correction.
