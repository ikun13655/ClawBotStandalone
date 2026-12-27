package com.clawbot.standalone;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

public final class Ui {
    public static final int BG = 0xFFF3F5FB;
    public static final int CARD = 0xFFFFFFFF;
    public static final int PRIMARY = 0xFF5B6CFF;
    public static final int PRIMARY_DARK = 0xFF3F4EDB;
    public static final int PRIMARY_SOFT = 0xFFEEF1FF;
    public static final int TEXT = 0xFF1F2430;
    public static final int SUB = 0xFF6B7280;
    public static final int OK = 0xFF16A34A;
    public static final int WARN = 0xFFD97706;
    public static final int ERR = 0xFFDC2626;
    public static final int BORDER = 0xFFDFE3EE;
    public static final int INPUT_BG = 0xFFF6F7FB;
    public static final int CHIP_BG = 0xFFE8EBFF;

    private Ui() {}

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable rounded(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable roundedStroke(int fill, int strokeColor, float strokeDp, float radiusDp, Context c) {
        GradientDrawable g = rounded(fill, radiusDp, c);
        g.setStroke(Math.max(1, dp(c, strokeDp)), strokeColor);
        return g;
    }

    public static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout horizontal(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams weight1() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    public static LinearLayout.LayoutParams lpM(Context c, int w, int h, float left, float top, float right, float bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(c, left), dp(c, top), dp(c, right), dp(c, bottom));
        return p;
    }

    public static LinearLayout.LayoutParams margins(Context c, LinearLayout.LayoutParams p, float left, float top, float right, float bottom) {
        p.setMargins(dp(c, left), dp(c, top), dp(c, right), dp(c, bottom));
        return p;
    }

    public static TextView tv(Context c, CharSequence text, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(dp(c, 2), 1f);
        return t;
    }

    public static TextView section(Context c, String s) {
        TextView t = tv(c, s, 13f, PRIMARY_DARK, true);
        t.setPadding(dp(c, 6), dp(c, 12), 0, dp(c, 6));
        return t;
    }

    public static TextView hint(Context c, String s) {
        return tv(c, s, 12f, SUB, false);
    }

    public static TextView chip(Context c, String s, int textColor, int bgColor) {
        TextView t = tv(c, s, 11f, textColor, true);
        t.setPadding(dp(c, 7), dp(c, 2), dp(c, 7), dp(c, 2));
        t.setBackground(rounded(bgColor, 8, c));
        return t;
    }

    public static Button btn(Context c, String text, boolean primary) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.setBackground(rounded(PRIMARY, 12, c));
        } else {
            b.setTextColor(PRIMARY_DARK);
            b.setBackground(roundedStroke(PRIMARY_SOFT, 0xFFD5DBFF, 1, 12, c));
        }
        b.setStateListAnimator(null);
        b.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    public static Button btnSmall(Context c, String text, boolean primary) {
        Button b = btn(c, text, primary);
        b.setTextSize(12.5f);
        b.setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6));
        return b;
    }

    public static EditText et(Context c, String hint, String value, int inputType) {
        EditText e = new EditText(c);
        e.setHint(hint);
        if (value != null) e.setText(value);
        e.setInputType(inputType);
        e.setTextSize(14f);
        e.setTextColor(TEXT);
        e.setHintTextColor(0xFF9CA3AF);
        e.setBackground(roundedStroke(INPUT_BG, BORDER, 1, 10, c));
        e.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        return e;
    }

    public static EditText etSingle(Context c, String hint, String value) {
        return et(c, hint, value, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    }

    public static EditText etNumber(Context c, String hint, String value) {
        return et(c, hint, value, InputType.TYPE_CLASS_NUMBER);
    }

    public static EditText etMultiline(Context c, String hint, String value) {
        EditText e = et(c, hint, value, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setMinLines(4);
        e.setHorizontallyScrolling(false);
        return e;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = vertical(c);
        l.setBackground(roundedStroke(CARD, BORDER, 1, 16, c));
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        l.setLayoutParams(margins(c, matchWrap(), 0, 5, 0, 5));
        return l;
    }

    public static LinearLayout plainBox(Context c) {
        LinearLayout l = vertical(c);
        l.setLayoutParams(margins(c, matchWrap(), 0, 6, 0, 6));
        return l;
    }

    public static View divider(Context c) {
        View v = new View(c);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1)));
        p.setMargins(0, dp(c, 8), 0, dp(c, 8));
        v.setLayoutParams(p);
        v.setBackgroundColor(0xFFEDEFF5);
        return v;
    }

    public static View spacer(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, dp)));
        return v;
    }

    /** 一行「标签：值」，返回 value TextView 方便后续更新 */
    public static TextView kvRow(LinearLayout parent, Context c, String label, String value) {
        LinearLayout row = horizontal(c);
        TextView k = tv(c, label, 13f, SUB, false);
        row.addView(k, new LinearLayout.LayoutParams(dp(c, 86), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = tv(c, value, 13f, TEXT, false);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(v);
        parent.addView(row, margins(c, matchWrap(), 0, 3, 0, 3));
        return v;
    }

    public static void toast(Context c, String msg) {
        Handler h = new Handler(Looper.getMainLooper());
        h.post(() -> {
            try { Toast.makeText(c.getApplicationContext(), msg, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {}
        });
    }

    public static String str(EditText e) {
        return e.getText() == null ? "" : e.getText().toString().trim();
    }

    public static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }

    public static AlertDialog progress(Context c, String msg) {
        LinearLayout box = vertical(c);
        int p = dp(c, 22);
        box.setPadding(p, p, p, p);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        ProgressBar pb = new ProgressBar(c);
        box.addView(pb, new LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)));
        TextView t = tv(c, msg, 13f, SUB, false);
        t.setPadding(0, dp(c, 10), 0, 0);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        AlertDialog d = new AlertDialog.Builder(c).setView(box).setCancelable(false).create();
        try { d.show(); } catch (Exception ignored) {}
        return d;
    }

    public static void alert(Context c, String title, String msg) {
        try {
            new AlertDialog.Builder(c).setTitle(title).setMessage(msg).setPositiveButton("好的", null).show();
        } catch (Exception ignored) {}
    }

    /** 可滚动长文本弹窗 */
    public static void alertScroll(Context c, String title, String msg, boolean monospace) {
        try {
            ScrollView sv = new ScrollView(c);
            int p = dp(c, 16);
            sv.setPadding(p, dp(c, 8), p, dp(c, 8));
            TextView t = tv(c, msg, monospace ? 11.5f : 13f, TEXT, false);
            if (monospace) t.setTypeface(Typeface.MONOSPACE);
            t.setTextIsSelectable(true);
            sv.addView(t);
            FrameLayout wrap = new FrameLayout(c);
            int maxH = Math.round(c.getResources().getDisplayMetrics().heightPixels * 0.62f);
            wrap.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(maxH, Math.max(dp(c, 160), msg.split("\n").length * dp(c, 18) + dp(c, 60)))));
            new AlertDialog.Builder(c).setTitle(title).setView(wrap).setPositiveButton("关闭", null).show();
        } catch (Exception e) {
            alert(c, title, msg);
        }
    }

    public static void applyDialogWidth(AlertDialog d, Context c, float widthDp) {
        try {
            if (d.getWindow() != null) {
                int w = Math.min(c.getResources().getDisplayMetrics().widthPixels - dp(c, 32), dp(c, widthDp));
                d.getWindow().setLayout(w, WindowManager.LayoutParams.WRAP_CONTENT);
            }
        } catch (Exception ignored) {}
    }

    public static String optStr(JSONObject o, String k, String def) {
        return o == null ? def : o.optString(k, def);
    }
}