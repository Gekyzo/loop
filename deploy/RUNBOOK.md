# Loop on Hetzner

## Original deployment record (historical)

On 2026-12-21 the first production release was deployed at
https://loop.polarisworks.duckdns.org/ using the tested image from
[GitHub Actions run 50775887556](https://github.com/Gekyzo/loop/actions/runs/50775887556),
commit 08f3df2ec479877e73c244285d829c4ea419d7b3. No previous release.
The operator verified the artifact checksum on both ends over SSH.
The protected runner and forced receiver are future automation steps.
The host had the older fixed-limit provisioning script. The operator ran
the helper from pwa-server 5c37559 with limits 1 owner and 2 runtime.
PostgreSQL 17 has 40 slots. Aggregate role limits exceed capacity.
Monitor actual usage. Existing shared app grants and limits were unchanged.

GitHub Pages hosts the shell under /loop/site/. The Pages entry redirects
to the dedicated origin. Caddy proxies only static paths to Pages and sends
the API directly to Loop. The validated site block is appended to the
deployed Caddyfile. Preserve it when refreshing pwa-server. The host copy
Caddyfile.before records the pre-Loop state. Avoid overwriting later changes.
The public smoke test verified an installed worker, offline editor,
authenticated empty sync, rejection of missing keys and private health paths.
Bodega, Foodie, Attire and PocketBase retained their baseline health.

The deploy user's cron runs snapshot.sh daily at 03:15 server time.
Seven days of private on-host snapshots are kept under ~/loop/snapshots.
Each contains a custom-format dump, image tar, release SHA and SHA256SUMS.
Images are immutable and cleanup waits until after archiving. The one-shot
maintenance job collects orphans using the owner slot. Verify snapshot.log
and snapshot age. Two initial snapshots passed checksum checks. Encrypted
off-host storage, a live snapshot restore drill and physical device checks
remain pending. The local SQLite source was empty.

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
for name in owner runtime; do test -e "secrets/$name" || openssl rand -hex 32 > "secrets/$name"; done
LOOP_OWNER_PASSWORD=$(cat secrets/owner) LOOP_APP_PASSWORD=$(cat secrets/runtime) \
 OWNER_CONN_LIMIT=1 APP_CONN_LIMIT=2 bash /srv/pwa-server/scripts/db/create-app.sh loop
sudo chown 10001:10001 secrets/{owner,runtime}
```

The helper preserves existing passwords. For a retry reuse the existing files.
The migration narrows default grants and protects migration history. Confirm
loop_app has no CREATE on public, no UPDATE on migrations, no DELETE on items
and no CONNECT on other private app databases using has_database_privilege.
Stop on unexpected grants. Keep the owner password out of the API.
## Private authentication and recovery

Use only paired CI images from the same commit. Check the archive on both
hosts. Before the first switch take a locked snapshot, check SHA256SUMS,
restore in isolation and preserve the original configuration, Pages SHA,
worker SHA, image and key in a 0700 rollback directory. Keep the key
unmounted after cutover. No public registration, identity linking or SSO.

Check the cluster for conflicting auth roles or databases first. With umask
077 create separate random 32-byte hex files secrets/auth_owner,
secrets/auth_runtime and secrets/client once. Use the reviewed pwa-server
create-app.sh auth with OWNER_CONN_LIMIT=1 APP_CONN_LIMIT=2 and
AUTH_OWNER_PASSWORD and AUTH_APP_PASSWORD from the respective files.
Use psql \getenv for secrets inside the helper to avoid password arguments.
Keep files 0400 for UID 10001 in a 0700 directory. Never rotate on retry.
Check both directions of database isolation. Keep Caddy as the only ingress.
Caddy supplies the HTTPS scheme and overwrites untrusted forwarded addresses.

Set RELEASE to the tested commit and use docker compose -p loop -f
compose.prod.yml in the release directory. For initial setup supply a fresh
placeholder LOOP_OWNER only to the admin job. Run auth-admin migrate,
then auth-admin create ciro with the password on stdin. Set LOOP_OWNER in
.env to the returned UUID before starting either runtime. Never derive it
from a login. Wait for loop-auth health, run migrate, then wait for loop-api.
Use run -T --rm --no-deps for all jobs. Keep the existing loop_pictures.
Verify public login and empty sync, logout and denied replay. Never log
headers, credentials, library content or proxy queries.

Generate an initial or recovery credential on the operator computer.
Use a fresh filename for each reset and preserve existing files.

```bash
umask 077
mkdir -p -m 700 ~/.config/loop
(set -C; openssl rand -hex 32 > ~/.config/loop/recovery)
ssh -o BatchMode=yes -o StrictHostKeyChecking=yes -o IdentitiesOnly=yes \
  -i ~/.ssh/pwa_server_ed25519 deploy@pwa-server-1 \
  'cd loop && export RELEASE=$(cat current) && docker compose -p loop -f compose.prod.yml run -T --rm --no-deps auth-admin reset ciro' \
  < ~/.config/loop/recovery
```

Reset invalidates every session. To revoke without changing the password,
use revoke-all ciro with stdin from /dev/null. Use the web account dialog to
change the temporary password, verify sign-in, then remove the temporary file.
Daily snapshot.sh runs auth-admin cleanup. Treat auth.dump as a credential.
Restore it only into a separate auth database with matching roles, revoke all
sessions before networking, verify grants, UUID and passwords and reconcile
writes before switching. Never drop live databases or volumes. If access
isolation fails stop loop-api immediately and leave static Pages available.
Revert both images, Compose, Pages and worker together only if safe.
Do not reactivate a compromised key. Recheck neighboring sites.

## Route and release

For a new host, mount /home/deploy/loop/caddy read-only at /etc/caddy/loop in the shared Caddy service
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
Run the Loop image workflow on main or v*. After tests pass, publish the shell
with `bash deploy/pages.sh SHA`, verify the SHA in the Pages site/sw.js and
allow the Pages cache to update. Supply the successful numeric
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
For compatible schemas republish the previous shell with pages.sh and run the protected workflow again with the last good
run ID, verify the public SHA and sync. Revert only the Loop route for routing
issues. For incompatible schemas reconcile intervening writes in an isolated
restore before switching. On first release reconcile new writes before
resuming SQLite. Publish a new SHA for any installed worker correction.
