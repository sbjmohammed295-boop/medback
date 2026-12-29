package com.tahriyne.medback;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Minimal OpenAI-compatible chat client. Works with any base URL that speaks /chat/completions. */
public class Llm {

    private static volatile HttpURLConnection active;

    /** Aborts the request in flight; the reader thread turns it into an error callback. */
    public static void cancel() {
        try {
            HttpURLConnection c = active;
            if (c != null) c.disconnect();
        } catch (Throwable ignored) {
        }
    }

    public static class Reply {
        public String text = "";
        public String error = null;
        public boolean ok = false;
    }

    public interface StreamCb {
        /** Called on the network thread for every chunk of text. */
        void onDelta(String text);

        /** Called once at the end: either the full text, or the error. */
        void onDone(String fullText, String error, boolean streamed);
    }

    /**
     * Streams when the provider supports it, falls back to one JSON reply when it does not.
     * Never throws: errors land in the callback.
     */
    public static void chatStream(final String baseUrl, final String apiKey, final String model,
                                  final JSONArray messages, final int maxTokens, final int timeoutSec,
                                  final boolean wantStream, final StreamCb cb) {
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("messages", messages);
            body.put("max_tokens", maxTokens);
            body.put("stream", wantStream);

            URL u = new URL(baseUrl);
            c = (HttpURLConnection) u.openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(20000);
            c.setReadTimeout(Math.max(30, timeoutSec) * 1000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Accept", wantStream ? "text/event-stream, application/json" : "application/json");
            active = c;
            if (apiKey != null && !apiKey.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + apiKey);

            byte[] out = body.toString().getBytes("UTF-8");
            c.setFixedLengthStreamingMode(out.length);
            OutputStream os = c.getOutputStream();
            os.write(out);
            os.flush();
            os.close();

            int code = c.getResponseCode();
            String ctype = c.getContentType() == null ? "" : c.getContentType().toLowerCase();
            if (code < 200 || code >= 300) {
                String raw = readAll(c.getErrorStream());
                cb.onDone(null, friendlyError(code, raw), false);
                return;
            }

            if (ctype.contains("event-stream")) {
                StringBuilder full = new StringBuilder();
                Sse.read(new java.io.InputStreamReader(c.getInputStream(), "UTF-8"), delta -> {
                    full.append(delta);
                    cb.onDelta(delta);
                });
                String text = full.toString();
                if (text.trim().isEmpty()) {
                    cb.onDone(null, "المزود رجّع stream خاوي. جرب بلا streaming من الإعدادات.", true);
                } else {
                    cb.onDone(text, null, true);
                }
                return;
            }

            String raw = readAll(c.getInputStream());
            Reply r = parseReply(raw);
            if (!r.ok) {
                cb.onDone(null, r.error, false);
            } else {
                cb.onDelta(r.text);
                cb.onDone(r.text, null, false);
            }
        } catch (Throwable t) {
            cb.onDone(null, t.getClass().getSimpleName() + ": " + String.valueOf(t.getMessage()), false);
        } finally {
            if (active == c) active = null;
            if (c != null) c.disconnect();
        }
    }

    public static Reply chat(String baseUrl, String apiKey, String model, JSONArray messages,
                             int maxTokens, int timeoutSec) {
        Reply r = new Reply();
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("messages", messages);
            body.put("max_tokens", maxTokens);
            body.put("stream", false);

            URL u = new URL(baseUrl);
            c = (HttpURLConnection) u.openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(20000);
            c.setReadTimeout(Math.max(30, timeoutSec) * 1000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Accept", "application/json");
            if (apiKey != null && !apiKey.isEmpty()) {
                c.setRequestProperty("Authorization", "Bearer " + apiKey);
            }

            byte[] out = body.toString().getBytes("UTF-8");
            c.setFixedLengthStreamingMode(out.length);
            OutputStream os = c.getOutputStream();
            os.write(out);
            os.flush();
            os.close();

            int code = c.getResponseCode();
            InputStream is = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
            String raw = readAll(is);

            if (code < 200 || code >= 300) {
                r.error = friendlyError(code, raw);
                return r;
            }

            return parseReply(raw);
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + String.valueOf(t.getMessage())
                    + "\n\nتحقق من الرابط ومن الشبكة. الرابط خاصو يكون كامل، بحال https://example.com/v1/chat/completions";
            return r;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Parses a full (non-streamed) chat completion body. */
    public static Reply parseReply(String raw) {
        Reply r = new Reply();
        try {
            JSONObject jo = new JSONObject(raw);
            if (jo.has("error") && !jo.isNull("error")) {
                r.error = "الخدمة رجّعت خطأ:\n" + clip(String.valueOf(jo.get("error")), 700);
                return r;
            }
            JSONArray choices = jo.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                r.error = "الجواب ما فيهش choices. الرد الخام:\n" + clip(raw, 700);
                return r;
            }
            JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
            if (msg == null) {
                r.error = "الجواب ما فيهش message. الرد الخام:\n" + clip(raw, 700);
                return r;
            }
            String text = "";
            Object content = msg.opt("content");
            if (content instanceof String) {
                text = (String) content;
            } else if (content instanceof JSONArray) {
                JSONArray arr = (JSONArray) content;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < arr.length(); i++) {
                    Object part = arr.opt(i);
                    if (part instanceof JSONObject) {
                        Object t = ((JSONObject) part).opt("text");
                        if (t instanceof String) sb.append((String) t);
                    }
                }
                text = sb.toString();
            }
            if (text.trim().isEmpty()) {
                Object refusal = msg.opt("refusal");
                if (refusal instanceof String && !((String) refusal).isEmpty()) {
                    r.error = "الموديل رفض: " + refusal;
                    return r;
                }
                r.error = "الموديل رجّع جواب خاوي. يمكن الموديل غلط ولا ما عندوش حق الوصول.";
                return r;
            }
            r.text = text;
            r.ok = true;
            return r;
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + String.valueOf(t.getMessage())
                    + "\n\nتحقق من الرابط ومن الشبكة. الرابط خاصو يكون كامل، بحال https://example.com/v1/chat/completions";
            return r;
        }
    }

    /** Turns provider errors into something the user can act on. */
    static String friendlyError(int code, String raw) {
        String msg = "";
        try {
            JSONObject o = new JSONObject(raw);
            Object e = o.opt("error");
            if (e instanceof JSONObject) {
                msg = ((JSONObject) e).optString("message", "");
            } else if (e instanceof String) {
                msg = (String) e;
            }
            if (msg.isEmpty()) msg = o.optString("message", "");
        } catch (Throwable ignored) {
        }
        String low = msg.toLowerCase();
        if (low.contains("free limit") || low.contains("free_limit")) {
            return "الموديل المجاني وصل للحد ديالو.\n"
                    + "• الحد: جواب واحد كل 45 ثانية، و100 جواب فالنهار لكل شبكة.\n"
                    + "• تسنى شوية وعاود، ولا حط المفتاح ديالك من الإعدادات باش تخدم بلا حدود.";
        }
        if (code == 401 || low.contains("invalid api key") || low.contains("unauthorized")) {
            return "المفتاح ما تقبلش (401). تحقق من المفتاح ومن المزود." + detail(msg);
        }
        if (code == 402) {
            return "الحساب بلا رصيد ولا الحد المجاني توصل (402)." + detail(msg);
        }
        if (code == 404) {
            return "الرابط ولا الموديل ما تلقاش (404). تحقق من الرابط الكامل ومن اسم الموديل." + detail(msg);
        }
        if (code == 429) {
            return "الموديل المجاني ديال zen ما بقاش كايقبل الطلبات دابا (429).\n"
                    + "هادشي ماشي خطأ فالتطبيق: الحد ديال zen توصل.\n\n"
                    + "الحل اللي كايخدم: نصب opencode داخل اللينكس — مجاني، بلا مفتاح، وكايخدم محلي فالتيليفون. "
                    + "دوس على «نصب opencode» فالأسفل، ومن بعد كل جواب كايجي من التيليفون بلا ما تسنى حد.";
        }
        if (code >= 500) {
            return "المزود عندو مشكل دابا (" + code + "). عاود من بعد." + detail(msg);
        }
        return "HTTP " + code + detail(msg) + "\n" + clip(raw, 500);
    }

    private static String detail(String msg) {
        return msg.isEmpty() ? "" : "\n" + clip(msg, 300);
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
        is.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    public static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "\n… (مقطوع)";
    }
}
