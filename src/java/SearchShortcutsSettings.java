package org.chromium.chrome.browser.search_app;

import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import org.chromium.base.supplier.MonotonicObservableSupplier;
import org.chromium.base.supplier.ObservableSuppliers;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.settings.ChromeBaseSettingsFragment;
import org.chromium.components.browser_ui.settings.ChromeSwitchPreference;
import org.chromium.components.user_prefs.UserPrefs;

import java.util.Locale;

/** Your own address bar shortcuts, and switches for the ones that come with Search. */
public class SearchShortcutsSettings extends ChromeBaseSettingsFragment {
    private static final String PREF = "search.shortcuts";

    // The short names in site_search.inc, and what they search.
    private static final String[][] BUILT_IN = {
@@SITES@@
    };

    private final MonotonicObservableSupplier<String> mPageTitle =
            ObservableSuppliers.createNonNull("Address bar shortcuts");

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
        setPreferenceScreen(getPreferenceManager().createPreferenceScreen(getContext()));
        fill();
    }

    private void fill() {
        PreferenceScreen screen = getPreferenceScreen();
        screen.removeAll();
        Context context = getContext();

        Preference add = new Preference(context);
        add.setTitle("Add a shortcut");
        add.setSummary("Then type it in the address bar, followed by what you're looking for");
        add.setOnPreferenceClickListener(
                p -> {
                    edit(null);
                    return true;
                });
        screen.addPreference(add);

        JSONArray all = read();
        PreferenceCategory own = new PreferenceCategory(context);
        own.setTitle("Your shortcuts");
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            if (o == null || o.optBoolean("off")) continue;
            if (own.getParent() == null) screen.addPreference(own);
            Preference p = new Preference(context);
            p.setTitle(o.optString("word") + " – " + o.optString("name"));
            p.setSummary(o.optString("url"));
            p.setOnPreferenceClickListener(
                    clicked -> {
                        edit(o);
                        return true;
                    });
            own.addPreference(p);
        }

        PreferenceCategory builtIn = new PreferenceCategory(context);
        builtIn.setTitle("Comes with Search");
        screen.addPreference(builtIn);
        for (String[] site : BUILT_IN) {
            ChromeSwitchPreference p = new ChromeSwitchPreference(context, null);
            p.setPersistent(false);
            p.setTitle(site[0] + " – " + site[1]);
            p.setChecked(find(all, site[0], /* off= */ true) < 0);
            p.setOnPreferenceChangeListener(
                    (preference, on) -> {
                        JSONArray now = read();
                        int at = find(now, site[0], /* off= */ true);
                        if ((boolean) on) {
                            if (at >= 0) now.remove(at);
                        } else if (at < 0) {
                            now.put(entry(site[0], "", "", /* off= */ true));
                        }
                        write(now);
                        return true;
                    });
            builtIn.addPreference(p);
        }
    }

    /** Shows the form, filled in with a shortcut you have, or empty for a new one. */
    private void edit(JSONObject old) {
        Context context = getContext();
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        int side = Math.round(24 * context.getResources().getDisplayMetrics().density);
        form.setPadding(side, side / 3, side, 0);
        EditText word = field(form, "Shortcut, such as ig", InputType.TYPE_CLASS_TEXT);
        EditText name =
                field(
                        form,
                        "Name of the site",
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText url =
                field(
                        form,
                        "Search address, with %s for the words",
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        if (old != null) {
            word.setText(old.optString("word"));
            name.setText(old.optString("name"));
            url.setText(old.optString("url"));
        }
        AlertDialog.Builder builder =
                new AlertDialog.Builder(context, R.style.ThemeOverlay_BrowserUI_AlertDialog)
                        .setTitle(old == null ? "Add a shortcut" : "Change this shortcut")
                        .setMessage(
                                "Search for something on the site, copy the address, and put %s"
                                        + " where your words are.")
                        .setView(form)
                        .setPositiveButton("Save", null)
                        .setNegativeButton("Cancel", null);
        if (old != null) {
            builder.setNeutralButton(
                    "Remove",
                    (d, w) -> {
                        JSONArray all = read();
                        int at = find(all, old.optString("word"), /* off= */ false);
                        if (at >= 0) all.remove(at);
                        write(all);
                        fill();
                    });
        }
        AlertDialog dialog = builder.show();
        // Set here so that a mistake keeps the form open.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                        v -> {
                            String w = text(word).toLowerCase(Locale.ROOT);
                            String u = text(url);
                            if (!u.contains("://")) u = "https://" + u;
                            Uri address = Uri.parse(u.replace("%s", "x"));
                            String host = address.getHost();
                            if (w.isEmpty() || w.contains(" ")) {
                                word.setError("Use one word, without spaces");
                                return;
                            }
                            boolean web =
                                    "https".equals(address.getScheme())
                                            || "http".equals(address.getScheme());
                            if (!web || host == null || !host.contains(".") || !u.contains("%s")) {
                                url.setError("Use a web address with %s in it");
                                return;
                            }
                            JSONArray all = read();
                            if (old != null) {
                                int at = find(all, old.optString("word"), /* off= */ false);
                                if (at >= 0) all.remove(at);
                            }
                            if (find(all, w, /* off= */ false) >= 0) {
                                word.setError("You already have this shortcut");
                                return;
                            }
                            String n = text(name).isEmpty() ? host : text(name);
                            all.put(entry(w, n, u, /* off= */ false));
                            write(all);
                            dialog.dismiss();
                            fill();
                        });
    }

    private static EditText field(LinearLayout form, String hint, int type) {
        EditText field = new EditText(form.getContext());
        field.setHint(hint);
        field.setInputType(type);
        field.setSingleLine();
        form.addView(field);
        return field;
    }

    private static String text(EditText field) {
        return field.getText().toString().trim();
    }

    private static JSONObject entry(String word, String name, String url, boolean off) {
        try {
            JSONObject o = new JSONObject().put("word", word);
            return off ? o.put("off", true) : o.put("name", name).put("url", url);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int find(JSONArray all, String word, boolean off) {
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            if (o != null && o.optBoolean("off") == off && o.optString("word").equals(word)) {
                return i;
            }
        }
        return -1;
    }

    private JSONArray read() {
        try {
            return new JSONArray(UserPrefs.get(getProfile()).getString(PREF));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private void write(JSONArray all) {
        UserPrefs.get(getProfile()).setString(PREF, all.toString());
    }
}
