#!/usr/bin/env bash
# Rebuilds app/assets/rootfs.tar.xz from the official Debian arm64 image (Docker Hub).
# Needs: curl, python3, tar, xz.
set -euo pipefail
cd "$(dirname "$0")/.."
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

TOKEN=$(curl -sS "https://auth.docker.io/token?service=registry.docker.io&scope=repository:library/debian:pull" \
  | python3 -c "import sys,json;print(json.load(sys.stdin)['token'])")

curl -sS -H "Authorization: Bearer $TOKEN" \
  -H "Accept: application/vnd.docker.distribution.manifest.list.v2+json,application/vnd.oci.image.index.v1+json" \
  https://registry-1.docker.io/v2/library/debian/manifests/bookworm-slim -o "$TMP/index.json"

DIGEST=$(python3 - "$TMP/index.json" <<'PY'
import json,sys
d=json.load(open(sys.argv[1]))
for m in d["manifests"]:
    p=m.get("platform",{})
    if p.get("architecture")=="arm64" and p.get("os")=="linux":
        print(m["digest"]); break
PY
)

curl -sS -H "Authorization: Bearer $TOKEN" \
  -H "Accept: application/vnd.oci.image.manifest.v1+json,application/vnd.docker.distribution.manifest.v2+json" \
  "https://registry-1.docker.io/v2/library/debian/manifests/$DIGEST" -o "$TMP/manifest.json"

LAYER=$(python3 -c "import json;print(json.load(open('$TMP/manifest.json'))['layers'][0]['digest'])")
curl -sSL -H "Authorization: Bearer $TOKEN" \
  "https://registry-1.docker.io/v2/library/debian/blobs/$LAYER" -o "$TMP/rootfs.tar.gz"

mkdir -p "$TMP/rootfs"
tar xzf "$TMP/rootfs.tar.gz" -C "$TMP/rootfs"

# prune what a phone does not need: iconv tables, docs, man pages, apt lists
rm -rf "$TMP/rootfs/usr/lib/aarch64-linux-gnu/gconv" \
       "$TMP/rootfs/usr/share/doc" "$TMP/rootfs/usr/share/man" "$TMP/rootfs/usr/share/info" \
       "$TMP/rootfs/var/lib/apt/lists"/* "$TMP/rootfs/var/cache/apt/archives"/*.deb \
       "$TMP/rootfs/var/cache/debconf/templates.dat-old"

mkdir -p app/assets
tar --numeric-owner -C "$TMP/rootfs" -cf - . | xz -9e -T0 > app/assets/rootfs.tar.xz
ls -la app/assets/rootfs.tar.xz
