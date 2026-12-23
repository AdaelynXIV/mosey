package org.chromium.chrome.browser.search_app;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import org.chromium.base.supplier.MonotonicObservableSupplier;
import org.chromium.base.supplier.ObservableSuppliers;
import org.chromium.chrome.browser.settings.ChromeBaseSettingsFragment;
import org.chromium.components.browser_ui.settings.ChromeSwitchPreference;

import java.util.Arrays;

/** What Mosey's own settings pages have in common. */
abstract class SearchSettingsBase extends ChromeBaseSettingsFragment {
    private final MonotonicObservableSupplier<String> mPageTitle;

    SearchSettingsBase(String title) {
        mPageTitle = ObservableSuppliers.createNonNull(title);
    }

    @Override
    public MonotonicObservableSupplier<String> getPageTitle() {
        return mPageTitle;
    }

    @Override
    public @AnimationType int getAnimationType() {
        return AnimationType.PROPERTY;
    }

    interface OnToggle {
        void set(boolean on);
    }

    ChromeSwitchPreference toggle(
            String key, String title, String summary, boolean on, OnToggle listener) {
        ChromeSwitchPreference p = new ChromeSwitchPreference(getContext(), null);
        p.setKey(key);
        p.setPersistent(false);
        p.setTitle(title);
        if (summary != null) p.setSummary(summary);
        p.setChecked(on);
        p.setOnPreferenceChangeListener(
                (preference, value) -> {
                    listener.set((boolean) value);
                    return true;
                });
        return p;
    }

    ListPreference list(String key, String title, String[] names) {
        ListPreference p = new ListPreference(getContext());
        p.setKey(key);
        p.setPersistent(false);
        p.setTitle(title);
        p.setDialogTitle(title);
        p.setEntries(Arrays.copyOf(names, names.length));
        return p;
    }

    /** A row that opens another page. */
    Preference page(String key, String title, String summary, Class<?> fragment) {
        Preference p = new Preference(getContext());
        p.setKey(key);
        p.setTitle(title);
        p.setSummary(summary);
        p.setFragment(fragment.getName());
        return p;
    }
}
