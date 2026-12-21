package com.yunga.yungatube;

import android.content.Context;
import android.content.SharedPreferences;

/** Small on/off settings shared by the screens and the playback service. */
final class Prefs {
    private Prefs() {}

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(Api.PREFS,0);
    }

    static boolean sponsorBlock(Context c) { return p(c).getBoolean("sponsorblock",true); }
    static void toggleSponsorBlock(Context c) {
        p(c).edit().putBoolean("sponsorblock",!sponsorBlock(c)).apply();
    }

    static boolean autoplay(Context c) { return p(c).getBoolean("autoplay",true); }
    static void toggleAutoplay(Context c) {
        p(c).edit().putBoolean("autoplay",!autoplay(c)).apply();
    }

    /** Swipe up/down in full screen to change brightness (left) and volume (right). Off by default. */
    static boolean swipeAdjust(Context c) { return p(c).getBoolean("swipe_adjust",false); }
    static void setSwipeAdjust(Context c,boolean on) {
        p(c).edit().putBoolean("swipe_adjust",on).apply();
    }

    /** Preferred subtitle language ("" = off, "es-auto" = auto-translated to Spanish). */
    static String captions(Context c) { return p(c).getString("captions",""); }
    static void setCaptions(Context c,String value) {
        p(c).edit().putString("captions",value==null?"":value).apply();
    }
}
