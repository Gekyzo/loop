# Loop

Loop is an Android app for saving links, notes, and screenshots with a date to revisit them. Share a recipe today, for example, and schedule it for Saturday when you plan to cook.

## Save and review

1. Share text, a link, or a single image from another app and select **Loop**.
2. Check the suggested category, choose a review date, and save. Allow notifications to receive reminders.
3. Open **Today** to review due items. Snooze an item until tomorrow, in three days, or in a week. Mark it complete when you're finished.

Search the **Library** or filter by category to find saved items. Finished items appear in **Completed**.

Loop works locally by default. Android backup is disabled. Uninstalling removes local data, including any unsynced changes.

## Web app and optional shared database

[Install Loop](https://loop.polarisworks.duckdns.org/) · [GitHub Pages](https://gekyzo.github.io/loop/). The PWA works offline without an account. Sync requires the private library key.

[Mobile screenshot](docs/loop-web.png)

Run the local PostgreSQL stack with Docker Compose. Keep the generated password for later restarts. For Hetzner, follow the [deployment runbook](deploy/RUNBOOK.md).

```sh
umask 077
test -f .env || echo "LOOP_DB_PASSWORD=$(openssl rand -hex 32)" > .env
docker compose up --build -d --wait
```

Open [Loop on localhost](http://localhost:8086) and use the browser’s install option. Select **Connect** and enter the key printed by running `docker compose exec api cat /images/key` in another terminal. Keep the key private. Anyone with it can read, change or delete the entire library. Only connect trusted personal devices. The browser remembers the key and caches records and images in IndexedDB for offline use. Disconnecting stops future sync and leaves local copies intact. Clear site data to remove them after confirming sync.

For phone access, serve the same process at the root of a dedicated HTTPS origin reachable by both devices. For example, with a domain pointing to a host running Caddy and Loop, use this Caddyfile block, replacing the example hostname.

```caddyfile
loop.example.com {
    reverse_proxy 127.0.0.1:8086
}
```

Keep the server running. Avoid logging query strings because web share targets can include private text. Open the **HTTPS address** in the browser you plan to use and connect there. Each browser origin has separate local storage. Install the updated APK as described below, then select **Today → Sync with Loop web** in Android. Enter the HTTPS origin and the same key. **Sync now** merges existing items and screenshots on both devices. Use one server per library.

- Android syncs when the main activity resumes and after local changes. The PWA syncs on open, return, reconnect, edits and every minute while visible. After scheduling on the web, open Android to fetch the change before the review time. Daily notifications run on Android only.
- Review times follow local wall time. Keep device clocks accurate. The most recent edit of an item wins, with the server keeping the first edit on a tie. Deletion wins over edits. Deleted IDs remain to prevent stale copies returning.
- The PWA accepts shared text and links on supported platforms. Use the file picker for screenshots up to 32 MiB. Android also accepts directly shared images.
- Sync exchanges up to 32 MiB of metadata. Images transfer separately. Use Connect → Export private library before changing browser origins. Protect the file like the original library. See the runbook for paired backups and SQLite import.
- Run `bash tests/stack.sh` with Docker Compose, Node, npm and Chrome. Release builds stamp the service worker with the Git SHA.

## Build and install

Use a Bash shell with OpenSSL, a JDK that supports `javac --release 8`, and the Android SDK. Install SDK Platform 36, Build Tools 36.0.0, and Platform Tools. Set `ANDROID_HOME` if your SDK is outside `$HOME/Android/Sdk`.

Connect a device with USB debugging enabled or start an emulator running Android 8.0 (API 26) or later. From the repository root, run

```sh
bash build.sh
adb install -r Loop.apk
```

The build script compiles, signs, and verifies `Loop.apk`. On the first build it creates a local signing key in `.signing/`. Keep that directory private and backed up so you can install future updates over the same app.

## Run the logic tests

The category, URL, and scheduling checks run on a desktop JVM. Enable assertions with `-ea` so the checks execute.

```sh
mkdir -p build/tests
javac --release 8 -d build/tests src/Logic.java tests/LogicTest.java
java -ea -cp build/tests io.github.gekyzo.loop.LogicTest
```

See the [contributor guide](AGENTS.md) for the source layout and [functional specification](docs/AFBS.md) for proposed behavior.

See the [Hetzner deployment plan](docs/hetzner-deployment-plan.md) for the PostgreSQL migration and GitHub Actions rollout.
