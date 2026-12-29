package com.tahriyne.medback;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Message model, command extraction and the transcript sent to the model. */
public class Protocol {

    public static final String KIND_TEXT = "text";
    public static final String KIND_CMD = "cmd";
    public static final String KIND_RESULT = "result";
    public static final String KIND_ERROR = "error";

    public static class Msg {
        public String role = "user";      // user | assistant
        public String text = "";          // bubble text
        public String kind = KIND_TEXT;
        public String command = "";       // for KIND_CMD
        public String status = "";        // pending | running | done | rejected | failed
        public String output = "";        // for KIND_RESULT
        public int exitCode = 0;
        public long ts = 0;               // when the message was created
        public String att = "";           // JSON array of attachments
        public transient boolean streaming = false;

        public Msg() {
        }

        public Msg(String role, String text) {
            this.role = role;
            this.text = text;
            this.ts = System.currentTimeMillis();
        }

        public JSONArray attachments() {
            try {
                if (att == null || att.isEmpty()) return new JSONArray();
                return new JSONArray(att);
            } catch (Throwable t) {
                return new JSONArray();
            }
        }

        public void setAttachments(JSONArray a) {
            att = a == null ? "" : a.toString();
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("role", role);
                o.put("text", text);
                o.put("kind", kind);
                o.put("command", command);
                o.put("status", status);
                o.put("output", output);
                o.put("exitCode", exitCode);
                o.put("ts", ts);
                o.put("att", att);
            } catch (Exception ignored) {
            }
            return o;
        }

        public static Msg fromJson(JSONObject o) {
            Msg m = new Msg();
            m.role = o.optString("role", "user");
            m.text = o.optString("text", "");
            m.kind = o.optString("kind", KIND_TEXT);
            m.command = o.optString("command", "");
            m.status = o.optString("status", "");
            m.output = o.optString("output", "");
            m.exitCode = o.optInt("exitCode", 0);
            m.ts = o.optLong("ts", 0);
            m.att = o.optString("att", "");
            return m;
        }
    }

    public interface ImageProvider {
        /** Data URL (data:image/jpeg;base64,…) for an attachment path, or null when unavailable. */
        String dataUrl(String linuxPath);
    }

    private static final Pattern RUN_BLOCK = Pattern.compile(
            "```(?:run|bash|sh|shell|term|terminal)\\s*\\r?\\n([\\s\\S]*?)```",
            Pattern.CASE_INSENSITIVE);

    public static List<String> extractCommands(String answer) {
        List<String> out = new ArrayList<>();
        if (answer == null) return out;
        Matcher m = RUN_BLOCK.matcher(answer);
        while (m.find()) {
            String cmd = m.group(1).trim();
            if (!cmd.isEmpty()) out.add(cmd);
        }
        return out;
    }

    public static String stripBlocks(String answer) {
        if (answer == null) return "";
        return RUN_BLOCK.matcher(answer).replaceAll("").trim();
    }

    public static JSONArray toApiMessages(List<Msg> msgs, String systemPrompt) {
        return toApiMessages(msgs, systemPrompt, false, null);
    }

    public static JSONArray toApiMessages(List<Msg> msgs, String systemPrompt,
                                          boolean includeImages, ImageProvider provider) {
        JSONArray arr = new JSONArray();
        try {
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            sys.put("content", systemPrompt);
            arr.put(sys);

            List<Msg> tail = msgs.size() > 40 ? msgs.subList(msgs.size() - 40, msgs.size()) : msgs;
            for (Msg m : tail) {
                JSONObject o = new JSONObject();
                if (KIND_CMD.equals(m.kind)) {
                    continue;
                } else if (KIND_RESULT.equals(m.kind)) {
                    o.put("role", "user");
                    String head = (m.command == null || m.command.trim().isEmpty()) ? ""
                            : "الأمر اللي تنفذ:\n```\n" + clip(m.command, 800) + "\n```\n";
                    o.put("content", head + "النتيجة:\n```\n" + clip(m.output, 6000)
                            + "\n```\nexit code: " + m.exitCode);
                } else if (KIND_ERROR.equals(m.kind)) {
                    o.put("role", "user");
                    o.put("content", "خطأ: " + clip(m.text, 1000));
                } else if ("user".equals(m.role)) {
                    o.put("role", "user");
                    JSONArray atts = m.attachments();
                    JSONArray images = new JSONArray();
                    if (includeImages && provider != null) {
                        for (int i = 0; i < atts.length(); i++) {
                            JSONObject a = atts.optJSONObject(i);
                            if (a == null) continue;
                            if (!"image".equals(a.optString("kind"))) continue;
                            String url = provider.dataUrl(a.optString("linux"));
                            if (url != null) images.put(url);
                        }
                    }
                    String body = m.text + attachmentLines(atts, images.length() > 0);
                    if (images.length() > 0) {
                        JSONArray content = new JSONArray();
                        JSONObject txt = new JSONObject();
                        txt.put("type", "text");
                        txt.put("text", body);
                        content.put(txt);
                        for (int i = 0; i < images.length(); i++) {
                            JSONObject img = new JSONObject();
                            img.put("type", "image_url");
                            JSONObject u = new JSONObject();
                            u.put("url", images.getString(i));
                            img.put("image_url", u);
                            content.put(img);
                        }
                        o.put("content", content);
                    } else {
                        o.put("content", body);
                    }
                } else {
                    o.put("role", "assistant");
                    o.put("content", m.text);
                }
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        return arr;
    }

    /** The lines the model sees about attachments: real paths inside the Linux. */
    public static String attachmentLines(JSONArray atts, boolean imagesIncluded) {
        if (atts == null || atts.length() == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < atts.length(); i++) {
            JSONObject a = atts.optJSONObject(i);
            if (a == null) continue;
            String kind = a.optString("kind", "file");
            String linux = a.optString("linux", "");
            String name = a.optString("name", "");
            String size = a.optString("size", "");
            sb.append("\n\n[مرفق: ").append(name).append(" (").append(kind);
            if (!size.isEmpty()) sb.append(", ").append(size);
            sb.append(") — المسار: ").append(linux).append("]");
            if ("image".equals(kind)) {
                sb.append(imagesIncluded
                        ? " (الصورة مرفقة مع الرسالة، تقدر تشوفها)"
                        : " (الموديل ما كايشوفش التصاوير: استعمل المسار باش تفحصها، بحال file أو python)");
            }
            if ("video".equals(kind)) {
                sb.append(" (فيديو: استعمل ffprobe و ffmpeg على هاد المسار)");
            }
            if ("audio".equals(kind)) {
                sb.append(" (صوت: استعمل ffmpeg على هاد المسار)");
            }
        }
        return sb.toString();
    }

    public static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "\n… (مقطوع)";
    }
}
