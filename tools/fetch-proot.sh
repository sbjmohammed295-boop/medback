#!/usr/bin/env bash
# Rebuilds prebuilt/arm64-v8a/{libproot.so,libtalloc.so,libandroid-shmem.so} from Termux packages.
# proot is GPLv2 (termux/proot). The DT_NEEDED "libtalloc.so.2" is rewritten to "libtalloc.so"
# because the APK's native lib dir can only hold names the Android installer extracts.
set -euo pipefail
cd "$(dirname "$0")/.."
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
BASE=https://packages.termux.dev/apt/termux-main/pool/main

get() { # url outdir
  curl -sS -o "$TMP/pkg.deb" "$1"
  mkdir -p "$2"; (cd "$2" && ar x "$TMP/pkg.deb" && tar xf data.tar.xz)
}

get "$BASE/p/proot/proot_5.1.107.105_aarch64.deb" "$TMP/proot"
get "$BASE/libt/libtalloc/libtalloc_2.6.0_aarch64.deb" "$TMP/talloc"
get "$BASE/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb" "$TMP/shm"

mkdir -p prebuilt/arm64-v8a
python3 - "$TMP/proot/data/data/com.termux/files/usr/bin/proot" <<'PY'
import sys
p=sys.argv[1]; d=open(p,'rb').read()
old=b'libtalloc.so.2\x00'; new=b'libtalloc.so\x00\x00\x00'
assert len(old)==len(new) and d.count(old)==1
open('prebuilt/arm64-v8a/libproot.so','wb').write(d.replace(old,new))
PY
cp "$TMP/talloc/data/data/com.termux/files/usr/lib/libtalloc.so.2.6.0" prebuilt/arm64-v8a/libtalloc.so
cp "$TMP/shm/data/data/com.termux/files/usr/lib/libandroid-shmem.so" prebuilt/arm64-v8a/libandroid-shmem.so
chmod 644 prebuilt/arm64-v8a/*.so
ls -la prebuilt/arm64-v8a
