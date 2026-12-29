package com.tahriyne.medback;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;

/** Server-sent events reader for OpenAI-compatible streaming replies. Pure Java, testable. */
public class Sse {

    public interface Sink {
        void onDelta(String text);
    }

    /**
     * Reads the stream until [DONE] or the end of the body.
     * @return the full text; empty when the stream carried no text
     */
    public static String read(Reader in, Sink sink) throws IOException {
        BufferedReader r = new BufferedReader(in);
        StringBuilder full = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isEmpty()) continue;
            if (line.startsWith(":")) continue;               // comment / keep-alive
            if (!line.startsWith("data:")) continue;          // event: / id: / retry:
            String payload = line.substring(5).trim();
            if (payload.isEmpty()) continue;
            if ("[DONE]".equals(payload)) break;
            String delta = deltaOf(payload);
            if (delta != null && !delta.isEmpty()) {
                full.append(delta);
                if (sink != null) sink.onDelta(delta);
            }
        }
        return full.toString();
    }

    /** Pulls the text out of one SSE payload, tolerating the shapes providers actually send. */
    public static String deltaOf(String payload) {
        try {
            JSONObject o = new JSONObject(payload);
            if (o.has("error") && !o.isNull("error")) return null;
            if (!o.has("choices")) return null;
            org.json.JSONArray ch = o.optJSONArray("choices");
            if (ch == null || ch.length() == 0) return null;
            JSONObject c = ch.optJSONObject(0);
            if (c == null) return null;
            JSONObject d = c.optJSONObject("delta");
            if (d != null) {
                Object content = d.opt("content");
                if (content instanceof String) return (String) content;
                if (content instanceof org.json.JSONArray) {
                    StringBuilder sb = new StringBuilder();
                    org.json.JSONArray arr = (org.json.JSONArray) content;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject part = arr.optJSONObject(i);
                        if (part != null) {
                            Object t = part.opt("text");
                            if (t instanceof String) sb.append((String) t);
                        }
                    }
                    return sb.toString();
                }
                return null;
            }
            JSONObject m = c.optJSONObject("message");
            if (m != null) {
                Object content = m.opt("content");
                if (content instanceof String) return (String) content;
            }
            Object text = c.opt("text");
            if (text instanceof String) return (String) text;
        } catch (Throwable ignored) {
        }
        return null;
    }
}
