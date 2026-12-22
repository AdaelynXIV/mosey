package org.chromium.chrome.browser.search_app;

import android.app.Activity;
import android.app.AlertDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import org.chromium.base.ContextUtils;
import org.chromium.base.Log;
import org.chromium.base.task.PostTask;
import org.chromium.base.task.TaskTraits;
import org.chromium.ui.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Finds new versions of Search in its GitHub releases, about once a day, and offers to download them. */
public class SearchUpdates {
    private static final String TAG = "SearchUpdates";

    /** This version's release number. Releases are tagged r1, r2 and so on. */
    public static final int RELEASE = @@RELEASE@@;

    private static final String RELEASES =
            "https://api.github.com/repos/AdaelynXIV/search-chromium/releases?per_page=10";
    private static final String PREFS = "search_updates";
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private static class Offer {
        int mNumber;
        String mTitle = "";
        String mNotes = "";
        String mUrl = "";
    }

    /** Opens an address in a new tab. */
    public interface Opener {
        void open(String url);
    }

    /** The quiet daily check. Says nothing unless there's a new version. */
    public static void checkDaily(Activity activity, Opener opener) {
        var prefs = ContextUtils.getApplicationContext().getSharedPreferences(PREFS, 0);
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("last", 0) < DAY_MS) return;
        prefs.edit().putLong("last", now).apply();
        check(activity, opener, /* quiet= */ true);
    }

    /** Looks for a new version now. */
    public static void check(Activity activity, Opener opener, boolean quiet) {
        PostTask.postTask(
                TaskTraits.BEST_EFFORT_MAY_BLOCK,
                () -> {
                    Offer found = null;
                    boolean failed = false;
                    try {
                        found = newest();
                    } catch (Exception e) {
                        Log.w(TAG, "The update check failed", e);
                        failed = true;
                    }
                    Offer offer = found;
                    boolean noAnswer = failed;
                    PostTask.postTask(
                            TaskTraits.UI_DEFAULT,
                            () -> {
                                if (activity.isFinishing() || activity.isDestroyed()) return;
                                if (offer != null && offer.mNumber > RELEASE) {
                                    show(activity, opener, offer);
                                } else if (!quiet) {
                                    String text =
                                            noAnswer
                                                    ? "Couldn't check for updates. Try again later."
                                                    : "You have the latest version.";
                                    Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
                                }
                            });
                });
    }

    private static void show(Activity activity, Opener opener, Offer offer) {
        new AlertDialog.Builder(activity)
                .setTitle(offer.mTitle)
                .setMessage(offer.mNotes)
                .setPositiveButton("Download", (d, w) -> opener.open(offer.mUrl))
                .setNegativeButton("Not now", null)
                .show();
    }

    private static Offer newest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(RELEASES).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "Search-Android");
            if (c.getResponseCode() == 404) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            }
            JSONArray all = new JSONArray(new String(out.toByteArray(), StandardCharsets.UTF_8));
            Offer best = null;
            for (int i = 0; i < all.length(); i++) {
                JSONObject r = all.getJSONObject(i);
                String tag = r.optString("tag_name");
                if (r.optBoolean("draft") || !tag.matches("r\\d{1,6}")) continue;
                Offer o = new Offer();
                o.mNumber = Integer.parseInt(tag.substring(1));
                o.mTitle = r.optString("name", tag);
                o.mNotes = r.optString("body");
                JSONArray files = r.optJSONArray("assets");
                for (int j = 0; files != null && j < files.length(); j++) {
                    JSONObject f = files.getJSONObject(j);
                    if (f.optString("name").endsWith(".apk")) {
                        o.mUrl = f.optString("browser_download_url");
                    }
                }
                if (o.mUrl.startsWith("https://github.com/")
                        && (best == null || o.mNumber > best.mNumber)) {
                    best = o;
                }
            }
            return best;
        } finally {
            c.disconnect();
        }
    }
}
