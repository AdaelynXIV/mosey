package org.chromium.chrome.browser.search_app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;

import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import org.json.JSONArray;
import org.json.JSONObject;

import org.chromium.base.ContextUtils;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.settings.search.ChromeBaseSearchIndexProvider;
import org.chromium.ui.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Settings for the start page. */
public class SearchStartSettings extends SearchSettingsBase {
    private static final int PICTURE = 7301;

    public static final ChromeBaseSearchIndexProvider SEARCH_INDEX_DATA_PROVIDER =
            new ChromeBaseSearchIndexProvider(
                    SearchStartSettings.class.getName(), R.xml.search_start);

    private final List<Preference> mPins = new ArrayList<>();

    public SearchStartSettings() {
        super("Start page", R.xml.search_start);
    }

    @Override
    void fill() {
        Preference picture = findPreference("search_start_picture");
        picture.setTitle(SearchStart.hasPicture() ? "Change the picture" : "Add a picture");
        picture.setOnPreferenceClickListener(
                p -> {
                    pick();
                    return true;
                });
        Preference remove = findPreference("search_start_remove");
        remove.setVisible(SearchStart.hasPicture());
        remove.setOnPreferenceClickListener(
                p -> {
                    SearchStart.removePicture();
                    SearchThemes.redraw();
                    return true;
                });
        findPreference("search_start_add")
                .setOnPreferenceClickListener(
                        p -> {
                            SearchStart.add(getContext(), this::fillPins);
                            return true;
                        });
        fillPins();
    }

    private void fillPins() {
        PreferenceScreen screen = getPreferenceScreen();
        for (Preference old : mPins) screen.removePreference(old);
        mPins.clear();
        JSONArray pins = SearchStart.pins();
        for (int i = 0; i < pins.length(); i++) {
            JSONObject pin = pins.optJSONObject(i);
            if (pin == null) continue;
            String url = pin.optString("url");
            Preference p = new Preference(getContext());
            p.setTitle(pin.optString("name"));
            p.setSummary("Tap to remove " + url);
            p.setOnPreferenceClickListener(
                    clicked -> {
                        SearchStart.unpin(url);
                        fillPins();
                        return true;
                    });
            screen.addPreference(p);
            mPins.add(p);
        }
    }

    private void pick() {
        Intent pick =
                new Intent(Intent.ACTION_GET_CONTENT)
                        .setType("image/*")
                        .addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(pick, PICTURE);
        } catch (ActivityNotFoundException e) {
            say("There's no app on your phone to pick a picture with.");
        }
    }

    @Override
    public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        Uri from = data == null ? null : data.getData();
        if (request != PICTURE || result != Activity.RESULT_OK || from == null) return;
        SearchStart.setPicture(
                getContext(),
                from,
                saved -> {
                    if (saved) {
                        SearchThemes.redraw();
                    } else {
                        say("That picture couldn't be opened. It has to be smaller than 25 MB.");
                    }
                });
    }

    private static void say(String text) {
        Toast.makeText(ContextUtils.getApplicationContext(), text, Toast.LENGTH_LONG).show();
    }
}
