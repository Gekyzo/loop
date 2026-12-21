#!/bin/bash
set -eu
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
tools=$sdk/build-tools/36.0.0
jar=$sdk/platforms/android-36/android.jar
mkdir -p build/classes build/dex
"$tools/aapt2" compile --dir res -o build/res.zip
"$tools/aapt2" link -I "$jar" --manifest AndroidManifest.xml --java build -o build/base.apk build/res.zip
javac --release 8 -cp "$jar" -d build/classes src/*.java build/io/github/gekyzo/loop/R.java
"$tools/d8" --min-api 26 --lib "$jar" --output build/dex build/classes/io/github/gekyzo/loop/*.class
(cd build/dex && jar uf ../base.apk classes.dex)
"$tools/zipalign" -f 4 build/base.apk build/aligned.apk
umask 077
mkdir -p .signing
if [ ! -f .signing/loop.p12 ]; then
 openssl rand -hex 32 > .signing/pass
 keytool -genkeypair -keystore .signing/loop.p12 -storepass:file .signing/pass -alias loop -keyalg RSA -keysize 3072 -validity 12000 -dname CN=Loop
fi
"$tools/apksigner" sign --ks .signing/loop.p12 --ks-pass file:.signing/pass --out Loop.apk build/aligned.apk
chmod 644 Loop.apk
"$tools/apksigner" verify --verbose Loop.apk
"$tools/aapt" dump badging Loop.apk | head -10
