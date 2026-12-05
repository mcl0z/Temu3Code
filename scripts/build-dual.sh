#!/usr/bin/env bash
set -euo pipefail

# Build Android APK, Desktop bundle, or both together.
# Usage:
#   ./scripts/build-dual.sh          # build both Android Release APK + Desktop UberJar/App
#   ./scripts/build-dual.sh android  # build Android Release APK only
#   ./scripts/build-dual.sh desktop  # build Desktop UberJar only
#   ./scripts/build-dual.sh run      # launch Desktop client locally

MODE="${1:-both}"
REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK21="${JDK21:-/Users/mcl/.jdks/jdk-21.0.12.1+1/Contents/Home}"
export JAVA_HOME="$JDK21"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle-local}"
export ANDROID_HOME="${ANDROID_HOME:-/Users/mcl/Library/Android/sdk}"

INIT_FILE="/tmp/trefoil-apfs-build.init.gradle"
if [ ! -f "$INIT_FILE" ]; then
  cat > "$INIT_FILE" <<'EOF'
allprojects {
    layout.buildDirectory.set(file("/tmp/trefoil-build/" + project.path.replace(":", "_")))
}
EOF
fi

GRADLE_FLAGS=(
  -I "$INIT_FILE"
  --no-daemon
  --no-configuration-cache
  -Dorg.gradle.parallel=false
  -Dkotlin.daemon.jvm.options=-Xmx4g
  "-Porg.gradle.java.installations.paths=$JDK21"
)

cd "$REPO_ROOT/android"
case "$MODE" in
  android)
    ./gradlew :app:assembleRelease "${GRADLE_FLAGS[@]}"
    ;;
  desktop)
    ./gradlew :desktop:createDistributable "${GRADLE_FLAGS[@]}"
    ;;
  run)
    ./gradlew :desktop:run "${GRADLE_FLAGS[@]}"
    ;;
  both)
    ./gradlew :desktop:createDistributable :app:assembleRelease "${GRADLE_FLAGS[@]}"
    ;;
  *)
    echo "Unknown mode: $MODE (expected: both | android | desktop | run)" >&2
    exit 1
    ;;
esac
