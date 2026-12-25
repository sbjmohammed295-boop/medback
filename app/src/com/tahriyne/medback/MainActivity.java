package com.tahriyne.medback;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.method.LinkMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements CmdResultReceiver.Listener {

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
    final ArrayList<Protocol.Msg> msgs = new ArrayList<>();
    final HashMap<Integer, Protocol.Msg> running = new HashMap<>();
    final HashMap<Integer, StringBuilder> termRunning = new HashMap<>();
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

    View tabChat, tabTerm, tabSettings;
    TextView btnChat, btnTerm, btnSettings;

    boolean busy = false;
    int execSeq = 2000;
    int tab = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        CmdResultReceiver.setListener(this);
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        buildUi();
        loadChat();
        if (msgs.isEmpty()) seed();
        rebuildChat();
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        CmdResultReceiver.setListener(null);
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

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // chat tab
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
        sendBtn = new Button(this);
        sendBtn.setText("صيفط");
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setBackground(round(C_ACC, 12));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(dp(6), 0, 0, 0);
        inputRow.addView(sendBtn, slp);
        chatWrap.addView(inputRow);
        content.addView(chatWrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabChat = chatWrap;

        // terminal tab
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
        termInput.setHint("أمر… (Termux)");
        termInput.setTextColor(C_TEXT);
        termInput.setHintTextColor(C_DIM);
        termInput.setTextSize(14);
        termInput.setTypeface(Typeface.MONOSPACE);
        termInput.setBackground(round(C_CARD, 12));
        termInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        termInput.setMaxLines(4);
        termRow.addView(termInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button runBtn = new Button(this);
        runBtn.setText("شغّل");
        runBtn.setTextColor(Color.WHITE);
        runBtn.setBackground(round(C_ACC, 12));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(dp(6), 0, 0, 0);
        termRow.addView(runBtn, rlp);
        termWrap.addView(termRow);
        content.addView(termWrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabTerm = termWrap;

        // settings tab
        ScrollView setScroll = new ScrollView(this);
        LinearLayout setBox = new LinearLayout(this);
        setBox.setOrientation(LinearLayout.VERTICAL);
        setBox.setPadding(dp(14), dp(10), dp(14), dp(20));
        buildSettings(setBox);
        setScroll.addView(setBox);
        content.addView(setScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabSettings = setScroll;

        // bottom bar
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
        if (!Termux.installed(this)) t += "  •  Termux: ما مثبتش";
        else if (!Termux.hasPermission(this)) t += "  •  Termux: بلا إذن";
        else t += "  •  Termux: واجد";
        if (!prefs.hasApiKey()) t += "  •  بلا مفتاح (موديل مجاني)";
        statusLine.setText(t);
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
        Button save = new Button(this);
        save.setText("حفظ");
        save.setTextColor(Color.WHITE);
        save.setBackground(round(C_ACC, 12));
        row.addView(save);
        Button test = new Button(this);
        test.setText("جرّب الاتصال");
        test.setTextColor(C_TEXT);
        test.setBackground(round(C_CARD, 12));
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

        box.addView(sectionTitle("Termux"));
        TextView help = tv(termuxHelpText(), 12, C_DIM);
        box.addView(help);
        LinearLayout trow = new LinearLayout(this);
        trow.setOrientation(LinearLayout.HORIZONTAL);
        Button check = new Button(this);
        check.setText("فحص");
        check.setTextColor(C_TEXT);
        check.setBackground(round(C_CARD, 12));
        trow.addView(check);
        Button perm = new Button(this);
        perm.setText("طلب الإذن");
        perm.setTextColor(Color.WHITE);
        perm.setBackground(round(C_ACC, 12));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.setMargins(dp(8), 0, 0, 0);
        trow.addView(perm, plp);
        Button install = new Button(this);
        install.setText("نصّب Termux");
        install.setTextColor(C_TEXT);
        install.setBackground(round(C_CARD, 12));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(dp(8), 0, 0, 0);
        trow.addView(install, ilp);
        box.addView(trow);

        TextView about = tv("\nMedBack 0.1.0 — وكيل على التيليفون. كل أمر كايتعرض عليك قبل التنفيذ.", 11, C_DIM);
        box.addView(about);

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

        check.setOnClickListener(v -> {
            String s;
            if (!Termux.installed(this)) s = "Termux ما مثبتش.";
            else if (!Termux.hasPermission(this)) s = "Termux مثبت، ولكن الإذن ما معطاش.";
            else s = "Termux واجد والإذن معطى.";
            toast(s);
        });

        perm.setOnClickListener(v -> {
            if (!Termux.installed(this)) {
                toast("نصب Termux أولا");
                return;
            }
            requestPermissions(new String[]{Termux.PERM}, 7);
        });

        install.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/")));
            } catch (Throwable t) {
                toast("ما قدرتش نفتح الرابط");
            }
        });
    }

    Button presetChip(String label, final String url, final EditText target) {
        Button b = smallButton(label, C_CARD, C_TEXT);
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

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean ok = res.length > 0 && res[0] == 0;
        toast(ok ? "الإذن تعطى" : "الإذن ما تعطاش. ديرو من إعدادات النظام.");
        refreshStatus();
    }

    // ---------------------------------------------------------------- chat render

    void rebuildChat() {
        if (chatBox == null) return;
        chatBox.removeAllViews();
        for (int i = 0; i < msgs.size(); i++) {
            chatBox.addView(renderMsg(i));
        }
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
            card.addView(tv("كايتنفذ ف Termux…", 12, C_ACC));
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
        card.addView(ed, 0 + 1);
        ed.requestFocus();
        toast("عدّل الأمر من بعد دوس «تشغيل» باش يتنفذ بالنسخة المعدلة.");
        View.OnClickListener saveEdit = v -> {
            String c = ed.getText().toString().trim();
            if (c.isEmpty()) {
                toast("الأمر خاوي");
                return;
            }
            m.command = c;
            rebuildChat();
        };
        Button apply = smallButton("حفظ التعديل", C_ACC, Color.WHITE);
        apply.setOnClickListener(saveEdit);
        card.addView(apply);
    }

    Button smallButton(String label, int bg, int fg) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setTextColor(fg);
        b.setBackground(round(bg, 10));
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
                    Protocol.Msg e = new Protocol.Msg("assistant", r.error);
                    e.kind = Protocol.KIND_ERROR;
                    msgs.add(e);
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

    void approve(final int index) {
        final Protocol.Msg m = msgs.get(index);
        if (!"pending".equals(m.status)) return;
        if (!Termux.installed(this)) {
            m.status = "failed";
            addError(termuxHelpText());
            rebuildChat();
            return;
        }
        if (!Termux.hasPermission(this)) {
            m.status = "failed";
            addError("الإذن ديال «تشغيل الأوامر في Termux» ما معطاش.\n"
                    + "دير: الإعدادات → التطبيقات → MedBack → الصلاحيات → صلاحيات إضافية → شغّل الأوامر في Termux.\n"
                    + "أو دوس «طلب الإذن» ف تاب الإعدادات.");
            rebuildChat();
            return;
        }
        final int id = ++execSeq;
        m.status = "running";
        running.put(id, m);
        rebuildChat();
        String err = Termux.start(this, m.command, id);
        if (err != null) {
            running.remove(id);
            m.status = "failed";
            addError("ما قدرتش نرسل الأمر لـ Termux: " + err + "\n\n" + termuxHelpText());
            rebuildChat();
            return;
        }
        ui.postDelayed(() -> {
            Protocol.Msg still = running.get(id);
            if (still != null) {
                still.status = "failed";
                Protocol.Msg e = new Protocol.Msg("assistant",
                        "ما وصلاتش نتيجة من Termux. تحقق أن allow-external-apps=true في ~/.termux/termux.properties "
                                + "ومن بعد termux-reload-settings، وأن Termux باقي مفتوح ولا ما تقتلوش النظام.");
                e.kind = Protocol.KIND_ERROR;
                msgs.add(e);
                running.remove(id);
                rebuildChat();
            }
        }, 240000);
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

    @Override
    public void onCommandResult(int execId, String stdout, String stderr, int exitCode, String errmsg) {
        ui.post(() -> {
            Protocol.Msg m = running.remove(execId);
            if (m != null) {
                m.status = "done";
                String out = stdout == null ? "" : stdout;
                if (stderr != null && !stderr.isEmpty()) out += (out.isEmpty() ? "" : "\n") + "[stderr]\n" + stderr;
                if (errmsg != null && !errmsg.isEmpty()) out += "\n[termux] " + errmsg;
                Protocol.Msg res = new Protocol.Msg("user", "");
                res.kind = Protocol.KIND_RESULT;
                res.output = out.isEmpty() ? "(بلا خرج)" : out;
                res.exitCode = exitCode;
                msgs.add(res);
                rebuildChat();
                if (!hasPendingCmd()) callModel();
                return;
            }
            StringBuilder tb = termRunning.remove(execId);
            if (tb != null) {
                if (stdout != null && !stdout.isEmpty()) tb.append(stdout);
                if (stderr != null && !stderr.isEmpty()) tb.append("\n[stderr]\n").append(stderr);
                if (errmsg != null && !errmsg.isEmpty()) tb.append("\n[termux] ").append(errmsg);
                tb.append("\n[exit ").append(exitCode).append("]\n\n");
                renderTerminal();
            }
        });
    }

    // ---------------------------------------------------------------- terminal tab

    final StringBuilder termLog = new StringBuilder();

    void onTerminalRun() {
        final String cmd = termInput.getText().toString().trim();
        if (cmd.isEmpty()) return;
        if (!Termux.installed(this)) {
            termLog.append(termuxHelpText()).append("\n");
            renderTerminal();
            return;
        }
        if (!Termux.hasPermission(this)) {
            termLog.append("الإذن ما معطاش. دوز من الإعدادات → طلب الإذن.\n\n");
            renderTerminal();
            return;
        }
        termInput.setText("");
        termLog.append("$ ").append(cmd).append("\n");
        final int id = ++execSeq;
        termRunning.put(id, termLog);
        renderTerminal();
        String err = Termux.start(this, cmd, id);
        if (err != null) {
            termRunning.remove(id);
            termLog.append("خطأ: ").append(err).append("\n\n");
            renderTerminal();
        }
    }

    void renderTerminal() {
        termBox.removeAllViews();
        TextView t = tv(termLog.toString(), 12, 0xFFC8D3E0);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        termBox.addView(t);
        termScroll.post(() -> termScroll.fullScroll(View.FOCUS_DOWN));
    }

    // ---------------------------------------------------------------- help text

    String termuxHelpText() {
        return "خطوات Termux (مرة وحدة):\n"
                + "1. نصب Termux من F-Droid: f-droid.org/packages/com.termux — ماشي من Play Store، النسخة ديال تما قديمة وما كاتقبلش الأوامر من برا.\n"
                + "2. حل Termux وكتب هاد الأمر:\n"
                + "   echo \"allow-external-apps=true\" >> ~/.termux/termux.properties\n"
                + "3. من بعد: termux-reload-settings\n"
                + "4. فعّل الإذن لـ MedBack: الإعدادات → التطبيقات → MedBack → الصلاحيات → صلاحيات إضافية → شغّل الأوامر في Termux.\n"
                + "5. رجع لـ MedBack ودوس «فحص».";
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
                "أهلا محمد. أنا MedBack، الوكيل ديالك على التيليفون.\n\n"
                        + "كانخدم ب Termux: أوامر حقيقية، bash، python، git، ffmpeg. كل أمر كنقترحو كايبان ليك هنا، "
                        + "وما كايتنفذش حتى تدوس «تشغيل».\n\n"
                        + "دابا كاتخدم بالموديل المجاني بلا مفتاح. منين بغيتي تحط المفتاح ديالك (أي مزود متوافق مع OpenAI) "
                        + "دير من تاب الإعدادات.\n\n"
                        + "كتب ليا شنو بغيتي نديرو."));
        if (!Termux.installed(this)) {
            addError("Termux ما مثبتش، وهادشي ضروري باش الأوامر تخدم.\n\n" + termuxHelpText());
        } else if (!Termux.hasPermission(this)) {
            addError("Termux مثبت ولكن الإذن ما معطاش.\n\n" + termuxHelpText());
        }
    }
}
