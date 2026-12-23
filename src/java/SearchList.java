package org.chromium.chrome.browser.search_app;

import android.content.Context;
import android.util.AttributeSet;

import androidx.preference.ListPreference;

import org.chromium.chrome.browser.profiles.ProfileManager;
import org.chromium.components.prefs.PrefService;
import org.chromium.components.user_prefs.UserPrefs;

/** A choice between a few answers for one of Mosey's settings. It knows what it's for by its key. */
public class SearchList extends ListPreference {
    private static final String COOKIES = "search.cookie_banners";
    private static final String[] COOKIE_CHOICES = {"Leave them", "Decline them", "Accept them"};
    private static final String[] NUMBERS = {"0", "1", "2"};

    public SearchList(Context context, AttributeSet attributes) {
        super(context, attributes);
        setDialogTitle(getTitle());
        boolean colour = getKey().equals("search_colour");
        setEntryValues(colour ? SearchThemes.IDS : NUMBERS);
        setEntries(
                switch (getKey()) {
                    case "search_colour" -> SearchThemes.NAMES;
                    case "search_cookies" -> COOKIE_CHOICES;
                    case "search_apps" -> SearchLinksSettings.CHOICES;
                    default -> throw new IllegalArgumentException(getKey());
                });
        setOnPreferenceChangeListener(
                (preference, value) -> {
                    setSummary(getEntries()[findIndexOfValue((String) value)]);
                    write((String) value);
                    return true;
                });
    }

    @Override
    public void onAttached() {
        super.onAttached();
        setValue(read());
        setSummary(getEntry());
    }

    private static PrefService prefs() {
        return UserPrefs.get(ProfileManager.getLastUsedRegularProfile());
    }

    private String read() {
        return switch (getKey()) {
            case "search_colour" -> SearchThemes.colour();
            case "search_cookies" ->
                    NUMBERS[Math.max(0, Math.min(2, prefs().getInteger(COOKIES)))];
            default -> NUMBERS[SearchLinks.appsMode()];
        };
    }

    private void write(String value) {
        switch (getKey()) {
            case "search_colour" -> SearchThemes.setColour(value);
            case "search_cookies" -> prefs().setInteger(COOKIES, Integer.parseInt(value));
            default -> SearchLinks.setAppsMode(Integer.parseInt(value));
        }
    }
}
