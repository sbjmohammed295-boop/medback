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

    public static class Reply {
        public String text = "";
        public String error = null;
        public boolean ok = false;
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
        } finally {
            if (c != null) c.disconnect();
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
            return "الموديل المجاني وصل للحد: جواب واحد كل 45 ثانية لكل شبكة.\n"
                    + "تسنى شوية وعاود، ولا حط المفتاح ديالك من الإعدادات باش تخدم بلا حدود.";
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
            return "بزاف من الطلبات (429). تسنى شوية." + detail(msg);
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
