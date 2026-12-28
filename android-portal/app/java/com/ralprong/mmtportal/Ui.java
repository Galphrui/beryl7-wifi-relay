package com.ralprong.mmtportal;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class Ui {
    public static final int BG = 0xFF0F141B;
    public static final int PANEL = 0xFF171E28;
    public static final int PANEL2 = 0xFF1D2633;
    public static final int LINE = 0xFF2A3646;
    public static final int TEXT = 0xFFE6EDF5;
    public static final int MUTED = 0xFF93A4B8;
    public static final int DIM = 0xFF6F8299;
    public static final int ACCENT = 0xFF4EA1FF;
    public static final int ACCENT_SOFT = 0xFF9FD0FF;
    public static final int GREEN = 0xFF35C48D;
    public static final int WARN = 0xFFF0B429;
    public static final int DANGER = 0xFFFF6B6B;
    public static final int PURPLE = 0xFFB18CFF;
    public static final int TOP = 0xFF0C1118;
    public static final int SUB = 0xFF111821;
    public static final int BTN_PRIMARY = 0xFF1B3A5C;
    public static final int BTN_PRIMARY_LINE = 0xFF2F6EA8;
    public static final int BTN_GREEN = 0xFF173D2D;
    public static final int BTN_GREEN_LINE = 0xFF2B6B4F;
    public static final int BTN_DANGER = 0xFF3D1D1D;
    public static final int BTN_DANGER_LINE = 0xFF7A3535;
    public static final int BTN_NEUTRAL = 0xFF1D2633;
    public static final int ICON_BG = 0xFF232F3F;

    private Ui() {
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(Context c, int fill, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (strokeDp > 0) {
            g.setStroke(Math.max(1, dp(c, strokeDp)), strokeColor);
        }
        return g;
    }

    public static GradientDrawable roundedTop(Context c, int fill, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        float r = dp(c, radiusDp);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    public static GradientDrawable circle(Context c, int fill, int strokeColor, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        if (strokeDp > 0) {
            g.setStroke(Math.max(1, dp(c, strokeDp)), strokeColor);
        }
        return g;
    }

    public static Drawable ripple(Context c, int fill, int strokeColor, float strokeDp, float radiusDp) {
        Drawable content = rounded(c, fill, radiusDp, strokeColor, strokeDp);
        return new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), content, null);
    }

    public static Drawable pressable(Context c, int fill, int strokeColor, float strokeDp, float radiusDp) {
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_pressed},
                rounded(c, lighten(fill, 0.10f), radiusDp, strokeColor, strokeDp));
        sd.addState(new int[]{android.R.attr.state_enabled},
                rounded(c, fill, radiusDp, strokeColor, strokeDp));
        sd.addState(new int[]{},
                rounded(c, setAlpha(fill, 0.45f), radiusDp, strokeColor, strokeDp));
        return sd;
    }

    public static int lighten(int color, float f) {
        int r = (int) Math.min(255, Color.red(color) + 255 * f);
        int g = (int) Math.min(255, Color.green(color) + 255 * f);
        int b = (int) Math.min(255, Color.blue(color) + 255 * f);
        return Color.argb(Color.alpha(color), r, g, b);
    }

    public static int setAlpha(int color, float a) {
        return Color.argb((int) (255 * a), Color.red(color), Color.green(color), Color.blue(color));
    }

    public static TextView text(Context c, CharSequence s, float spSize, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(t.getTypeface(), Typeface.BOLD);
        }
        t.setLineSpacing(dp(c, 2), 1.0f);
        return t;
    }

    public static TextView button(Context c, CharSequence s, int fill, int stroke, int textColor) {
        TextView b = text(c, s, 13f, textColor, false);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 12), dp(c, 9), dp(c, 12), dp(c, 9));
        b.setBackground(pressable(c, fill, stroke, 1f, 9f));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    public static TextView smallButton(Context c, CharSequence s, int fill, int stroke, int textColor) {
        TextView b = text(c, s, 11.5f, textColor, false);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 10), dp(c, 5), dp(c, 10), dp(c, 5));
        b.setBackground(pressable(c, fill, stroke, 1f, 8f));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    /** Small colored pill label (e.g. mode name, "当前生效"). */
    public static TextView badge(Context c, CharSequence s, int color) {
        TextView t = text(c, s, 10.5f, color, true);
        t.setPadding(dp(c, 7), dp(c, 2), dp(c, 7), dp(c, 2));
        t.setBackground(rounded(c, setAlpha(color, 0.16f), 6f, setAlpha(color, 0.45f), 1f));
        t.setSingleLine(true);
        return t;
    }

    public static View dot(Context c, int color, int sizeDp) {
        View v = new View(c);
        v.setBackground(circle(c, color, 0, 0));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    /** Panel card with rounded corners, border and inner padding. */
    public static LinearLayout card(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(c, PANEL, 14f, LINE, 1f));
        box.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        return box;
    }

    /** Inner sub-card (slightly lighter) for blocks inside a card. */
    public static LinearLayout subCard(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(c, PANEL2, 10f, LINE, 1f));
        box.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        return box;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lpMatch() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams lpWeight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    public static LinearLayout.LayoutParams lpWithTop(int topDp, Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topDp);
        return lp;
    }

    public static LinearLayout.LayoutParams lpWithBottom(int bottomDp, Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, bottomDp);
        return lp;
    }

    /** Section caption above a group of cards. */
    public static TextView sectionTitle(Context c, String s) {
        TextView t = text(c, s, 12.5f, Ui.MUTED, true);
        t.setPadding(dp(c, 2), 0, dp(c, 2), 0);
        return t;
    }

    /** Key/value row used in cards. */
    public static LinearLayout kvRow(Context c, String k, String v) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(c, 5), 0, dp(c, 5));
        TextView kt = text(c, k, 12.5f, Ui.MUTED, false);
        row.addView(kt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView vt = text(c, (v == null || v.isEmpty()) ? "-" : v, 12.5f, Ui.TEXT, false);
        vt.setGravity(Gravity.END);
        vt.setMaxWidth(dp(c, 340));
        row.addView(vt, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Ui.LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1))));
        return v;
    }

    public static View spacer(Context c, int wDp, int hDp) {
        View v = new View(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                wDp < 0 ? wDp : dp(c, wDp), hDp < 0 ? hDp : dp(c, hDp));
        v.setLayoutParams(lp);
        return v;
    }

    public static void toast(Context c, String s) {
        Toast.makeText(c.getApplicationContext(), s, Toast.LENGTH_SHORT).show();
    }

    // ===================== formatting helpers =====================

    public static String fmtTime(long epochSec) {
        if (epochSec <= 0) {
            return "-";
        }
        SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA);
        return f.format(new Date(epochSec * 1000L));
    }

    public static String fmtClock(long epochSec) {
        if (epochSec <= 0) {
            return "-";
        }
        SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);
        return f.format(new Date(epochSec * 1000L));
    }

    public static String fmtBytes(long b) {
        if (b < 0) {
            b = 0;
        }
        if (b < 1024) {
            return b + " B";
        }
        double kb = b / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, kb < 10 ? "%.1f KB" : "%.0f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.US, mb < 10 ? "%.2f MB" : "%.1f MB", mb);
        }
        double gb = mb / 1024.0;
        if (gb < 1024) {
            return String.format(Locale.US, gb < 10 ? "%.2f GB" : "%.1f GB", gb);
        }
        double tb = gb / 1024.0;
        return String.format(Locale.US, "%.2f TB", tb);
    }

    public static String fmtSpeed(double bytesPerSec) {
        if (bytesPerSec < 0) {
            bytesPerSec = 0;
        }
        return fmtBytes((long) bytesPerSec) + "/s";
    }

    public static String fmtDur(long sec) {
        if (sec <= 0) {
            return "-";
        }
        long d = sec / 86400;
        long h = (sec % 86400) / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) {
            sb.append(d).append("天 ");
        }
        if (h > 0) {
            sb.append(h).append("小时 ");
        }
        if (m > 0) {
            sb.append(m).append("分 ");
        }
        if (d == 0 && h == 0) {
            sb.append(s).append("秒");
        }
        return sb.toString().trim();
    }

    public static String shortHash(String h) {
        if (h == null || h.isEmpty()) {
            return "-";
        }
        return h.length() > 12 ? h.substring(0, 12) + "…" : h;
    }

    public static String modeName(String mode) {
        if ("cat".equals(mode)) {
            return "猫猫云旧链路";
        }
        if ("mihomo".equals(mode)) {
            return "软路由 Mihomo";
        }
        if ("plugin".equals(mode)) {
            return "猫猫云官方插件";
        }
        return mode == null || mode.isEmpty() ? "未知" : mode;
    }

    public static String modeShort(String mode) {
        if ("cat".equals(mode)) {
            return "cat";
        }
        if ("mihomo".equals(mode)) {
            return "mihomo";
        }
        if ("plugin".equals(mode)) {
            return "plugin";
        }
        return mode == null ? "" : mode;
    }

    public static int modeColor(String mode) {
        if ("cat".equals(mode)) {
            return PURPLE;
        }
        if ("mihomo".equals(mode)) {
            return ACCENT;
        }
        if ("plugin".equals(mode)) {
            return GREEN;
        }
        return MUTED;
    }

    public static String stateZh(String st) {
        if ("running".equals(st)) {
            return "运行中";
        }
        if ("exited".equals(st) || "stopped".equals(st)) {
            return "已停止";
        }
        if ("restarting".equals(st)) {
            return "重启中";
        }
        if ("paused".equals(st)) {
            return "已暂停";
        }
        if ("missing".equals(st)) {
            return "未找到";
        }
        if (st == null || st.isEmpty()) {
            return "未知";
        }
        return st;
    }

    public static String yesNo(boolean b) {
        return b ? "正常" : "异常";
    }
}
