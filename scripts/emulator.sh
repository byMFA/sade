#!/bin/sh
# Optional local Android UI test device; all emulator state stays in /private/tmp.
set -eu
export JAVA_HOME=/private/tmp/sade-tools/jdk
export ANDROID_HOME=/private/tmp/sade-tools/android-sdk
export ANDROID_USER_HOME=/private/tmp/sade-tools/android-user
export ANDROID_EMULATOR_HOME=/private/tmp/sade-tools/android-user
export ANDROID_AVD_HOME=/private/tmp/sade-tools/avds
mkdir -p "$ANDROID_AVD_HOME"
if [ ! -f "$ANDROID_HOME/system-images/android-35/google_apis/arm64-v8a/system.img" ]; then
    printf 'Install the emulator and Android 35 Google APIs ARM64 system image first.\n'
    exit 1
fi
if [ ! -f "$ANDROID_AVD_HOME/SadePhone.ini" ]; then
    printf 'no\n' | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd --name SadePhone --package 'system-images;android-35;google_apis;arm64-v8a' --device pixel_7
    python3 - <<'PY'
import os
from pathlib import Path
config = Path(os.environ['ANDROID_AVD_HOME']) / 'SadePhone.avd/config.ini'
values = dict(line.split('=', 1) for line in config.read_text().splitlines() if '=' in line)
values.update({'hw.lcd.width':'1080', 'hw.lcd.height':'2340', 'hw.lcd.density':'440', 'hw.ramSize':'2048', 'hw.keyboard':'yes', 'showDeviceFrame':'no'})
config.write_text('\n'.join(f'{key}={value}' for key, value in values.items()) + '\n')
PY
fi
exec "$ANDROID_HOME/emulator/emulator" -avd SadePhone -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect -memory 2048 -cores 2 -camera-back none -camera-front none
