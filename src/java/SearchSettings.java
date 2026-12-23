package org.chromium.chrome.browser.search_app;

import android.os.Bundle;

import androidx.preference.ListPreference;
import androidx.preference.PreferenceScreen;

import org.chromium.chrome.browser.tasks.tab_management.archived_tabs.TabArchiveSettingsFragment;
import org.chromium.components.browser_ui.site_settings.WebsitePreferenceBridge;
import org.chromium.components.content_settings.ContentSettingsType;
import org.chromium.components.prefs.PrefService;
import org.chromium.components.user_prefs.UserPrefs;

/** Settings that only Mosey has: colours, adverts, cookie banners, videos and shortcuts. */
public class SearchSettings extends SearchSettingsBase {
    static final String COOKIES = "search.cookie_banners";
    static final String VIDEO = "search.background_video";

    private static final String[] COOKIE_CHOICES = {
        "Leave them", "Decline them", "Accept them"
    };

    public SearchSettings() {
        super("Mosey features");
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
                        "Sort tabs into groups when Mosey starts",
                        "Puts loose tabs in groups such as Social media, Shopping and NSFW. You can"
                                + " also sort from the menu where you see all your tabs.",
                        SearchTabs.isAutomatic(),
                        SearchTabs::setAutomatic));

        screen.addPreference(
                page(
                        "search_old_tabs",
                        "Tidy away old tabs",
                        "Choose when tabs you haven't used move to the inactive list",
                        TabArchiveSettingsFragment.class));
        screen.addPreference(
                page(
                        "search_start",
                        "Start page",
                        "Your picture, pinned sites and what else to show",
                        SearchStartSettings.class));
        screen.addPreference(
                page(
                        "search_links",
                        "Links",
                        "Tracking, AMP pages, peeking and opening links in apps",
                        SearchLinksSettings.class));
        screen.addPreference(
                page(
                        "search_shortcuts",
                        "Address bar shortcuts",
                        "Type yt cats to search YouTube for cats, or add your own",
                        SearchShortcutsSettings.class));
    }
}
