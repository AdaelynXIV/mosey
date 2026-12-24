package org.chromium.chrome.browser.search_app;

import android.content.Context;
import android.util.AttributeSet;

import org.chromium.chrome.browser.ntp_customization.NtpCustomizationConfigManager;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.profiles.ProfileManager;
import org.chromium.components.browser_ui.settings.ChromeSwitchPreference;
import org.chromium.components.browser_ui.site_settings.WebsitePreferenceBridge;
import org.chromium.components.content_settings.ContentSettingsType;
import org.chromium.components.prefs.PrefService;
import org.chromium.components.user_prefs.UserPrefs;

/** A switch for one of Mosey's settings. It knows what it's for by its key, so any page can hold one. */
public class SearchSwitch extends ChromeSwitchPreference {
    public SearchSwitch(Context context, AttributeSet attributes) {
        super(context, attributes);
        setOnPreferenceChangeListener(
                (preference, value) -> {
                    write((boolean) value);
                    return true;
                });
    }

    @Override
    public void onAttached() {
        super.onAttached();
        setChecked(read());
    }

    private static Profile profile() {
        return ProfileManager.getLastUsedRegularProfile();
    }

    /** The name of the setting in the browser's own preferences, if it's kept there. */
    private String pref() {
        return switch (getKey()) {
            case "search_video" -> "search.background_video";
            case "search_clean_links" -> SearchLinks.CLEAN;
            case "search_skip_amp" -> SearchLinks.AMP;
            default -> null;
        };
    }

    private boolean read() {
        if (pref() != null) return UserPrefs.get(profile()).getBoolean(pref());
        return switch (getKey()) {
            case "search_black" -> SearchThemes.black();
            case "search_frame" -> SearchFrame.on();
            case "search_sidebar" -> SearchSidebar.on();
            case "search_ads" ->
                    !WebsitePreferenceBridge.isCategoryEnabled(profile(), ContentSettingsType.ADS);
            case "search_sort_tabs" -> SearchTabs.isAutomatic();
            case "search_hold_to_peek" -> SearchLinks.holdToPeek();
            case "search_start_logo" -> SearchStart.shows(SearchStart.LOGO);
            case "search_start_often" ->
                    NtpCustomizationConfigManager.getInstance().getPrefIsMvtToggleOn();
            default -> throw new IllegalArgumentException(getKey());
        };
    }

    private void write(boolean on) {
        if (pref() != null) {
            PrefService prefs = UserPrefs.get(profile());
            prefs.setBoolean(pref(), on);
            return;
        }
        switch (getKey()) {
            case "search_black" -> SearchThemes.setBlack(on);
            case "search_frame" -> SearchFrame.setOn(on);
            case "search_sidebar" -> SearchSidebar.setOn(on);
            case "search_ads" ->
                    WebsitePreferenceBridge.setCategoryEnabled(
                            profile(), ContentSettingsType.ADS, !on);
            case "search_sort_tabs" -> SearchTabs.setAutomatic(on);
            case "search_hold_to_peek" -> SearchLinks.setHoldToPeek(on);
            case "search_start_logo" -> SearchStart.setShows(SearchStart.LOGO, on);
            case "search_start_often" ->
                    NtpCustomizationConfigManager.getInstance().setPrefIsMvtToggleOn(on);
            default -> throw new IllegalArgumentException(getKey());
        }
    }
}
