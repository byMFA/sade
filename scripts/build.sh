#!/bin/sh
set -eu
PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$PROJECT_DIR"
if [ -d /private/tmp/sade-tools/jdk ]; then
  export JAVA_HOME=/private/tmp/sade-tools/jdk
  export ANDROID_HOME=/private/tmp/sade-tools/android-sdk
  export GRADLE_USER_HOME=/private/tmp/sade-tools/gradle-cache
  export ANDROID_USER_HOME=/private/tmp/sade-tools/android-user
fi
if [ ! -f .signing/sade-debug.keystore ]; then
  mkdir -p .signing
  "${JAVA_HOME:+$JAVA_HOME/bin/}keytool" -genkeypair -keystore .signing/sade-debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Sade Personal, O=Sade, C=TR'
fi
./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease :wear:assembleRelease :app:lintRelease :wear:lintRelease --console=plain
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk dist/sade-telefon.apk
cp wear/build/outputs/apk/release/wear-release.apk dist/sade-watch6.apk
python3 - <<'PY'
import hashlib
import json
from pathlib import Path
import shutil
metadata = json.loads(Path('app/build/outputs/apk/release/output-metadata.json').read_text())
version = metadata['elements'][0]['versionName']
shutil.copy2('dist/sade-telefon.apk', f'dist/sade-telefon-v{version}.apk')
apks = sorted(Path('dist').glob('*.apk'))
Path('dist/SHA256SUMS').write_text('\n'.join(hashlib.sha256(p.read_bytes()).hexdigest() + '  ' + p.name for p in apks) + '\n')
PY
printf '\nHazır: dist/sade-telefon.apk ve dist/sade-watch6.apk\n'
