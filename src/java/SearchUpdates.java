package org.chromium.chrome.browser.search_app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.ProgressBar;

import org.json.JSONArray;
import org.json.JSONObject;

import org.chromium.base.ContextUtils;
import org.chromium.base.Log;
import org.chromium.base.task.PostTask;
import org.chromium.base.task.TaskTraits;
import org.chromium.chrome.R;
import org.chromium.ui.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Finds new versions of Search in its GitHub releases, about once a day, and installs one when you say so.
 * Android checks that it was signed by the same people before it lets it replace this version.
 */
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
        // What GitHub says the file adds up to, such as "sha256:…".
        String mDigest = "";
    }

    private static final String DONE = ".SEARCH_UPDATE";
    private static boolean sBusy;

    /** The quiet daily check. Says nothing unless there's a new version. */
    public static void checkDaily(Activity activity) {
        var prefs = ContextUtils.getApplicationContext().getSharedPreferences(PREFS, 0);
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("last", 0) < DAY_MS) return;
        prefs.edit().putLong("last", now).apply();
        check(activity, /* quiet= */ true);
    }

    /** Looks for a new version now. */
    public static void check(Activity activity, boolean quiet) {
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
                                    show(activity, offer);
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

    private static void show(Activity activity, Offer offer) {
        new AlertDialog.Builder(activity, R.style.ThemeOverlay_BrowserUI_AlertDialog)
                .setTitle(offer.mTitle)
                .setMessage(offer.mNotes)
                .setPositiveButton("Update", (d, w) -> update(activity, offer))
                .setNegativeButton("Not now", null)
                .show();
    }

    private static void update(Activity activity, Offer offer) {
        if (sBusy) return;
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity, R.style.ThemeOverlay_BrowserUI_AlertDialog)
                    .setTitle("Let Search update itself")
                    .setMessage(
                            "Android asks for this once. Turn on Allow from this source, then come"
                                    + " back here and tap Update.")
                    .setPositiveButton(
                            "Open settings",
                            (d, w) -> {
                                activity.startActivity(
                                        new Intent(
                                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                Uri.parse("package:" + activity.getPackageName())));
                                show(activity, offer);
                            })
                    .setNegativeButton("Not now", null)
                    .show();
            return;
        }

        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        int side = Math.round(24 * activity.getResources().getDisplayMetrics().density);
        bar.setPadding(side, side, side, 0);
        AtomicBoolean stop = new AtomicBoolean();
        AlertDialog dialog =
                new AlertDialog.Builder(activity, R.style.ThemeOverlay_BrowserUI_AlertDialog)
                        .setTitle("Downloading the update")
                        .setMessage("Search closes when it's done. Your tabs are kept.")
                        .setView(bar)
                        .setCancelable(false)
                        .setNegativeButton("Cancel", (d, w) -> stop.set(true))
                        .setPositiveButton("Hide", null)
                        .show();
        sBusy = true;
        listen();
        PostTask.postTask(
                TaskTraits.USER_VISIBLE_MAY_BLOCK,
                () -> {
                    String problem = null;
                    try {
                        fetchAndInstall(offer, stop, part -> bar.post(() -> bar.setProgress(part)));
                    } catch (Exception e) {
                        Log.w(TAG, "The update failed", e);
                        problem = "The update didn't work. Try again later.";
                    }
                    String text = problem;
                    PostTask.postTask(
                            TaskTraits.UI_DEFAULT,
                            () -> {
                                sBusy = false;
                                if (!activity.isDestroyed() && dialog.isShowing()) dialog.dismiss();
                                if (text != null && !stop.get()) say(text);
                            });
                });
    }

    private interface Progress {
        void at(int part);
    }

    private static void fetchAndInstall(Offer offer, AtomicBoolean stop, Progress progress)
            throws Exception {
        Context context = ContextUtils.getApplicationContext();
        HttpURLConnection c = (HttpURLConnection) new URL(offer.mUrl).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "Search-Android");
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.Session session = null;
        boolean handedOver = false;
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            long size = c.getContentLengthLong();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(
                            PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(context.getPackageName());
            if (size > 0) params.setSize(size);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Once Search has updated itself one time, Android lets the next ones through quietly.
                params.setRequireUserAction(
                        PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            }
            int id = installer.createSession(params);
            session = installer.openSession(id);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = c.getInputStream();
                    OutputStream out = session.openWrite("search", 0, size > 0 ? size : -1)) {
                byte[] buffer = new byte[1 << 16];
                long done = 0;
                int shown = 0;
                for (int n; (n = in.read(buffer)) > 0; ) {
                    if (stop.get()) return;
                    out.write(buffer, 0, n);
                    digest.update(buffer, 0, n);
                    done += n;
                    int part = size > 0 ? (int) (done * 1000 / size) : 0;
                    if (part != shown) progress.at(shown = part);
                }
                if (size > 0 && done != size) throw new IOException("Got " + done + " of " + size);
                session.fsync(out);
            }
            StringBuilder sum = new StringBuilder("sha256:");
            for (byte b : digest.digest()) sum.append(String.format(Locale.ROOT, "%02x", b));
            if (!offer.mDigest.isEmpty() && !offer.mDigest.equals(sum.toString())) {
                throw new IOException("The file isn't the one that was released");
            }
            Intent intent =
                    new Intent(context.getPackageName() + DONE)
                            .setPackage(context.getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            // The system adds the answer to it, so it has to be one that can change.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
            session.commit(
                    PendingIntent.getBroadcast(context, id, intent, flags).getIntentSender());
            handedOver = true;
        } finally {
            if (session != null) {
                if (!handedOver) session.abandon();
                session.close();
            }
            c.disconnect();
        }
    }

    private static BroadcastReceiver sReceiver;

    /** Waits for what Android has to say about the install. */
    private static void listen() {
        if (sReceiver != null) return;
        sReceiver =
                new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        int status =
                                intent.getIntExtra(
                                        PackageInstaller.EXTRA_STATUS,
                                        PackageInstaller.STATUS_FAILURE);
                        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                            Intent question = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                            if (question != null) {
                                context.startActivity(
                                        question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            }
                        } else if (status == PackageInstaller.STATUS_FAILURE_STORAGE) {
                            say("There isn't enough free space for the update.");
                        } else if (status != PackageInstaller.STATUS_SUCCESS
                                && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                            Log.w(TAG, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                            say("Android didn't install the update.");
                        }
                    }
                };
        Context context = ContextUtils.getApplicationContext();
        ContextUtils.registerNonExportedBroadcastReceiver(
                context, sReceiver, new IntentFilter(context.getPackageName() + DONE));
    }

    private static void say(String text) {
        Toast.makeText(ContextUtils.getApplicationContext(), text, Toast.LENGTH_LONG).show();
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
                        o.mDigest = f.isNull("digest") ? "" : f.optString("digest");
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
