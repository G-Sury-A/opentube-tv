#!/usr/bin/env bash
set -euo pipefail

# One-command build & install helper for OpenTube TV
# Usage:
#   ./install.sh              # Installs onto the only connected ADB device/emulator
#   ./install.sh 192.168.1.42 # Connects over Wi-Fi ADB (port 5555), builds, installs, and launches

APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
ADB="${ADB:-$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")}"
TARGET="${1:-}"

if [[ ! -x "$ADB" ]]; then
  echo "Error: adb not found. Install Android Platform Tools or set ADB=/path/to/adb."
  exit 1
fi

echo "==> Building OpenTube TV debug APK..."
if [[ -f "gradle/wrapper/gradle-wrapper.jar" ]]; then
  ./gradlew assembleDebug
elif command -v gradle >/dev/null 2>&1; then
  gradle assembleDebug
else
  echo "Error: gradle/wrapper/gradle-wrapper.jar is missing and system 'gradle' was not found."
  echo "Open the project in Android Studio or run 'gradle wrapper' once."
  exit 1
fi

if [[ -n "$TARGET" ]]; then
  if [[ "$TARGET" != *:* ]]; then
    TARGET="${TARGET}:5555"
  fi
  echo "==> Connecting to TV at ${TARGET}..."
  "$ADB" connect "$TARGET"
  echo "==> If your TV asks 'Allow USB debugging?', check Always Allow and press OK."
  sleep 2
  ADB_ARGS=(-s "$TARGET")
else
  ADB_ARGS=()
fi

echo "==> Installing APK..."
"$ADB" "${ADB_ARGS[@]}" install -r -t "$APK_PATH"

echo "==> Launching OpenTube TV..."
"$ADB" "${ADB_ARGS[@]}" shell am start -W -n com.opentube.tv/.MainActivity

echo "==> Done! OpenTube TV is now running on your TV."
