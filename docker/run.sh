#!/bin/sh
# Runs Gradle in the build container: docker/run.sh <gradle args>.
# The repository's git directory is mounted at its host path (read-only), so `git` works inside the container
# even in a git worktree, where `.git` is a file pointing outside the checkout. Version name and code are therefore
# derived exactly as on the host. Extra `docker run` arguments can be passed in DOCKER_ARGS (split on spaces).
set -eu
cd "$(dirname "$0")/.."
docker build -t esphome-android-build -f docker/Dockerfile .
mkdir -p "${TMPDIR:-/tmp}/esphome-gradle-cache"
GIT_COMMON=$(git rev-parse --path-format=absolute --git-common-dir)
# shellcheck disable=SC2086
docker run --rm -u "$(id -u):$(id -g)" \
    -e HOME=/gradle-cache -e GRADLE_USER_HOME=/gradle-cache \
    -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e 'GIT_CONFIG_VALUE_0=*' \
    -v "${TMPDIR:-/tmp}/esphome-gradle-cache:/gradle-cache" \
    -v "$GIT_COMMON:$GIT_COMMON:ro" \
    -v "$PWD:/workspace" \
    ${DOCKER_ARGS:-} \
    esphome-android-build gradle --no-daemon "$@"
