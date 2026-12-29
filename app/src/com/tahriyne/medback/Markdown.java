package com.tahriyne.medback;

import java.util.ArrayList;
import java.util.List;

/**
 * Small markdown parser for chat messages. Pure Java, no Android types, so it can be tested
 * outside the app. It produces blocks and inline tokens; the UI turns them into views and spans.
 */
public class Markdown {

    public static final int P = 0;
    public static final int H1 = 1;
    public static final int H2 = 2;
    public static final int H3 = 3;
    public static final int UL = 4;
    public static final int OL = 5;
    public static final int CODE = 6;
    public static final int QUOTE = 7;
    public static final int HR = 8;
    public static final int TABLE = 9;

    public static final int T_PLAIN = 0;
    public static final int T_BOLD = 1;
    public static final int T_ITALIC = 2;
    public static final int T_CODE = 3;
    public static final int T_STRIKE = 4;
    public static final int T_LINK = 5;

    public static class Block {
        public int type;
        public String text = "";
        public List<String> items = new ArrayList<>();
        public String lang = "";
        public String code = "";
        public List<String> rows = new ArrayList<>();
    }

    public static class Tok {
        public String text;
        public int style;
        public String url;

        Tok(String text, int style, String url) {
            this.text = text;
            this.style = style;
            this.url = url;
        }
    }

    public static List<Block> parse(String md) {
        List<Block> out = new ArrayList<>();
        if (md == null) return out;
        String[] lines = md.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);

        StringBuilder para = new StringBuilder();
        Block list = null;
        Block quote = null;
        boolean inCode = false;
        String codeLang = "";
        StringBuilder code = new StringBuilder();

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];

            if (inCode) {
                if (line.trim().startsWith("```")) {
                    Block b = new Block();
                    b.type = CODE;
                    b.lang = codeLang;
                    b.code = code.toString();
                    out.add(b);
                    inCode = false;
                    code.setLength(0);
                    codeLang = "";
                } else {
                    code.append(line).append("\n");
                }
                continue;
            }

            String t = line.trim();

            if (t.startsWith("```")) {
                flushPara(out, para);
                flushList(out, list);
                list = null;
                flushQuote(out, quote);
                quote = null;
                inCode = true;
                codeLang = t.substring(3).trim();
                continue;
            }

            if (t.isEmpty()) {
                flushPara(out, para);
                flushList(out, list);
                list = null;
                flushQuote(out, quote);
                quote = null;
                continue;
            }

            if (t.equals("---") || t.equals("***") || t.equals("___")) {
                flushPara(out, para);
                flushList(out, list);
                list = null;
                flushQuote(out, quote);
                quote = null;
                Block b = new Block();
                b.type = HR;
                out.add(b);
                continue;
            }

            if (t.startsWith("#")) {
                int lvl = 0;
                while (lvl < t.length() && t.charAt(lvl) == '#') lvl++;
                if (lvl <= 3 && lvl < t.length() && t.charAt(lvl) == ' ') {
                    flushPara(out, para);
                    flushList(out, list);
                    list = null;
                    flushQuote(out, quote);
                    quote = null;
                    Block b = new Block();
                    b.type = lvl == 1 ? H1 : (lvl == 2 ? H2 : H3);
                    b.text = t.substring(lvl + 1).trim();
                    out.add(b);
                    continue;
                }
            }

            if (t.startsWith(">")) {
                flushPara(out, para);
                flushList(out, list);
                list = null;
                if (quote == null) {
                    quote = new Block();
                    quote.type = QUOTE;
                } else {
                    quote.text += "\n";
                }
                quote.text += t.replaceFirst("^>+ ?", "");
                continue;
            }
            flushQuote(out, quote);
            quote = null;

            if (isBullet(t)) {
                flushPara(out, para);
                if (list == null || list.type != UL) {
                    flushList(out, list);
                    list = new Block();
                    list.type = UL;
                }
                list.items.add(t.substring(1).trim());
                continue;
            }

            if (isOrdered(t)) {
                flushPara(out, para);
                if (list == null || list.type != OL) {
                    flushList(out, list);
                    list = new Block();
                    list.type = OL;
                }
                list.items.add(t.substring(t.indexOf('.') + 1).trim());
                continue;
            }
            flushList(out, list);
            list = null;

            if (t.startsWith("|") && t.endsWith("|") && t.length() > 2) {
                flushPara(out, para);
                Block table = null;
                if (!out.isEmpty() && out.get(out.size() - 1).type == TABLE) {
                    table = out.get(out.size() - 1);
                }
                if (table == null) {
                    table = new Block();
                    table.type = TABLE;
                    out.add(table);
                }
                if (!t.matches("^\\|[\\s:\\-|]+\\|$")) table.rows.add(t);
                continue;
            }

            if (para.length() > 0) para.append("\n");
            para.append(t);
        }

        if (inCode) {
            Block b = new Block();
            b.type = CODE;
            b.lang = codeLang;
            b.code = code.toString();
            out.add(b);
        }
        flushPara(out, para);
        flushList(out, list);
        flushQuote(out, quote);
        return out;
    }

    private static boolean isBullet(String t) {
        return (t.startsWith("- ") || t.startsWith("* ") || t.startsWith("• ")) && t.length() > 2;
    }

    private static boolean isOrdered(String t) {
        int i = 0;
        while (i < t.length() && Character.isDigit(t.charAt(i))) i++;
        return i > 0 && i < t.length() - 1 && t.charAt(i) == '.' && t.charAt(i + 1) == ' ';
    }

    private static void flushPara(List<Block> out, StringBuilder para) {
        if (para.length() == 0) return;
        Block b = new Block();
        b.type = P;
        b.text = para.toString();
        out.add(b);
        para.setLength(0);
    }

    private static void flushList(List<Block> out, Block list) {
        if (list != null && !list.items.isEmpty()) out.add(list);
    }

    private static void flushQuote(List<Block> out, Block quote) {
        if (quote != null && !quote.text.isEmpty()) out.add(quote);
    }

    /** Inline tokens: bold, italic, inline code, strike, links. */
    public static List<Tok> inline(String s) {
        List<Tok> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        StringBuilder buf = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);

            if (c == '`') {
                int end = s.indexOf('`', i + 1);
                if (end > i) {
                    push(out, buf);
                    out.add(new Tok(s.substring(i + 1, end), T_CODE, null));
                    i = end + 1;
                    continue;
                }
            }

            if (c == '*' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
                int end = s.indexOf("**", i + 2);
                if (end > i + 1) {
                    push(out, buf);
                    out.add(new Tok(s.substring(i + 2, end), T_BOLD, null));
                    i = end + 2;
                    continue;
                }
            }

            if (c == '_' && i + 1 < s.length() && s.charAt(i + 1) == '_') {
                int end = s.indexOf("__", i + 2);
                if (end > i + 1) {
                    push(out, buf);
                    out.add(new Tok(s.substring(i + 2, end), T_BOLD, null));
                    i = end + 2;
                    continue;
                }
            }

            if (c == '~' && i + 1 < s.length() && s.charAt(i + 1) == '~') {
                int end = s.indexOf("~~", i + 2);
                if (end > i + 1) {
                    push(out, buf);
                    out.add(new Tok(s.substring(i + 2, end), T_STRIKE, null));
                    i = end + 2;
                    continue;
                }
            }

            if (c == '*') {
                int end = s.indexOf('*', i + 1);
                if (end > i + 1 && end - i < 200) {
                    push(out, buf);
                    out.add(new Tok(s.substring(i + 1, end), T_ITALIC, null));
                    i = end + 1;
                    continue;
                }
            }

            if (c == '[') {
                int close = s.indexOf(']', i);
                if (close > i && close + 1 < s.length() && s.charAt(close + 1) == '(') {
                    int par = s.indexOf(')', close);
                    if (par > close) {
                        push(out, buf);
                        out.add(new Tok(s.substring(i + 1, close), T_LINK, s.substring(close + 2, par)));
                        i = par + 1;
                        continue;
                    }
                }
            }

            buf.append(c);
            i++;
        }
        push(out, buf);
        return out;
    }

    private static void push(List<Tok> out, StringBuilder buf) {
        if (buf.length() > 0) {
            out.add(new Tok(buf.toString(), T_PLAIN, null));
            buf.setLength(0);
        }
    }

    /** Plain text of an inline string, markers removed. Used for previews and tests. */
    public static String plain(String s) {
        StringBuilder sb = new StringBuilder();
        for (Tok t : inline(s)) sb.append(t.text);
        return sb.toString();
    }
}
