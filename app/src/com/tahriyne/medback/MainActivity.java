package com.tahriyne.medback;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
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

public class MainActivity extends Activity implements Env.Listener, ChatView.Host {

    static final int REQ_PICK = 101;
    static final int REQ_MIC = 102;

    Prefs prefs;
    Env env;
    Voice voice;
    ChatView chat;

    final ArrayList<Protocol.Msg> msgs = new ArrayList<>();
    final Handler ui = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newSingleThreadExecutor();

    ScrollView chatScroll;
    LinearLayout chatBox;
    LinearLayout chipsRow;
    android.widget.HorizontalScrollView chipsScroll;
    EditText input;
    Button sendBtn, micBtn, attachBtn;
    LinearLayout termBox;
    ScrollView termScroll;
    EditText termInput;
    TextView statusLine;
    FrameLayout content;
    View tabChat, tabTerm, tabSettings;
    TextView btnChat, btnTerm, btnSettings;

    JSONArray pending = new JSONArray();
    String pickKind = "file";
    boolean busy = false;
    boolean cancelled = false;
    int tab = 0;

    static final int RUN_NONE = 0;
    static final int RUN_CHAT = 1;
    static final int RUN_TERM = 2;
    int runningFor = RUN_NONE;
    final StringBuilder runningOut = new StringBuilder();

    /** One-shot capture of a command that is not a card (used to talk to a local opencode). */
    static class Capture {
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        final StringBuilder out = new StringBuilder();
        volatile int code = -1;
    }

    volatile Capture capture;
    Protocol.Msg runningCard;

    int streamIndex = -1;
    long lastStreamPaint = 0;
    boolean streamPaintQueued = false;

    final StringBuilder termLog = new StringBuilder();
    boolean renderPending = false;
    boolean probePending = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        env = new Env(this);
        voice = new Voice();
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        buildUi();
        if (!env.ready()) showSetup();
        else boot();
    }

    void boot() {
        loadChat();
        if (msgs.isEmpty()) seed();
        chat = new ChatView(this, chatBox, chatScroll, msgs, env.rootfsDir(), this);
        chat.rebuildAll();
        refreshStatus();
        if (env.start(this)) probe();
    }

    /** Proves the bundled Linux really runs, and turns a silent hang into a readable error. */
    void probe() {
        refreshStatus();
        probePending = true;
        try {
            env.exec("echo \"[MedBack] $(uname -s) $(uname -m) · Debian $(cat /etc/debian_version 2>/dev/null) · bash $BASH_VERSION\"; id -u; pwd");
        } catch (Throwable t) {
            probePending = false;
            return;
        }
        ui.postDelayed(() -> {
            if (!probePending) return;
            probePending = false;
            addError("اللينكس تحل ولكن ما جاوبش على الاختبار ف 30 ثانية. دوز لتاب الطرفية ودوس «إيقاف» باش نعاود نشغلو.");
            if (chat != null) chat.rebuildAll();
        }, 30000);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        env.stop();
        if (voice != null) voice.destroy();
    }

    int dp(float v) {
        return Ui.dp(this, v);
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
        b.setAllCaps(false);
        b.setBackground(Ui.round(bg, 12, this));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        return b;
    }

    void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.SURFACE);
        header.setPadding(dp(14), dp(10), dp(14), dp(10));

        TextView mark = tv("M", 15, Color.WHITE);
        mark.setTypeface(Typeface.DEFAULT_BOLD);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(Ui.round(Ui.ACCENT, 11, this));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(34), dp(34));
        mlp.setMargins(0, 0, dp(10), 0);
        header.addView(mark, mlp);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = tv("MedBack", 17, Ui.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        statusLine = tv("", 10.5f, Ui.DIM);
        titles.addView(title);
        titles.addView(statusLine);
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        root.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- chat
        LinearLayout chatWrap = new LinearLayout(this);
        chatWrap.setOrientation(LinearLayout.VERTICAL);
        chatScroll = new ScrollView(this);
        chatScroll.setClipToPadding(false);
        chatBox = new LinearLayout(this);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        chatBox.setPadding(dp(10), dp(8), dp(10), dp(10));
        chatScroll.addView(chatBox);
        chatWrap.addView(chatScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setPadding(dp(8), dp(4), dp(8), 0);
        chipsScroll = new android.widget.HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsScroll.addView(chipsRow);
        chipsScroll.setVisibility(View.GONE);
        chatWrap.addView(chipsScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.HORIZONTAL);
        composer.setGravity(Gravity.BOTTOM);
        composer.setBackgroundColor(Ui.SURFACE);
        composer.setPadding(dp(8), dp(8), dp(8), dp(8));

        attachBtn = iconButton("＋");
        attachBtn.setOnClickListener(v -> attachMenu());
        composer.addView(attachBtn);

        micBtn = iconButton("🎤");
        micBtn.setOnClickListener(v -> onMicTap());
        micBtn.setOnLongClickListener(v -> {
            onRecordToggle();
            return true;
        });
        composer.addView(micBtn);

        input = new EditText(this);
        input.setHint("كتب رسالة…");
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.DIM);
        input.setTextSize(15);
        input.setBackground(Ui.round(Ui.SURFACE_2, 18, this));
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        input.setMaxLines(6);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.setMargins(dp(6), 0, dp(6), 0);
        composer.addView(input, ilp);

        sendBtn = iconButton("➤");
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setBackground(Ui.round(Ui.ACCENT, 20, this));
        sendBtn.setOnClickListener(v -> onSend());
        composer.addView(sendBtn);

        chatWrap.addView(composer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(chatWrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabChat = chatWrap;

        // ---- terminal
        LinearLayout termWrap = new LinearLayout(this);
        termWrap.setOrientation(LinearLayout.VERTICAL);
        termScroll = new ScrollView(this);
        termBox = new LinearLayout(this);
        termBox.setOrientation(LinearLayout.VERTICAL);
        termBox.setPadding(dp(10), dp(8), dp(10), dp(8));
        termScroll.addView(termBox);
        termWrap.addView(termScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout termRow = new LinearLayout(this);
        termRow.setOrientation(LinearLayout.HORIZONTAL);
        termRow.setBackgroundColor(Ui.SURFACE);
        termRow.setPadding(dp(8), dp(8), dp(8), dp(8));
        termInput = new EditText(this);
        termInput.setHint("أمر… (bash داخل التطبيق)");
        termInput.setTextColor(Ui.TEXT);
        termInput.setHintTextColor(Ui.DIM);
        termInput.setTextSize(14);
        termInput.setTypeface(Typeface.MONOSPACE);
        termInput.setBackground(Ui.round(Ui.SURFACE_2, 14, this));
        termInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        termInput.setMaxLines(4);
        termRow.addView(termInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button runBtn = button("شغّل", Ui.ACCENT, Color.WHITE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        rlp.setMargins(dp(6), 0, 0, 0);
        termRow.addView(runBtn, rlp);
        Button stopBtn = button("إيقاف", Ui.SURFACE_2, Ui.ERR);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        stlp.setMargins(dp(6), 0, 0, 0);
        termRow.addView(stopBtn, stlp);
        termWrap.addView(termRow);
        content.addView(termWrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabTerm = termWrap;

        // ---- settings
        ScrollView setScroll = new ScrollView(this);
        LinearLayout setBox = new LinearLayout(this);
        setBox.setOrientation(LinearLayout.VERTICAL);
        setBox.setPadding(dp(14), dp(10), dp(14), dp(28));
        buildSettings(setBox);
        setScroll.addView(setBox);
        content.addView(setScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabSettings = setScroll;

        // ---- bottom bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xFF0E131A);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        btnChat = tabButton("المحادثة");
        btnTerm = tabButton("الطرفية");
        btnSettings = tabButton("الإعدادات");
        bar.addView(btnChat, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(btnTerm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(btnSettings, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        showTab(0);

        runBtn.setOnClickListener(v -> onTerminalRun());
        stopBtn.setOnClickListener(v -> {
            env.stop();
            appendTerm("\n[توقفت. كتب أي حاجة ونعاود نشغل الطرفية.]\n\n");
            env.start(this);
        });
        btnChat.setOnClickListener(v -> showTab(0));
        btnTerm.setOnClickListener(v -> showTab(1));
        btnSettings.setOnClickListener(v -> showTab(2));
    }

    Button iconButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(16);
        b.setTextColor(Ui.TEXT);
        b.setAllCaps(false);
        b.setBackground(Ui.round(Ui.SURFACE_2, 20, this));
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(42));
        lp.setMargins(dp(2), 0, dp(2), 0);
        b.setLayoutParams(lp);
        return b;
    }

    TextView tabButton(String label) {
        TextView t = tv(label, 12.5f, Ui.DIM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(9), 0, dp(9));
        return t;
    }

    void showTab(int i) {
        tab = i;
        tabChat.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        tabTerm.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
        tabSettings.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
        btnChat.setTextColor(i == 0 ? Ui.TEXT : Ui.DIM);
        btnTerm.setTextColor(i == 1 ? Ui.TEXT : Ui.DIM);
        btnSettings.setTextColor(i == 2 ? Ui.TEXT : Ui.DIM);
        btnChat.setTypeface(i == 0 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        btnTerm.setTypeface(i == 1 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        btnSettings.setTypeface(i == 2 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    void refreshStatus() {
        String t = prefs.model();
        t += env.alive() ? " · لينكس خدام" : " · لينكس واقف";
        t += prefs.hasApiKey() ? " · مفتاحك" : " · موديل مجاني";
        if (prefs.vision()) t += " · كايشوف التصاوير";
        statusLine.setText(t);
    }

    // ---------------------------------------------------------------- first run

    void showSetup() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(24), dp(24), dp(24), dp(24));
        box.setBackgroundColor(Ui.BG);

        TextView title = tv("كانجهزو لينكس ديالك", 21, Ui.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView info = tv(
                "هادي مرة وحدة. التطبيق فيه Debian صغير مدموج فيه، وغادي يتفك فالتخزين الداخلي ديال التطبيق.\n\n"
                        + "الحجم بعد التفكيك: حوالي 80 ميغا. الوقت: من 20 لـ60 ثانية.\n\n"
                        + "ما كايتطلبش روت، وما كايتطلبش حتى تطبيق آخر.",
                13, Ui.DIM);
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, dp(14), 0, dp(18));
        box.addView(info);

        final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        box.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)));

        final TextView status = tv("كانبدا…", 12, Ui.ACCENT);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(12), 0, 0);
        box.addView(status);

        final Button retry = button("عاود المحاولة", Ui.ACCENT, Color.WHITE);
        retry.setVisibility(View.GONE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, dp(18), 0, 0);
        rlp.gravity = Gravity.CENTER;
        box.addView(retry, rlp);

        content.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        retry.setOnClickListener(v -> {
            retry.setVisibility(View.GONE);
            bar.setProgress(0);
            status.setTextColor(Ui.ACCENT);
            status.setText("كانبدا…");
            startUnpack(bar, status, retry);
        });
        startUnpack(bar, status, retry);
    }

    void startUnpack(final ProgressBar bar, final TextView status, final Button retry) {
        io.execute(() -> env.unpack(new Env.Progress() {
            long lastUi = 0;

            @Override
            public void onProgress(int pct, int files, String current) {
                long now = System.currentTimeMillis();
                if (now - lastUi < 120) return;
                lastUi = now;
                ui.post(() -> {
                    bar.setProgress(pct);
                    status.setText(pct + "%  ·  " + files + " ملف");
                });
            }

            @Override
            public void onDone(boolean ok, String error, int files, int failures) {
                ui.post(() -> {
                    if (!ok) {
                        bar.setProgress(0);
                        status.setTextColor(Ui.ERR);
                        status.setText("فشل التفكيك: " + error);
                        retry.setVisibility(View.VISIBLE);
                        return;
                    }
                    bar.setProgress(100);
                    status.setTextColor(Ui.OK);
                    status.setText("واجد · " + files + " ملف" + (failures > 0 ? " (" + failures + " تحذير)" : ""));
                    ui.postDelayed(() -> {
                        if (content.getChildCount() > 3) content.removeViewAt(content.getChildCount() - 1);
                        boot();
                        showTab(0);
                    }, 500);
                });
            }
        }));
    }

    // ---------------------------------------------------------------- settings

    EditText fBase, fModel, fKey, fSystem, fMax, fTimeout;

    void buildSettings(LinearLayout box) {
        box.addView(sectionTitle("الموديل"));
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
        box.addView(label("المفتاح (خليه خاوي للموديل المجاني)"));
        fKey = field("", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fKey.setHint(prefs.hasApiKey() ? "مفتاح محفوظ — كتب واحد جديد باش تبدلو" : "sk-…");
        box.addView(fKey);

        LinearLayout nums = new LinearLayout(this);
        nums.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout c1 = new LinearLayout(this);
        c1.setOrientation(LinearLayout.VERTICAL);
        c1.addView(label("أقصى توكنز"));
        fMax = field(String.valueOf(prefs.maxTokens()), InputType.TYPE_CLASS_NUMBER);
        c1.addView(fMax);
        LinearLayout c2 = new LinearLayout(this);
        c2.setOrientation(LinearLayout.VERTICAL);
        c2.addView(label("مدة الانتظار (ثانية)"));
        fTimeout = field(String.valueOf(prefs.timeoutSec()), InputType.TYPE_CLASS_NUMBER);
        c2.addView(fTimeout);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half.setMargins(0, 0, dp(8), 0);
        nums.addView(c1, half);
        nums.addView(c2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(nums);

        Button visionBtn = button(prefs.vision() ? "التصاوير: الموديل كايشوفها ✓" : "التصاوير: الموديل ما كايشوفهاش",
                prefs.vision() ? Ui.ACCENT_DIM : Ui.SURFACE_2, Ui.TEXT);
        visionBtn.setOnClickListener(v -> {
            prefs.setVision(!prefs.vision());
            visionBtn.setText(prefs.vision() ? "التصاوير: الموديل كايشوفها ✓" : "التصاوير: الموديل ما كايشوفهاش");
            visionBtn.setBackground(Ui.round(prefs.vision() ? Ui.ACCENT_DIM : Ui.SURFACE_2, 12, this));
            refreshStatus();
        });
        box.addView(visionBtn);
        box.addView(tv("فعّلها غير إلا كان الموديل ديالك كايقبل التصاوير (GPT-4o، Gemini، Claude…). "
                + "الموديلات النصية ما كاتقبلهاش، والتطبيق غادي يقول ليك إلا رجّع خطأ.", 11, Ui.DIM));

        Button streamBtn = button(prefs.stream() ? "الجواب كايوصل حرف بحرف ✓" : "الجواب كايوصل مرة وحدة",
                prefs.stream() ? Ui.ACCENT_DIM : Ui.SURFACE_2, Ui.TEXT);
        streamBtn.setOnClickListener(v -> {
            prefs.setStream(!prefs.stream());
            streamBtn.setText(prefs.stream() ? "الجواب كايوصل حرف بحرف ✓" : "الجواب كايوصل مرة وحدة");
            streamBtn.setBackground(Ui.round(prefs.stream() ? Ui.ACCENT_DIM : Ui.SURFACE_2, 12, this));
        });
        box.addView(streamBtn);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button save = button("حفظ", Ui.ACCENT, Color.WHITE);
        row.addView(save);
        Button test = button("جرّب الاتصال", Ui.SURFACE_2, Ui.TEXT);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(dp(8), 0, 0, 0);
        row.addView(test, tlp);
        box.addView(row);

        box.addView(sectionTitle("مساعد محلي (opencode)"));
        box.addView(label("مجاني وبلا مفتاح، كايدور داخل اللينكس ديال التطبيق. منين كايكون منصب، كل جواب كايجي منو بدل zen."));
        Button ocBtn = button("نصب opencode (مرة وحدة، ~130 ميغا)", Ui.ACCENT, Color.WHITE);
        ocBtn.setOnClickListener(v -> {
            offerOpencode();
            showTab(0);
        });
        box.addView(ocBtn);
        Button ocCheck = button("واش منصب؟", Ui.SURFACE_2, Ui.TEXT);
        ocCheck.setOnClickListener(v -> {
            ocInstalled = null;
            io.execute(() -> {
                final boolean ok = localReady();
                ui.post(() -> toast(ok ? "opencode منصب وخدام" : "opencode مازال ما منصبش"));
            });
        });
        box.addView(ocCheck);

        box.addView(sectionTitle("التعليمات (System prompt)"));
        fSystem = field(prefs.systemPrompt(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        fSystem.setMinLines(6);
        fSystem.setTextSize(12);
        box.addView(fSystem);

        box.addView(sectionTitle("اللينكس اللي داخل التطبيق"));
        box.addView(tv(
                "Debian arm64 كايدور بـ proot داخل التطبيق. ماشي روت حقيقي وماشي نظام كامل.\n\n"
                        + "• كايخدم: bash، apt، python، git، ffmpeg، وأي أداة عادية.\n"
                        + "• ما كايخدمش: systemd والخدمات النظامية، kernel modules، وأي حاجة كاتحتاج روت حقيقي.\n"
                        + "• المرفقات كايتحطو ف /root/files، و /sdcard كايشير لمجلد الملفات ديالك.\n"
                        + "• كولشي فالتخزين الداخلي ديال التطبيق. إلا مسحتي التطبيق، كايمشي معاه.",
                12, Ui.DIM));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        Button essentials = button("نصّب git/python/ffmpeg", Ui.SURFACE_2, Ui.OK);
        essentials.setOnClickListener(v -> offerEssentials());
        tools.addView(essentials);
        Button check = button("فحص البيئة", Ui.SURFACE_2, Ui.ACCENT);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        klp.setMargins(dp(8), 0, 0, 0);
        tools.addView(check, klp);
        check.setOnClickListener(v -> offerCheck());
        Button files = button("صلاحية الملفات", Ui.SURFACE_2, Ui.TEXT);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.setMargins(dp(8), 0, 0, 0);
        tools.addView(files, flp);
        files.setOnClickListener(v -> askFiles());
        box.addView(tools);

        LinearLayout erow = new LinearLayout(this);
        erow.setOrientation(LinearLayout.HORIZONTAL);
        Button restart = button("إعادة تشغيل الطرفية", Ui.SURFACE_2, Ui.TEXT);
        erow.addView(restart);
        Button reinstall = button("إعادة تنصيب البيئة", Ui.SURFACE_2, Ui.WARN);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(dp(8), 0, 0, 0);
        erow.addView(reinstall, ilp);
        box.addView(erow);

        box.addView(tv("\nMedBack 0.3.0", 11, Ui.DIM));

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

        reinstall.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("إعادة تنصيب البيئة")
                .setMessage("غادي نمسح اللينكس وكل الملفات اللي فيه، ونعاود نفكو. متأكد؟")
                .setPositiveButton("نعم", (d, w) -> {
                    env.wipe();
                    showSetup();
                })
                .setNegativeButton("لا", null)
                .show());
    }

    void offerCheck() {
        Protocol.Msg m = new Protocol.Msg("assistant", "");
        m.kind = Protocol.KIND_CMD;
        m.command = "echo \"bash: $BASH_VERSION\"; uname -srm; apt --version 2>/dev/null | head -1; "
                + "for t in python3 git ffmpeg curl nano; do printf \"%s: \" $t; "
                + "command -v $t >/dev/null 2>&1 && ($t --version 2>&1 | head -1) || echo \"غير مثبت\"; done; "
                + "echo \"uid: $(id -u)\"; df -h / | tail -1";
        m.status = "pending";
        m.ts = System.currentTimeMillis();
        msgs.add(m);
        if (chat != null) chat.add(msgs.size() - 1);
        showTab(0);
        toast("دوس «تشغيل» باش نشوف واش كولشي خدام.");
    }

    void offerEssentials() {
        Protocol.Msg m = new Protocol.Msg("assistant", "");
        m.kind = Protocol.KIND_CMD;
        m.command = "apt update && apt install -y git python3 ffmpeg curl nano file";
        m.status = "pending";
        m.ts = System.currentTimeMillis();
        msgs.add(m);
        if (chat != null) chat.add(msgs.size() - 1);
        showTab(0);
        toast("دوس «تشغيل» باش يتنصب.");
    }

    Button presetChip(String label, final String url, final EditText target) {
        Button b = button(label, Ui.SURFACE_2, Ui.TEXT);
        b.setTextSize(11);
        b.setOnClickListener(v -> {
            target.setText(url);
            toast("تحط الرابط. كتب اسم الموديل كما هو عند المزود.");
        });
        return b;
    }

    TextView sectionTitle(String s) {
        TextView t = tv(s, 13.5f, Ui.ACCENT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(20), 0, dp(4));
        return t;
    }

    TextView label(String s) {
        TextView t = tv(s, 11.5f, Ui.DIM);
        t.setPadding(0, dp(8), 0, dp(2));
        return t;
    }

    EditText field(String value, int inputType) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextColor(Ui.TEXT);
        e.setTextSize(14);
        e.setInputType(inputType);
        e.setBackground(Ui.round(Ui.SURFACE_2, 10, this));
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

    void askFiles() {
        requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE}, 9);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean ok = res.length > 0 && res[0] == 0;
        if (code == REQ_MIC) {
            if (ok) onMicTap();
            else toast("بلا إذن الميكروفون ما نقدرش نسمعك.");
            return;
        }
        toast(ok ? "تعطات الصلاحية. دوس «إعادة تشغيل الطرفية»." : "الصلاحية ما تعطاتش.");
    }

    // ---------------------------------------------------------------- sending

    boolean noImagesOnce = false;

    boolean hasImages() {
        for (int i = msgs.size() - 1; i >= 0 && i > msgs.size() - 6; i--) {
            JSONArray a = msgs.get(i).attachments();
            for (int j = 0; j < a.length(); j++) {
                JSONObject o = a.optJSONObject(j);
                if (o != null && "image".equals(o.optString("kind"))) return true;
            }
        }
        return false;
    }

    void onSend() {
        if (busy) {
            cancelled = true;
            Llm.cancel();
            sendBtn.setText("➤");
            sendBtn.setEnabled(true);
            toast("توقفت");
            return;
        }
        String text = input.getText().toString().trim();
        if (text.isEmpty() && pending.length() == 0) return;
        Protocol.Msg m = new Protocol.Msg("user", text);
        m.setAttachments(pending);
        msgs.add(m);
        if (chat != null) chat.add(msgs.size() - 1);
        input.setText("");
        pending = new JSONArray();
        renderChips();
        callModel();
    }

    void callModel() {
        if (busy) return;
        busy = true;
        cancelled = false;
        sendBtn.setEnabled(true);
        sendBtn.setText("■");

        final boolean withImages = prefs.vision() && !noImagesOnce && hasImages();
        final JSONArray api = Protocol.toApiMessages(msgs, prefs.systemPrompt(), withImages,
                linuxPath -> Attach.dataUrl(env.rootfsDir(), linuxPath));

        final Protocol.Msg ph = new Protocol.Msg("assistant", "");
        ph.streaming = true;
        ph.ts = System.currentTimeMillis();
        msgs.add(ph);
        final int idx = msgs.size() - 1;
        if (chat != null) chat.add(idx);
        streamIndex = idx;

        final String base = prefs.baseUrl();
        final String key = prefs.apiKey();
        final String model = prefs.model();
        final int maxTokens = prefs.maxTokens();
        final int timeout = prefs.timeoutSec();
        final boolean wantStream = prefs.stream();

        io.execute(() -> {
            String local = askLocal();
            if (local != null) {
                ui.post(() -> finishModel(idx, local, null, withImages));
                return;
            }
            Llm.chatStream(base, key, model, api, maxTokens, timeout, wantStream,
                new Llm.StreamCb() {
                    @Override
                    public void onDelta(String text) {
                        ui.post(() -> {
                            if (streamIndex != idx) return;
                            ph.text = ph.text + text;
                            paintStream(idx);
                        });
                    }

                    @Override
                    public void onDone(String fullText, String error, boolean streamed) {
                        ui.post(() -> finishModel(idx, fullText, error, withImages));
                    }
                });
        });
    }

    // ---------------------------------------------------------------- local opencode

    Boolean ocInstalled;

    /** True when an opencode binary exists inside the Linux. Checked once per app run. */
    boolean localReady() {
        if (ocInstalled == null) {
            String out = runCapture("command -v opencode >/dev/null 2>&1 && echo OC_YES || echo OC_NO", 20);
            ocInstalled = out != null && out.contains("OC_YES");
        }
        return ocInstalled;
    }

    /** Runs one command and returns its output, or null when the shell is not usable. Worker thread. */
    String runCapture(String cmd, int timeoutSec) {
        if (!env.alive() || env.busy()) return null;
        Capture c = new Capture();
        capture = c;
        try {
            env.exec(cmd);
        } catch (Throwable t) {
            capture = null;
            return null;
        }
        try {
            if (!c.latch.await(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)) {
                capture = null;
                return null;
            }
        } catch (InterruptedException e) {
            capture = null;
            return null;
        }
        capture = null;
        synchronized (c.out) {
            return c.out.toString();
        }
    }

    /** One turn through the local opencode. Null when it is not installed or produced nothing. */
    String askLocal() {
        if (!localReady()) return null;
        String prompt = buildLocalPrompt();
        String raw = runCapture("opencode run " + shellQuote(prompt), 300);
        if (raw == null) return null;
        String clean = cleanOpencode(raw);
        return clean.isEmpty() ? null : clean;
    }

    String buildLocalPrompt() {
        StringBuilder sb = new StringBuilder();
        sb.append(prefs.systemPrompt()).append("\n\n");
        int from = Math.max(0, msgs.size() - 12);
        for (int i = from; i < msgs.size(); i++) {
            Protocol.Msg m = msgs.get(i);
            if (Protocol.KIND_CMD.equals(m.kind)) continue;
            if (Protocol.KIND_RESULT.equals(m.kind)) {
                sb.append("نتيجة الأمر:\n").append(Protocol.clip(m.output, 2000)).append("\n\n");
            } else if ("user".equals(m.role)) {
                sb.append("المستخدم: ").append(m.text).append("\n\n");
            } else if (!m.streaming) {
                sb.append("نتي: ").append(m.text).append("\n\n");
            }
        }
        sb.append("جاوب على آخر رسالة ديال المستخدم. بالدارجة، بلا حشو.\n");
        return sb.toString();
    }

    static String shellQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    static String cleanOpencode(String raw) {
        String text = Env.stripAnsi(raw);
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\n")) {
            if (line.trim().startsWith("> ")) continue;
            sb.append(line).append("\n");
        }
        return sb.toString().trim();
    }

    /** Offers the one-time install as a normal command card, so he still approves it himself. */
    void offerOpencode() {
        Protocol.Msg m = new Protocol.Msg("assistant", "");
        m.kind = Protocol.KIND_CMD;
        m.command = "apt-get update; apt-get install -y curl ca-certificates; "
                + "curl -fL -o /tmp/oc.tgz https://registry.npmjs.org/@opencode/cli-linux-arm64/-/cli-linux-arm64-2.7.0.tgz "
                + "&& mkdir -p /usr/local/lib/opencode && tar xzf /tmp/oc.tgz -C /usr/local/lib/opencode --strip-components=1 "
                + "&& chmod +x /usr/local/lib/opencode/bin/opencode "
                + "&& ln -sf /usr/local/lib/opencode/bin/opencode /usr/local/bin/opencode && opencode --version";
        m.status = "pending";
        m.ts = System.currentTimeMillis();
        msgs.add(m);
        if (chat != null) chat.rebuildAll();
        ocInstalled = null;
        toast("دوس «تشغيل» باش ننصب opencode (تحميل ~130 ميغا، مرة وحدة).");
    }

    void paintStream(final int idx) {
        long now = System.currentTimeMillis();
        if (now - lastStreamPaint < 80) {
            if (streamPaintQueued) return;
            streamPaintQueued = true;
            ui.postDelayed(() -> {
                streamPaintQueued = false;
                lastStreamPaint = System.currentTimeMillis();
                if (chat != null) chat.update(idx);
            }, 90);
            return;
        }
        lastStreamPaint = now;
        if (chat != null) chat.update(idx);
    }

    void finishModel(int idx, String fullText, String error, boolean withImages) {
        Protocol.Msg ph = msgs.get(idx);
        ph.streaming = false;
        if (cancelled) {
            cancelled = false;
            busy = false;
            sendBtn.setEnabled(true);
            sendBtn.setText("➤");
            if (ph.text.trim().isEmpty()) {
                msgs.remove(idx);
                if (chat != null) chat.rebuildAll();
            } else {
                ph.text = ph.text + "\n\n_(توقف)_";
                if (chat != null) chat.update(idx);
            }
            return;
        }

        if (error != null) {
            if (withImages && looksLikeImageError(error)) {
                noImagesOnce = true;
                msgs.remove(idx);
                if (chat != null) chat.rebuildAll();
                addError("الموديل ما قبلش الصورة. صيفطتها ليه كمسار فقط، وهو كايقدر يفحصها بالأوامر.\n"
                        + "إلا بغيتي موديل كايشوف التصاوير، بدل الموديل من الإعدادات.");
                busy = false;
                sendBtn.setEnabled(true);
                sendBtn.setText("➤");
                callModel();
                return;
            }
            ph.kind = Protocol.KIND_ERROR;
            ph.text = error;
            busy = false;
            sendBtn.setEnabled(true);
            sendBtn.setText("➤");
            if (chat != null) chat.update(idx);
            if ((error.contains("429") || error.contains("opencode"))
                    && (ocInstalled == null || !ocInstalled)) {
                offerOpencode();
            }
            return;
        }

        noImagesOnce = false;
        String text = fullText != null && !fullText.trim().isEmpty() ? fullText : ph.text;
        ph.text = text;
        if (text.trim().isEmpty()) {
            ph.kind = Protocol.KIND_ERROR;
            ph.text = "الموديل رجّع جواب خاوي.";
            if (chat != null) chat.update(idx);
            busy = false;
            sendBtn.setEnabled(true);
            sendBtn.setText("➤");
            return;
        }

        List<String> cmds = Protocol.extractCommands(text);
        String bubble = Protocol.stripBlocks(text);
        if (cmds.isEmpty()) {
            ph.text = text;
        } else if (!bubble.isEmpty()) {
            ph.text = bubble;
        } else {
            msgs.remove(idx);
        }
        if (chat != null) chat.rebuildAll();

        for (String c : cmds) {
            Protocol.Msg m = new Protocol.Msg("assistant", "");
            m.kind = Protocol.KIND_CMD;
            m.command = c;
            m.status = "pending";
            m.ts = System.currentTimeMillis();
            msgs.add(m);
        }
        if (!cmds.isEmpty() && chat != null) chat.rebuildAll();
        busy = false;
        sendBtn.setEnabled(true);
        sendBtn.setText("➤");
        saveChat();
    }

    boolean looksLikeImageError(String e) {
        String s = e.toLowerCase();
        return s.contains("image") || s.contains("vision") || s.contains("image_url")
                || s.contains("does not support") || s.contains("invalid content")
                || s.contains("multimodal") || s.contains("400");
    }

    void addError(String text) {
        Protocol.Msg e = new Protocol.Msg("assistant", text);
        e.kind = Protocol.KIND_ERROR;
        msgs.add(e);
        if (chat != null) chat.add(msgs.size() - 1);
    }

    boolean hasPendingCmd() {
        for (Protocol.Msg m : msgs) {
            if (Protocol.KIND_CMD.equals(m.kind) && ("pending".equals(m.status) || "running".equals(m.status))) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- approval

    @Override
    public void onApprove(int index) {
        final Protocol.Msg m = msgs.get(index);
        if (!"pending".equals(m.status)) return;
        if (env.busy()) {
            toast("كاين أمر باقي كايدور. تسنى ولا دوس «إيقاف».");
            return;
        }
        if (!env.alive()) {
            m.status = "failed";
            addError("الطرفية ماشي خدامة. دوز لتاب الطرفية ودوس «إيقاف» باش نعاود نشغلها.");
            if (chat != null) chat.rebuildAll();
            return;
        }
        m.status = "running";
        runningCard = m;
        runningOut.setLength(0);
        runningFor = RUN_CHAT;
        appendTerm("$ " + m.command + "\n");
        if (chat != null) chat.update(index);
        try {
            env.exec(m.command);
        } catch (Throwable t) {
            runningFor = RUN_NONE;
            m.status = "failed";
            addError("ما قدرتش نشغل الأمر: " + t.getMessage());
            if (chat != null) chat.rebuildAll();
            return;
        }
        ui.postDelayed(() -> {
            if (runningFor == RUN_CHAT && runningCard == m) {
                runningFor = RUN_NONE;
                m.status = "failed";
                addError("الأمر طوّل بزاف (أكثر من 5 دقايق). دوز لتاب الطرفية ودوس «إيقاف» إلا بغيتي تحبسو.");
                if (chat != null) chat.rebuildAll();
            }
        }, 300000);
    }

    @Override
    public void onEdit(int index) {
        final Protocol.Msg m = msgs.get(index);
        final EditText ed = new EditText(this);
        ed.setText(m.command);
        ed.setTextColor(Ui.TEXT);
        ed.setTypeface(Typeface.MONOSPACE);
        ed.setTextSize(13);
        ed.setBackground(Ui.round(Ui.SURFACE_2, 8, this));
        ed.setPadding(dp(10), dp(8), dp(10), dp(8));
        ed.setMinLines(3);
        new AlertDialog.Builder(this)
                .setTitle("عدّل الأمر")
                .setView(ed)
                .setPositiveButton("حفظ", (d, w) -> {
                    String c = ed.getText().toString().trim();
                    if (c.isEmpty()) {
                        toast("الأمر خاوي");
                        return;
                    }
                    m.command = c;
                    if (chat != null) chat.update(index);
                    saveChat();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    @Override
    public void onReject(int index) {
        Protocol.Msg m = msgs.get(index);
        m.status = "rejected";
        Protocol.Msg res = new Protocol.Msg("user", "");
        res.kind = Protocol.KIND_RESULT;
        res.output = "(المستخدم رفض تنفيذ هاد الأمر)";
        res.exitCode = -1;
        msgs.add(res);
        if (chat != null) chat.rebuildAll();
        if (!hasPendingCmd()) callModel();
    }

    @Override
    public void onRetry(int index) {
        callModel();
    }

    @Override
    public void onCopy(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("MedBack", text));
            toast("تنسخ");
        } catch (Throwable t) {
            toast("ما قدرتش ننسخ");
        }
    }

    @Override
    public void onOpenLink(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            toast("ما قدرتش نفتح الرابط");
        }
    }

    @Override
    public void onAttachmentTap(JSONObject att) {
        String linux = att.optString("linux", "");
        toast("داخل اللينكس: " + linux);
    }

    // ---------------------------------------------------------------- attachments

    void attachMenu() {
        String[] items = {"صورة", "فيديو", "ملف", "تسجيل صوتي"};
        new AlertDialog.Builder(this)
                .setItems(items, (d, which) -> {
                    if (which == 0) pick("image/*", "image");
                    else if (which == 1) pick("video/*", "video");
                    else if (which == 2) pick("*/*", "file");
                    else onRecordToggle();
                })
                .show();
    }

    void pick(String mime, String kind) {
        pickKind = kind;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        try {
            startActivityForResult(i, REQ_PICK);
        } catch (Throwable t) {
            toast("ما لقيتش تطبيق للاختيار");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        final String kind = pickKind;
        toast("كاننسخ الملف…");
        io.execute(() -> {
            try {
                JSONObject o = Attach.importFile(this, uri, env.rootfsDir(), kind);
                ui.post(() -> {
                    pending.put(o);
                    renderChips();
                    toast("تزاد: " + o.optString("name"));
                });
            } catch (Throwable t) {
                ui.post(() -> toast("فشل النسخ: " + t.getMessage()));
            }
        });
    }

    void renderChips() {
        chipsRow.removeAllViews();
        if (pending.length() == 0) {
            chipsScroll.setVisibility(View.GONE);
            return;
        }
        chipsScroll.setVisibility(View.VISIBLE);
        for (int i = 0; i < pending.length(); i++) {
            final int idx = i;
            final JSONObject o = pending.optJSONObject(i);
            if (o == null) continue;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(Ui.round(Ui.SURFACE_2, 12, this));
            chip.setPadding(dp(10), dp(6), dp(6), dp(6));
            String kind = o.optString("kind", "file");
            String icon = "image".equals(kind) ? "🖼" : "video".equals(kind) ? "🎬" : "audio".equals(kind) ? "🎧" : "📄";
            chip.addView(tv(icon + " " + o.optString("name"), 11.5f, Ui.TEXT));
            Button x = new Button(this);
            x.setText("✕");
            x.setTextSize(11);
            x.setTextColor(Ui.DIM);
            x.setAllCaps(false);
            x.setBackgroundColor(Color.TRANSPARENT);
            x.setMinWidth(0);
            x.setMinimumWidth(0);
            x.setMinHeight(0);
            x.setMinimumHeight(0);
            x.setPadding(dp(8), 0, dp(4), 0);
            x.setOnClickListener(v -> {
                JSONArray next = new JSONArray();
                for (int j = 0; j < pending.length(); j++) {
                    if (j != idx) next.put(pending.opt(j));
                }
                pending = next;
                renderChips();
            });
            chip.addView(x);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, dp(6), 0);
            chipsRow.addView(chip, lp);
        }
    }

    // ---------------------------------------------------------------- voice

    void onMicTap() {
        if (voice.isRecording()) {
            stopRecordingAndAttach();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (voice.isListening()) {
            voice.stopListening();
            micBtn.setText("🎤");
            return;
        }
        micBtn.setText("●");
        voice.listen(this, new Voice.Cb() {
            @Override
            public void onPartial(String text) {
                input.setText(text);
                input.setSelection(input.getText().length());
            }

            @Override
            public void onFinal(String text) {
                micBtn.setText("🎤");
                String existing = input.getText().toString().trim();
                String merged = existing.isEmpty() ? text : existing + " " + text;
                input.setText(merged);
                input.setSelection(input.getText().length());
                toast("راجع النص قبل ما تصيفط.");
            }

            @Override
            public void onError(String message, boolean canRecord) {
                micBtn.setText("🎤");
                if (!canRecord) {
                    toast(message);
                    return;
                }
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("التحويل ما نجحش")
                        .setMessage(message + "\n\nبغيتي نسجل الصوت ونديرو فالمجلد ديال اللينكس باش الوكيل يخدم بيه؟")
                        .setPositiveButton("سجل الصوت", (d, w) -> startRecording())
                        .setNegativeButton("لا", null)
                        .show();
            }

            @Override
            public void onRecordingStarted() {
            }

            @Override
            public void onRecordingStopped(File file, long millis) {
            }
        });
    }

    void onRecordToggle() {
        if (voice.isRecording()) {
            stopRecordingAndAttach();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        startRecording();
    }

    void startRecording() {
        try {
            voice.startRecording(this, Attach.filesDir(env.rootfsDir()));
            micBtn.setText("■");
            micBtn.setBackground(Ui.round(0xFF3A1620, 20, this));
            toast("كانسجل… دوس على الميكرو مرة أخرى باش نحبس.");
        } catch (Throwable t) {
            toast("ما قدرتش نبدا التسجيل: " + t.getMessage());
        }
    }

    void stopRecordingAndAttach() {
        final File f = voice.stopRecording();
        micBtn.setText("🎤");
        micBtn.setBackground(Ui.round(Ui.SURFACE_2, 20, this));
        if (f == null) {
            toast("ما تسجل حتى حاجة");
            return;
        }
        io.execute(() -> {
            try {
                JSONObject o = Attach.register(env.rootfsDir(), f, "audio");
                o.put("duration", Voice.duration(voice.lastMillis()));
                ui.post(() -> {
                    pending.put(o);
                    renderChips();
                    toast("تسجل الصوت (" + Voice.duration(voice.lastMillis()) + "). زيدو مع الرسالة ولا صيفطو.");
                });
            } catch (Throwable t) {
                ui.post(() -> toast("فشل: " + t.getMessage()));
            }
        });
    }

    // ---------------------------------------------------------------- shell events

    @Override
    public void onOutput(String text) {
        Capture c = capture;
        if (c != null) {
            synchronized (c.out) {
                c.out.append(text);
            }
        }
        ui.post(() -> {
            appendTerm(text);
            if (runningFor == RUN_CHAT) {
                runningOut.append(text);
                if (runningOut.length() > 60000) runningOut.delete(0, runningOut.length() - 60000);
            }
        });
    }

    @Override
    public void onExit(int code) {
        Capture c = capture;
        if (c != null) {
            c.code = code;
            c.latch.countDown();
        }
        ui.post(() -> {
            if (runningFor == RUN_CHAT && runningCard != null) {
                Protocol.Msg card = runningCard;
                card.status = "done";
                runningCard = null;
                runningFor = RUN_NONE;
                Protocol.Msg res = new Protocol.Msg("user", "");
                res.kind = Protocol.KIND_RESULT;
                res.command = card.command;
                String out = runningOut.toString().trim();
                res.output = out.isEmpty() ? "(بلا خرج)" : out;
                res.exitCode = code;
                runningOut.setLength(0);
                msgs.add(res);
                if (chat != null) chat.rebuildAll();
                if (!hasPendingCmd()) callModel();
            } else {
                probePending = false;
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
            }
            if (runningFor == RUN_CHAT && runningCard != null) {
                runningCard.status = "failed";
                runningCard = null;
                runningFor = RUN_NONE;
                addError("الطرفية تسدات والأمر ما كملش. دوز لتاب الطرفية ودوس «إيقاف».");
            }
        });
    }

    // ---------------------------------------------------------------- terminal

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
        TextView t = tv(termLog.toString(), 12, 0xFFC3D2E6);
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
            if (env.start(this)) probe();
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
            JSONArray arr = new JSONArray(new String(buf, 0, Math.max(0, n), "UTF-8"));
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
                "أهلا محمد. أنا MedBack، واللينكس ديالك داخل التطبيق.\n\n"
                        + "تقدر تكتب، ولا تسجل بالصوت، ولا تصيفط صورة ولا فيديو ولا ملف. "
                        + "كل أمر كنقترحو كايبان ليك فكارت، وما كايتنفذش حتى تدوس «تشغيل».\n\n"
                        + "دابا كاتخدم بالموديل المجاني بلا مفتاح. منين بغيتي، حط المفتاح ديالك من الإعدادات."));
    }
}
