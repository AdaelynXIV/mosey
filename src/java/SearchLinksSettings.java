package org.chromium.chrome.browser.search_app;

import androidx.preference.ListPreference;
import androidx.preference.PreferenceCategory;

import org.json.JSONObject;

import org.chromium.chrome.R;
import org.chromium.chrome.browser.settings.search.ChromeBaseSearchIndexProvider;

import java.util.Iterator;

/** Settings for what happens to links. */
public class SearchLinksSettings extends SearchSettingsBase {
    public static final ChromeBaseSearchIndexProvider SEARCH_INDEX_DATA_PROVIDER =
            new ChromeBaseSearchIndexProvider(
                    SearchLinksSettings.class.getName(), R.xml.search_links);

    static final String[] CHOICES = {"Ask first", "Open the app", "Stay in Mosey"};

    public SearchLinksSettings() {
        super("Links", R.xml.search_links);
    }

    @Override
    void fill() {
        JSONObject sites = SearchLinks.appsBySite();
        if (sites.length() == 0) return;
        PreferenceCategory own = new PreferenceCategory(getContext());
        own.setTitle("Sites with their own choice");
        getPreferenceScreen().addPreference(own);
        for (Iterator<String> i = sites.keys(); i.hasNext(); ) {
            String site = i.next();
            int now = sites.optInt(site);
            ListPreference p = new ListPreference(getContext());
            p.setKey("search_apps_" + site);
            p.setPersistent(false);
            p.setTitle(site);
            p.setDialogTitle(site);
            p.setEntries(new String[] {CHOICES[0], CHOICES[1], CHOICES[2], "Same as other sites"});
            p.setEntryValues(new String[] {"0", "1", "2", "-1"});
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
