package com.tahriyne.medback;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;

/** Colours and small drawing helpers shared by the screens. */
public class Ui {

    public static final int BG = 0xFF0B0E13;
    public static final int SURFACE = 0xFF141A22;
    public static final int SURFACE_2 = 0xFF1B232D;
    public static final int BORDER = 0xFF243040;
    public static final int TEXT = 0xFFE9EEF6;
    public static final int DIM = 0xFF93A1B5;
    public static final int ACCENT = 0xFF4C8DFF;
    public static final int ACCENT_DIM = 0xFF16304F;
    public static final int USER = 0xFF1D3B63;
    public static final int OK = 0xFF3DD68C;
    public static final int ERR = 0xFFFF6B6B;
    public static final int WARN = 0xFFFFB020;
    public static final int CODE_BG = 0xFF0F151C;

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static GradientDrawable round(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable round(int color, float radiusDp, int stroke, int strokeDp, Context c) {
        GradientDrawable g = round(color, radiusDp, c);
        g.setStroke(dp(c, strokeDp), stroke);
        return g;
    }
}
