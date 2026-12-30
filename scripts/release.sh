#!/bin/bash
# Publishes the versionName in app/build.gradle.kts as a tag and a GitHub release with the APK.
# Usage: scripts/release.sh NOTES_FILE      (bump versionCode and versionName, commit, then run)
set -euo pipefail
cd "$(dirname "$0")/.."
notes=${1:?"usage: scripts/release.sh NOTES_FILE"}
[ -f "$notes" ] || { echo "No such notes file: $notes"; exit 1; }
version=$(sed -nE 's/^ *versionName = "([^"]+)".*/\1/p' app/build.gradle.kts)
tag="v$version"
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "versionName must look like 1.2.3, not '$version'"; exit 1; }
[ "$(git branch --show-current)" = main ] || { echo "Release from main"; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "Commit your changes first"; exit 1; }
git fetch -q --tags origin
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || { echo "Push main first"; exit 1; }
! git rev-parse -q --verify "refs/tags/$tag" >/dev/null || { echo "$tag already exists; bump the version"; exit 1; }

export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
./gradlew testDebugUnitTest assembleRelease --console=plain
mkdir -p build/release
apk="build/release/MacRemote-$tag.apk"
cp app/build/outputs/apk/release/app-release.apk "$apk"

# 0.x versions are early builds, so mark them as pre-releases.
flags=(); [[ $version == 0.* ]] && flags+=(--prerelease)
git tag -a "$tag" -m "Mac Remote $tag"
git push -q origin "refs/tags/$tag"
gh release create "$tag" "$apk" --verify-tag --title "Mac Remote $tag" --notes-file "$notes" ${flags[@]+"${flags[@]}"}
