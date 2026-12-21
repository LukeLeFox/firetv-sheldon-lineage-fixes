#!/bin/sh
# Builds the two TWRP-flashable zips into dist/
set -e
cd "$(dirname "$0")"
mkdir -p dist
for d in install uninstall; do
  rm -f dist/sheldon-remote-fix-$d.zip
  (cd flashable/$d && zip -r -X -q ../../dist/sheldon-remote-fix-$d.zip META-INF)
done
(cd dist && sha256sum *.zip > SHA256SUMS && cat SHA256SUMS)
