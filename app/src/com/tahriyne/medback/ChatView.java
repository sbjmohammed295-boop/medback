package com.tahriyne.medback;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Renders the conversation: bubbles, markdown, code blocks, attachments, command cards. */
public class ChatView {

    public interface Host {
        void onApprove(int index);

        void onEdit(int index);

        void onReject(int index);

        void onRetry(int index);

        void onCopy(String text);

        void onOpenLink(String url);

        void onAttachmentTap(JSONObject att);
    }

    private final Activity act;
    private final LinearLayout box;
    private final ScrollView scroll;
    private final List<Protocol.Msg> msgs;
    private final Host host;
    private final File rootfs;
    private final SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);

    public ChatView(Activity act, LinearLayout box, ScrollView scroll, List<Protocol.Msg> msgs, File rootfs, Host host) {
        this.act = act;
        this.box = box;
        this.scroll = scroll;
        this.msgs = msgs;
        this.rootfs = rootfs;
        this.host = host;
    }

    int dp(float v) {
        return Ui.dp(act, v);
    }

    public void rebuildAll() {
        box.removeAllViews();
        for (int i = 0; i < msgs.size(); i++) box.addView(view(i));
        scrollToBottom(true);
    }

    public void add(int index) {
        box.addView(view(index));
        scrollToBottom(false);
    }

    public void update(int index) {
        if (index < 0 || index >= box.getChildCount()) return;
        View old = box.getChildAt(index);
        box.removeViewAt(index);
        box.addView(view(index), index);
        if (old != null) scrollToBottom(false);
    }

    public boolean nearBottom() {
        View child = scroll.getChildAt(0);
        if (child == null) return true;
        return scroll.getScrollY() + scroll.getHeight() >= child.getHeight() - dp(120);
    }

    public void scrollToBottom(boolean force) {
        if (!force && !nearBottom()) return;
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    // ------------------------------------------------------------ one message

    View view(int index) {
        Protocol.Msg m = msgs.get(index);
        boolean user = "user".equals(m.role);

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(user ? Gravity.END : Gravity.START);
        row.setPadding(0, dp(4), 0, dp(4));

        if (!user) {
            TextView avatar = new TextView(act);
            avatar.setText("M");
            avatar.setTextSize(13);
            avatar.setTextColor(0xFFFFFFFF);
            avatar.setTypeface(Typeface.DEFAULT_BOLD);
            avatar.setGravity(Gravity.CENTER);
            avatar.setBackground(Ui.round(Ui.ACCENT, 10, act));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(30), dp(30));
            alp.setMargins(0, 0, dp(8), 0);
            alp.gravity = Gravity.TOP;
            row.addView(avatar, alp);
        }

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(user ? Gravity.END : Gravity.START);

        TextView meta = new TextView(act);
        meta.setText((user ? "نتا" : "MedBack") + " · " + hm.format(new Date(m.ts == 0 ? System.currentTimeMillis() : m.ts)));
        meta.setTextSize(10);
        meta.setTextColor(Ui.DIM);
        meta.setPadding(user ? 0 : dp(2), 0, user ? dp(2) : 0, dp(3));
        col.addView(meta);

        col.addView(bubble(index, m, user));

        int width = (int) (act.getResources().getDisplayMetrics().widthPixels * (user ? 0.82 : 0.88));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(col, clp);
        return row;
    }

    View bubble(int index, Protocol.Msg m, boolean user) {
        if (Protocol.KIND_CMD.equals(m.kind)) return cmdCard(index, m);
        if (Protocol.KIND_RESULT.equals(m.kind)) return resultCard(m);
        if (Protocol.KIND_ERROR.equals(m.kind)) {
            LinearLayout card = new LinearLayout(act);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(Ui.round(0xFF2A1418, 14, 0xFF52222B, 1, act));
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            TextView t = text(m.text, 13.5f, 0xFFFFB4B4);
            card.addView(t);
            Button again = chip("عاود", Ui.SURFACE_2, Ui.TEXT);
            again.setTextSize(11);
            again.setOnClickListener(v -> host.onRetry(index));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28));
            alp.setMargins(0, dp(8), 0, 0);
            card.addView(again, alp);
            return card;
        }

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(user
                ? Ui.round(Ui.USER, 16, 0xFF2C5488, 1, act)
                : Ui.round(Ui.SURFACE, 16, Ui.BORDER, 1, act));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));

        JSONArray atts = m.attachments();
        if (atts.length() > 0) card.addView(attachments(atts));

        String body = m.text;
        if (m.streaming) body = body + (body.isEmpty() ? "…" : " ▍");
        if (!body.trim().isEmpty()) addMarkdown(card, body, user);

        return card;
    }

    View attachments(JSONArray atts) {
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, 0, 0, dp(6));
        for (int i = 0; i < atts.length(); i++) {
            final JSONObject a = atts.optJSONObject(i);
            if (a == null) continue;
            String kind = a.optString("kind", "file");
            String name = a.optString("name", "");
            String size = a.optString("size", "");

            LinearLayout chip = new LinearLayout(act);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(Ui.round(0xFF0E141B, 10, Ui.BORDER, 1, act));
            chip.setPadding(dp(8), dp(6), dp(8), dp(6));

            if ("image".equals(kind)) {
                String linux = a.optString("linux", "");
                File f = linuxToFile(linux);
                if (f != null && f.isFile()) {
                    try {
                        android.graphics.BitmapFactory.Options b = new android.graphics.BitmapFactory.Options();
                        b.inJustDecodeBounds = true;
                        android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), b);
                        int sample = 1;
                        while (b.outWidth / sample > 320 || b.outHeight / sample > 320) sample *= 2;
                        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                        o.inSampleSize = sample;
                        android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
                        if (bm != null) {
                            ImageView iv = new ImageView(act);
                            iv.setImageBitmap(bm);
                            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(160), dp(120));
                            ilp.setMargins(0, 0, dp(8), 0);
                            iv.setLayoutParams(ilp);
                            iv.setOnClickListener(v -> host.onAttachmentTap(a));
                            chip.addView(iv);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            } else {
                TextView icon = text(icon(kind), 18, Ui.TEXT);
                icon.setPadding(0, 0, dp(8), 0);
                chip.addView(icon);
            }

            LinearLayout names = new LinearLayout(act);
            names.setOrientation(LinearLayout.VERTICAL);
            names.addView(text(name, 12, Ui.TEXT));
            names.addView(text(kind + (size.isEmpty() ? "" : " · " + size), 10, Ui.DIM));
            chip.addView(names);

            chip.setOnClickListener(v -> host.onAttachmentTap(a));
            wrap.addView(chip);
        }
        return wrap;
    }

    String icon(String kind) {
        if ("image".equals(kind)) return "🖼";
        if ("video".equals(kind)) return "🎬";
        if ("audio".equals(kind)) return "🎧";
        return "📄";
    }

    File linuxToFile(String linux) {
        if (linux == null || rootfs == null) return null;
        String rel = linux.startsWith("/") ? linux.substring(1) : linux;
        return new File(rootfs, rel);
    }

    // ------------------------------------------------------------ markdown

    void addMarkdown(LinearLayout card, String md, boolean user) {
        List<Markdown.Block> blocks = Markdown.parse(md);
        for (Markdown.Block b : blocks) card.addView(blockView(b, user));
    }

    View blockView(Markdown.Block b, boolean user) {
        switch (b.type) {
            case Markdown.H1:
            case Markdown.H2:
            case Markdown.H3: {
                TextView t = linked("", b.type == Markdown.H1 ? 19 : (b.type == Markdown.H2 ? 17 : 15.5f), Ui.TEXT);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setPadding(0, dp(6), 0, dp(4));
                t.setText(inline(b.text));
                return t;
            }
            case Markdown.UL:
            case Markdown.OL: {
                LinearLayout list = new LinearLayout(act);
                list.setOrientation(LinearLayout.VERTICAL);
                for (int i = 0; i < b.items.size(); i++) {
                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    TextView bullet = text(b.type == Markdown.UL ? "•" : (i + 1) + ".", 14, Ui.DIM);
                    bullet.setPadding(dp(2), 0, dp(8), 0);
                    row.addView(bullet);
                    TextView item = linked("", 14.5f, Ui.TEXT);
                    item.setText(inline(b.items.get(i)));
                    row.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    list.addView(row);
                }
                list.setPadding(0, dp(2), 0, dp(4));
                return list;
            }
            case Markdown.QUOTE: {
                LinearLayout row = new LinearLayout(act);
                row.setOrientation(LinearLayout.HORIZONTAL);
                View bar = new View(act);
                bar.setBackgroundColor(Ui.ACCENT);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT);
                blp.setMargins(0, dp(2), dp(8), dp(2));
                row.addView(bar, blp);
                TextView t = linked("", 14, Ui.DIM);
                t.setText(inline(b.text));
                row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                return row;
            }
            case Markdown.CODE:
                return codeBlock(b);
            case Markdown.HR: {
                View v = new View(act);
                v.setBackgroundColor(Ui.BORDER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                lp.setMargins(0, dp(8), 0, dp(8));
                v.setLayoutParams(lp);
                return v;
            }
            case Markdown.TABLE: {
                TextView t = text("", 12, Ui.TEXT);
                t.setTypeface(Typeface.MONOSPACE);
                StringBuilder sb = new StringBuilder();
                for (String r : b.rows) sb.append(r).append("\n");
                t.setText(sb.toString().trim());
                t.setPadding(0, dp(4), 0, dp(4));
                return t;
            }
            default: {
                TextView t = linked("", 15, user ? 0xFFF2F6FC : Ui.TEXT);
                t.setText(inline(b.text));
                t.setPadding(0, dp(2), 0, dp(2));
                return t;
            }
        }
    }

    View codeBlock(Markdown.Block b) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(Ui.CODE_BG, 10, Ui.BORDER, 1, act));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, dp(6), 0, dp(6));
        card.setLayoutParams(clp);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(10), dp(6), dp(6), dp(4));

        String lang = b.lang == null || b.lang.isEmpty() ? "code" : b.lang;
        TextView label = text(lang, 10.5f, Ui.DIM);
        head.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button copy = new Button(act);
        copy.setText("نسخ");
        copy.setTextSize(10.5f);
        copy.setTextColor(Ui.TEXT);
        copy.setAllCaps(false);
        copy.setBackground(Ui.round(Ui.SURFACE_2, 8, act));
        copy.setPadding(dp(10), 0, dp(10), 0);
        copy.setMinWidth(0);
        copy.setMinimumWidth(0);
        copy.setMinimumHeight(0);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28));
        head.addView(copy, blp);
        copy.setOnClickListener(v -> host.onCopy(b.code));

        card.addView(head);

        HorizontalScrollView h = new HorizontalScrollView(act);
        h.setHorizontalScrollBarEnabled(false);
        TextView code = text(b.code, 12.5f, 0xFFD7E3F4);
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextIsSelectable(true);
        code.setPadding(dp(10), 0, dp(10), dp(10));
        h.addView(code);
        card.addView(h);
        return card;
    }

    SpannableStringBuilder inline(String s) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (Markdown.Tok t : Markdown.inline(s)) {
            int start = sb.length();
            sb.append(t.text);
            int end = sb.length();
            if (start == end) continue;
            switch (t.style) {
                case Markdown.T_BOLD:
                    sb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case Markdown.T_ITALIC:
                    sb.setSpan(new StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case Markdown.T_STRIKE:
                    sb.setSpan(new StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case Markdown.T_CODE:
                    sb.setSpan(new TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new BackgroundColorSpan(0xFF1E2733), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case Markdown.T_LINK:
                    final String url = t.url;
                    sb.setSpan(new ClickableSpan() {
                        @Override
                        public void onClick(View widget) {
                            host.onOpenLink(url);
                        }

                        @Override
                        public void updateDrawState(TextPaint ds) {
                            ds.setColor(Ui.ACCENT);
                            ds.setUnderlineText(true);
                        }
                    }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                default:
                    break;
            }
        }
        return sb;
    }

    TextView text(String s, float size, int color) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(dp(3), 1f);
        return t;
    }

    /** A text view whose inline markdown may contain links. */
    TextView linked(String s, float size, int color) {
        TextView t = text(s, size, color);
        t.setMovementMethod(LinkMovementMethod.getInstance());
        t.setLinkTextColor(Ui.ACCENT);
        return t;
    }

    // ------------------------------------------------------------ cards

    View cmdCard(final int index, Protocol.Msg m) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(Ui.SURFACE, 14, 0xFF3A2E12, 1, act));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView dot = text("⚡", 12, Ui.WARN);
        dot.setPadding(0, 0, dp(6), 0);
        head.addView(dot);
        TextView title = text("أمر مقترح", 12, Ui.WARN);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(text("كايتسنى موافقتك", 10, Ui.DIM));
        card.addView(head);

        TextView code = text(m.command, 12.5f, 0xFFD7E3F4);
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextIsSelectable(true);
        code.setBackground(Ui.round(Ui.CODE_BG, 8, act));
        code.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, dp(8), 0, dp(8));
        code.setLayoutParams(clp);
        card.addView(code);

        if ("pending".equals(m.status)) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button run = chip("تشغيل", Ui.OK, 0xFF06210F);
            Button edit = chip("تعديل", Ui.SURFACE_2, Ui.TEXT);
            Button no = chip("رفض", Ui.SURFACE_2, Ui.ERR);
            row.addView(run);
            row.addView(edit);
            row.addView(no);
            card.addView(row);
            run.setOnClickListener(v -> host.onApprove(index));
            edit.setOnClickListener(v -> host.onEdit(index));
            no.setOnClickListener(v -> host.onReject(index));
        } else if ("running".equals(m.status)) {
            card.addView(text("كايتنفذ فـ bash…", 11.5f, Ui.ACCENT));
        } else if ("rejected".equals(m.status)) {
            card.addView(text("مرفوض — ما تنفذش.", 11.5f, Ui.DIM));
        } else if ("done".equals(m.status)) {
            card.addView(text("تنفذ ✓", 11.5f, Ui.OK));
        } else {
            card.addView(text("ما قدرتش نشغلو.", 11.5f, Ui.ERR));
        }
        return card;
    }

    Button chip(String label, int bg, int fg) {
        Button b = new Button(act);
        b.setText(label);
        b.setTextSize(12);
        b.setTextColor(fg);
        b.setAllCaps(false);
        b.setBackground(Ui.round(bg, 9, act));
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        lp.setMargins(0, 0, dp(8), 0);
        b.setLayoutParams(lp);
        return b;
    }

    View resultCard(Protocol.Msg m) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(Ui.CODE_BG, 14, Ui.BORDER, 1, act));
        card.setPadding(dp(12), dp(8), dp(12), dp(10));

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("النتيجة · exit " + m.exitCode, 10.5f, m.exitCode == 0 ? Ui.OK : Ui.ERR);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button copy = chip("نسخ", Ui.SURFACE_2, Ui.DIM);
        copy.setTextSize(10.5f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
        head.addView(copy, clp);
        copy.setOnClickListener(v -> host.onCopy(m.output));
        card.addView(head);

        TextView out = text(m.output, 12, 0xFFC3D2E6);
        out.setTypeface(Typeface.MONOSPACE);
        out.setTextIsSelectable(true);
        out.setPadding(0, dp(6), 0, 0);
        card.addView(out);
        return card;
    }
}
