package org.chromium.chrome.browser.search_app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import org.chromium.base.ContextUtils;
import org.chromium.chrome.browser.ChromeTabbedActivity;
import org.chromium.chrome.browser.ephemeraltab.EphemeralTabCoordinator;
import org.chromium.chrome.browser.profiles.ProfileManager;
import org.chromium.components.embedder_support.contextmenu.ContextMenuParams;
import org.chromium.components.embedder_support.util.UrlUtilities;
import org.chromium.components.messages.MessageBannerProperties;
import org.chromium.components.messages.MessageDispatcher;
import org.chromium.components.messages.MessageDispatcherProvider;
import org.chromium.components.messages.MessageIdentifier;
import org.chromium.components.messages.PrimaryActionClickBehavior;
import org.chromium.components.user_prefs.UserPrefs;
import org.chromium.content_public.browser.WebContents;
import org.chromium.ui.base.WindowAndroid;
import org.chromium.ui.modelutil.PropertyModel;
import org.chromium.url.GURL;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What happens to links: tracking taken out, a peek when you hold one, and whether an app may open it. */
public class SearchLinks {
    static final String CLEAN = "search.clean_links";
    static final String AMP = "search.skip_amp";

    /** What to do with a link that an app on the phone can open. */
    static final int ASK = 0;

    static final int APP = 1;
    static final int STAY = 2;

    // From src/links/tracking.txt: the site, or nothing for all of them, and the name.
    private static final String[][] TRACKERS = {
@@TRACKERS@@
    };

    // The last app offered, so that a page passing through several addresses asks once.
    private static String sOffered = "";

    private static long sOfferedAt;

    private static SharedPreferences prefs() {
        return ContextUtils.getApplicationContext().getSharedPreferences("search_look", 0);
    }

    // ---- Tracking ----

    /** The address without its tracking, for copying and sharing. */
    public static String clean(String address) {
        int start = address.indexOf('?');
        if (start < 0 || !address.startsWith("http")) return address;
        try {
            if (!UserPrefs.get(ProfileManager.getLastUsedRegularProfile()).getBoolean(CLEAN)) {
                return address;
            }
        } catch (RuntimeException e) {
            return address;
        }
        return removeTrackers(address, start);
    }

    static String removeTrackers(String address, int start) {
        int hash = address.indexOf('#', start);
        String end = hash < 0 ? "" : address.substring(hash);
        String query = address.substring(start + 1, hash < 0 ? address.length() : hash);
        String host = address.replaceFirst("^https?://", "").split("[/?#:]", 2)[0];
        List<String> kept = new ArrayList<>();
        for (String part : query.split("&", -1)) {
            if (!isTracker(host.toLowerCase(Locale.ROOT), part.split("=", 2)[0])) kept.add(part);
        }
        String rest = String.join("&", kept);
        return address.substring(0, start) + (rest.isEmpty() ? "" : "?" + rest) + end;
    }

    private static boolean isTracker(String host, String name) {
        for (String[] tracker : TRACKERS) {
            if (!tracker[0].isEmpty() && !isOn(host, tracker[0])) continue;
            String wanted = tracker[1];
            if (wanted.endsWith("*")
                    ? name.startsWith(wanted.substring(0, wanted.length() - 1))
                    : name.equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isOn(String host, String site) {
        return host.equals(site) || host.endsWith("." + site);
    }

    // ---- Peek ----

    static boolean holdToPeek() {
        return prefs().getBoolean("hold_to_peek", false);
    }

    static void setHoldToPeek(boolean on) {
        prefs().edit().putBoolean("hold_to_peek", on).apply();
    }

    /** Whether holding this should open a peek instead of the menu. */
    public static boolean peeks(Activity activity, ContextMenuParams params) {
        return holdToPeek()
                && activity instanceof ChromeTabbedActivity
                && EphemeralTabCoordinator.isSupported()
                && params.isAnchor()
                && !params.isImage()
                && !params.isVideo()
                && UrlUtilities.isHttpOrHttps(params.getLinkUrl());
    }

    // ---- Apps ----

    static int appsMode() {
        return prefs().getInt("apps", ASK);
    }

    static void setAppsMode(int mode) {
        prefs().edit().putInt("apps", mode).apply();
    }

    /** The sites with a choice of their own, by address. */
    static JSONObject appsBySite() {
        try {
            return new JSONObject(prefs().getString("apps_by_site", "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    /** Pass -1 to go back to what you chose for all sites. */
    static void setAppsMode(String host, int mode) {
        JSONObject all = appsBySite();
        String site = bare(host);
        all.remove(site);
        try {
            if (mode >= 0) all.put(site, mode);
        } catch (JSONException e) {
            return;
        }
        prefs().edit().putString("apps_by_site", all.toString()).apply();
    }

    static int appsMode(String host) {
        JSONObject all = appsBySite();
        String site = bare(host);
        while (site.contains(".")) {
            if (all.has(site)) return all.optInt(site, ASK);
            site = site.substring(site.indexOf('.') + 1);
        }
        return appsMode();
    }

    static String bare(String host) {
        return host.toLowerCase(Locale.ROOT).replaceFirst("^(www|m|mobile)\\.", "");
    }

    /**
     * Whether an app may open this link straight away. When you want to be asked, the page opens here and a
     * message offers the app.
     */
    public static boolean mayOpenApp(
            GURL url, List<ResolveInfo> handlers, WindowAndroid window, WebContents contents) {
        int mode = appsMode(url.getHost());
        if (mode == APP) return true;
        if (mode == ASK && window != null && contents != null) {
            // Not again for every page of a site you're already reading here.
            GURL now = contents.getLastCommittedUrl();
            boolean same = now != null && bare(now.getHost()).equals(bare(url.getHost()));
            String app = same ? null : appFor(handlers);
            long time = SystemClock.elapsedRealtime();
            if (app == null || (app.equals(sOffered) && time - sOfferedAt < 5000)) return false;
            sOffered = app;
            sOfferedAt = time;
            offer(app, url, window, contents);
        }
        return false;
    }

    /** The app made for this site, and not one that opens any address, like another browser. */
    private static String appFor(List<ResolveInfo> handlers) {
        String own = ContextUtils.getApplicationContext().getPackageName();
        for (ResolveInfo info : handlers) {
            if (info.activityInfo != null
                    && !own.equals(info.activityInfo.packageName)
                    && info.filter != null
                    && info.filter.countDataAuthorities() > 0
                    && !"*".equals(info.filter.getDataAuthority(0).getHost())) {
                return info.activityInfo.packageName;
            }
        }
        return null;
    }

    private static void offer(String app, GURL url, WindowAndroid window, WebContents contents) {
        MessageDispatcher messages = MessageDispatcherProvider.from(window);
        Context context = window.getContext().get();
        if (messages == null || context == null) return;
        PackageManager packages = context.getPackageManager();
        ApplicationInfo info;
        try {
            info = packages.getApplicationInfo(app, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return;
        }
        CharSequence name = packages.getApplicationLabel(info);
        PropertyModel message =
                new PropertyModel.Builder(MessageBannerProperties.ALL_KEYS)
                        .with(
                                MessageBannerProperties.MESSAGE_IDENTIFIER,
                                MessageIdentifier.EXTERNAL_NAVIGATION)
                        .with(MessageBannerProperties.TITLE, "Open this in " + name + "?")
                        .with(MessageBannerProperties.ICON, packages.getApplicationIcon(info))
                        .with(
                                MessageBannerProperties.ICON_TINT_COLOR,
                                MessageBannerProperties.TINT_NONE)
                        .with(MessageBannerProperties.PRIMARY_BUTTON_TEXT, "Open")
                        .with(
                                MessageBannerProperties.ON_PRIMARY_ACTION,
                                () -> {
                                    Intent open =
                                            new Intent(Intent.ACTION_VIEW, Uri.parse(url.getSpec()))
                                                    .setPackage(app)
                                                    .addCategory(Intent.CATEGORY_BROWSABLE)
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    try {
                                        context.startActivity(open);
                                    } catch (RuntimeException e) {
                                        // The app is gone or won't take it. The page is open here.
                                    }
                                    return PrimaryActionClickBehavior.DISMISS_IMMEDIATELY;
                                })
                        .with(MessageBannerProperties.ON_DISMISSED, (Integer reason) -> {})
                        .build();
        messages.enqueueWindowScopedMessage(message, /* highPriority= */ false);
    }
}
