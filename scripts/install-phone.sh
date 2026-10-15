#!/usr/bin/env bash
# One-command online build + unit tests + ADB install + launch on the connected phone.
# Usage: sh scripts/install-phone.sh
set -e
cd "$(dirname "$0")/.."

if [ -d "/Library/Java/JavaVirtualMachines/openjdk-17.jdk/Contents/Home" ]; then
  export JAVA_HOME="/Library/Java/JavaVirtualMachines/openjdk-17.jdk/Contents/Home"
elif [ -d "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" ]; then
  export JAVA_HOME="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
fi

export GRADLE_USER_HOME="${GRADLE_USER_HOME:-/Users/tanutripathi/.gradle}"
export PATH="$JAVA_HOME/bin:/Users/tanutripathi/Library/Android/sdk/platform-tools:/opt/homebrew/bin:/usr/local/bin:$PATH"

echo "▶ Building Mobile-Harness (Jarvis Next-Gen) & running unit tests..."
./gradlew :app:testOnlineDebugUnitTest :app:installOnlineDebug -x lint

echo "▶ Launching Mobile-Harness on connected Android device..."
adb shell am start -n com.jarves.mh/.MainActivity --activity-single-top
echo "✅ Mobile-Harness installed and launched!"
