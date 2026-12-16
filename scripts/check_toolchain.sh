#!/usr/bin/env bash
# Optional runner diagnostic. Development/builds here use GitHub Actions.
set -euo pipefail
command -v java >/dev/null || { echo 'JDK 17 is needed on the build runner. Use GitHub Actions in this workspace.'; exit 1; }
java -version
test -f gradle/wrapper/gradle-wrapper.jar
test -f gradle/wrapper/gradle-wrapper.properties
SDK_PATH="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
test -n "$SDK_PATH" || { echo 'Android SDK is needed on the build runner.'; exit 1; }
test -d "$SDK_PATH/platforms/android-36"
echo 'Native toolchain inputs present. The checked-in wrapper pins Gradle; no Flutter is required.'
