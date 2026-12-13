#!/usr/bin/env bash
# Build the shell-UID starter dex packaged into the APK as assets/nyshix_starter.dex.
#
#   ./scripts/build_starter_dex.sh
#
# Requires the Android SDK (android-34 platform + build-tools with lib/d8.jar) and JDK 17.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/c/Users/SANG/dev/android-sdk}}"
JAVA_HOME="${JAVA_HOME:-/c/Users/SANG/dev/jdk-17.0.12+7}"

JAVAC="$JAVA_HOME/bin/javac"
JAVA="$JAVA_HOME/bin/java"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
D8_JAR="$SDK/build-tools/34.0.0/lib/d8.jar"

SRC="$ROOT/starter/src"
LIBS="$ROOT/starter/libs"
OUT="$ROOT/build/starter"
CLASSES="$OUT/classes"
DEST="$ROOT/compose_app/core/src/main/assets/nyshix_starter.dex"

if [ ! -f "$ANDROID_JAR" ]; then
  echo "android.jar not found at $ANDROID_JAR" >&2
  exit 1
fi
if [ ! -f "$D8_JAR" ]; then
  D8_JAR="$(ls "$SDK"/build-tools/*/lib/d8.jar 2>/dev/null | tail -1)"
fi
if [ ! -f "$D8_JAR" ]; then
  echo "d8.jar not found under $SDK/build-tools" >&2
  exit 1
fi

rm -rf "$OUT"
mkdir -p "$CLASSES"

EXTRA_CP=""
for jar in "$LIBS"/*.jar; do
  [ -f "$jar" ] || continue
  EXTRA_CP="$EXTRA_CP$(cygpath -w "$jar");"
done

mapfile -t SOURCES < <(find "$SRC" -name '*.java' -print)
"$JAVAC" --release 8 -g -parameters -nowarn \
  -classpath "$(cygpath -w "$ANDROID_JAR");$EXTRA_CP" \
  -d "$(cygpath -w "$CLASSES")" \
  "${SOURCES[@]}"

CLASS_FILES=()
while IFS= read -r file; do
  CLASS_FILES+=("$(cygpath -w "$file")")
done < <(find "$CLASSES" -name '*.class' -print)

# Vendor jars (HiddenApiBypass) must be dexed too, otherwise the starter cannot
# bootstrap a system Context in the shell process.
for jar in "$LIBS"/*.jar; do
  [ -f "$jar" ] && CLASS_FILES+=("$(cygpath -w "$jar")")
done

"$JAVA" -cp "$(cygpath -w "$D8_JAR")" com.android.tools.r8.D8 \
  --min-api 24 \
  --lib "$(cygpath -w "$ANDROID_JAR")" \
  --output "$(cygpath -w "$OUT")" \
  "${CLASS_FILES[@]}"

mkdir -p "$(dirname "$DEST")"
cp "$OUT/classes.dex" "$DEST"
echo "Wrote $DEST ($(stat -c %s "$DEST") bytes)"
