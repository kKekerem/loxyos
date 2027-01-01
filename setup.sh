#!/bin/bash
# Downloads Android 17 and puts LoxyOS on top of it.
#
#   ./setup.sh              for the Android emulator (x86-64)
#   ./setup.sh begonia      for the Redmi Note 8 Pro
#
# The source goes to ./aosp, or to the folder in LOXY_TREE. Run it again after "git pull": Android is not downloaded twice,
# only what changed in LoxyOS is copied.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
target=${1:-emulator}
tree=${LOXY_TREE:-$here/aosp}
tag=android-17.0.0_r1

case $target in emulator|begonia) ;; *) echo "Unknown target: $target (emulator or begonia)"; exit 2 ;; esac
[ "$(uname -s)" = Linux ] || { echo "Android builds only on Linux (WSL 2 works too)."; exit 1; }
for tool in git python3 curl; do
  command -v "$tool" >/dev/null || { echo "Please install $tool first."; exit 1; }
done

mkdir -p "$tree"
if [ ! -d "$tree/.repo" ]; then
  free=$(df --output=avail -BG "$tree" | tail -1 | tr -dc 0-9)
  if [ "$free" -lt 400 ] && [ -z "${FORCE:-}" ]; then
    echo "Only $free GB are free in $tree. The source and a build need about 400 GB."
    echo "Free some space, choose another folder with LOXY_TREE=/path, or go on anyway with FORCE=1."
    exit 1
  fi
fi

repo=$(command -v repo || true)
if [ -z "$repo" ]; then
  repo=$here/.bin/repo
  mkdir -p "$here/.bin"
  [ -s "$repo" ] || curl -fsSL https://storage.googleapis.com/git-repo-downloads/repo -o "$repo"
  chmod +x "$repo"
fi

cd "$tree"
[ -d .repo/manifests ] || "$repo" init -u https://android.googlesource.com/platform/manifest -b "$tag" --depth=1
mkdir -p .repo/local_manifests
if [ "$target" = begonia ]; then
  cp "$here/manifests/begonia.xml" .repo/local_manifests/loxy.xml
else
  rm -f .repo/local_manifests/loxy.xml
fi
"$repo" sync -c -j"${JOBS:-4}" --no-tags --no-clone-bundle

python3 "$here/tools/apply.py" "$here" "$tree" "$target"
echo "$target" > "$tree/.loxy-target"

echo
echo "The source is ready in $tree."
if [ "$target" = begonia ]; then
  echo "The Redmi Note 8 Pro also needs files of its maker that cannot be shared here. See README.md."
fi
echo "Build it with: ./build.sh"
