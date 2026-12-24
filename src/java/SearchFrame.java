package org.chromium.chrome.browser.search_app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Window;

import androidx.annotation.ColorInt;
import androidx.core.graphics.ColorUtils;

import org.chromium.base.ContextUtils;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.components.browser_ui.styles.ChromeColors;
import org.chromium.ui.base.DeviceFormFactor;

/** The coloured frame that pages sit in, and the glass that panels are made of. */
public class SearchFrame {
    private static final int EDGE_DP = 5;
    private static final int BLUR_DP = 28;

    private static SharedPreferences prefs() {
        return ContextUtils.getApplicationContext().getSharedPreferences("search_look", 0);
    }

    static boolean on() {
        return prefs().getBoolean("frame", true);
    }

    static void setOn(boolean on) {
        prefs().edit().putBoolean("frame", on).apply();
        SearchThemes.redraw();
    }

    /** How far a page is set in from each side, in pixels. */
    public static int inset(Tab tab, boolean fullscreen) {
        if (fullscreen
                || tab == null
                || tab.isCustomTab()
                || tab.isNativePage()
                || tab.isShowingCustomView()
                || !on()) {
            return 0;
        }
        Context context = tab.getContext();
        if (DeviceFormFactor.isNonMultiDisplayContextOnTablet(context)) return 0;
        return px(context, EDGE_DP);
    }

    public static @ColorInt int colour(Context context, boolean incognito) {
        return ChromeColors.getDefaultThemeColor(context, incognito);
    }

    /**
     * Makes a window of frosted glass that shows what's behind it. Phones that can't blur, or don't while they
     * save power, get a panel you can't see through.
     */
    static void glass(Window window, boolean incognito, int cornerDp) {
        Context context = window.getContext();
        boolean blur =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        && window.getWindowManager().isCrossWindowBlurEnabled();
        int frame = colour(context, incognito);
        boolean dark = incognito || isDark(context);
        // One corner leans a little towards another colour, so that a large panel isn't flat.
        int other = turn(frame, 28);
        int alpha = blur ? (dark ? 0xCC : 0xB0) : 0xFF;
        GradientDrawable back =
                new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[] {
                            ColorUtils.setAlphaComponent(frame, alpha),
                            ColorUtils.setAlphaComponent(other, alpha)
                        });
        back.setCornerRadius(px(context, cornerDp));
        back.setStroke(
                Math.max(1, px(context, 1)),
                ColorUtils.setAlphaComponent(Color.WHITE, dark ? 0x26 : 0x80));
        window.setBackgroundDrawable(back);
        if (blur) window.setBackgroundBlurRadius(px(context, BLUR_DP));
    }

    static boolean isDark(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /** The same colour some way round the colour wheel. Greys stay as they are. */
    private static @ColorInt int turn(@ColorInt int colour, int degrees) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(colour, hsl);
        hsl[0] = (hsl[0] + degrees) % 360;
        return ColorUtils.HSLToColor(hsl);
    }

    static int px(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

}
