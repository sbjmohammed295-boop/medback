package com.tahriyne.medback;

import android.content.Context;
import android.content.res.AssetManager;

import org.tukaani.xz.XZInputStream;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The bundled Linux: proot plus a Debian arm64 rootfs that ships inside the APK.
 * Everything lives in the app's private storage; nothing outside the app is needed.
 */
public class Env {

    public static final String ASSET = "rootfs.tar.xz";
    public static final String MARKER = ".medback-ready";

    public interface Progress {
        void onProgress(int pct, int files, String current);

        void onDone(boolean ok, String error, int files, int failures);
    }

    public interface Listener {
        void onOutput(String text);

        void onExit(int code);

        void onDead(String reason);
    }

    private final Context ctx;
    private Process proc;
    private OutputStream stdin;
    private Thread reader;
    private volatile Listener listener;
    private volatile boolean alive;
    private volatile boolean busy;
    private final StringBuilder tail = new StringBuilder();

    public Env(Context c) {
        this.ctx = c.getApplicationContext();
    }

    public File rootfsDir() {
        return new File(ctx.getFilesDir(), "rootfs");
    }

    public boolean ready() {
        return new File(rootfsDir(), MARKER).exists();
    }

    public boolean alive() {
        return alive;
    }

    public boolean busy() {
        return busy;
    }

    public String prootPath() {
        return new File(ctx.getApplicationInfo().nativeLibraryDir, "libproot.so").getAbsolutePath();
    }

    // ------------------------------------------------------------ unpack

    public void unpack(Progress cb) {
        File root = rootfsDir();
        deleteTree(root);
        if (!root.mkdirs() && !root.isDirectory()) {
            cb.onDone(false, "ما قدرتش نصاوب مجلد البيئة", 0, 0);
            return;
        }
        AssetManager am = ctx.getAssets();
        CountingInputStream counter = null;
        try {
            long total = assetSize(am);
            InputStream raw = am.open(ASSET);
            counter = new CountingInputStream(raw);
            XZInputStream xz = new XZInputStream(counter);
            final TarExtractor[] holder = new TarExtractor[1];
            TarExtractor tx = new TarExtractor(root, new AndroidFs(), total, (name, done, tot) -> {
                int pct = tot <= 0 ? 0 : (int) Math.min(99, done * 100 / tot);
                TarExtractor h = holder[0];
                cb.onProgress(pct, h == null ? 0 : h.files() + h.links(), name);
            });
            holder[0] = tx;
            tx.setCounter(counter);
            tx.extract(xz);
            xz.close();

            writeFile(new File(root, "etc/resolv.conf"),
                    "nameserver 1.1.1.1\nnameserver 8.8.8.8\nnameserver 9.9.9.9\n");
            writeFile(new File(root, "etc/hostname"), "medback\n");
            mkdirs(new File(root, "root"));
            mkdirs(new File(root, "tmp"));
            mkdirs(new File(root, "sdcard"));
            File bash = new File(root, "usr/bin/bash");
            if (!bash.isFile()) {
                cb.onDone(false, "الملفات تفكوا ولكن bash ما لقيتوش فالبيئة. عاود المحاولة، وإلا عاود نصّب التطبيق.",
                        tx.files(), tx.failures());
                return;
            }
            writeFile(new File(root, MARKER), "medback rootfs v1\n");
            cb.onDone(true, null, tx.files(), tx.failures());
        } catch (Throwable t) {
            cb.onDone(false, t.getClass().getSimpleName() + ": " + t.getMessage(), 0, 0);
        }
    }

    private long assetSize(AssetManager am) {
        InputStream in = null;
        try {
            in = am.open(ASSET, AssetManager.ACCESS_STREAMING);
            long n = 0;
            byte[] b = new byte[65536];
            int r;
            while ((r = in.read(b)) > 0) n += r;
            return n;
        } catch (Throwable t) {
            return 0;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Creates missing merged-usr links and the ELF loader link. */
    public static String repair(File root) {
        StringBuilder log = new StringBuilder();
        String[][] links = {{"bin", "usr/bin"}, {"sbin", "usr/sbin"}, {"lib", "usr/lib"}, {"lib64", "usr/lib64"}};
        for (String[] l : links) {
            File link = new File(root, l[0]);
            File target = new File(root, l[1]);
            if (!target.isDirectory()) continue;
            if (isLink(link)) {
                if (!link.exists()) {
                    link.delete();
                } else {
                    continue;
                }
            } else if (link.isDirectory()) {
                continue;
            }
            try {
                android.system.Os.symlink(l[1], link.getAbsolutePath());
                log.append(l[0]).append(": created\n");
            } catch (Throwable t) {
                log.append(l[0]).append(": refused (").append(t.getMessage()).append(")\n");
            }
        }
        File loader = new File(root, "usr/lib/ld-linux-aarch64.so.1");
        File real = new File(root, "usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1");
        if (!loader.exists() && real.exists()) {
            try {
                if (isLink(loader)) loader.delete();
                android.system.Os.symlink("aarch64-linux-gnu/ld-linux-aarch64.so.1", loader.getAbsolutePath());
                log.append("loader: created\n");
            } catch (Throwable t) {
                log.append("loader: refused (").append(t.getMessage()).append(")\n");
            }
        }
        return log.toString();
    }

    static boolean isLink(File f) {
        try {
            return (android.system.Os.lstat(f.getAbsolutePath()).st_mode & android.system.OsConstants.S_IFMT)
                    == android.system.OsConstants.S_IFLNK;
        } catch (Throwable t) {
            return false;
        }
    }

    public void wipe() {
        stop();
        deleteTree(rootfsDir());
    }

    // ------------------------------------------------------------ shell

    public synchronized boolean start(Listener l) {
        listener = l;
        if (alive) return true;
        if (!ready()) {
            l.onDead("البيئة ما تجهزاتش بعد.");
            return false;
        }
        File root = rootfsDir();
        repair(root);
        String proot = prootPath();
        if (!new File(proot).exists()) {
            l.onDead("ملف proot ما لقيتوش فالتطبيق. عاود نصّب التطبيق.");
            return false;
        }
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(proot);
            cmd.add("--link2symlink");
            cmd.add("-0");
            cmd.add("--kill-on-exit");
            cmd.add("-r");
            String rootPath;
            try {
                rootPath = root.getCanonicalPath();
            } catch (Throwable t) {
                rootPath = root.getAbsolutePath();
            }
            cmd.add(rootPath);
            cmd.add("-b");
            cmd.add("/dev");
            cmd.add("-b");
            cmd.add("/proc");
            cmd.add("-b");
            cmd.add("/sys");
            String[][] merged = {{"usr/bin", "/bin"}, {"usr/sbin", "/sbin"}, {"usr/lib", "/lib"}, {"usr/lib64", "/lib64"}};
            for (String[] m : merged) {
                File real = new File(root, m[0]);
                if (real.isDirectory()) {
                    cmd.add("-b");
                    cmd.add(real.getAbsolutePath() + ":" + m[1]);
                }
            }
            String shared = sharedPath();
            if (shared != null) {
                cmd.add("-b");
                cmd.add(shared + ":/sdcard");
            }
            cmd.add("-w");
            cmd.add("/root");
            cmd.add("/usr/bin/bash");

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(root);
            pb.redirectErrorStream(true);
            Map<String, String> e = pb.environment();
            e.put("LD_LIBRARY_PATH", ctx.getApplicationInfo().nativeLibraryDir);
            e.put("PROOT_TMP_DIR", ctx.getCacheDir().getAbsolutePath());
            e.put("PROOT_NO_SECCOMP", "1");
            // proot execs its own static loader to run guest ELFs; the one compiled into Termux's
            // build lives under /data/data/com.termux/... which does not exist here
            e.put("PROOT_LOADER", ctx.getApplicationInfo().nativeLibraryDir + "/libprootloader.so");
            e.put("HOME", "/root");
            e.put("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
            e.put("TERM", "xterm-256color");
            e.put("LANG", "C.UTF-8");
            e.put("TMPDIR", "/tmp");

            proc = pb.start();
            stdin = proc.getOutputStream();
            alive = true;
            busy = false;
            reader = new Thread(this::pump, "medback-shell");
            reader.setDaemon(true);
            reader.start();
            return true;
        } catch (Throwable t) {
            alive = false;
            l.onDead("ما قدرتش نشغل البيئة: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            return false;
        }
    }

    /**
     * What /sdcard maps to: the phone's real storage when the user granted file access,
     * otherwise the app's own external folder (no permission needed).
     */
    public String sharedPath() {
        try {
            if (ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                File real = new File("/storage/emulated/0");
                if (real.isDirectory()) return real.getAbsolutePath();
            }
            if (android.os.Build.VERSION.SDK_INT < 30) {
                if (ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    File real = new File("/storage/emulated/0");
                    if (real.isDirectory()) return real.getAbsolutePath();
                }
            }
        } catch (Throwable ignored) {
        }
        File f = sharedDir();
        return f == null ? null : f.getAbsolutePath();
    }

    public boolean realStorage() {
        try {
            return ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Folder exposed inside the environment as /sdcard. App-private, so no permission is needed. */
    public File sharedDir() {
        File ext = ctx.getExternalFilesDir(null);
        if (ext != null) {
            File f = new File(ext, "shared");
            if (!f.isDirectory()) f.mkdirs();
            return f;
        }
        File f = new File(ctx.getFilesDir(), "shared");
        if (!f.isDirectory()) f.mkdirs();
        return f;
    }

    public synchronized void exec(String command) throws IOException {
        if (!alive || stdin == null) throw new IOException("الطرفية ماشي خدامة");
        busy = true;
        String payload = command + "\n" + "printf '\\001EXIT:%d\\001\\n' \"$?\"\n";
        stdin.write(payload.getBytes("UTF-8"));
        stdin.flush();
    }

    public synchronized void stop() {
        alive = false;
        busy = false;
        listener = null;
        try {
            if (stdin != null) stdin.close();
        } catch (Throwable ignored) {
        }
        try {
            if (proc != null) proc.destroy();
        } catch (Throwable ignored) {
        }
        proc = null;
        stdin = null;
    }

    private void pump() {
        final StringBuilder pending = new StringBuilder();
        Reader r = null;
        try {
            r = new InputStreamReader(proc.getInputStream(), "UTF-8");
            char[] buf = new char[4096];
            while (alive) {
                int n = r.read(buf);
                if (n < 0) break;
                pending.append(buf, 0, n);
                drain(pending);
            }
        } catch (Throwable ignored) {
        } finally {
            alive = false;
            busy = false;
            try {
                if (r != null) r.close();
            } catch (Throwable ignored) {
            }
            Listener l = listener;
            if (l != null) {
                String t = tail.toString().trim();
                String extra = t.isEmpty() ? "" : "\n\nآخر خرج من اللينكس:\n" + (t.length() > 600 ? t.substring(t.length() - 600) : t);
                l.onDead("الطرفية تسدات. دوس «إعادة التشغيل» باش ترجع." + extra);
            }
        }
    }

    private void drain(StringBuilder pending) {
        while (true) {
            int idx = pending.indexOf("\u0001EXIT:");
            if (idx < 0) {
                if (pending.indexOf("\u0001") < 0 && pending.length() > 0) {
                    emit(pending.toString());
                    pending.setLength(0);
                }
                return;
            }
            int end = pending.indexOf("\u0001", idx + 6);
            if (end < 0) {
                // sentinel not complete yet: keep it, flush what is before
                if (idx > 0) {
                    emit(pending.substring(0, idx));
                    pending.delete(0, idx);
                }
                return;
            }
            if (idx > 0) emit(pending.substring(0, idx));
            String num = pending.substring(idx + 6, end).trim();
            pending.delete(0, end + 1);
            int code;
            try {
                code = Integer.parseInt(num);
            } catch (Throwable t) {
                code = -1;
            }
            busy = false;
            Listener l = listener;
            if (l != null) l.onExit(code);
        }
    }

    private void emit(String text) {
        if (text.isEmpty()) return;
        String clean = stripAnsi(text);
        if (clean.isEmpty()) return;
        tail.append(clean);
        if (tail.length() > 2000) tail.delete(0, tail.length() - 2000);
        Listener l = listener;
        if (l != null) l.onOutput(clean);
    }

    static String stripAnsi(String s) {
        return s.replaceAll("\u001B\\[[0-9;?]*[ -/]*[@-~]", "")
                .replaceAll("\u001B\\][^\u0007]*\u0007", "")
                .replace("\r", "");
    }

    // ------------------------------------------------------------ files

    private void writeFile(File f, String content) {
        try {
            File p = f.getParentFile();
            if (p != null) p.mkdirs();
            FileOutputStream o = new FileOutputStream(f);
            o.write(content.getBytes("UTF-8"));
            o.close();
        } catch (Throwable ignored) {
        }
    }

    private void mkdirs(File f) {
        if (!f.isDirectory()) f.mkdirs();
    }

    public static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) deleteTree(k);
        }
        f.delete();
    }
}
