#!/usr/bin/env bash
set -euo pipefail
PROJ="/mnt/c/Users/Phoenix Solutions/.gemini/antigravity/scratch/alcatel-8063-rom/car-power-mgr"
OUT="/mnt/c/Users/Phoenix Solutions/.gemini/antigravity/scratch/alcatel-8063-rom/out"

mkdir -p "$HOME/android-sdk" "$HOME/gradle-home"

if [ ! -d "$HOME/android-sdk/platforms/android-28" ]; then
  echo "Installing Android SDK 28 into $HOME/android-sdk ..."
  if [ ! -d "$HOME/android-sdk/tools" ]; then
    cd "$HOME/android-sdk"
    curl -sSL -o tools.zip https://dl.google.com/android/repository/sdk-tools-linux-4333796.zip
    python3 -m zipfile -e tools.zip .
    chmod +x tools/bin/*
    rm -f tools.zip
  fi
  docker run --rm -u 1000:1000 \
    -v "$HOME/android-sdk":/sdk \
    -e ANDROID_HOME=/sdk \
    android-legacy:16.04 \
    bash -c 'yes | /sdk/tools/bin/sdkmanager --licenses >/dev/null 2>&1 || true; /sdk/tools/bin/sdkmanager "platforms;android-28" "build-tools;28.0.3" "platform-tools"'
fi

cp -r "$HOME/aa-headunit/gradle" "$HOME/aa-headunit/gradlew" "$PROJ/"
chmod +x "$PROJ/gradlew"

docker run --rm -u 1000:1000 \
  -v "$PROJ":/work \
  -v "$HOME/android-sdk":/sdk \
  -v "$HOME/gradle-home":/home/user/.gradle \
  -e ANDROID_HOME=/sdk \
  -e GRADLE_USER_HOME=/home/user/.gradle \
  -w /work \
  android-legacy:16.04 \
  ./gradlew --no-daemon assembleDebug

mkdir -p "$OUT"
cp "$PROJ/app/build/outputs/apk/debug/app-debug.apk" "$OUT/CarPower-1.0.apk"
ls -lh "$OUT/CarPower-1.0.apk"
