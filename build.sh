#!/bin/bash
# Builds what setup.sh prepared. Extra words go to "m", for example: ./build.sh -j8
set -eo pipefail
here=$(cd "$(dirname "$0")" && pwd)
cd "${LOXY_TREE:-$here/aosp}"
[ -f .loxy-target ] || { echo "Run ./setup.sh first."; exit 1; }
target=$(cat .loxy-target)
# shellcheck disable=SC1091
source build/envsetup.sh
case $target in
  begonia) lunch loxy_begonia-trunk_staging-userdebug ;;
  *) lunch sdk_phone64_x86_64-trunk_staging-userdebug ;;
esac
m "$@"
[ "$target" = begonia ] || echo "Start it with: source build/envsetup.sh && lunch sdk_phone64_x86_64-trunk_staging-userdebug && emulator"
