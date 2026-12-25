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
        public String text = "";          // bubble text (markdown-ish plain text)
        public String kind = KIND_TEXT;
        public String command = "";       // for KIND_CMD
        public String status = "";        // pending | running | done | rejected | failed
        public String output = "";        // for KIND_RESULT
        public int exitCode = 0;

        public Msg() {
        }

        public Msg(String role, String text) {
            this.role = role;
            this.text = text;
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
            return m;
        }
    }

    private static final Pattern RUN_BLOCK = Pattern.compile(
            "```(?:run|bash|sh|shell|term|terminal)\\s*\\r?\\n([\\s\\S]*?)```",
            Pattern.CASE_INSENSITIVE);

    /** Every ```run fenced block in the model answer, one command per block, trimmed. */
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

    /** The answer with the run blocks removed, for the chat bubble. */
    public static String stripBlocks(String answer) {
        if (answer == null) return "";
        return RUN_BLOCK.matcher(answer).replaceAll("").trim();
    }

    public static JSONArray toApiMessages(List<Msg> msgs, String systemPrompt) {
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
                    o.put("content", "نتيجة الأمر:\n```\n" + clip(m.output, 6000)
                            + "\n```\nexit code: " + m.exitCode);
                } else if (KIND_ERROR.equals(m.kind)) {
                    o.put("role", "user");
                    o.put("content", "خطأ: " + clip(m.text, 1000));
                } else {
                    o.put("role", "assistant".equals(m.role) ? "assistant" : "user");
                    o.put("content", m.text);
                }
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        return arr;
    }

    public static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "\n… (مقطوع)";
    }
}
