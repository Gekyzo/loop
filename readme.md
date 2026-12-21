# Loop

Loop is an Android app for saving links, notes, and screenshots with a date to revisit them. Share a recipe today, for example, and schedule it for Saturday when you plan to cook.

## Save and review

1. Share text, a link, or a single image from another app and select **Loop**.
2. Check the suggested category, choose a review date, and save. Allow notifications to receive reminders.
3. Open **Today** to review due items. Snooze an item until tomorrow, in three days, or in a week. Mark it complete when you're finished.

Search the **Library** or filter by category to find saved items. Finished items appear in **Completed**.

Loop stores your data on the device. It has no account or cloud sync, and Android backup is disabled. Uninstalling the app removes its saved data.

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
