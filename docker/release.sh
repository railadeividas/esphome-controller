#!/bin/sh
# Builds a release APK signed with the project's release key, so it installs over the app already on the phone:
#   docker/release.sh   ->   app/build/outputs/apk/release/app-release.apk
# The key lives in the gitignored `.signing/` directory of the MAIN checkout (shared by all worktrees):
#   .signing/esphome-controller-signing.keystore and .signing/signing.env (ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, ANDROID_KEY_PASSWORD).
# Override the location with SIGNING_DIR. Never commit or print these files.
set -eu
cd "$(dirname "$0")/.."
ROOT=$(cd "$(git rev-parse --path-format=absolute --git-common-dir)/.." && pwd)
SIGNING_DIR=${SIGNING_DIR:-$ROOT/.signing}
if [ ! -f "$SIGNING_DIR/signing.env" ] || [ ! -f "$SIGNING_DIR/esphome-controller-signing.keystore" ]; then
    echo "Missing $SIGNING_DIR/signing.env or esphome-controller-signing.keystore (see docker/release.sh)." >&2
    exit 1
fi
set -a; . "$SIGNING_DIR/signing.env"; set +a
export DOCKER_ARGS="-v $SIGNING_DIR/esphome-controller-signing.keystore:/keys/release.keystore:ro -e ANDROID_KEYSTORE_PATH=/keys/release.keystore -e ANDROID_KEYSTORE_PASSWORD -e ANDROID_KEY_ALIAS -e ANDROID_KEY_PASSWORD"
exec docker/run.sh assembleRelease "$@"
