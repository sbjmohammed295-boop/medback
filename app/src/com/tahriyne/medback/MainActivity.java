package com.tahriyne.medback;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements Env.Listener {

    static final int C_BG = 0xFF0E1116;
    static final int C_CARD = 0xFF171C24;
    static final int C_TEXT = 0xFFE8EDF5;
    static final int C_DIM = 0xFF9AA6B8;
    static final int C_ACC = 0xFF4C8DFF;
    static final int C_USER = 0xFF1E3A5F;
    static final int C_ERR = 0xFFFF6B6B;
    static final int C_OK = 0xFF3DD68C;
    static final int C_WARN = 0xFFFFB020;

    Prefs prefs;
    Env env;
    final ArrayList<Protocol.Msg> msgs = new ArrayList<>();
    final Handler ui = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newSingleThreadExecutor();

    LinearLayout chatBox;
    ScrollView chatScroll;
    EditText input;
    Button sendBtn;
    LinearLayout termBox;
    ScrollView termScroll;
    EditText termInput;
    TextView statusLine;
    FrameLayout content;
    View tabChat, tabTerm, tabSettings;
    TextView btnChat, btnTerm, btnSettings;

    boolean busy = false;
    int tab = 0;

    // what the shell is currently running for
    static final int RUN_NONE = 0;
    static final int RUN_CHAT = 1;
    static final int RUN_TERM = 2;
    int runningFor = RUN_NONE;
    final StringBuilder runningOut = new StringBuilder();
    Protocol.Msg runningCard;

    final StringBuilder termLog = new StringBuilder();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        env = new Env(this);
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        buildUi();
        if (!env.ready()) {
            showSetup();
        } else {
            boot();
        }
    }

    void boot() {
        loadChat();
        if (msgs.isEmpty()) seed();
        rebuildChat();
        refreshStatus();
        env.start(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        env.stop();
    }

    // ---------------------------------------------------------------- UI

    int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    GradientDrawable round(int color, float radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable g = round(color, radiusDp);
        g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }

    TextView tv(String text, float size, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    Button button(String label, int bg, int fg) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(13);
        b.setTextColor(fg);
        b.setBackground(round(bg, 12));
        b.setAllCaps(false);
        return b;
    }

    void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(14), dp(10), dp(14), dp(8));
        TextView title = tv("MedBack", 20, C_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        statusLine = tv("", 11, C_DIM);
        header.addView(title);
        header.addView(statusLine);
        root.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // chat
        LinearLayout chatWrap = new LinearLayout(this);
        chatWrap.setOrientation(LinearLayout.VERTICAL);
        chatScroll = new ScrollView(this);
        chatBox = new LinearLayout(this);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        chatBox.setPadding(dp(10), dp(6), dp(10), dp(6));
        chatScroll.addView(chatBox);
        chatWrap.addView(chatScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setPadding(dp(8), dp(6), dp(8), dp(8));
        input = new EditText(this);
        input.setHint("كتب هنا…");
        input.setTextColor(C_TEXT);
        input.setHintTextColor(C_DIM);
        input.setTextSize(15);
        input.setBackground(round(C_CARD, 12));
        input.setPadding(dp(12), dp(8), dp(12), dp(8));
        input.setMaxLines(5);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        inputRow.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sendBtn = button("صيفط", C_ACC, Color.WHITE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(dp(6), 0, 0, 0);
        inputRow.addView(sendBtn, slp);
        chatWrap.addView(inputRow);
        content.addView(chatWrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabChat = chatWrap;

        // terminal
        LinearLayout termWrap = new LinearLayout(this);
        termWrap.setOrientation(LinearLayout.VERTICAL);
        termScroll = new ScrollView(this);
        termBox = new LinearLayout(this);
        termBox.setOrientation(LinearLayout.VERTICAL);
        termBox.setPadding(dp(10), dp(6), dp(10), dp(6));
        termScroll.addView(termBox);
        termWrap.addView(termScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout termRow = new LinearLayout(this);
        termRow.setOrientation(LinearLayout.HORIZONTAL);
        termRow.setPadding(dp(8), dp(6), dp(8), dp(8));
        termInput = new EditText(this);
        termInput.setHint("أمر… (bash داخل التطبيق)");
        termInput.setTextColor(C_TEXT);
        termInput.setHintTextColor(C_DIM);
        termInput.setTextSize(14);
        termInput.setTypeface(Typeface.MONOSPACE);
        termInput.setBackground(round(C_CARD, 12));
        termInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        termInput.setMaxLines(4);
        termRow.addView(termInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button runBtn = button("شغّل", C_ACC, Color.WHITE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(dp(6), 0, 0, 0);
        termRow.addView(runBtn, rlp);
        Button stopBtn = button("إيقاف", C_CARD, C_ERR);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.setMargins(dp(6), 0, 0, 0);
        termRow.addView(stopBtn, stlp);
        termWrap.addView(termRow);
        content.addView(termWrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabTerm = termWrap;

        // settings
        ScrollView setScroll = new ScrollView(this);
        LinearLayout setBox = new LinearLayout(this);
        setBox.setOrientation(LinearLayout.VERTICAL);
        setBox.setPadding(dp(14), dp(10), dp(14), dp(24));
        buildSettings(setBox);
        setScroll.addView(setBox);
        content.addView(setScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabSettings = setScroll;

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xFF11161D);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        btnChat = tabButton("💬 المحادثة");
        btnTerm = tabButton("⌨️ الطرفية");
        btnSettings = tabButton("⚙️ الإعدادات");
        bar.addView(btnChat, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(btnTerm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(btnSettings, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        showTab(0);

        sendBtn.setOnClickListener(v -> onSend());
        runBtn.setOnClickListener(v -> onTerminalRun());
        stopBtn.setOnClickListener(v -> {
            env.stop();
            appendTerm("\n[توقفت. كتب أي حاجة وأنا كنعاود نشغل الطرفية.]\n\n");
            env.start(this);
        });
        btnChat.setOnClickListener(v -> showTab(0));
        btnTerm.setOnClickListener(v -> showTab(1));
        btnSettings.setOnClickListener(v -> showTab(2));
    }

    TextView tabButton(String label) {
        TextView t = tv(label, 13, C_DIM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, dp(8));
        return t;
    }

    void showTab(int i) {
        tab = i;
        tabChat.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        tabTerm.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
        tabSettings.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
        btnChat.setTextColor(i == 0 ? C_TEXT : C_DIM);
        btnTerm.setTextColor(i == 1 ? C_TEXT : C_DIM);
        btnSettings.setTextColor(i == 2 ? C_TEXT : C_DIM);
    }

    void refreshStatus() {
        String t = "الموديل: " + prefs.model();
        t += env.alive() ? "  •  لينكس: خدام" : "  •  لينكس: واقف";
        if (!prefs.hasApiKey()) t += "  •  بلا مفتاح (موديل مجاني)";
        statusLine.setText(t);
    }

    // ---------------------------------------------------------------- first run

    void showSetup() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(22), dp(22), dp(22), dp(22));
        box.setBackgroundColor(C_BG);

        TextView title = tv("كانجهزو لينكس ديالك", 20, C_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView info = tv(
                "هادي مرة وحدة. التطبيق فيه لينكس صغير (Debian) مدموج فيه، وغادي يتفك فالتخزين الداخلي ديال التطبيق.\n\n"
                        + "الحجم بعد التفكيك: حوالي 85 ميغا. الوقت: من 20 لـ60 ثانية على تيليفون عادي.\n\n"
                        + "ما كايتطلبش روت، وما كايتطلبش حتى تطبيق آخر. خاصك غير تسنى.",
                13, C_DIM);
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, dp(12), 0, dp(16));
        box.addView(info);

        final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        box.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)));

        final TextView status = tv("كانبدا…", 12, C_ACC);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(12), 0, 0);
        box.addView(status);

        final Button retry = button("عاود المحاولة", C_ACC, Color.WHITE);
        retry.setVisibility(View.GONE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, dp(16), 0, 0);
        rlp.gravity = Gravity.CENTER;
        box.addView(retry, rlp);

        content.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        retry.setOnClickListener(v -> {
            retry.setVisibility(View.GONE);
            bar.setProgress(0);
            status.setText("كانبدا…");
            startUnpack(bar, status, retry);
        });
        startUnpack(bar, status, retry);
    }

    void startUnpack(final ProgressBar bar, final TextView status, final Button retry) {
        io.execute(() -> {
            env.unpack(new Env.Progress() {
                long lastUi = 0;

                @Override
                public void onProgress(int pct, int files, String current) {
                    long now = System.currentTimeMillis();
                    if (now - lastUi < 120) return;
                    lastUi = now;
                    ui.post(() -> {
                        bar.setProgress(pct);
                        status.setText(pct + "%  •  " + files + " ملف");
                    });
                }

                @Override
                public void onDone(boolean ok, String error, int files, int failures) {
                    ui.post(() -> {
                        if (!ok) {
                            bar.setProgress(0);
                            status.setTextColor(C_ERR);
                            status.setText("فشل التفكيك: " + error);
                            retry.setVisibility(View.VISIBLE);
                            return;
                        }
                        bar.setProgress(100);
                        status.setTextColor(C_OK);
                        status.setText("واجد. " + files + " ملف" + (failures > 0 ? " (" + failures + " تحذير)" : ""));
                        ui.postDelayed(() -> {
                            content.removeViewAt(content.getChildCount() - 1);
                            boot();
                            showTab(0);
                        }, 600);
                    });
                }
            });
        });
    }

    // ---------------------------------------------------------------- settings

    EditText fBase, fModel, fKey, fSystem, fMax, fTimeout;

    void buildSettings(LinearLayout box) {
        box.addView(sectionTitle("الاتصال بالموديل"));
        box.addView(label("الرابط الكامل (OpenAI-compatible)"));
        fBase = field(prefs.baseUrl(), InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(fBase);

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        presets.addView(presetChip("مجاني", "https://text.pollinations.ai/openai", fBase));
        presets.addView(presetChip("OpenRouter", "https://openrouter.ai/api/v1/chat/completions", fBase));
        presets.addView(presetChip("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", fBase));
        presets.addView(presetChip("DeepSeek", "https://api.deepseek.com/chat/completions", fBase));
        box.addView(presets);

        box.addView(label("اسم الموديل"));
        fModel = field(prefs.model(), InputType.TYPE_CLASS_TEXT);
        box.addView(fModel);
        box.addView(label("المفتاح (خليه خاوي باش تخدم بالموديل المجاني)"));
        fKey = field("", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fKey.setHint(prefs.hasApiKey() ? "مفتاح محفوظ — كتب واحد جديد باش تبدلو" : "sk-…");
        box.addView(fKey);
        box.addView(label("أقصى عدد توكنز"));
        fMax = field(String.valueOf(prefs.maxTokens()), InputType.TYPE_CLASS_NUMBER);
        box.addView(fMax);
        box.addView(label("مدة الانتظار (ثانية)"));
        fTimeout = field(String.valueOf(prefs.timeoutSec()), InputType.TYPE_CLASS_NUMBER);
        box.addView(fTimeout);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button save = button("حفظ", C_ACC, Color.WHITE);
        row.addView(save);
        Button test = button("جرّب الاتصال", C_CARD, C_TEXT);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(dp(8), 0, 0, 0);
        row.addView(test, tlp);
        box.addView(row);

        box.addView(sectionTitle("نموذج التعليمات (System prompt)"));
        fSystem = field(prefs.systemPrompt(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        fSystem.setMinLines(6);
        fSystem.setTextSize(12);
        box.addView(fSystem);

        box.addView(sectionTitle("اللينكس اللي داخل التطبيق"));
        box.addView(tv(
                "هاد لينكس معزول داخل التطبيق: Debian arm64 كايدور بـ proot. ماشي روت حقيقي، وماشي نظام كامل.\n\n"
                        + "• كايخدم: bash، apt، python، git، ffmpeg، وأي حاجة عادية.\n"
                        + "• ما كايخدمش: systemd والخدمات النظامية، تحميل kernel modules، وأي حاجة كاتحتاج روت حقيقي أو أجهزة.\n"
                        + "• المجلد /sdcard داخل اللينكس: بلا أي إذن كايبان مجلد خاص بالتطبيق "
                        + "(Android/data/com.tahriyne.medback/files/shared). إلا عطيتي صلاحية الملفات، كايولي التخزين الحقيقي ديال التيليفون.\n"
                        + "• كولشي كايبقى فالتخزين الداخلي ديال التطبيق. إلا مسحت التطبيق، كايمشي معاه.",
                12, C_DIM));

        LinearLayout erow = new LinearLayout(this);
        erow.setOrientation(LinearLayout.HORIZONTAL);
        Button restart = button("إعادة تشغيل الطرفية", C_CARD, C_TEXT);
        erow.addView(restart);
        Button reinstall = button("إعادة تنصيب البيئة", C_CARD, C_WARN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(dp(8), 0, 0, 0);
        erow.addView(reinstall, ilp);
        box.addView(erow);

        LinearLayout frow = new LinearLayout(this);
        frow.setOrientation(LinearLayout.HORIZONTAL);
        Button files = button("صلاحية الملفات (اختياري)", C_CARD, C_TEXT);
        frow.addView(files);
        Button where = button("وين /sdcard؟", C_CARD, C_DIM);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.setMargins(dp(8), 0, 0, 0);
        frow.addView(where, wlp);
        box.addView(frow);

        files.setOnClickListener(v -> askFiles());
        where.setOnClickListener(v -> toast(env.realStorage()
                ? "/sdcard = التخزين الحقيقي ديال التيليفون"
                : "/sdcard = مجلد خاص بالتطبيق (بلا صلاحية)"));

        box.addView(tv("\nMedBack 0.2.0 — لينكس مدموج، وكل أمر كايتعرض عليك قبل التنفيذ.", 11, C_DIM));

        save.setOnClickListener(v -> {
            int max = parseInt(fMax.getText().toString(), 1200);
            int to = parseInt(fTimeout.getText().toString(), 120);
            String key = fKey.getText().toString();
            prefs.save(fBase.getText().toString(), fModel.getText().toString(),
                    fSystem.getText().toString(), key.isEmpty() ? null : key, max, to);
            fKey.setText("");
            fKey.setHint(prefs.hasApiKey() ? "مفتاح محفوظ" : "sk-…");
            refreshStatus();
            toast("تحفظ");
        });

        test.setOnClickListener(v -> {
            toast("كانجرب…");
            io.execute(() -> {
                JSONArray a = new JSONArray();
                try {
                    JSONObject o = new JSONObject();
                    o.put("role", "user");
                    o.put("content", "Reply with the single word: OK");
                    a.put(o);
                } catch (Exception ignored) {
                }
                Llm.Reply r = Llm.chat(prefs.baseUrl(), prefs.apiKey(), prefs.model(), a, 20, 45);
                ui.post(() -> {
                    if (r.ok) toast("الاتصال مزيان: " + Llm.clip(r.text.trim(), 60));
                    else toast("فشل: " + Llm.clip(r.error, 220));
                });
            });
        });

        restart.setOnClickListener(v -> {
            env.stop();
            appendTerm("\n[إعادة تشغيل…]\n\n");
            env.start(this);
            toast("كانعاود نشغل الطرفية");
        });

        reinstall.setOnClickListener(v -> {
            toast("غادي نمسح البيئة ونعاود نفكها");
            env.wipe();
            showSetup();
        });
    }

    void askFiles() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
                toast("عطي الصلاحية، من بعد دوس «إعادة تشغيل الطرفية».");
                return;
            } catch (Throwable ignored) {
            }
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                return;
            } catch (Throwable ignored) {
            }
            toast("ما قدرتش نفتح إعدادات الصلاحية");
        } else {
            requestPermissions(new String[]{
                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 9);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean ok = res.length > 0 && res[0] == 0;
        toast(ok ? "تعطات الصلاحية. دوس «إعادة تشغيل الطرفية»." : "الصلاحية ما تعطاتش.");
    }

    Button presetChip(String label, final String url, final EditText target) {
        Button b = button(label, C_CARD, C_TEXT);
        b.setTextSize(11);
        b.setOnClickListener(v -> {
            target.setText(url);
            toast("تحط الرابط. كتب اسم الموديل كما هو عند المزود.");
        });
        return b;
    }

    TextView sectionTitle(String s) {
        TextView t = tv(s, 14, C_ACC);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(18), 0, dp(4));
        return t;
    }

    TextView label(String s) {
        TextView t = tv(s, 12, C_DIM);
        t.setPadding(0, dp(8), 0, dp(2));
        return t;
    }

    EditText field(String value, int inputType) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextColor(C_TEXT);
        e.setTextSize(14);
        e.setInputType(inputType);
        e.setBackground(round(C_CARD, 10));
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        return e;
    }

    int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return def;
        }
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    // ---------------------------------------------------------------- chat render

    void rebuildChat() {
        if (chatBox == null) return;
        chatBox.removeAllViews();
        for (int i = 0; i < msgs.size(); i++) chatBox.addView(renderMsg(i));
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
        saveChat();
    }

    View renderMsg(final int index) {
        Protocol.Msg m = msgs.get(index);
        if (Protocol.KIND_CMD.equals(m.kind)) return cmdCard(index, m);
        if (Protocol.KIND_RESULT.equals(m.kind)) return resultCard(m);
        if (Protocol.KIND_ERROR.equals(m.kind)) {
            TextView t = tv(m.text, 13, C_ERR);
            t.setBackground(round(0xFF241416, 12, 0xFF4A2026, 1));
            t.setPadding(dp(12), dp(10), dp(12), dp(10));
            return wrap(t, false);
        }
        boolean user = "user".equals(m.role);
        TextView t = tv(m.text, 15, C_TEXT);
        t.setTextIsSelectable(true);
        t.setBackground(round(user ? C_USER : C_CARD, 14));
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        return wrap(t, user);
    }

    View wrap(View v, boolean end) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(end ? Gravity.END : Gravity.START);
        row.setPadding(0, dp(3), 0, dp(3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86);
        row.addView(v, lp);
        return row;
    }

    View cmdCard(final int index, Protocol.Msg m) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(C_CARD, 12, 0xFF2A3442, 1));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));

        TextView head = tv("أمر مقترح", 12, C_WARN);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(head);

        TextView code = tv(m.command, 13, C_TEXT);
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextIsSelectable(true);
        code.setPadding(0, dp(6), 0, dp(6));
        card.addView(code);

        if ("pending".equals(m.status)) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button run = smallButton("تشغيل", C_OK, Color.BLACK);
            Button edit = smallButton("تعديل", C_CARD, C_TEXT);
            Button no = smallButton("رفض", C_CARD, C_ERR);
            row.addView(run);
            row.addView(edit);
            row.addView(no);
            card.addView(row);

            run.setOnClickListener(v -> approve(index));
            edit.setOnClickListener(v -> startEdit(index, card, code));
            no.setOnClickListener(v -> {
                m.status = "rejected";
                Protocol.Msg res = new Protocol.Msg("user", "");
                res.kind = Protocol.KIND_RESULT;
                res.output = "(المستخدم رفض تنفيذ هاد الأمر)";
                res.exitCode = -1;
                msgs.add(res);
                rebuildChat();
                if (!hasPendingCmd()) callModel();
            });
        } else if ("running".equals(m.status)) {
            card.addView(tv("كايتنفذ…", 12, C_ACC));
        } else if ("rejected".equals(m.status)) {
            card.addView(tv("مرفوض — ما تنفذش.", 12, C_DIM));
        } else if ("done".equals(m.status)) {
            card.addView(tv("تنفذ ✓", 12, C_OK));
        } else {
            card.addView(tv("ما قدرتش نشغلو.", 12, C_ERR));
        }
        return wrap(card, false);
    }

    void startEdit(final int index, LinearLayout card, TextView code) {
        Protocol.Msg m = msgs.get(index);
        card.removeView(code);
        final EditText ed = new EditText(this);
        ed.setText(m.command);
        ed.setTextColor(C_TEXT);
        ed.setTypeface(Typeface.MONOSPACE);
        ed.setTextSize(13);
        ed.setBackground(round(0xFF0B0F14, 8));
        ed.setPadding(dp(8), dp(8), dp(8), dp(8));
        ed.setMaxLines(8);
        card.addView(ed, 1);
        ed.requestFocus();
        toast("عدّل الأمر، من بعد دوس «حفظ التعديل».");
        Button apply = smallButton("حفظ التعديل", C_ACC, Color.WHITE);
        apply.setOnClickListener(v -> {
            String c = ed.getText().toString().trim();
            if (c.isEmpty()) {
                toast("الأمر خاوي");
                return;
            }
            m.command = c;
            rebuildChat();
        });
        card.addView(apply);
    }

    Button smallButton(String label, int bg, int fg) {
        Button b = button(label, bg, fg);
        b.setTextSize(12);
        b.setPadding(dp(10), dp(4), dp(10), dp(4));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(6), 0);
        b.setLayoutParams(lp);
        return b;
    }

    View resultCard(Protocol.Msg m) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(0xFF0B0F14, 12, 0xFF22303F, 1));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView head = tv("النتيجة · exit " + m.exitCode, 11, m.exitCode == 0 ? C_OK : C_ERR);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(head);
        TextView out = tv(m.output, 12, 0xFFC8D3E0);
        out.setTypeface(Typeface.MONOSPACE);
        out.setTextIsSelectable(true);
        out.setPadding(0, dp(6), 0, 0);
        card.addView(out);
        return wrap(card, false);
    }

    // ---------------------------------------------------------------- agent loop

    void onSend() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        if (busy) {
            toast("تسنى شوية، الموديل باقي كايجاوب");
            return;
        }
        input.setText("");
        msgs.add(new Protocol.Msg("user", text));
        rebuildChat();
        callModel();
    }

    void callModel() {
        if (busy) return;
        busy = true;
        sendBtn.setEnabled(false);
        sendBtn.setText("…");
        final JSONArray api = Protocol.toApiMessages(msgs, prefs.systemPrompt());
        final String base = prefs.baseUrl();
        final String key = prefs.apiKey();
        final String model = prefs.model();
        final int maxTokens = prefs.maxTokens();
        final int timeout = prefs.timeoutSec();
        io.execute(() -> {
            final Llm.Reply r = Llm.chat(base, key, model, api, maxTokens, timeout);
            ui.post(() -> {
                busy = false;
                sendBtn.setEnabled(true);
                sendBtn.setText("صيفط");
                if (!r.ok) {
                    addError(r.error);
                    rebuildChat();
                    return;
                }
                String answer = r.text;
                List<String> cmds = Protocol.extractCommands(answer);
                String bubble = Protocol.stripBlocks(answer);
                if (!bubble.isEmpty()) {
                    msgs.add(new Protocol.Msg("assistant", bubble));
                } else if (cmds.isEmpty()) {
                    msgs.add(new Protocol.Msg("assistant", answer));
                }
                for (String c : cmds) {
                    Protocol.Msg m = new Protocol.Msg("assistant", "");
                    m.kind = Protocol.KIND_CMD;
                    m.command = c;
                    m.status = "pending";
                    msgs.add(m);
                }
                rebuildChat();
            });
        });
    }

    /**
     * The only way a command ever runs: the user taps تشغيل on the card.
     *
     * Do not add a "run without asking" setting, a trusted mode, or an auto-approve path here,
     * in any future version. The command text comes from a model, and on the free keyless provider
     * the prompt can be shaped by text that lands in the chat. An auto-run switch would be a hole
     * we built ourselves. See the Rules section in README.md.
     */
    void approve(final int index) {
        final Protocol.Msg m = msgs.get(index);
        if (!"pending".equals(m.status)) return;
        if (env.busy()) {
            toast("كاين أمر باقي كايدور. تسنى ولا دوس «إيقاف».");
            return;
        }
        if (!env.alive()) {
            m.status = "failed";
            addError("الطرفية ماشي خدامة. دوز لتاب الطرفية ودوس «إيقاف» باش نعاود نشغلها.");
            rebuildChat();
            return;
        }
        m.status = "running";
        runningCard = m;
        runningOut.setLength(0);
        runningFor = RUN_CHAT;
        appendTerm("$ " + m.command + "\n");
        rebuildChat();
        try {
            env.exec(m.command);
        } catch (Throwable t) {
            runningFor = RUN_NONE;
            m.status = "failed";
            addError("ما قدرتش نشغل الأمر: " + t.getMessage());
            rebuildChat();
            return;
        }
        ui.postDelayed(() -> {
            if (runningFor == RUN_CHAT && runningCard == m) {
                runningFor = RUN_NONE;
                m.status = "failed";
                addError("الأمر طوّل بزاف (أكثر من 5 دقايق). دوز لتاب الطرفية ودوس «إيقاف» إلا بغيتي تحبسو.");
                rebuildChat();
            }
        }, 300000);
    }

    void addError(String text) {
        Protocol.Msg e = new Protocol.Msg("assistant", text);
        e.kind = Protocol.KIND_ERROR;
        msgs.add(e);
    }

    boolean hasPendingCmd() {
        for (Protocol.Msg m : msgs) {
            if (Protocol.KIND_CMD.equals(m.kind) && ("pending".equals(m.status) || "running".equals(m.status))) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- shell events

    @Override
    public void onOutput(String text) {
        ui.post(() -> {
            appendTerm(text);
            if (runningFor == RUN_CHAT) {
                runningOut.append(text);
                if (runningOut.length() > 60000) {
                    runningOut.delete(0, runningOut.length() - 60000);
                }
            }
        });
    }

    @Override
    public void onExit(int code) {
        ui.post(() -> {
            if (runningFor == RUN_CHAT && runningCard != null) {
                Protocol.Msg card = runningCard;
                card.status = "done";
                runningCard = null;
                runningFor = RUN_NONE;
                Protocol.Msg res = new Protocol.Msg("user", "");
                res.kind = Protocol.KIND_RESULT;
                String out = runningOut.toString().trim();
                res.output = out.isEmpty() ? "(بلا خرج)" : out;
                res.exitCode = code;
                runningOut.setLength(0);
                msgs.add(res);
                rebuildChat();
                if (!hasPendingCmd()) callModel();
            } else {
                appendTerm("\n[exit " + code + "]\n");
            }
        });
    }

    @Override
    public void onDead(String reason) {
        ui.post(() -> {
            refreshStatus();
            appendTerm("\n[" + reason + "]\n");
            boolean lastIsSame = !msgs.isEmpty()
                    && Protocol.KIND_ERROR.equals(msgs.get(msgs.size() - 1).kind)
                    && reason.equals(msgs.get(msgs.size() - 1).text);
            if (!lastIsSame && runningFor == RUN_NONE) {
                addError(reason + "\nدوز لتاب الطرفية ودوس «إيقاف» باش نعاود نشغل اللينكس.");
                rebuildChat();
            }
            if (runningFor == RUN_CHAT && runningCard != null) {
                runningCard.status = "failed";
                runningCard = null;
                runningFor = RUN_NONE;
                addError("الطرفية تسدات والأمر ما كملش. دوز لتاب الطرفية ودوس «إيقاف» باش نعاود نشغلها.");
                rebuildChat();
            }
        });
    }

    // ---------------------------------------------------------------- terminal tab

    boolean renderPending = false;

    void appendTerm(String s) {
        termLog.append(s);
        if (termLog.length() > 200000) termLog.delete(0, termLog.length() - 200000);
        if (renderPending) return;
        renderPending = true;
        ui.postDelayed(() -> {
            renderPending = false;
            renderTerminal();
        }, 90);
    }

    void renderTerminal() {
        if (termBox == null) return;
        termBox.removeAllViews();
        TextView t = tv(termLog.toString(), 12, 0xFFC8D3E0);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        termBox.addView(t);
        termScroll.post(() -> termScroll.fullScroll(View.FOCUS_DOWN));
    }

    void onTerminalRun() {
        final String cmd = termInput.getText().toString().trim();
        if (cmd.isEmpty()) return;
        if (!env.alive()) {
            appendTerm("[الطرفية واقفة، كانعاود نشغلها…]\n");
            env.start(this);
            return;
        }
        if (env.busy()) {
            toast("كاين أمر باقي كايدور");
            return;
        }
        termInput.setText("");
        appendTerm("$ " + cmd + "\n");
        runningFor = RUN_TERM;
        try {
            env.exec(cmd);
        } catch (Throwable t) {
            runningFor = RUN_NONE;
            appendTerm("خطأ: " + t.getMessage() + "\n");
        }
    }

    // ---------------------------------------------------------------- persistence

    File chatFile() {
        return new File(getFilesDir(), "chat.json");
    }

    void saveChat() {
        final JSONArray arr = new JSONArray();
        for (Protocol.Msg m : msgs) arr.put(m.toJson());
        io.execute(() -> {
            try {
                FileOutputStream f = new FileOutputStream(chatFile());
                f.write(arr.toString().getBytes("UTF-8"));
                f.close();
            } catch (Throwable ignored) {
            }
        });
    }

    void loadChat() {
        try {
            File f = chatFile();
            if (!f.exists()) return;
            FileInputStream in = new FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int n = in.read(buf);
            in.close();
            String s = new String(buf, 0, Math.max(0, n), "UTF-8");
            JSONArray arr = new JSONArray(s);
            msgs.clear();
            for (int i = 0; i < arr.length(); i++) {
                Protocol.Msg m = Protocol.Msg.fromJson(arr.getJSONObject(i));
                if (Protocol.KIND_CMD.equals(m.kind) && ("running".equals(m.status) || "pending".equals(m.status))) {
                    m.status = "failed";
                }
                msgs.add(m);
            }
        } catch (Throwable ignored) {
        }
    }

    void seed() {
        msgs.add(new Protocol.Msg("assistant",
                "أهلا محمد. أنا MedBack، واللينكس ديالك دابا داخل التطبيق، ماشي تطبيق آخر.\n\n"
                        + "عندك Debian صغير كايدور بـ proot: bash، apt، python، git، ffmpeg. كل أمر كنقترحو كايبان ليك هنا، "
                        + "وما كايتنفذش حتى تدوس «تشغيل».\n\n"
                        + "دابا كاتخدم بالموديل المجاني بلا مفتاح. منين بغيتي تحط المفتاح ديالك (أي مزود متوافق مع OpenAI) دير من الإعدادات.\n\n"
                        + "كتب ليا شنو بغيتي نديرو، ولا دوز لتاب الطرفية وكتب الأوامر بيدك."));
    }
}
