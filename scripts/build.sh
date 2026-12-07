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
python3 - <<'PY'
import hashlib
import json
from pathlib import Path
import shutil
metadata = json.loads(Path('app/build/outputs/apk/release/output-metadata.json').read_text())
version = metadata['elements'][0]['versionName']
outputs = metadata['elements']
arm64 = next(item for item in outputs if any(f['filterType'] == 'ABI' and f['value'] == 'arm64-v8a' for f in item['filters']))
universal = next(item for item in outputs if not item['filters'])
release = Path('app/build/outputs/apk/release')
shutil.copy2(release / arm64['outputFile'], 'dist/sade-telefon.apk')
shutil.copy2(release / universal['outputFile'], 'dist/sade-telefon-genel.apk')
shutil.copy2('wear/build/outputs/apk/release/wear-release.apk', 'dist/sade-watch6.apk')
shutil.copy2('dist/sade-telefon.apk', f'dist/sade-telefon-v{version}.apk')
shutil.copy2('dist/sade-telefon-genel.apk', f'dist/sade-telefon-genel-v{version}.apk')
apks = sorted(Path('dist').glob('*.apk'))
Path('dist/SHA256SUMS').write_text('\n'.join(hashlib.sha256(p.read_bytes()).hexdigest() + '  ' + p.name for p in apks) + '\n')
PY
printf '\nHazır: dist/sade-telefon.apk, dist/sade-telefon-genel.apk ve dist/sade-watch6.apk\n'
