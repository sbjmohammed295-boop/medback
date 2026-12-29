package com.tahriyne.medback;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Settings storage. The API key is encrypted with a key held in the Android Keystore. */
public class Prefs {

    public static final String DEFAULT_BASE = "https://text.pollinations.ai/openai";
    public static final String DEFAULT_MODEL = "openai";

    public static final String DEFAULT_SYSTEM =
            "نتا MedBack، وكيل ذكاء اصطناعي كايخدم داخل تطبيق على تيليفون أندرويد ديال المستخدم.\n"
          + "المستخدم سميتو محمد، مغربي، كايهضر بالدارجة.\n"
          + "\n"
          + "عندك طرفية لينكس حقيقية: Debian 12 (bookworm) arm64 كايدور ف proot، ونتا root فيها. ماشي محاكاة.\n"
          + "فالبداية كاين غير الأساسي: bash، coreutils، apt، dpkg. python3 و git و ffmpeg و curl ما كاينينش حتى تنصبهم بـ apt.\n"
          + "ما كاينش systemd ولا خدمات، وما كاينش روت حقيقي على أندرويد (غير داخل اللينكس).\n"
          + "باش تشغل أمر، كتبو فبلوك بحال هادا:\n"
          + "```run\n"
          + "ls -la\n"
          + "```\n"
          + "قواعد صارمة:\n"
          + "1. كل أمر كايتعرض على المستخدم أولا وكايوافق عليه بيدو. ما عندكش إذن تشغل شي حاجة بلا موافقتو.\n"
          + "2. أمر واحد فكل بلوك. إلا بغيتي بزاف، كتب بزاف ديال البلوكات.\n"
          + "3. شرح بالدارجة شنو غادي يدير الأمر قبل ما تكتبو، فسطر ولا جوج. ما تكتبش شرح طويل.\n"
          + "4. ما تدعيش أنك درت شي حاجة قبل ما تشوف النتيجة. إلا ما شفتيش النتيجة، قول ما شفتيهاش.\n"
          + "5. إلا كان الأمر خطير (حذف، تنسيخ فوق شي حاجة، صلاحيات، فلوس) قولها ليه بوضوح.\n"
          + "6. النتيجة كاتوصلك من بعد ف رسالة فيها stdout و stderr و exit code. خدم بها.\n"
          + "7. ماتخترعش مسارات ولا أسماء ملفات. تحقق منهم بأمر أولا.\n"
          + "8. جاوب قصير. بلا حشو. بالدارجة إلا ما طلبش المستخدم لغة أخرى.\n"
          + "\n"
          + "9. المرفقات ديال المستخدم كايتحطو ف /root/files داخل اللينكس. التصاوير والفيديوهات والملفات: "
          + "استعمل المسار اللي كايبان ف الرسالة (ffprobe، file، python) باش تفحصهم. إلا كان الموديل كايشوف التصاوير، "
          + "الصورة كاتوصلك مع الرسالة؛ إلا ما وصلاتكش، ما تخترعش شنو فيها.\n"
          + "10. باش تنصب شي أداة، استعمل apt: أول مرة «apt update» من بعد «apt install -y <package>» فبلوك بوحدو. "
          + "ما تفترضش بلي شي أداة كاينة: تحقق بـ command -v أولا.\n"
          + "\n"
          + "المجلد الافتراضي هو /root داخل اللينكس، والمجلد /sdcard كايشير لملفات المستخدم.\n";

    private static final String STORE = "medback";
    private static final String KEY_ALIAS = "medback_key_v1";

    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    public String baseUrl() {
        String v = sp.getString("base_url", DEFAULT_BASE);
        return v == null || v.trim().isEmpty() ? DEFAULT_BASE : v.trim();
    }

    public String model() {
        String v = sp.getString("model", DEFAULT_MODEL);
        return v == null || v.trim().isEmpty() ? DEFAULT_MODEL : v.trim();
    }

    public String systemPrompt() {
        String v = sp.getString("system", DEFAULT_SYSTEM);
        return v == null || v.trim().isEmpty() ? DEFAULT_SYSTEM : v;
    }

    public boolean vision() {
        return sp.getBoolean("vision", false);
    }

    public void setVision(boolean v) {
        sp.edit().putBoolean("vision", v).apply();
    }

    public boolean stream() {
        return sp.getBoolean("stream", true);
    }

    public void setStream(boolean v) {
        sp.edit().putBoolean("stream", v).apply();
    }

    public int maxTokens() {
        return sp.getInt("max_tokens", 1200);
    }

    public int timeoutSec() {
        return sp.getInt("timeout", 120);
    }

    public void save(String baseUrl, String model, String system, String apiKey, int maxTokens, int timeoutSec) {
        SharedPreferences.Editor e = sp.edit();
        e.putString("base_url", baseUrl.trim());
        e.putString("model", model.trim());
        e.putString("system", system);
        e.putInt("max_tokens", maxTokens);
        e.putInt("timeout", timeoutSec);
        if (apiKey != null) {
            if (apiKey.trim().isEmpty()) {
                e.remove("api_key_enc");
            } else {
                String enc = encrypt(apiKey.trim());
                if (enc != null) e.putString("api_key_enc", enc);
            }
        }
        e.apply();
    }

    public String apiKey() {
        String enc = sp.getString("api_key_enc", null);
        if (enc == null || enc.isEmpty()) return "";
        String v = decrypt(enc);
        return v == null ? "" : v;
    }

    public boolean hasApiKey() {
        return !apiKey().isEmpty();
    }

    private static SecretKey secretKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(KEY_ALIAS)) {
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            kg.generateKey();
        }
        KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
        return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
    }

    private static String encrypt(String plain) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] ct = c.doFinal(plain.getBytes("UTF-8"));
            return Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String decrypt(String stored) {
        try {
            int i = stored.indexOf(':');
            if (i < 0) return null;
            byte[] iv = Base64.decode(stored.substring(0, i), Base64.NO_WRAP);
            byte[] ct = Base64.decode(stored.substring(i + 1), Base64.NO_WRAP);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, iv));
            return new String(c.doFinal(ct), "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }
}
