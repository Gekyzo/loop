# Loop owner authentication release · 21 December 2026

[Production](https://loop.polarisworks.duckdns.org/) uses Loop and loop-auth
images and a worker from `0d26bc68bda1d2176dda3268f726d5e5dfc22536`.
[Image CI](https://github.com/Gekyzo/loop/actions/runs/50781529323) passed.
The paired archive passed SHA256SUMS verification locally and on the server.
[Pages](https://github.com/Gekyzo/loop/actions/runs/50809829722) published
`190eaa1dbee18401c470e9b94f92a9f2e82d4124`. Both origins served the release
worker and matched index.html, app.js and style.css byte for byte.

## Recovery

The prior image and worker were `08f3df2ec479877e73c244285d829c4ea419d7b3`.
The previous Pages commit was `20598653d64f040e2ba00934e3ab8f18d8c90500`.
The protected host directory ~/loop/rollback-<release SHA> contains the
matched cutover snapshot (13:19 UTC), old configuration and retired key.
Keep that directory private. The old key is absent from both runtimes.
Follow [the runbook](../deploy/RUNBOOK.md) for SSH reset, revoke-all and
matched rollback. Stop sync on isolation failure, preserve writes and
reconcile in isolation before restoring. Leave unrelated services alone.

The shared PostgreSQL 17 cluster hosts the separate auth database at
migration 001.sql. The sole approved owner is ciro. The UUID is pinned in
the private release configuration. auth_owner has one slot and auth_app two.
Post-release checks found 15 client connections of 40, including two each
for loop_app and auth_app. Both cross-database CONNECT checks were false.
No shared cluster restart or Caddy change was required. The existing
loop_pictures volume remains mounted only in the Loop runtime.

The first nightly-script snapshot with both dumps and images was
20261221T132115Z. Checksums passed, both databases and the image archive
restored with networking disabled, and the restored sessions were revoked.
The isolated restore contained one owner and zero active sessions.
On-host retention is seven days. Encrypted off-host storage remains unset.

## Verification

- 19 JVM assertions and the signed APK build passed for 0.5 (5), minSdk 26.
  ADB listed no device. Android installation, capture and reminders remain unverified.
- The full disposable Docker suite passed, including five sync tests,
  cross-database connection denial after freeing runtime slots, failed
  migrations, auth outages, password reset races, revocation, throttling,
  image and importer checks, and restore. Login took 73 ms in the local run.
- Chrome upgraded the previous shell with an unsynced screenshot and text.
  Export/import, offline logout, relogin and stale cross-tab response tests passed.
- Clean production Chrome verified worker control, secure cookie login,
  empty sync, logout and denied replay. No production items were added.
  Both old-key probes failed with 401. Public live and ready returned 404.
  Loop, Bodega, Spinach, Attire and PocketBase health checks returned 200
  before and after cutover. No active test sessions remained.
