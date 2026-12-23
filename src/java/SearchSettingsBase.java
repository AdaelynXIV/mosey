package org.chromium.chrome.browser.search_app;

import android.os.Bundle;

import org.chromium.base.supplier.MonotonicObservableSupplier;
import org.chromium.base.supplier.ObservableSuppliers;
import org.chromium.chrome.browser.settings.ChromeBaseSettingsFragment;
import org.chromium.components.browser_ui.settings.SettingsUtils;

/** What Mosey's own settings pages have in common. */
abstract class SearchSettingsBase extends ChromeBaseSettingsFragment {
    private final MonotonicObservableSupplier<String> mPageTitle;
    private final int mRows;

    SearchSettingsBase(String title, int rows) {
        mPageTitle = ObservableSuppliers.createNonNull(title);
        mRows = rows;
    }

    @Override
    public void onCreatePreferences(Bundle state, String rootKey) {
        SettingsUtils.addPreferencesFromResource(this, mRows);
        fill();
    }

    /** For the rows that depend on what you've set. */
    void fill() {}

    @Override
    public MonotonicObservableSupplier<String> getPageTitle() {
        return mPageTitle;
    }

    @Override
    public @AnimationType int getAnimationType() {
        return AnimationType.PROPERTY;
    }
}
