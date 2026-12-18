package com.yunga.yungatube;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import org.json.JSONObject;

final class Ui {
    /** Page background. */
    static int BG;
    /** Raised surfaces: chips, search box, description. */
    static int PANEL;
    static int SOFT;
    /** Primary text (historical name). */
    static int WHITE;
    static int MUTED;
    /** Text drawn on a primary-coloured (WHITE) background. */
    static int ON;
    static int DIVIDER;
    static boolean dark;
    /** Accent colour chosen in Configuración (green by default). */
    static int ACCENT = Color.rgb(22,163,74);
    static final int LIVE = Color.rgb(204,0,0);

    static { palette(false); }

    private Ui() {}

    private static void palette(boolean night) {
        dark = night;
        BG = night ? Color.rgb(15,15,15) : Color.WHITE;
        PANEL = night ? Color.rgb(39,39,39) : Color.rgb(242,242,242);
        SOFT = night ? Color.rgb(63,63,63) : Color.rgb(229,229,229);
        WHITE = night ? Color.rgb(241,241,241) : Color.rgb(15,15,15);
        MUTED = night ? Color.rgb(170,170,170) : Color.rgb(96,96,96);
        DIVIDER = night ? Color.rgb(48,48,48) : Color.rgb(230,230,230);
        ON = BG;
    }

    /** "system", "light" or "dark", chosen in Configuración. */
    static String themeMode(Context c) {
        return c.getSharedPreferences(Api.PREFS,0).getString("theme","system");
    }

    static void setThemeMode(Context c, String mode) {
        c.getSharedPreferences(Api.PREFS,0).edit().putString("theme",mode).apply();
    }

    /** Accent colours offered in Configuración → Color de la app. */
    static final String[] ACCENT_KEYS={"green","blue","sky","teal","purple","pink","red","orange","amber","brown","slate"};
    static final String[] ACCENT_NAMES={"Verde","Azul","Celeste","Turquesa","Morado","Rosa","Rojo","Naranja","Ámbar","Café","Grafito"};
    static final int[] ACCENT_LIGHT={0xFF16A34A,0xFF2563EB,0xFF0284C7,0xFF0D9488,0xFF7C3AED,0xFFDB2777,0xFFDC2626,0xFFEA580C,0xFFD97706,0xFF92603A,0xFF475569};
    static final int[] ACCENT_DARK={0xFF22C55E,0xFF60A5FA,0xFF38BDF8,0xFF2DD4BF,0xFFA78BFA,0xFFF472B6,0xFFF87171,0xFFFB923C,0xFFFBBF24,0xFFC8A27A,0xFF94A3B8};
    private static final int[] STYLE_LIGHT={R.style.Theme_YungaTube,R.style.Theme_YungaTube_Blue,R.style.Theme_YungaTube_Sky,R.style.Theme_YungaTube_Teal,R.style.Theme_YungaTube_Purple,R.style.Theme_YungaTube_Pink,R.style.Theme_YungaTube_Red,R.style.Theme_YungaTube_Orange,R.style.Theme_YungaTube_Amber,R.style.Theme_YungaTube_Brown,R.style.Theme_YungaTube_Slate};
    private static final int[] STYLE_DARK={R.style.Theme_YungaTube_Dark,R.style.Theme_YungaTube_Dark_Blue,R.style.Theme_YungaTube_Dark_Sky,R.style.Theme_YungaTube_Dark_Teal,R.style.Theme_YungaTube_Dark_Purple,R.style.Theme_YungaTube_Dark_Pink,R.style.Theme_YungaTube_Dark_Red,R.style.Theme_YungaTube_Dark_Orange,R.style.Theme_YungaTube_Dark_Amber,R.style.Theme_YungaTube_Dark_Brown,R.style.Theme_YungaTube_Dark_Slate};

    /** Black or white, whichever reads better on the accent colour. */
    static int onAccent() {
        double l=(0.299*Color.red(ACCENT)+0.587*Color.green(ACCENT)+0.114*Color.blue(ACCENT))/255.0;
        return l>0.62 ? Color.rgb(15,15,15) : Color.WHITE;
    }

    static int accentIndex(Context c) {
        String key=c.getSharedPreferences(Api.PREFS,0).getString("accent","green");
        int i=java.util.Arrays.asList(ACCENT_KEYS).indexOf(key);
        return i<0?0:i;
    }

    static void setAccent(Context c, int index) {
        c.getSharedPreferences(Api.PREFS,0).edit().putString("accent",ACCENT_KEYS[index]).apply();
    }

    /** Colours the seek bar of a media3 player view with the accent colour. */
    static void tintPlayer(View playerView) {
        try {
            View bar=playerView.findViewById(androidx.media3.ui.R.id.exo_progress);
            if(bar instanceof androidx.media3.ui.DefaultTimeBar) {
                androidx.media3.ui.DefaultTimeBar timeBar=(androidx.media3.ui.DefaultTimeBar)bar;
                timeBar.setPlayedColor(ACCENT);
                timeBar.setScrubberColor(ACCENT);
            }
        } catch(Exception ignored) {}
    }

    /** Must run before super.onCreate so dialogs follow the same light/dark theme. */
    static void theme(Activity a) {
        String mode = themeMode(a);
        boolean night = "dark".equals(mode) || ("system".equals(mode) &&
            (a.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES);
        palette(night);
        int i = accentIndex(a);
        ACCENT = night ? ACCENT_DARK[i] : ACCENT_LIGHT[i];
        a.setTheme(night ? STYLE_DARK[i] : STYLE_LIGHT[i]);
    }

    private static Boolean tv;

    /** True on Android TV / TV boxes (remote control instead of a touch screen). */
    static boolean isTv(Context c) {
        if (tv == null) {
            android.app.UiModeManager ui = (android.app.UiModeManager)
                c.getSystemService(Context.UI_MODE_SERVICE);
            android.content.pm.PackageManager pm = c.getPackageManager();
            tv = (ui != null && ui.getCurrentModeType()
                    == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION)
                || pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
                || !pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN);
        }
        return tv;
    }

    /** Video columns for feeds: several on a TV, one on a phone. */
    static int columns(Context c) {
        return isTv(c) ? 4 : 1;
    }

    /**
     * Remote-control support: every clickable view becomes focusable and the
     * focused one gets an accent-coloured outline, so it is always clear what OK will open.
     */
    static void remoteFocus(Activity a) {
        if (!isTv(a)) return;
        final View root = a.getWindow().getDecorView();
        final GradientDrawable ring = new GradientDrawable();
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(dp(a,3), ACCENT);
        ring.setCornerRadius(dp(a,10));
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> makeFocusable(root));
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldView, newView) -> {
            if (oldView != null && oldView.getForeground() == ring) oldView.setForeground(null);
            if (newView != null && newView.getForeground() == null
                    && !(newView instanceof android.widget.EditText)) newView.setForeground(ring);
        });
    }

    private static void makeFocusable(View v) {
        if (v.isClickable() && !v.isFocusable()) v.setFocusable(true);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) makeFocusable(g.getChildAt(i));
        }
    }

    /** System bar flags for the current palette. */
    static int barFlags() {
        return dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
    }

    static int dp(Context c, float n) {
        return (int)(n * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    static LinearLayout vertical(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    static LinearLayout horizontal(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    static GradientDrawable background(int color, int radius, Context c) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(c, radius));
        return bg;
    }

    static GradientDrawable oval(int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        return bg;
    }

    static TextView text(Context c, String message, int size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(message);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setFontFeatureSettings("kern");
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    /** Rounded chip: dark when selected, light grey otherwise. */
    static TextView pill(Context c, String message, boolean active) {
        TextView t = text(c, message, 14, active ? onAccent() : WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c,14), dp(c,8), dp(c,14), dp(c,8));
        t.setBackground(background(active ? ACCENT : PANEL, 8, c));
        return t;
    }

    /** Round action button used under the player. */
    static TextView action(Context c, String message) {
        TextView t = text(c, message, 13, WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(dp(c,14), 0, dp(c,14), 0);
        t.setBackground(background(PANEL, 18, c));
        return t;
    }

    /** Flat text icon for app bars. */
    static TextView icon(Context c, String glyph, String description) {
        TextView t = text(c, glyph, 22, WHITE, false);
        t.setGravity(Gravity.CENTER);
        t.setContentDescription(description);
        return t;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(DIVIDER);
        return v;
    }

    static LinearLayout.LayoutParams lp(Context c, int w, int h) {
        return new LinearLayout.LayoutParams(
            w < 0 ? w : dp(c,w),
            h < 0 ? h : dp(c,h)
        );
    }

    static void insets(Activity a, View root) {
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(),
                insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),
                insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.requestApplyInsets();
    }

    static void lightBars(Activity a) {
        a.getWindow().setStatusBarColor(BG);
        a.getWindow().setNavigationBarColor(BG);
        a.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        a.getWindow().getDecorView().setSystemUiVisibility(barFlags());
    }

    /** Installed versionName, so screens never show a stale hard-coded number. */
    static String version(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName; }
        catch (Exception e) { return ""; }
    }

    static String id(JSONObject json) {
        String id = json.optString("videoId", "");
        return id.matches("[A-Za-z0-9_-]{11}") ? id : "";
    }

    static String duration(int seconds) {
        int h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d",h,m,s)
            : String.format(Locale.US, "%d:%02d",m,s);
    }

    /** Spanish compact number: 950, 1,2 mil, 35 mil, 1,2 M, 3 mil M. */
    static String count(long n) {
        if (n < 1000) return Long.toString(Math.max(0,n));
        if (n < 1_000_000) return decimal(n / 1000.0) + " mil";
        if (n < 1_000_000_000) return decimal(n / 1_000_000.0) + " M";
        return decimal(n / 1_000_000_000.0) + " mil M";
    }

    private static String decimal(double value) {
        if (value >= 10) return Long.toString((long) value);
        long tenths = (long) (value * 10);
        return tenths % 10 == 0 ? Long.toString(tenths / 10)
            : (tenths / 10) + "," + (tenths % 10);
    }

    static String views(long n) {
        if (n < 0) return "";
        if (n == 1) return "1 vista";
        return count(n) + (n >= 1_000_000 ? " de vistas" : " vistas");
    }

    static boolean live(JSONObject video) {
        return video.optBoolean("liveNow", false);
    }

    /** "Canal · 1,2 M de vistas · hace 2 días" */
    static String meta(JSONObject video, boolean withChannel) {
        StringBuilder sb = new StringBuilder();
        if (withChannel) sb.append(video.optString("author", "Canal"));
        String v = video.has("viewCount") ? views(video.optLong("viewCount", -1)) : "";
        if (!v.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(live(video) ? count(video.optLong("viewCount")) + " espectadores" : v);
        }
        String when = video.optString("publishedText", "");
        if (!when.isEmpty() && !live(video)) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(when);
        }
        return sb.toString();
    }

    static String compact(JSONObject video) {
        return meta(video, true);
    }

    static String initial(String source) {
        if (source == null || source.isEmpty()) return "Y";
        return source.substring(0,1).toUpperCase(Locale.ROOT);
    }
}
