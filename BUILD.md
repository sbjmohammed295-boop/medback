# MedBack — BUILD.md

Everything a successor needs to rebuild, modify and re-sign MedBack without rediscovering the traps.
Written 2026-12-26 by the agent that built 0.1.0 → 0.3.0.

---

## 0. TL;DR

```bash
# one-time toolchain (see §1)
export JAVA_HOME=/workspace/jdk-17.0.21.1+2
export SDK=/workspace/sdk
cd /workspace/medback
tools/fetch-rootfs.sh     # rebuilds app/assets/rootfs.tar.xz  (~13.4 MB, needs network)
tools/fetch-proot.sh      # rebuilds prebuilt/arm64-v8a/*.so   (needs network)
./build.sh                # -> dist/MedBack-<version>.apk
```

`build.sh` needs: build-tools 34, platform 32 `android.jar`, JDK 17, `zip`, `xz`.

---

## 1. Toolchain (no Gradle, no Android Studio)

The build box has no Android SDK and no JDK compiler out of the box. What I installed:

```bash
mkdir -p /workspace/dl /workspace/sdk && cd /workspace/dl

# Android build-tools 34 (contains aapt2, d8, zipalign, apksigner, core-lambda-stubs.jar)
curl -sS -O https://dl.google.com/android/repository/build-tools_r34-linux.zip
# platform 32 (only android.jar is used) — note: platform-34 is NOT in the repo index under that name,
# 32 and 35 are; 32 is what this project compiles against
curl -sS -O https://dl.google.com/android/repository/platform-32_r01.zip

cd /workspace/sdk
unzip -q ../dl/build-tools_r34-linux.zip    # unpacks as android-14/
unzip -q ../dl/platform-32_r01.zip          # unpacks as android-12/

# JDK 17 (apt/sudo are blocked in the sandbox: "no new privileges")
curl -sSL -o /workspace/dl/jdk17.tar.gz \
  "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
tar xzf /workspace/dl/jdk17.tar.gz -C /workspace     # -> /workspace/jdk-17.0.21.1+2
```

Directory names are confusing but correct:
`$SDK/android-14/` = build-tools 34, `$SDK/android-12/android.jar` = platform 32.

---

## 2. Build pipeline (what build.sh does, in order)

1. `aapt2 compile --dir app/res -o build/res.zip`
2. `aapt2 link -I android.jar --manifest app/AndroidManifest.xml -R build/res.zip -A app/assets --java build/gen --min-sdk-version 24 --target-sdk-version 33 --version-code N --version-name X.Y.Z`
   - `-A app/assets` is what packs `rootfs.tar.xz` into the APK.
3. `javac -source 8 -target 8 -bootclasspath "$AJAR:$BT/core-lambda-stubs.jar" -classpath libs/xz-1.9.jar -encoding UTF-8`
4. `d8 --lib android.jar --min-api 24 --release --output build/dex @classes.txt libs/xz-1.9.jar`
5. package: copy `base.apk`, add `lib/arm64-v8a/*.so` with `zip`, add `classes.dex` with `zip -j`
6. `zipalign -f 4` **then** `apksigner sign`
7. `apksigner verify --print-certs`

### Traps I hit, in order of how much time they cost

- **`javac` fails with `cannot find symbol: LambdaMetafactory`.** `-bootclasspath android.jar` replaces the JDK's `java.*`, so lambdas break. Fix: `-bootclasspath "$AJAR:$BT/core-lambda-stubs.jar"`.
- **A silent "successful" build with no code.** `javac ... | grep -v warning || true` swallowed a compile error and the pipeline signed an APK with no `classes.dex`. `build.sh` now fails hard on javac (`2> build/javac.log || { cat; exit 1; }`) and checks `test -f build/dex/classes.dex`.
- **Arabic strings.** `javac` needs `-encoding UTF-8`; without it every Arabic literal is "unmappable character". (Also: a JVM test compile needs it, not just the app build.)
- **`android.system.Os` has no `utimes`.** `Os.chmod/symlink/link/rename` exist, `utimes` does not (at least in platform-32). `AndroidFs.setMtime` is a no-op on purpose; mtimes are not needed.
- **`ar`/`unzip` details:** `.deb` files are `ar` archives → `ar x pkg.deb && tar xf data.tar.xz`. `ar` exists in the workspace box.

---

## 3. The native libs: proot and friends (the sharpest edges)

The APK ships three arm64 binaries in `lib/arm64-v8a/`:
`libproot.so`, `libtalloc.so`, `libandroid-shmem.so`.

They come from Termux packages (`tools/fetch-proot.sh` documents the exact URLs and versions):

```
proot            5.1.107.105   packages.termux.dev/apt/termux-main/pool/main/p/proot/...
libtalloc        2.6.0         .../libt/libtalloc/...
libandroid-shmem 0.7           .../liba/libandroid-shmem/...
```

### Why they must live in `lib/arm64-v8a/` and not in assets
Android 10+ blocks `execve` on files in app data dirs (W^X). The app's **native library dir is
executable**, so the binaries have to be packaged as native libs and executed from
`context.getApplicationInfo().nativeLibraryDir`. That in turn requires
`android:extractNativeLibs="true"` in the manifest (otherwise the libs stay inside the APK and
`nativeLibraryDir` has no files).

### The libtalloc rename (the trap that breaks silently)
`proot` has `DT_NEEDED: libtalloc.so.2`. Android's installer only extracts entries that look like
`lib*.so`, so `libtalloc.so.2` cannot be shipped under its real soname. Fix: rewrite the string
**in place** in the proot binary:

```python
data = open('proot','rb').read()
old, new = b'libtalloc.so.2\x00', b'libtalloc.so\x00\x00\x00'   # SAME LENGTH
assert len(old) == len(new) and data.count(old) == 1
open('libproot.so','wb').write(data.replace(old, new))
```

**Same length is mandatory.** My first attempt used a 14-byte replacement for a 15-byte string; the
file shifted by one byte and `readelf` reported `Reading 1536 bytes extends past end of file` —
a corrupt binary that would have failed on the phone with no useful error.

Verify after patching: `readelf -d libproot.so | head -6` must show
`NEEDED libtalloc.so`, `NEEDED libandroid-shmem.so`, `NEEDED libc.so` and the ELF header must still
be intact. `proot` also carries `RUNPATH=/data/data/com.termux/files/usr/lib` (harmless: `RUNPATH`
is searched *after* `LD_LIBRARY_PATH`, and the app sets `LD_LIBRARY_PATH=nativeLibraryDir`).

### The libass trap
Does **not** apply to this project. There is no libass, no ffmpeg binary and no media library
bundled: ffmpeg is installed by the user inside the Debian rootfs via `apt`. If a future version
ships ffmpeg (or anything with a deep `.so` chain) inside the APK, the same rule applies: every
transitive dependency must be either a bionic system lib or shipped as `lib*.so` in
`lib/arm64-v8a/`, with any soname that does not match the file name patched in place exactly as
libtalloc was.

### Execution environment for proot (Env.java)
```
LD_LIBRARY_PATH = nativeLibraryDir
PROOT_TMP_DIR   = cacheDir
PROOT_NO_SECCOMP= 1        # avoids seccomp-related crashes on some Android kernels
```

---

## 4. The rootfs

`tools/fetch-rootfs.sh` pulls `library/debian:bookworm-slim` for **arm64** from Docker Hub
(anonymous token → manifest list → arm64 manifest → layer blob), unpacks the layer, prunes, and
re-compresses:

pruned: `/usr/lib/aarch64-linux-gnu/gconv` (20 MB of iconv tables), `/usr/share/doc`,
`/usr/share/man`, `/usr/share/info`, `/var/lib/apt/lists/*`, `/var/cache/apt/archives/*.deb`.

Result: **13,427,672 bytes** xz → **73.8 MB** of content, **3,424 entries** (2,921 files,
503 symlinks, 357 dirs). Debian is merged-usr: `/bin`, `/lib`, `/sbin` are symlinks into `/usr`,
so symlink support in the extractor is not optional.

At unpack time `Env` also writes `etc/resolv.conf` (Android has none; apt needs DNS),
`etc/hostname`, and the marker file `rootfs/.medback-ready`.

### Extraction (TarExtractor + Env.unpack)
Java has no tar reader and Android has no `tar` binary, so `TarExtractor` is a small reader for
ustar + GNU long names (`L`,`K`) + pax (`x`,`g`) handling regular files, dirs, symlinks and
hardlinks. Decompression is `org.tukaani:xz` (`libs/xz-1.9.jar`, public domain, ~116 KB, compiled
into the dex). Symlinks and hardlinks use `android.system.Os.symlink/link`; permissions use
`Os.chmod`. Progress is driven by a `CountingInputStream` over the compressed asset.

**Test it before shipping**: run the extractor on a desktop JVM against the real tarball and
`diff -r --no-dereference` the result against the original tree. That is how I confirmed
2,921 files + 503 links, 0 failures, byte-identical content.

---

## 5. The shell (why it is pipes, not a PTY)

There is no NDK here, so no `posix_openpt`/JNI terminal. Instead `Env` runs **one long-lived**
`proot … /bin/bash` and talks to it over stdin/stdout:

- command completion is detected with a sentinel: after each command the app writes
  `printf '\001EXIT:%d\001\n' "$?"`; the reader thread watches for `\x01EXIT:<n>\x01`.
- ANSI escapes are stripped before display (`Env.stripAnsi`).
- state (cwd, variables) persists because it is the same bash process.
- full-screen programs (vim, top) will not render properly — documented as a limit.
- a command that reads stdin will eat the following commands; documented.
- `إيقاف` kills the process and starts a new shell (state lost).

The exact proot invocation:
```
libproot.so --link2symlink -0 --kill-on-exit -r <filesDir>/rootfs \
  -b /dev -b /proc -b /sys [-b <shared>:/sdcard] -w /root \
  /usr/bin/env -i HOME=/root PATH=… TERM=xterm LANG=C.UTF-8 TMPDIR=/tmp /bin/bash
```

---

## 6. Signing — do not lose the keystore

- Keystore: `/workspace/keys/medback.jks`, alias `medback`.
- `build.sh` reads `KS`, `KS_PASS`, `KS_ALIAS` from the environment (defaults inside the script).
- Same key = updates install over the previous version and keep chats/settings/environment.
  Different key = Android refuses the update, the user must uninstall and loses everything.
- Signature schemes: v2 + v3 (v1 not needed at minSdk 24).

Bump for a new version: `VERSION_CODE=4 VERSION_NAME=0.3.1 ./build.sh` (or edit the defaults).

---

## 7. What is verified, and how

- `aapt2 dump badging` / `dexdump` / `apksigner verify` after every build.
- JVM unit tests (no device needed): markdown parser, SSE parser, message/attachment/vision mapping,
  command extraction, tar extractor against the real rootfs.
- End-to-end networking: run a local Python HTTP server that speaks OpenAI SSE, JSON and error
  shapes, point the real `Llm.chatStream` at it, assert stream assembly, JSON fallback, 401 and the
  free-limit 402 message, and the outgoing request body.
- **Never verified**: the app running on a device, and `proot` executing at all (arm64 bionic binary,
  no emulator/KVM here). Everything around the exec is tested; the exec is not. If a build fails on
  the phone, the app prints the last 600 characters of the Linux's own output into the chat — start
  from that.

---

## 8. Product rules that must not change

- Every command is a card and needs the user's tap. No auto-run, no trusted mode, no bypass —
  see `README.md` "Rules that never change" and the javadoc on `MainActivity.approve()`.
- Package name `com.tahriyne.medback` stays.
- The bundled Linux is presented as isolated (no root, no systemd) in the settings text.

---

## 9. Source map

```
app/AndroidManifest.xml          permissions: INTERNET, RECORD_AUDIO, storage, RecognitionService query
app/assets/rootfs.tar.xz         Debian arm64 (generated, not in git)
app/res/…                        theme, strings, icons
app/src/com/tahriyne/medback/
  MainActivity.java              screens: setup, chat, terminal, settings; agent loop; approvals
  ChatView.java                  bubbles, markdown rendering, code cards, attachments, timestamps
  Markdown.java                  block/inline parser (pure Java, unit-tested)
  Protocol.java                  message model, ```run extraction, API transcript incl. vision content
  Llm.java                       OpenAI-compatible client: stream (SSE), JSON fallback, cancel, errors
  Sse.java                       SSE reader (pure Java, unit-tested)
  Env.java                       rootfs unpack, proot process, shell session, sentinel protocol
  TarExtractor.java              tar reader over XZ
  CountingInputStream.java       unpack progress
  Fs.java / AndroidFs.java       symlink/link/chmod
  Attach.java                    import picked files into /root/files, image → data URL
  Voice.java                     SpeechRecognizer + MediaRecorder
  Prefs.java                     settings, API key encrypted with Android Keystore
  Ui.java                        colours and rounded drawables
prebuilt/arm64-v8a/*.so          proot + libtalloc + libandroid-shmem (patched)
libs/xz-1.9.jar                  XZ for Java (public domain)
tools/fetch-rootfs.sh            reproducible Debian arm64 rootfs
tools/fetch-proot.sh             reproducible proot + libs + the DT_NEEDED patch
build.sh                         the whole pipeline
```

---

## 10. Free provider limits (observed, not guessed)

`https://text.pollinations.ai/openai`, model `openai`: one reply per 45 seconds per network, and
100 replies per day per network. Exceeding it returns HTTP 402 with `FREE_LIMIT`; the app turns that
into a plain Arabic message. This is the default "no key" provider, so expect it during testing.

---

## 11. Handover 2026-12-26 22:50 UTC (agent after 0.3.0)

The build box was rebuilt from zero: `tools/`, `dist/`, `app/assets/rootfs.tar.xz`, `$SDK` and the JDK
were all gone. Restored exactly as §1 describes; nothing in that section changed. Keystore restored to
`/workspace/keys/medback.jks` from the handover copy; `apksigner verify --print-certs` gives
`SHA-256 c1c10591bd103af0aad2fdb1a660079340e498d9e407bde2d6653b001a5e72f6` on both 0.3.0 and 0.4.0,
so updates install over the version on his phone.

Two traps hit rebuilding the rootfs (§4), neither fatal:
- **Hardlinks fail on this box's filesystem** (`tar: Cannot hard link to ...: Operation not permitted`).
  `usr/bin/perl5.36.0` and `usr/bin/uncompress` are hardlinks in the Debian layer. Fix: after extracting,
  `cp -a` those two from their targets, then tar with `--hard-dereference`. The shipped tarball then has
  no hardlink entries at all, which also removes a failure class for the app's extractor.
- **`/usr/lib/aarch64-linux-gnu/gconv` survived the prune** in one pass (19 MB). Delete it from the
  *extracted tree* and confirm `find -type f | wc -l` drops by ~256 before compressing.

Current asset: `xz -6 -T0`, 14,211,888 bytes, 3008 files + 505 symlinks (was 13.4 MB at `-9e`;
`-6` trades 0.8 MB for a much faster compress and a 8 MB decoder dictionary on his 4 GB phone).

Verified on a desktop JVM (no device) by running the real `TarExtractor` against the shipped asset with
a `java.nio` `Fs`: **files=3008 links=505 failures=0**, `usr/bin/bash` and `usr/bin/dpkg` executable,
`bin`/`lib`/`sbin` symlinked into `/usr`. Harness: `/workspace/tartest` (`TarTest`, `NioFs`).

### 0.4.0 (versionCode 4) — what changed and why
1. `Prefs.DEFAULT_SYSTEM` claimed the model had "Termux with bash, python, git, ffmpeg and pkg". False for
   this app and it made the model run commands that cannot exist. Now: Debian 12 arm64 under proot, root
   inside, base system only, `python3`/`git`/`ffmpeg`/`curl` only after `apt install`, no systemd, no real
   Android root, and "verify with `command -v` before assuming".
2. `Protocol.toApiMessages`: a `KIND_RESULT` message now carries the command that produced it. Before, the
   model saw "result: …" with no idea which of its commands it belonged to; multi-command turns were
   ambiguous.
3. `MainActivity.probe()`: once the shell starts, one read-only probe (`echo`, `uname`, `id -u`, `pwd`) runs
   in the terminal tab so a working Linux shows proof and a hung one becomes a readable error after 30 s
   instead of a silent dead terminal. No chat card, no auto-run of anything the model wrote.
4. `Env.unpack()`: refuses to write the ready marker when `usr/bin/bash` is missing, so a broken extraction
   says so instead of handing the user a dead terminal.

Still never verified (unchanged from §7): the app on a device, and `proot` executing at all.
