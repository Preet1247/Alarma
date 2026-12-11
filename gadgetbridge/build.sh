#!/usr/bin/env bash
# Builds "Gadgetbridge (Alarma)": upstream Gadgetbridge at the pinned commit plus the patches in
# ./patches. The upstream source is fetched fresh; nothing upstream is modified in this repository.
#
# Usage: ./build.sh [work-dir]
# Needs: git, JDK 21, Android SDK (ANDROID_HOME or ANDROID_SDK_ROOT).
# Optional signing (else the APK is signed with your local debug key):
#   ALARMA_STORE_FILE, ALARMA_STORE_PASSWORD, ALARMA_KEY_ALIAS, ALARMA_KEY_PASSWORD
# Optional: GB_UPSTREAM_URL to use a mirror of the upstream repository.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
UPSTREAM_URL="${GB_UPSTREAM_URL:-https://codeberg.org/Freeyourgadget/Gadgetbridge.git}"
COMMIT="$(tr -d '[:space:]' < "$HERE/UPSTREAM_COMMIT")"
WORK="${1:-$HERE/build/Gadgetbridge}"
OUT="$HERE/build/apk"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"

if [ -z "$SDK" ]; then
    echo "Set ANDROID_HOME to your Android SDK" >&2
    exit 1
fi

if [ ! -d "$WORK/.git" ]; then
    mkdir -p "$WORK"
    git init -q "$WORK"
    git -C "$WORK" remote add origin "$UPSTREAM_URL"
fi

echo "== Fetching upstream $COMMIT"
git -C "$WORK" fetch -q --depth 1 origin "$COMMIT"
git -C "$WORK" am --abort >/dev/null 2>&1 || true
git -C "$WORK" checkout -q --force --detach "$COMMIT"
git -C "$WORK" clean -q -fd

echo "== Applying patches"
git -C "$WORK" -c user.name="Alarma build" -c user.email="alarma@localhost" am -q --3way "$HERE"/patches/*.patch

echo "sdk.dir=$SDK" > "$WORK/local.properties"

SIGNING=()
if [ -n "${ALARMA_STORE_FILE:-}" ]; then
    SIGNING=(
        "-Dalarma_store_file=$ALARMA_STORE_FILE"
        "-Dalarma_store_password=${ALARMA_STORE_PASSWORD:-}"
        "-Dalarma_key_alias=${ALARMA_KEY_ALIAS:-}"
        "-Dalarma_key_password=${ALARMA_KEY_PASSWORD:-}"
    )
fi

echo "== Building (this takes a while)"
(cd "$WORK" && ./gradlew --no-daemon "${SIGNING[@]}" ${GRADLE_ARGS:-} :app:assembleMainlineAlarma)

mkdir -p "$OUT"
cp "$WORK"/app/build/outputs/apk/mainline/alarma/*.apk "$OUT/"
echo "== Done:"
ls -l "$OUT"
