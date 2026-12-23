package org.chromium.chrome.browser.search_app;

import android.os.Bundle;

import androidx.preference.ListPreference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import org.json.JSONObject;

import org.chromium.components.prefs.PrefService;
import org.chromium.components.user_prefs.UserPrefs;

import java.util.Iterator;

/** Settings for what happens to links. */
public class SearchLinksSettings extends SearchSettingsBase {
    static final String[] CHOICES = {"Ask first", "Open the app", "Stay in Mosey"};

    public SearchLinksSettings() {
        super("Links");
    }

    @Override
    public void onCreatePreferences(Bundle state, String rootKey) {
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(getContext());
        setPreferenceScreen(screen);
        PrefService prefs = UserPrefs.get(getProfile());

        screen.addPreference(
                toggle(
                        "search_clean_links",
                        "Remove tracking from links",
                        "Takes out the parts that tell a site where you came from, when you open,"
                                + " copy or share a link",
                        prefs.getBoolean(SearchLinks.CLEAN),
                        on -> prefs.setBoolean(SearchLinks.CLEAN, on)));
        screen.addPreference(
                toggle(
                        "search_skip_amp",
                        "Skip AMP pages",
                        "Goes to the site's own page instead of Google's faster but simpler copy",
                        prefs.getBoolean(SearchLinks.AMP),
                        on -> prefs.setBoolean(SearchLinks.AMP, on)));
        screen.addPreference(
                toggle(
                        "search_hold_to_peek",
                        "Hold a link to peek at it",
                        "Opens the page in a panel over this one. When this is off, Peek is at the"
                                + " top of the menu you get when you hold a link.",
                        SearchLinks.holdToPeek(),
                        SearchLinks::setHoldToPeek));

        ListPreference apps = list("search_apps", "Links that an app can open", CHOICES);
        apps.setEntryValues(new String[] {"0", "1", "2"});
        apps.setValueIndex(SearchLinks.appsMode());
        apps.setSummary(CHOICES[SearchLinks.appsMode()]);
        apps.setOnPreferenceChangeListener(
                (p, value) -> {
                    int mode = Integer.parseInt((String) value);
                    SearchLinks.setAppsMode(mode);
                    p.setSummary(CHOICES[mode]);
                    return true;
                });
        screen.addPreference(apps);

        JSONObject sites = SearchLinks.appsBySite();
        if (sites.length() == 0) return;
        PreferenceCategory own = new PreferenceCategory(getContext());
        own.setTitle("Sites with their own choice");
        screen.addPreference(own);
        for (Iterator<String> i = sites.keys(); i.hasNext(); ) {
            String site = i.next();
            ListPreference p =
                    list(
                            "search_apps_" + site,
                            site,
                            new String[] {CHOICES[0], CHOICES[1], CHOICES[2], "Same as other sites"});
            p.setEntryValues(new String[] {"0", "1", "2", "-1"});
            int now = sites.optInt(site);
            p.setValue(String.valueOf(now));
            p.setSummary(CHOICES[now]);
            p.setOnPreferenceChangeListener(
                    (preference, value) -> {
                        int mode = Integer.parseInt((String) value);
                        SearchLinks.setAppsMode(site, mode);
                        if (mode < 0) {
                            own.removePreference(preference);
                        } else {
                            preference.setSummary(CHOICES[mode]);
                        }
                        return true;
                    });
            own.addPreference(p);
        }
    }
}
