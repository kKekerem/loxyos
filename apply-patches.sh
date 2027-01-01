#!/bin/bash
# Applies LoxyOS changes to the AOSP projects that have no repository of their own.
# Run from the top of the synced source tree: bash .repo/manifests/apply-patches.sh
set -eu
here=$(cd "$(dirname "$0")" && pwd)
top=$PWD
find "$here/patches" -name '*.patch' | sort | while read -r patch; do
  project=${patch#"$here/patches/"}
  project=${project%.patch}
  if git -C "$top/$project" apply --check --reverse "$patch" 2>/dev/null; then
    echo "already applied: $project"
  else
    git -C "$top/$project" apply --whitespace=nowarn "$patch"
    echo "applied: $project"
  fi
done
