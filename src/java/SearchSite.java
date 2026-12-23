package org.chromium.chrome.browser.search_app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.materialswitch.MaterialSwitch;

import org.chromium.chrome.browser.desktop_site.DesktopSiteUtils;
import org.chromium.chrome.browser.night_mode.WebContentsDarkModeController;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabUtils;
import org.chromium.components.browser_ui.site_settings.WebsitePreferenceBridge;
import org.chromium.components.browser_ui.styles.SemanticColorUtils;
import org.chromium.components.content_settings.ContentSetting;
import org.chromium.components.content_settings.ContentSettingsType;
import org.chromium.content_public.browser.HostZoomMap;
import org.chromium.content_public.browser.WebContents;
import org.chromium.ui.util.ColorUtils;
import org.chromium.url.GURL;

import java.util.function.Consumer;

/** A panel with what you can change about the site you're on. Every choice is remembered for that site. */
public class SearchSite {
    private final Activity mActivity;
    private final Tab mTab;
    private final Profile mProfile;
    private final GURL mUrl;
    private final LinearLayout mRows;
    private final Dialog mDialog;
    private final float mDp;

    public static boolean isFor(Tab tab) {
        if (tab == null || tab.isNativePage() || tab.getWebContents() == null) return false;
        String scheme = tab.getUrl().getScheme();
        return scheme.equals("https") || scheme.equals("http");
    }

    /**
     * @param extensions Opens the extensions menu, or null if there isn't one.
     * @param permissions Opens the engine's own page about the site.
     */
    public static void show(Activity activity, Tab tab, Runnable extensions, Runnable permissions) {
        if (isFor(tab)) new SearchSite(activity, tab).fill(extensions, permissions);
    }

    private SearchSite(Activity activity, Tab tab) {
        mActivity = activity;
        mTab = tab;
        mProfile = tab.getProfile();
        mUrl = tab.getUrl();
        mDp = activity.getResources().getDisplayMetrics().density;
        mRows = new LinearLayout(activity);
        mRows.setOrientation(LinearLayout.VERTICAL);
        mRows.setPadding(px(24), px(20), px(24), px(20));
        mDialog = new Dialog(activity);
        mDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    private void fill(Runnable extensions, Runnable permissions) {
        TextView title = text(mUrl.getHost().replaceFirst("^www\\.", ""), 20, false);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.START);
        title.setPadding(0, 0, 0, px(8));
        mRows.addView(title);

        toggle(
                "Desktop site",
                DesktopSiteUtils.isDesktopSiteEnabled(mProfile, mUrl),
                on -> {
                    DesktopSiteUtils.setRequestDesktopSiteContentSettingsForUrl(mProfile, mUrl, on);
                    TabUtils.switchUserAgent(mTab, on);
                });

        if (ColorUtils.inNightMode(mActivity)) {
            toggle(
                    "Dark page",
                    WebContentsDarkModeController.isEnabledForUrl(mProfile, mUrl),
                    on -> {
                        boolean everywhere =
                                WebContentsDarkModeController.isGlobalUserSettingsEnabled(mProfile);
                        set(
                                ContentSettingsType.AUTO_DARK_WEB_CONTENT,
                                on == everywhere
                                        ? ContentSetting.DEFAULT
                                        : on ? ContentSetting.ALLOW : ContentSetting.BLOCK);
                        WebContents contents = mTab.getWebContents();
                        if (contents != null) contents.notifyRendererPreferenceUpdate();
                    });
        }

        setting("Block ads and trackers", ContentSettingsType.ADS, /* onMeansAllow= */ false);
        setting("JavaScript", ContentSettingsType.JAVASCRIPT, /* onMeansAllow= */ true);
        toggle(
                "On the start page",
                SearchStart.isPinned(mUrl.getSpec()),
                on -> {
                    if (on) {
                        SearchStart.pin(mTab.getTitle(), mUrl.getSpec());
                    } else {
                        SearchStart.unpin(mUrl.getSpec());
                    }
                });
        size();
        apps();

        if (extensions != null) button("Extensions on this site", extensions);
        button("Permissions and cookies", permissions);

        ScrollView scroll = new ScrollView(mActivity);
        scroll.addView(mRows);
        GradientDrawable back = new GradientDrawable();
        back.setColor(SemanticColorUtils.getColorSurfaceContainer(mActivity));
        back.setCornerRadius(px(28));
        scroll.setBackground(back);
        mDialog.setContentView(scroll);
        Window window = mDialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.getDecorView().setPadding(px(12), 0, px(12), px(12));
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mDialog.show();
    }

    private void set(int type, int value) {
        WebsitePreferenceBridge.setContentSettingDefaultScope(mProfile, type, mUrl, mUrl, value);
    }

    /** A switch for something the engine keeps per site. The page has to load again to follow it. */
    private void setting(String title, int type, boolean onMeansAllow) {
        boolean allowed =
                WebsitePreferenceBridge.getContentSetting(mProfile, type, mUrl, mUrl)
                        == ContentSetting.ALLOW;
        toggle(
                title,
                allowed == onMeansAllow,
                on -> {
                    set(type, on == onMeansAllow ? ContentSetting.ALLOW : ContentSetting.BLOCK);
                    mTab.reload();
                });
    }

    /** Smaller, larger, and the size in between. The engine keeps it for the whole site. */
    private void size() {
        LinearLayout row = new LinearLayout(mActivity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(px(56));
        TextView label = text("Page size", 16, false);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = text("", 16, true);
        value.setGravity(Gravity.CENTER);
        TextView smaller = step("−", "Smaller");
        TextView larger = step("+", "Larger");
        row.addView(smaller);
        row.addView(value, new LinearLayout.LayoutParams(px(64), -2));
        row.addView(larger);
        mRows.addView(row);
        Runnable show =
                () -> {
                    WebContents contents = mTab.getWebContents();
                    if (contents == null) return;
                    double level = HostZoomMap.getZoomLevel(contents);
                    value.setText(
                            Math.round(100 * Math.pow(HostZoomMap.TEXT_SIZE_MULTIPLIER_RATIO, level))
                                    + "%");
                };
        smaller.setOnClickListener(v -> resize(-1, show));
        larger.setOnClickListener(v -> resize(1, show));
        show.run();
    }

    /** What to do with links to this site. Each tap goes to the next choice. */
    private void apps() {
        LinearLayout row = new LinearLayout(mActivity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(px(56));
        row.addView(text("Links to this site", 16, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView value =
                text(SearchLinksSettings.CHOICES[SearchLinks.appsMode(mUrl.getHost())], 16, true);
        row.addView(value);
        row.setOnClickListener(
                v -> {
                    int next = (SearchLinks.appsMode(mUrl.getHost()) + 1) % 3;
                    SearchLinks.setAppsMode(mUrl.getHost(), next);
                    value.setText(SearchLinksSettings.CHOICES[next]);
                });
        mRows.addView(row);
    }

    private void resize(int by, Runnable show) {
        WebContents contents = mTab.getWebContents();
        if (contents == null) return;
        double now = HostZoomMap.getZoomLevel(contents);
        double[] levels = HostZoomMap.AVAILABLE_ZOOM_FACTORS;
        // The next one along, whether or not the size now is one of them.
        double next = now;
        for (int i = 0; i < levels.length; i++) {
            double level = by > 0 ? levels[i] : levels[levels.length - 1 - i];
            if (by * (level - now) > 0.01) {
                next = level;
                break;
            }
        }
        HostZoomMap.setZoomLevel(contents, next);
        show.run();
    }

    private void toggle(String title, boolean on, Consumer<Boolean> changed) {
        MaterialSwitch row = new MaterialSwitch(mActivity);
        row.setText(title);
        row.setTextSize(16);
        row.setTextColor(SemanticColorUtils.getDefaultTextColor(mActivity));
        row.setMinHeight(px(56));
        row.setChecked(on);
        row.setOnCheckedChangeListener((view, value) -> changed.accept(value));
        mRows.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void button(String title, Runnable action) {
        TextView row = text(title, 16, false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(px(56));
        row.setOnClickListener(
                v -> {
                    mDialog.dismiss();
                    action.run();
                });
        mRows.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private TextView step(String sign, String meaning) {
        TextView view = text(sign, 24, false);
        view.setContentDescription(meaning);
        view.setGravity(Gravity.CENTER);
        view.setMinWidth(px(48));
        view.setMinHeight(px(48));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        return view;
    }

    private TextView text(String words, int size, boolean soft) {
        TextView view = new TextView(mActivity);
        view.setText(words);
        view.setTextSize(size);
        view.setTextColor(
                soft
                        ? SemanticColorUtils.getDefaultTextColorSecondary(mActivity)
                        : SemanticColorUtils.getDefaultTextColor(mActivity));
        return view;
    }

    private int px(int dp) {
        return Math.round(dp * mDp);
    }
}
