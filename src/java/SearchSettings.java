package org.chromium.chrome.browser.search_app;

import android.os.Bundle;

import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import org.chromium.base.supplier.MonotonicObservableSupplier;
import org.chromium.base.supplier.ObservableSuppliers;
import org.chromium.chrome.browser.settings.ChromeBaseSettingsFragment;
import org.chromium.chrome.browser.tasks.tab_management.archived_tabs.TabArchiveSettingsFragment;
import org.chromium.components.browser_ui.settings.ChromeSwitchPreference;
import org.chromium.components.browser_ui.site_settings.WebsitePreferenceBridge;
import org.chromium.components.content_settings.ContentSettingsType;
import org.chromium.components.prefs.PrefService;
import org.chromium.components.user_prefs.UserPrefs;

import java.util.Arrays;

/** Settings that only Search has: colours, adverts, cookie banners, videos and shortcuts. */
public class SearchSettings extends ChromeBaseSettingsFragment {
    static final String COOKIES = "search.cookie_banners";
    static final String VIDEO = "search.background_video";

    private static final String[] COOKIE_CHOICES = {
        "Leave them", "Decline them", "Accept them"
    };

    private final MonotonicObservableSupplier<String> mPageTitle =
            ObservableSuppliers.createNonNull("Search features");

    @Override
    public MonotonicObservableSupplier<String> getPageTitle() {
        return mPageTitle;
    }

    @Override
    public @AnimationType int getAnimationType() {
        return AnimationType.PROPERTY;
    }

    @Override
    public void onCreatePreferences(Bundle state, String rootKey) {
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(getContext());
        setPreferenceScreen(screen);
        PrefService prefs = UserPrefs.get(getProfile());

        ListPreference colour = list("search_colour", "Colour", SearchThemes.NAMES);
        colour.setEntryValues(SearchThemes.IDS);
        colour.setValue(SearchThemes.colour());
        colour.setSummary(colour.getEntry());
        colour.setOnPreferenceChangeListener(
                (p, value) -> {
                    SearchThemes.setColour((String) value);
                    return true;
                });
        screen.addPreference(colour);

        screen.addPreference(
                toggle(
                        "search_black",
                        "Black background in dark mode",
                        "Uses less battery on AMOLED screens",
                        SearchThemes.black(),
                        SearchThemes::setBlack));

        screen.addPreference(
                toggle(
                        "search_ads",
                        "Block ads and trackers",
                        "You can allow them on a site from This site in the menu",
                        !WebsitePreferenceBridge.isCategoryEnabled(
                                getProfile(), ContentSettingsType.ADS),
                        on ->
                                WebsitePreferenceBridge.setCategoryEnabled(
                                        getProfile(), ContentSettingsType.ADS, !on)));

        ListPreference cookies = list("search_cookies", "Cookie banners", COOKIE_CHOICES);
        cookies.setEntryValues(new String[] {"0", "1", "2"});
        cookies.setValueIndex(Math.max(0, Math.min(2, prefs.getInteger(COOKIES))));
        cookies.setSummary(cookies.getEntry());
        cookies.setOnPreferenceChangeListener(
                (p, value) -> {
                    int choice = Integer.parseInt((String) value);
                    prefs.setInteger(COOKIES, choice);
                    p.setSummary(COOKIE_CHOICES[choice]);
                    return true;
                });
        screen.addPreference(cookies);

        screen.addPreference(
                toggle(
                        "search_video",
                        "Keep videos playing in the background",
                        "Sound goes on when you leave the tab or turn off the screen. A change takes"
                                + " effect in pages you open afterwards.",
                        prefs.getBoolean(VIDEO),
                        on -> prefs.setBoolean(VIDEO, on)));

        screen.addPreference(
                toggle(
                        "search_sort_tabs",
                        "Sort tabs into groups when Search starts",
                        "Puts loose tabs in groups such as Social media, Shopping and NSFW. You can"
                                + " also sort from the menu where you see all your tabs.",
                        SearchTabs.isAutomatic(),
                        SearchTabs::setAutomatic));

        Preference old = new Preference(getContext());
        old.setKey("search_old_tabs");
        old.setTitle("Tidy away old tabs");
        old.setSummary("Choose when tabs you haven't used move to the inactive list");
        old.setFragment(TabArchiveSettingsFragment.class.getName());
        screen.addPreference(old);

        Preference shortcuts = new Preference(getContext());
        shortcuts.setKey("search_shortcuts");
        shortcuts.setTitle("Address bar shortcuts");
        shortcuts.setSummary("Type yt cats to search YouTube for cats, or add your own");
        shortcuts.setFragment(SearchShortcutsSettings.class.getName());
        screen.addPreference(shortcuts);
    }

    private ListPreference list(String key, String title, String[] names) {
        ListPreference p = new ListPreference(getContext());
        p.setKey(key);
        p.setPersistent(false);
        p.setTitle(title);
        p.setDialogTitle(title);
        p.setEntries(Arrays.copyOf(names, names.length));
        return p;
    }

    private interface OnToggle {
        void set(boolean on);
    }

    private ChromeSwitchPreference toggle(
            String key, String title, String summary, boolean on, OnToggle listener) {
        ChromeSwitchPreference p = new ChromeSwitchPreference(getContext(), null);
        p.setKey(key);
        p.setPersistent(false);
        p.setTitle(title);
        p.setSummary(summary);
        p.setChecked(on);
        p.setOnPreferenceChangeListener(
                (preference, value) -> {
                    listener.set((boolean) value);
                    return true;
                });
        return p;
    }
}
