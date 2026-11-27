#!/usr/bin/env bash
# Local build helper. Reuses the toolchain that SV Launcher keeps in its .toolchain
# folder (JDK 17, Gradle 8.11.1, Android SDK). Temp dir is redirected because the
# JDK fails on non-ASCII user temp paths.
# Usage: tools/build.sh assembleRelease
cd "/d/SV_Cleaner" || exit 1
TC='D:\SV Launcher\.toolchain'
mkdir -p "/d/SV Launcher/.toolchain/tmp"
export TEMP="$TC\tmp" TMP="$TC\tmp"
export JAVA_HOME="$TC\jdk-17.0.21+9"
export GRADLE_USER_HOME="$TC\gradle-home"
"/d/SV Launcher/.toolchain/jdk-17.0.21+9/bin/java" "-Djava.io.tmpdir=$TC\tmp" \
  -cp "$TC\gradle-8.11.1\lib\gradle-launcher-8.11.1.jar" \
  org.gradle.launcher.GradleMain --no-daemon --console=plain "$@" > build.log 2>&1
code=$?
echo "exit=$code"
grep -E "BUILD|error:|warning:|FAILED|What went wrong" -A8 build.log | head -80
ls -la app/build/outputs/apk/*/ 2>&1
exit $code
