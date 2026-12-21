# Repository Guidelines

## Project Structure

Loop is an Android app for saving shared items and scheduling reviews. Java sources live in `src/` under the package `io.github.gekyzo.loop`. `Main.java` implements the main activity, `Capture.java` handles entry from the share sheet, and `Reminder.java` receives broadcasts. Keep URL parsing, categorization, and scheduling rules in `Logic.java` so they can run on a desktop JVM.

Android resources live in `res/drawable/` and `res/values/`. Update `AndroidManifest.xml` when changing component declarations or permissions. Consult `docs/AFBS.md` for proposed behavior and `design/index.html` for the UI prototype.

## Build and Run

Run commands from the repository root. Install a JDK with `javac --release 8` support, OpenSSL, Android SDK Platform 36, and Build Tools 36.0.0. Set `ANDROID_HOME` if the SDK lives outside `$HOME/Android/Sdk`.

- `bash build.sh` compiles resources and Java, packages the app, then signs and verifies `Loop.apk`.
- `adb install -r Loop.apk` installs or updates Loop on a connected device or emulator. Launch Loop from the app drawer.

The first build creates a signing key and password in `.signing/`. Keep them private and preserve them for updates. Exclude generated files in `build/`, APKs, and `.idsig` files from commits.

## Coding Conventions

Use Java 8 syntax, four-space indentation, PascalCase class names, and lowerCamelCase methods and variables. Match surrounding formatting. Append new entries to `Logic.categories` because saved items reference categories by array index.

## Testing

Run the plain Java assertion suite with assertions enabled. Omitting `-ea` skips the checks even though the runner prints a success message.

```sh
mkdir -p build/tests
javac --release 8 -d build/tests src/Logic.java tests/LogicTest.java
java -ea -cp build/tests io.github.gekyzo.loop.LogicTest
```

Add regression cases to `tests/LogicTest.java` and keep its printed count accurate. For Android changes, exercise the affected capture or reminder flow on a device.

## Commits and Pull Requests

Use short imperative subjects such as `Preserve review dates when editing notes`. Describe the behavior change, link relevant issues or specification IDs, and report test results. Include screenshots for visible UI changes.
