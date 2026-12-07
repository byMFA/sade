#!/bin/sh
# Isolated build tools. Does not modify the system or install Android Studio.
set -eu
PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
SADE_TOOLS=${SADE_TOOLS:-/private/tmp/sade-tools}
mkdir -p "$SADE_TOOLS" "$PROJECT_DIR/gradle/wrapper"
if [ ! -f "$PROJECT_DIR/gradle/wrapper/gradle-wrapper.jar" ]; then
  curl -fL --retry 3 https://raw.githubusercontent.com/gradle/gradle/v8.11.1/gradle/wrapper/gradle-wrapper.jar -o "$PROJECT_DIR/gradle/wrapper/gradle-wrapper.jar"
fi
if [ ! -d "$SADE_TOOLS/jdk" ]; then
  curl -fL --retry 3 'https://api.adoptium.net/v3/binary/latest/17/ga/mac/aarch64/jdk/hotspot/normal/eclipse' -o "$SADE_TOOLS/jdk.tar.gz"
  mkdir -p "$SADE_TOOLS/jdk-unpack"
  tar -xzf "$SADE_TOOLS/jdk.tar.gz" -C "$SADE_TOOLS/jdk-unpack"
  mv "$SADE_TOOLS"/jdk-unpack/*/Contents/Home "$SADE_TOOLS/jdk"
fi
if [ ! -d "$SADE_TOOLS/android-sdk/cmdline-tools/latest" ]; then
  curl -fL --retry 3 https://dl.google.com/android/repository/commandlinetools-mac-11076708_latest.zip -o "$SADE_TOOLS/cmdline.zip"
  mkdir -p "$SADE_TOOLS/android-sdk/cmdline-tools" "$SADE_TOOLS/sdk-unpack"
  unzip -q "$SADE_TOOLS/cmdline.zip" -d "$SADE_TOOLS/sdk-unpack"
  mv "$SADE_TOOLS/sdk-unpack/cmdline-tools" "$SADE_TOOLS/android-sdk/cmdline-tools/latest"
fi
export JAVA_HOME="$SADE_TOOLS/jdk"
export ANDROID_HOME="$SADE_TOOLS/android-sdk"
export GRADLE_USER_HOME="$SADE_TOOLS/gradle-cache"
yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses > "$SADE_TOOLS/licenses.log" 2>&1 || true
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" 'platforms;android-35' 'build-tools;35.0.0' 'platform-tools'
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > "$PROJECT_DIR/local.properties"
chmod +x "$PROJECT_DIR/gradlew"
printf '\nBuild tools ready in %s\n' "$SADE_TOOLS"
