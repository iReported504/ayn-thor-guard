#!/bin/sh
# prepare_release.sh - gathers what goes to GitHub. Run it from the project folder, after build.sh:
#   sh tools/prepare_release.sh
# It writes:
#   release/repository/             the files of the repository, ready to upload
#   release/ThorGuard-<version>.apk the APK for the GitHub release
#   release/SHA256SUMS.txt          the checksum of that APK
# Nothing from signing/, build/ or out/ goes into the repository folder.
set -e
cd "$(dirname "$0")/.."
VERSION=$(sed -n 's/^VERSION_NAME=//p' build.sh)
APK="out/ThorGuard-$VERSION.apk"
if [ ! -f "$APK" ]; then
  echo "missing $APK: run sh build.sh first" >&2
  exit 1
fi

rm -rf release
mkdir -p release/repository/branding release/repository/tools
for f in README.md LICENSE THIRD_PARTY_LICENSES.md .gitignore .gitattributes build.sh; do
  cp "$f" release/repository/
done
cp branding/icons.py branding/logo_tg.webp release/repository/branding/
cp tools/prepare_release.sh release/repository/tools/
cp -r src release/repository/
if [ -d docs ]; then
  cp -r docs release/repository/
fi

cp "$APK" release/
(cd release && sha256sum "ThorGuard-$VERSION.apk" > SHA256SUMS.txt)

echo "repository files:"
(cd release/repository && find . -type f | sort)
cat release/SHA256SUMS.txt
