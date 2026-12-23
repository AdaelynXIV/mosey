package org.chromium.chrome.browser.search_app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;

import com.google.android.material.color.DynamicColors;

import org.chromium.base.ApplicationStatus;
import org.chromium.base.ContextUtils;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.ntp_customization.NtpCustomizationUtils;

/** The app's colours: greys, one colour of your choice, or the wallpaper's. And black for dark mode. */
public class SearchThemes {
    /** What's saved, what it's called, and the colour the rest is made from. */
    static final String[] IDS = {
        "grey", "blue", "teal", "green", "yellow", "orange", "red", "pink", "purple", "wallpaper"
    };

    static final String[] NAMES = {
        "Grey", "Blue", "Teal", "Green", "Yellow", "Orange", "Red", "Pink", "Purple",
        "Match my wallpaper"
    };

    private static final String[] SEEDS = {
        "", "#3B82F6", "#14B8A6", "#22C55E", "#EAB308", "#F97316", "#EF4444", "#EC4899", "#8B5CF6",
        ""
    };

    private static SharedPreferences prefs() {
        return ContextUtils.getApplicationContext().getSharedPreferences("search_look", 0);
    }

    static String colour() {
        return prefs().getString("colour", "grey");
    }

    static boolean black() {
        return prefs().getBoolean("black", false);
    }

    static void setColour(String id) {
        prefs().edit().putString("colour", id).apply();
        redraw();
    }

    static void setBlack(boolean on) {
        prefs().edit().putBoolean("black", on).apply();
        redraw();
    }

    private static void redraw() {
        for (Activity activity : ApplicationStatus.getRunningActivities()) {
            if (!activity.isFinishing()) activity.recreate();
        }
    }

    /** Called while a window is being made, before anything in it is drawn. */
    public static void apply(Activity activity, boolean colours) {
        if (colours && DynamicColors.isDynamicColorAvailable()) {
            String id = colour();
            if (id.equals("wallpaper")) {
                DynamicColors.applyToActivityIfAvailable(activity);
            } else {
                for (int i = 0; i < IDS.length; i++) {
                    if (!IDS[i].equals(id) || SEEDS[i].isEmpty()) continue;
                    NtpCustomizationUtils.applyDynamicColorToActivity(
                            activity, Color.parseColor(SEEDS[i]));
                }
            }
        }
        int night =
                activity.getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK;
        if (black() && night == Configuration.UI_MODE_NIGHT_YES) {
            activity.getTheme().applyStyle(R.style.ThemeOverlay_Search_Black, /* force= */ true);
        }
    }
}
