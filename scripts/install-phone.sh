#!/usr/bin/env bash
# One-command online build + unit tests + ADB install + launch on the connected phone.
# Usage: sh /Users/tanutripathi/AndroidStudioProjects/Mobile-Harness/scripts/install-phone.sh
set -e
cd "$(dirname "$0")/.."

if [ -d "/Library/Java/JavaVirtualMachines/openjdk-17.jdk/Contents/Home" ]; then
  export JAVA_HOME="/Library/Java/JavaVirtualMachines/openjdk-17.jdk/Contents/Home"
elif [ -d "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" ]; then
  export JAVA_HOME="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
fi

export ANDROID_HOME="/Users/tanutripathi/Library/Android/sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-/Users/tanutripathi/.gradle}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:/opt/homebrew/bin:/usr/local/bin:$PATH"

# Ensure local.properties points to ANDROID_HOME
echo "sdk.dir=$ANDROID_HOME" > local.properties

# Auto-bootstrap required Android SDK packages (API 36, Build-Tools 35, NDK r26b, CMake 3.22.1) if missing
if [ ! -d "$ANDROID_HOME/platforms/android-36" ] || [ ! -d "$ANDROID_HOME/ndk/26.1.10909125" ] || [ ! -d "$ANDROID_HOME/cmake/3.22.1" ]; then
  echo "▶ Installing required Android SDK components (platforms;android-36, build-tools;35.0.0, ndk;26.1.10909125, cmake;3.22.1)..."
  yes | sdkmanager --sdk_root="$ANDROID_HOME" --licenses >/dev/null 2>&1 || true
  sdkmanager --sdk_root="$ANDROID_HOME" \
    "platform-tools" \
    "platforms;android-36" \
    "build-tools;35.0.0" \
    "ndk;26.1.10909125" \
    "cmake;3.22.1"
fi

echo "▶ Building Mobile-Harness (Jarvis Next-Gen) & running unit tests..."
./gradlew :app:testOnlineDebugUnitTest :app:installOnlineDebug -x lint

echo "▶ Launching Mobile-Harness on connected Android device..."
adb shell am start -n com.jarves.mh/.MainActivity --activity-single-top
echo "✅ Mobile-Harness installed and launched!"
