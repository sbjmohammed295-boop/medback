# Third-party parts

| Part | Where it comes from | License |
|---|---|---|
| proot 5.1.107.105 (aarch64) | Termux packages, `packages.termux.dev` | GPLv2 (termux/proot) |
| libtalloc 2.6.0 | Termux packages | LGPLv3+ |
| libandroid-shmem 0.7 | Termux packages | MIT |
| XZ for Java 1.9 | `org.tukaani:xz` (libs/xz-1.9.jar) | Public domain |
| Debian bookworm arm64 rootfs | `library/debian:bookworm-slim` on Docker Hub, pruned | Debian free software guidelines; each package keeps its own license |

The proot binary is patched: its `DT_NEEDED` entry `libtalloc.so.2` is rewritten to `libtalloc.so`
(same length, in place) so the library can ship under a name the Android installer extracts.
`tools/fetch-proot.sh` reproduces the patch.
