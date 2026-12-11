#!/bin/zsh
# Builds the signed release APK without Android Studio.
# Output: app/build/outputs/apk/release/app-release.apk
set -e
cd "$(dirname "$0")"

JDK17="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
if [ -x "$JDK17/bin/java" ]; then
  export JAVA_HOME="$JDK17"
fi
# If Homebrew's JDK 17 is ever removed, Gradle falls back to whatever JAVA_HOME is set.

gradle :app:testDebugUnitTest :app:assembleRelease --console=plain
echo
ls -la app/build/outputs/apk/release/app-release.apk
