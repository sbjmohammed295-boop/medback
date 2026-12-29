package com.tahriyne.medback;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Files the user sends: copied into the Linux home, and images also prepared for vision models. */
public class Attach {

    public static final String DIR_IN_LINUX = "/root/files";

    public static File filesDir(File rootfs) {
        File d = new File(rootfs, "root/files");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** Copies a picked file (or a recorded one) into the Linux home. */
    public static JSONObject importFile(Context ctx, Uri uri, File rootfs, String kind) throws Exception {
        String name = displayName(ctx, uri);
        if (name == null || name.trim().isEmpty()) name = "file-" + System.currentTimeMillis();
        name = safe(name);
        File dir = filesDir(rootfs);
        File out = new File(dir, name);
        int n = 1;
        while (out.exists()) {
            out = new File(dir, n++ + "-" + name);
        }
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("ما قدرتش نقرا الملف");
        FileOutputStream fo = new FileOutputStream(out);
        byte[] buf = new byte[65536];
        long total = 0;
        int r;
        while ((r = in.read(buf)) > 0) {
            fo.write(buf, 0, r);
            total += r;
        }
        fo.close();
        in.close();

        String mime = ctx.getContentResolver().getType(uri);
        if (mime == null) mime = guessMime(name);
        JSONObject o = new JSONObject();
        o.put("name", out.getName());
        o.put("mime", mime);
        o.put("kind", kind == null ? kindOf(mime, name) : kind);
        o.put("linux", DIR_IN_LINUX + "/" + out.getName());
        o.put("size", human(total));
        o.put("bytes", total);
        return o;
    }

    /** Registers a file that is already inside the Linux home (a recording, for example). */
    public static JSONObject register(File rootfs, File file, String kind) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", file.getName());
        o.put("mime", guessMime(file.getName()));
        o.put("kind", kind);
        o.put("linux", DIR_IN_LINUX + "/" + file.getName());
        o.put("size", human(file.length()));
        o.put("bytes", file.length());
        return o;
    }

    /** Downscaled JPEG as a data URL for vision models. Null when the file is not a readable image. */
    public static String dataUrl(File rootfs, String linuxPath) {
        try {
            String rel = linuxPath;
            if (rel.startsWith("/root/files/")) rel = "root/files/" + rel.substring("/root/files/".length());
            else if (rel.startsWith("/")) rel = rel.substring(1);
            File f = new File(rootfs, rel);
            if (!f.isFile()) return null;

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int sample = 1;
            while (bounds.outWidth / sample > 1400 || bounds.outHeight / sample > 1400) sample *= 2;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            if (bm == null) return null;

            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 82, bo);
            bm.recycle();
            byte[] jpg = bo.toByteArray();
            return "data:image/jpeg;base64," + Base64.encodeToString(jpg, Base64.NO_WRAP);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String kindOf(String mime, String name) {
        String m = mime == null ? "" : mime.toLowerCase();
        String n = name == null ? "" : name.toLowerCase();
        if (m.startsWith("image/") || n.matches(".*\\.(jpg|jpeg|png|webp|gif|bmp|heic)$")) return "image";
        if (m.startsWith("video/") || n.matches(".*\\.(mp4|mkv|mov|avi|webm|3gp)$")) return "video";
        if (m.startsWith("audio/") || n.matches(".*\\.(m4a|mp3|wav|ogg|opus|aac|amr)$")) return "audio";
        return "file";
    }

    public static String guessMime(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".txt")) return "text/plain";
        return "application/octet-stream";
    }

    static String displayName(Context ctx, Uri uri) {
        try {
            android.database.Cursor c = ctx.getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                try {
                    int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0 && c.moveToFirst()) return c.getString(idx);
                } finally {
                    c.close();
                }
            }
        } catch (Throwable ignored) {
        }
        String p = uri.getLastPathSegment();
        return p == null ? null : p.substring(p.lastIndexOf('/') + 1);
    }

    static String safe(String name) {
        String s = name.replaceAll("[/\\\\:*?\"<>|]", "_").trim();
        if (s.isEmpty()) s = "file";
        return s.length() > 80 ? s.substring(s.length() - 80) : s;
    }

    public static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0);
    }
}
