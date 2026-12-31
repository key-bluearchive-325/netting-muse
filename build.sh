#!/usr/bin/env bash
# Downloads a local toolchain (JDK 17 + Android SDK 35 + Gradle 8.9) into
# .toolchain/ if needed, then runs unit tests and builds the release APK.
set -eu
cd "$(dirname "$0")"
TOOLCHAIN="$PWD/.toolchain"
SDK="$TOOLCHAIN/android-sdk"
mkdir -p "$TOOLCHAIN" "$SDK/platforms" "$SDK/build-tools" "$SDK/licenses"
log() { echo "[$(date +%H:%M:%S)] $*"; }

download() { # url file
  if [ -s "$2" ]; then log "have $2"; return; fi
  log "downloading $2"
  curl -sSL --retry 3 --retry-delay 5 -o "$2.part" "$1"
  mv "$2.part" "$2"
  log "done $2 ($(du -h "$2" | cut -f1))"
}

if [ ! -x "$TOOLCHAIN/jdk/bin/java" ] || [ ! -f "$SDK/platforms/android-35/android.jar" ] \
   || [ ! -x "$SDK/build-tools/35.0.0/aapt" ] || [ ! -x "$TOOLCHAIN/gradle-8.9/bin/gradle" ]; then
  download "https://corretto.aws/downloads/latest/amazon-corretto-17-x64-linux-jdk.tar.gz" "$TOOLCHAIN/jdk.tar.gz" &
  download "https://dl.google.com/android/repository/platform-35_r02.zip" "$TOOLCHAIN/platform-35.zip" &
  download "https://dl.google.com/android/repository/build-tools_r35_linux.zip" "$TOOLCHAIN/build-tools-35.zip" &
  download "https://services.gradle.org/distributions/gradle-8.9-bin.zip" "$TOOLCHAIN/gradle-8.9-bin.zip" &
  wait
fi

if [ ! -x "$TOOLCHAIN/jdk/bin/java" ]; then
  log "extracting JDK"
  mkdir -p "$TOOLCHAIN/jdk"
  tar -xzf "$TOOLCHAIN/jdk.tar.gz" -C "$TOOLCHAIN/jdk" --strip-components=1
fi
if [ ! -f "$SDK/platforms/android-35/android.jar" ]; then
  log "extracting platform 35"
  rm -rf "$TOOLCHAIN/tmp-platform"; mkdir -p "$TOOLCHAIN/tmp-platform"
  unzip -q -o "$TOOLCHAIN/platform-35.zip" -d "$TOOLCHAIN/tmp-platform"
  SRC="$(dirname "$(find "$TOOLCHAIN/tmp-platform" -name android.jar | head -1)")"
  rm -rf "$SDK/platforms/android-35"
  mv "$SRC" "$SDK/platforms/android-35"
fi
if [ ! -x "$SDK/build-tools/35.0.0/aapt" ]; then
  log "extracting build-tools 35"
  rm -rf "$TOOLCHAIN/tmp-bt"; mkdir -p "$TOOLCHAIN/tmp-bt"
  unzip -q -o "$TOOLCHAIN/build-tools-35.zip" -d "$TOOLCHAIN/tmp-bt"
  SRC="$(dirname "$(find "$TOOLCHAIN/tmp-bt" -name aapt -type f | head -1)")"
  rm -rf "$SDK/build-tools/35.0.0"
  mv "$SRC" "$SDK/build-tools/35.0.0"
fi
if [ ! -x "$TOOLCHAIN/gradle-8.9/bin/gradle" ]; then
  log "extracting Gradle"
  unzip -q -o "$TOOLCHAIN/gradle-8.9-bin.zip" -d "$TOOLCHAIN"
fi

# SDK licence hashes (accepted licences for the packages above).
printf '\n24333f8a63b6825ea9c5514f83c2829b004d1fee\n8933bad161af4178b1185d1a37fbf41ea5269c55\nd56f5187479451eabf01fb78af6dfcb131a6481e\n' \
  > "$SDK/licenses/android-sdk-license"
printf '\n84831b9409646a918e30573bab4c9c91346d8abd\n' > "$SDK/licenses/android-sdk-preview-license"

export JAVA_HOME="$TOOLCHAIN/jdk"
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"
export PATH="$JAVA_HOME/bin:$PATH"
export GRADLE_OPTS="-Xmx768m"
export GRADLE_USER_HOME="$TOOLCHAIN/.gradle-home"
echo "sdk.dir=$SDK" > local.properties

# Gradle does not read http_proxy env vars; translate them if present.
if [ -n "${https_proxy:-}" ]; then
  mkdir -p "$GRADLE_USER_HOME"
  python3 - <<'PY'
import os
from urllib.parse import urlparse
u = urlparse(os.environ["https_proxy"])
lines = []
for scheme in ("http", "https"):
    lines.append(f"systemProp.{scheme}.proxyHost={u.hostname}")
    lines.append(f"systemProp.{scheme}.proxyPort={u.port}")
    if u.username:
        lines.append(f"systemProp.{scheme}.proxyUser={u.username}")
    if u.password:
        lines.append(f"systemProp.{scheme}.proxyPassword={u.password}")
    lines.append(f"systemProp.{scheme}.nonProxyHosts=localhost|127.0.0.1")
open(os.path.join(os.environ["GRADLE_USER_HOME"], "gradle.properties"), "w").write("\n".join(lines) + "\n")
PY
  log "wrote Gradle proxy settings to $GRADLE_USER_HOME/gradle.properties"
fi

log "java: $(java -version 2>&1 | head -1)"
# The first TCP connection (Gradle client -> daemon) may wait on a user
# approval that outlasts Gradle's 10 s connect timeout. Retry within this
# same run: once approved, later connections go through immediately.
attempt_build() {
  if [ ! -x ./gradlew ]; then
    "$TOOLCHAIN/gradle-8.9/bin/gradle" wrapper --gradle-version 8.9 --console=plain -q || return 1
    log "gradle wrapper generated"
  fi
  log "building (unit tests + assembleRelease)"
  ./gradlew testDebugUnitTest assembleRelease --console=plain --max-workers=2 -Dorg.gradle.parallel=false -Dkotlin.compiler.execution.strategy=in-process
}

ATTEMPT=1
while true; do
  set +e
  attempt_build 2>&1 | tee "$TOOLCHAIN/attempt.log"
  STATUS=${PIPESTATUS[0]}
  set -e
  if [ "$STATUS" -eq 0 ]; then break; fi
  if [ "$ATTEMPT" -ge 5 ] || ! grep -qiE 'daemon|connection|connect' "$TOOLCHAIN/attempt.log"; then
    log "build failed (attempt $ATTEMPT, status $STATUS)"
    exit "$STATUS"
  fi
  log "attempt $ATTEMPT failed on a connection; retrying"
  ATTEMPT=$((ATTEMPT + 1))
  sleep 2
done
APK=app/build/outputs/apk/release/app-release.apk
log "APK built:"
ls -lh "$APK"
"$SDK/build-tools/35.0.0/aapt" dump badging "$APK" | head -6
"$SDK/build-tools/35.0.0/apksigner" verify --print-certs "$APK" | head -3
sha256sum "$APK"
log "ALL DONE"
