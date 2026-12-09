#!/bin/sh
# build.sh - builds and signs Thor Guard without Gradle. Run it in Git Bash:
#   sh build.sh
# The APK is written to out/ThorGuard-<version>.apk.
# Needs: JDK 17, Python 3 and, in the Android SDK, build-tools 34.0.0 and the android-33 platform.
#
# Signing: the key is signing/thorguard.jks and its password is read from signing/keystore.pass
# (a text file with the password alone). Neither file is in the repository. If the key does not
# exist, the first build creates one with a random password. Keep both files: Android only lets an
# app update if the signature is the same.
set -e
cd "$(dirname "$0")"
SDK="${ANDROID_SDK:-${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}}"
if command -v cygpath > /dev/null 2>&1; then
  SDK=$(cygpath -m "$SDK")
fi
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-33/android.jar"
EXE=""
[ -f "$BT/aapt2.exe" ] && EXE=.exe
PY=python
command -v python > /dev/null 2>&1 || PY=python3
VERSION_CODE=100
VERSION_NAME=1.0
KEYSTORE=signing/thorguard.jks
KEYPASS=signing/keystore.pass
APK="out/ThorGuard-$VERSION_NAME.apk"

rm -rf build
mkdir -p build/gen build/cls build/dex out signing

if [ ! -f "$KEYSTORE" ]; then
  echo "new signing key: $KEYSTORE"
  $PY -c "import secrets; print(secrets.token_urlsafe(24))" > "$KEYPASS"
  keytool -genkeypair -keystore "$KEYSTORE" -alias thorguard -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass:file "$KEYPASS" -keypass:file "$KEYPASS" -dname "CN=Thor Guard" > /dev/null 2>&1
fi
if [ ! -f "$KEYPASS" ]; then
  echo "missing $KEYPASS: write the keystore password in that file" >&2
  exit 1
fi

echo "1/6 resources"
"$BT/aapt2$EXE" compile --dir src/res -o build/res.zip
"$BT/aapt2$EXE" link -o build/base.apk -I "$JAR" --manifest src/AndroidManifest.xml -A src/assets \
  --java build/gen --min-sdk-version 30 --target-sdk-version 33 \
  --version-code $VERSION_CODE --version-name $VERSION_NAME build/res.zip

echo "2/6 java"
find src/java build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$JAR" -classpath "$JAR" -d build/cls @build/sources.txt

echo "3/6 dex"
find build/cls -name '*.class' > build/classes.txt
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --lib "$JAR" --min-api 30 --output build/dex @build/classes.txt

echo "4/6 apk"
cp build/base.apk build/unsigned.apk
$PY - build/unsigned.apk build/dex/classes.dex <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(sys.argv[2], 'classes.dex')
PY
"$BT/zipalign$EXE" -f 4 build/unsigned.apk build/aligned.apk

echo "5/6 sign"
# No key password is given: apksigner then uses the keystore's, which is what keytool set above.
java -jar "$BT/lib/apksigner.jar" sign --ks "$KEYSTORE" --ks-key-alias thorguard \
  --ks-pass "file:$KEYPASS" --out "$APK" build/aligned.apk

echo "6/6 verify"
java -jar "$BT/lib/apksigner.jar" verify --print-certs "$APK" | head -n 2
ls -la "$APK"
