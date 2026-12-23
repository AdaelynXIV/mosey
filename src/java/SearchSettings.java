package org.chromium.chrome.browser.search_app;

import org.chromium.chrome.R;
import org.chromium.chrome.browser.settings.search.ChromeBaseSearchIndexProvider;

/** Settings for ads, cookie banners and videos. */
public class SearchSettings extends SearchSettingsBase {
    public static final ChromeBaseSearchIndexProvider SEARCH_INDEX_DATA_PROVIDER =
            new ChromeBaseSearchIndexProvider(SearchSettings.class.getName(), R.xml.search_blocking);

    public SearchSettings() {
        super("Ads, cookies and videos", R.xml.search_blocking);
    }
}
