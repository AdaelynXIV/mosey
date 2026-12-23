package org.chromium.chrome.browser.search_app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import org.json.JSONArray;
import org.json.JSONObject;

import org.chromium.base.ContextUtils;
import org.chromium.chrome.browser.ntp_customization.NtpCustomizationConfigManager;
import org.chromium.ui.widget.Toast;

/** Settings for the start page. */
public class SearchStartSettings extends SearchSettingsBase {
    private static final int PICTURE = 7301;

    public SearchStartSettings() {
        super("Start page");
    }

    @Override
    public void onCreatePreferences(Bundle state, String rootKey) {
        setPreferenceScreen(getPreferenceManager().createPreferenceScreen(getContext()));
        fill();
    }

    private void fill() {
        PreferenceScreen screen = getPreferenceScreen();
        screen.removeAll();

        Preference picture = new Preference(getContext());
        picture.setTitle(SearchStart.hasPicture() ? "Change the picture" : "Add a picture");
        picture.setSummary("Shown behind the start page");
        picture.setOnPreferenceClickListener(
                p -> {
                    Intent pick =
                            new Intent(Intent.ACTION_GET_CONTENT)
                                    .setType("image/*")
                                    .addCategory(Intent.CATEGORY_OPENABLE);
                    try {
                        startActivityForResult(pick, PICTURE);
                    } catch (ActivityNotFoundException e) {
                        say("There's no app on your phone to pick a picture with.");
                    }
                    return true;
                });
        screen.addPreference(picture);
        if (SearchStart.hasPicture()) {
            Preference remove = new Preference(getContext());
            remove.setTitle("Remove the picture");
            remove.setOnPreferenceClickListener(
                    p -> {
                        SearchStart.removePicture();
                        SearchThemes.redraw();
                        return true;
                    });
            screen.addPreference(remove);
        }

        screen.addPreference(
                toggle(
                        "search_start_logo",
                        "Show the logo",
                        null,
                        SearchStart.shows(SearchStart.LOGO),
                        on -> SearchStart.setShows(SearchStart.LOGO, on)));
        screen.addPreference(
                toggle(
                        "search_start_often",
                        "Show sites you visit often",
                        null,
                        NtpCustomizationConfigManager.getInstance().getPrefIsMvtToggleOn(),
                        on -> NtpCustomizationConfigManager.getInstance().setPrefIsMvtToggleOn(on)));

        PreferenceCategory pinned = new PreferenceCategory(getContext());
        pinned.setTitle("Pinned sites");
        screen.addPreference(pinned);
        Preference add = new Preference(getContext());
        add.setTitle("Pin a site");
        add.setSummary("You can also pin the page you're on from This site in the menu");
        add.setOnPreferenceClickListener(
                p -> {
                    SearchStart.add(getContext(), this::fill);
                    return true;
                });
        pinned.addPreference(add);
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
                        fill();
                        return true;
                    });
            pinned.addPreference(p);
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
